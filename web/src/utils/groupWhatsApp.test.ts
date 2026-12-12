import { describe, expect, it } from 'vitest';
import {
  buildCashboxStatementMessage,
  buildDebtReminderMessage,
  buildGameSummonMessage,
  buildGroupInviteMessage,
  buildLastMinuteCallMessage,
  buildMonthlySummaryMessage,
  buildWallPostShareMessage,
  buildWhatsAppShareUrl,
  normalizeBrWhatsAppDigits,
} from './groupWhatsApp';

describe('groupWhatsApp templates', () => {
  it('normalizes Brazilian phone numbers and builds WhatsApp URLs', () => {
    expect(normalizeBrWhatsAppDigits('(41) 99988-7766')).toBe('5541999887766');
    expect(normalizeBrWhatsAppDigits('041999887766')).toBe('5541999887766');
    expect(normalizeBrWhatsAppDigits('123')).toBeNull();

    expect(buildWhatsAppShareUrl('Bora jogar!', '(41) 99988-7766')).toBe(
      'https://wa.me/5541999887766?text=Bora%20jogar!',
    );
    expect(buildWhatsAppShareUrl('Bora jogar!')).toBe(
      'https://wa.me/?text=Bora%20jogar!',
    );
  });

  it('builds rich game summon with spots left, confirmed players, and link', () => {
    const msg = buildGameSummonMessage({
      groupName: 'Pelada de Quarta',
      gameId: 'game-123',
      dateLabel: '16/12',
      timeLabel: '20:00',
      locationName: 'Arena Central',
      confirmedCount: 10,
      maxPlayers: 14,
      goalkeepersCount: 1,
      maxGoalkeepers: 2,
      dailyPrice: 25,
      confirmedNames: ['Renan', 'Lucas'],
      waitlistNames: ['Pedro'],
      appOrigin: 'https://futebadosparcas.com.br',
    });

    expect(msg).toContain('CHAMADO DA PELADA — Pelada de Quarta');
    expect(msg).toContain('16/12 às 20:00');
    expect(msg).toContain('Arena Central');
    expect(msg).toContain('10/14');
    expect(msg).toContain('Restam 4 vagas');
    expect(msg).toContain('1. Renan');
    expect(msg).toContain('Lista de espera');
    expect(msg).toContain('https://futebadosparcas.com.br/game/game-123');
  });

  it('builds group invite, individual debt reminder, monthly summary, cashbox statement, and last-minute call', () => {
    const invite = buildGroupInviteMessage({
      groupId: 'grp-1',
      groupName: 'Os Parças',
      inviteCode: 'PARCA2026',
      memberCount: 18,
      appOrigin: 'https://futebadosparcas.com.br',
    });
    expect(invite).toContain('PARCA2026');
    expect(invite).toContain('https://futebadosparcas.com.br/group/grp-1');

    const debt = buildDebtReminderMessage({
      groupId: 'grp-1',
      groupName: 'Os Parças',
      memberName: 'Carlos Silva',
      amountCents: 6500,
      periodLabel: 'dezembro de 2026',
      pixKey: 'caixa@parcas.com',
      appOrigin: 'https://futebadosparcas.com.br',
    });
    expect(debt).toContain('Salve, Carlos!');
    expect(debt).toContain('65,00');
    expect(debt).toContain('caixa@parcas.com');

    const monthly = buildMonthlySummaryMessage({
      groupId: 'grp-1',
      groupName: 'Os Parças',
      periodLabel: 'dezembro de 2026',
      receivedCents: 13000,
      openCents: 6500,
      members: [
        { name: 'Ana', status: 'PAID', openCents: 0, expectedCents: 6500 },
        { name: 'Beto', status: 'PAID', openCents: 0, expectedCents: 6500 },
        { name: 'Carlos', status: 'PENDING', openCents: 6500, expectedCents: 6500 },
      ],
      appOrigin: 'https://futebadosparcas.com.br',
    });
    expect(monthly).toContain('2/3 quitados (67%)');
    expect(monthly).toContain('Carlos');

    const statement = buildCashboxStatementMessage({
      groupId: 'grp-1',
      groupName: 'Os Parças',
      balance: 450,
      totalIncome: 1200,
      totalExpense: 750,
      recentEntries: [
        { type: 'INCOME', amount: 200, description: 'Mensalidade Dez', dateLabel: '10/12' },
        { type: 'EXPENSE', amount: 300, description: 'Aluguel Quadra', dateLabel: '11/12' },
      ],
      appOrigin: 'https://futebadosparcas.com.br',
    });
    expect(statement).toContain('PRESTAÇÃO DE CONTAS — Os Parças');
    expect(statement).toContain('Aluguel Quadra');

    const lastCall = buildLastMinuteCallMessage({
      groupName: 'Os Parças',
      gameId: 'g-9',
      dateLabel: 'Hoje',
      timeLabel: '21:00',
      spotsLeft: 1,
      appOrigin: 'https://futebadosparcas.com.br',
    });
    expect(lastCall).toContain('falta 1 vaga');
    expect(lastCall).toContain('/game/g-9');

    const wallShare = buildWallPostShareMessage({
      groupId: 'grp-1',
      groupName: 'Os Parças',
      authorName: 'Renan',
      text: 'Golaço de falta ontem!',
      appOrigin: 'https://futebadosparcas.com.br',
    });
    expect(wallShare).toContain('Golaço de falta ontem!');
  });
});
