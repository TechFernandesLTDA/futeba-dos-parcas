import {logger} from "firebase-functions/v2";
import {
  acquireSchedulerLock,
  releaseSchedulerLock,
  schedulerHeartbeatIntervalForTtl,
  schedulerLockTtlForTimeout,
  startSchedulerHeartbeat,
} from "./scheduler-lock";

export interface SchedulerLockContext {
  /** True quando outro owner tomou o lock (caller deve abortar). */
  isLost: () => boolean;
}

export type SchedulerLockResult<T> =
  | {acquired: true; result: T}
  | {acquired: false};

/**
 * Executa `fn` sob um scheduler lock distribuído (system_locks/{lockId})
 * com heartbeat e liberação garantida — mesmo padrão de reminders.ts e
 * soft-delete.ts, empacotado para crons que só precisam de exclusão
 * mútua (evita execuções concorrentes por retry/duplicação do scheduler).
 *
 * Se `fn` lançar, o lock é liberado como "failed" e o erro é relançado
 * (preserva o comportamento de retry do Cloud Scheduler).
 *
 * @param {string} lockId Doc ID em system_locks.
 * @param {number} timeoutSeconds timeoutSeconds da função dona do lock.
 * @param {string} label Prefixo de log.
 * @param {Function} fn Trabalho a executar sob o lock.
 * @return {Promise<SchedulerLockResult<T>>} acquired=false se ocupado.
 */
export async function withSchedulerLock<T>(
  lockId: string,
  timeoutSeconds: number,
  label: string,
  fn: (ctx: SchedulerLockContext) => Promise<T>
): Promise<SchedulerLockResult<T>> {
  const ttlMs = schedulerLockTtlForTimeout(timeoutSeconds);
  const ownerToken = await acquireSchedulerLock(lockId, ttlMs);
  if (!ownerToken) {
    logger.warn(`${label} Execucao concorrente detectada; pulando`);
    return {acquired: false};
  }

  const heartbeat = startSchedulerHeartbeat(
    lockId,
    ownerToken,
    schedulerHeartbeatIntervalForTtl(ttlMs)
  );
  let status: "completed" | "failed" = "failed";
  try {
    const result = await fn({isLost: () => heartbeat.isLost()});
    status = "completed";
    return {acquired: true, result};
  } finally {
    heartbeat.stop();
    if (heartbeat.isLost()) {
      logger.warn(
        `${label} Pulando release do lock: owner divergente ` +
        "(lock foi tomado durante a execucao)"
      );
    } else {
      try {
        await releaseSchedulerLock(lockId, ownerToken, status);
      } catch (lockError) {
        logger.warn(`${label} Falha ao liberar scheduler lock:`, lockError);
      }
    }
  }
}
