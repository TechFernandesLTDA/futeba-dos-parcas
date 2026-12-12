const DEFAULT_APP_ORIGIN = 'https://futebadosparcas.com.br';

function resolveOrigin(appOrigin?: string): string {
  if (appOrigin && appOrigin.trim()) {
    return appOrigin.trim().replace(/\/+$/, '');
  }
  if (typeof window !== 'undefined' && window.location?.origin?.startsWith('http')) {
    return window.location.origin.replace(/\/+$/, '');
  }
  return DEFAULT_APP_ORIGIN;
}

export function formatBrl(amount: number): string {
  return new Intl.NumberFormat('pt-BR', {
    style: 'currency',
    currency: 'BRL',
  }).format(amount);
}

export function normalizeBrWhatsAppDigits(rawPhone?: string | null): string | null {
  if (!rawPhone) return null;
  let digits = rawPhone.replace(/\D/g, '');
  if (digits.startsWith('0') && (digits.length === 11 || digits.length === 12)) {
    digits = digits.slice(1);
  }
  if (digits.length < 10) return null;
  if (!digits.startsWith('55') && digits.length <= 11) {
    digits = `55${digits}`;
  }
  return digits;
}

export function buildWhatsAppShareUrl(message: string, phone?: string | null): string {
  const digits = normalizeBrWhatsAppDigits(phone);
  const encoded = encodeURIComponent(message.trim());
  if (digits) {
    return `https://wa.me/${digits}?text=${encoded}`;
  }
  return `https://wa.me/?text=${encoded}`;
}

export interface GameSummonParams {
  groupName: string;
  gameId?: string;
  dateLabel?: string;
  timeLabel?: string;
  locationName?: string;
  locationAddress?: string;
  confirmedCount?: number;
  maxPlayers?: number;
  goalkeepersCount?: number;
  maxGoalkeepers?: number;
  dailyPrice?: number;
  confirmedNames?: string[];
  waitlistNames?: string[];
  appOrigin?: string;
}

export function buildGameSummonMessage(params: GameSummonParams): string {
  const origin = resolveOrigin(params.appOrigin);
  const confirmed = Math.max(0, params.confirmedCount ?? params.confirmedNames?.length ?? 0);
  const maxPlayers = Math.max(0, params.maxPlayers ?? 0);
  const spotsLeft = maxPlayers > 0 ? Math.max(0, maxPlayers - confirmed) : null;

  const lines: string[] = [
    `⚽ *CHAMADO DA PELADA — ${params.groupName}*`,
    '',
  ];

  if (params.dateLabel || params.timeLabel) {
    const when = [params.dateLabel, params.timeLabel].filter(Boolean).join(' às ');
    lines.push(`📅 *Quando:* ${when}`);
  }
  if (params.locationName) {
    lines.push(`📍 *Quadra:* ${params.locationName}`);
  }
  if (params.locationAddress) {
    lines.push(`🗺️ *Endereço:* ${params.locationAddress}`);
  }
  if (typeof params.dailyPrice === 'number' && params.dailyPrice > 0) {
    lines.push(`💵 *Valor:* ${formatBrl(params.dailyPrice)} por jogador`);
  }

  if (maxPlayers > 0) {
    const gkText = typeof params.goalkeepersCount === 'number' && typeof params.maxGoalkeepers === 'number'
      ? ` (🧤 Goleiros: ${params.goalkeepersCount}/${params.maxGoalkeepers})`
      : '';
    lines.push(`👥 *Confirmados:* ${confirmed}/${maxPlayers}${gkText}`);
    if (spotsLeft !== null) {
      lines.push(
        spotsLeft > 0
          ? `🔥 *Restam ${spotsLeft} ${spotsLeft === 1 ? 'vaga' : 'vagas'}!*`
          : '✅ *Lista principal completa — lista de espera aberta!*',
      );
    }
  } else if (confirmed > 0) {
    lines.push(`👥 *Confirmados:* ${confirmed}`);
  }

  if (params.confirmedNames && params.confirmedNames.length > 0) {
    lines.push('', '*Lista de confirmados:*');
    params.confirmedNames.slice(0, 24).forEach((name, idx) => {
      lines.push(`${idx + 1}. ${name}`);
    });
  }

  if (params.waitlistNames && params.waitlistNames.length > 0) {
    lines.push('', '*Lista de espera:*');
    params.waitlistNames.slice(0, 10).forEach((name, idx) => {
      lines.push(`${idx + 1}. ${name}`);
    });
  }

  lines.push('');
  if (params.gameId) {
    lines.push(`👉 Confirme sua presença aqui: ${origin}/game/${params.gameId}`);
  } else {
    lines.push('👉 Confirme sua presença no Futeba dos Parças!');
  }

  return lines.join('\n');
}

export interface GroupInviteParams {
  groupId: string;
  groupName: string;
  description?: string;
  inviteCode?: string;
  memberCount?: number;
  appOrigin?: string;
}

export function buildGroupInviteMessage(params: GroupInviteParams): string {
  const origin = resolveOrigin(params.appOrigin);
  const lines: string[] = [
    `🏟️ *CONVITE PARA A PELADA — ${params.groupName}*`,
    '',
    'Bora jogar bola com a gente no *Futeba dos Parças*!',
  ];
  if (params.description?.trim()) {
    lines.push(`📝 ${params.description.trim()}`);
  }
  if (typeof params.memberCount === 'number' && params.memberCount > 0) {
    lines.push(`👥 Já somos ${params.memberCount} parças no grupo.`);
  }
  if (params.inviteCode?.trim()) {
    lines.push(`🔑 *Código de convite:* ${params.inviteCode.trim()}`);
  }
  lines.push('', `👉 Entre no grupo: ${origin}/group/${params.groupId}`);
  return lines.join('\n');
}

export interface DebtReminderParams {
  groupId: string;
  groupName: string;
  memberName: string;
  amountCents: number;
  periodLabel: string;
  pixKey?: string;
  appOrigin?: string;
}

export function buildDebtReminderMessage(params: DebtReminderParams): string {
  const origin = resolveOrigin(params.appOrigin);
  const firstName = params.memberName.trim().split(/\s+/)[0] || params.memberName;
  const amountText = formatBrl(params.amountCents / 100);
  const lines: string[] = [
    `Salve, ${firstName}! ⚽`,
    '',
    `Lembrete amigável da mensalidade de *${params.periodLabel}* do grupo *${params.groupName}*:`,
    `💰 *Valor em aberto:* ${amountText}`,
  ];
  if (params.pixKey?.trim()) {
    lines.push(`📲 *Chave Pix:* ${params.pixKey.trim()}`);
  }
  lines.push(
    '',
    'Assim que fizer o Pix, manda o comprovante que já damos baixa no caixa! Valeu demais 🤝',
    `📊 Acompanhe o caixa: ${origin}/group/${params.groupId}/cashbox`,
  );
  return lines.join('\n');
}

export interface MonthlySummaryMemberItem {
  name: string;
  status: 'PAID' | 'PENDING' | 'PARTIAL' | 'EXEMPT';
  openCents: number;
  expectedCents: number;
}

export interface MonthlySummaryParams {
  groupId: string;
  groupName: string;
  periodLabel: string;
  receivedCents: number;
  openCents: number;
  members: MonthlySummaryMemberItem[];
  appOrigin?: string;
}

export function buildMonthlySummaryMessage(params: MonthlySummaryParams): string {
  const origin = resolveOrigin(params.appOrigin);
  const paid = params.members.filter((m) => m.status === 'PAID');
  const pending = params.members.filter((m) => m.status === 'PENDING' || m.status === 'PARTIAL');
  const payingTotal = paid.length + pending.length;
  const pct = payingTotal > 0 ? Math.round((paid.length / payingTotal) * 100) : 100;

  const lines: string[] = [
    `💳 *MENSALIDADES — ${params.groupName} (${params.periodLabel})*`,
    '',
    `📊 *Progresso:* ${paid.length}/${payingTotal} quitados (${pct}%)`,
    `✅ *Arrecadado:* ${formatBrl(params.receivedCents / 100)}`,
    `⏳ *Em aberto:* ${formatBrl(params.openCents / 100)}`,
  ];

  if (paid.length > 0) {
    lines.push('', `✅ *Pagos (${paid.length}):*`);
    paid.forEach((m) => lines.push(`• ${m.name}`));
  }

  if (pending.length > 0) {
    lines.push('', `⏳ *Pendentes (${pending.length}):*`);
    pending.forEach((m) => {
      const label = m.status === 'PARTIAL'
        ? `${m.name} (falta ${formatBrl(m.openCents / 100)})`
        : `${m.name} (${formatBrl(m.openCents / 100)})`;
      lines.push(`• ${label}`);
    });
  }

  lines.push('', `👉 Conferir caixa completo: ${origin}/group/${params.groupId}/cashbox`);
  return lines.join('\n');
}

export interface CashboxStatementEntry {
  type: 'INCOME' | 'EXPENSE';
  amount: number;
  description: string;
  dateLabel?: string;
}

export interface CashboxStatementParams {
  groupId: string;
  groupName: string;
  balance: number;
  totalIncome: number;
  totalExpense: number;
  recentEntries?: CashboxStatementEntry[];
  appOrigin?: string;
}

export function buildCashboxStatementMessage(params: CashboxStatementParams): string {
  const origin = resolveOrigin(params.appOrigin);
  const balancePrefix = params.balance >= 0 ? '+' : '';
  const lines: string[] = [
    `💰 *PRESTAÇÃO DE CONTAS — ${params.groupName}*`,
    '',
    `🏦 *Saldo atual:* ${balancePrefix}${formatBrl(params.balance)}`,
    `📈 *Entradas:* ${formatBrl(params.totalIncome)}`,
    `📉 *Saídas:* ${formatBrl(params.totalExpense)}`,
  ];

  if (params.recentEntries && params.recentEntries.length > 0) {
    lines.push('', '*Últimos lançamentos:*');
    params.recentEntries.slice(0, 5).forEach((entry) => {
      const icon = entry.type === 'INCOME' ? '🟢 +' : '🔴 -';
      const datePart = entry.dateLabel ? ` (${entry.dateLabel})` : '';
      lines.push(`${icon}${formatBrl(Math.abs(entry.amount))} — ${entry.description}${datePart}`);
    });
  }

  lines.push('', `📊 Extrato transparente no app: ${origin}/group/${params.groupId}/cashbox`);
  return lines.join('\n');
}

export interface LastMinuteCallParams {
  groupName: string;
  gameId?: string;
  dateLabel?: string;
  timeLabel?: string;
  locationName?: string;
  spotsLeft?: number;
  appOrigin?: string;
}

export function buildLastMinuteCallMessage(params: LastMinuteCallParams): string {
  const origin = resolveOrigin(params.appOrigin);
  const when = [params.dateLabel, params.timeLabel].filter(Boolean).join(' às ');
  const lines: string[] = [
    `🚨 *ÚLTIMA CHAMADA — ${params.groupName}*`,
    '',
    when
      ? `A bola vai rolar ${when}${params.locationName ? ` na *${params.locationName}*` : ''}!`
      : 'A bola já vai rolar!',
  ];
  if (typeof params.spotsLeft === 'number' && params.spotsLeft > 0) {
    lines.push(
      `🔥 Ainda ${params.spotsLeft === 1 ? 'falta 1 vaga' : `faltam ${params.spotsLeft} vagas`} pra fechar os times!`,
    );
  } else {
    lines.push('⚡ Confirme ou avise caso não consiga ir para liberar vaga pra lista de espera.');
  }
  lines.push(
    '',
    params.gameId
      ? `👉 Confirmar agora: ${origin}/game/${params.gameId}`
      : '👉 Confirmar agora no Futeba dos Parças!',
  );
  return lines.join('\n');
}

export function buildWallPostShareMessage(params: {
  groupId: string;
  groupName: string;
  authorName: string;
  text: string;
  appOrigin?: string;
}): string {
  const origin = resolveOrigin(params.appOrigin);
  const snippet = params.text.trim().slice(0, 320);
  return [
    `📣 *Resenha — ${params.groupName}*`,
    `*${params.authorName}* mandou no mural:`,
    '',
    snippet,
    '',
    `👉 Ver e reagir no grupo: ${origin}/group/${params.groupId}`,
  ].join('\n');
}
