/**
 * Helpers de leitura em lote para o Firestore (Admin SDK).
 *
 * Todos degradam para a API básica (`get()`) quando o método otimizado
 * (`getAll`, `select`) não existe — por exemplo em mocks de teste.
 */

import {MAX_CONCURRENT_OPS} from "../constants";

const GET_ALL_CHUNK = 100;

type RefLike = {get: () => Promise<unknown>};

/**
 * Lê vários documentos em poucos round-trips usando `db.getAll`.
 * @param {FirebaseFirestore.Firestore} database Instância do Firestore.
 * @param {FirebaseFirestore.DocumentReference[]} refs Referências.
 * @param {string[]} [fieldMask] Campos a projetar (vazio = só existência).
 * @return {Promise<FirebaseFirestore.DocumentSnapshot[]>} Snapshots na
 *   mesma ordem de `refs`.
 */
export async function batchGetDocs(
  database: FirebaseFirestore.Firestore,
  refs: FirebaseFirestore.DocumentReference[],
  fieldMask?: string[]
): Promise<FirebaseFirestore.DocumentSnapshot[]> {
  if (refs.length === 0) return [];
  const anyDb = database as unknown as {
    getAll?: (...args: unknown[]) => Promise<
      FirebaseFirestore.DocumentSnapshot[]>;
  };
  if (typeof anyDb.getAll !== "function") {
    return Promise.all(
      refs.map((r) => (r as unknown as RefLike).get())
    ) as Promise<FirebaseFirestore.DocumentSnapshot[]>;
  }
  const chunks: FirebaseFirestore.DocumentReference[][] = [];
  for (let i = 0; i < refs.length; i += GET_ALL_CHUNK) {
    chunks.push(refs.slice(i, i + GET_ALL_CHUNK));
  }
  const results = await Promise.all(
    chunks.map((chunk) =>
      fieldMask ?
        anyDb.getAll!(...chunk, {fieldMask}) :
        anyDb.getAll!(...chunk)
    )
  );
  return results.flat();
}

/**
 * Lê vários documentos dentro de uma transação.
 * @param {FirebaseFirestore.Transaction} tx Transação.
 * @param {FirebaseFirestore.DocumentReference[]} refs Referências.
 * @return {Promise<FirebaseFirestore.DocumentSnapshot[]>} Snapshots.
 */
export async function txGetAll(
  tx: FirebaseFirestore.Transaction,
  refs: FirebaseFirestore.DocumentReference[]
): Promise<FirebaseFirestore.DocumentSnapshot[]> {
  if (refs.length === 0) return [];
  const anyTx = tx as unknown as {
    getAll?: (...args: unknown[]) => Promise<
      FirebaseFirestore.DocumentSnapshot[]>;
  };
  if (typeof anyTx.getAll === "function") {
    return anyTx.getAll(...refs);
  }
  return Promise.all(refs.map((r) => tx.get(r)));
}

/**
 * Aplica `select(...)` à query somente se suportado.
 * @param {T} query Query do Firestore.
 * @param {string[]} fields Campos a projetar (vazio = só referências).
 * @return {T} Query projetada (ou a original em mocks).
 */
export function withSelect<T extends FirebaseFirestore.Query>(
  query: T,
  ...fields: string[]
): T {
  const q = query as unknown as {select?: (...f: string[]) => T};
  return typeof q.select === "function" ? q.select(...fields) : query;
}

/**
 * Executa `worker` sobre `items` com no máximo `concurrency` em paralelo,
 * preservando a ordem dos resultados. Nunca rejeita: devolve
 * `PromiseSettledResult` por item para permitir isolamento de falhas.
 * @param {T[]} items Itens.
 * @param {number} concurrency Limite de concorrência.
 * @param {Function} worker Função assíncrona por item.
 * @return {Promise<PromiseSettledResult<R>[]>} Resultados por item.
 */
export async function runWithConcurrency<T, R>(
  items: readonly T[],
  concurrency: number,
  worker: (item: T, index: number) => Promise<R>
): Promise<PromiseSettledResult<R>[]> {
  const limit = Math.max(1, Math.min(concurrency, MAX_CONCURRENT_OPS));
  const results: PromiseSettledResult<R>[] = new Array(items.length);
  let cursor = 0;
  const runners = Array.from(
    {length: Math.min(limit, items.length)},
    async () => {
      while (cursor < items.length) {
        const index = cursor++;
        try {
          results[index] = {
            status: "fulfilled",
            value: await worker(items[index], index),
          };
        } catch (reason) {
          results[index] = {status: "rejected", reason};
        }
      }
    }
  );
  await Promise.all(runners);
  return results;
}
