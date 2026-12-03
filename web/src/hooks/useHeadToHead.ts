import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  collection,
  query,
  where,
  orderBy,
  limit,
  getDocs,
  documentId,
  startAfter,
  type DocumentData,
  type QueryDocumentSnapshot,
  type QuerySnapshot,
} from 'firebase/firestore';
import { db } from '../services/firebase';
import { snakeToCamel } from '../utils/firestoreHelpers';
import { createLogger } from '../utils/logger';
import { isGameWithinHeadToHeadPeriod, type HeadToHeadPeriod } from '../utils/headToHeadPeriod';

const logger = createLogger('useHeadToHead');

interface GameDoc {
  id: string;
  date: string;
  time: string;
  status: string;
  team1Name: string;
  team2Name: string;
  team1Score: number;
  team2Score: number;
  groupId?: string;
  groupName?: string;
  dateTime?: { toDate?: () => Date };
}

interface TeamDoc {
  id: string;
  gameId: string;
  name: string;
  color: string;
  playerIds: string[];
  score: number;
}

export type HeadToHeadResult = 'WIN' | 'LOSS' | 'DRAW';

interface ConfirmationDoc {
  id: string;
  gameId: string;
  userId: string;
  goals: number;
  assists: number;
  saves: number;
  isMvp: boolean;
  isBestGk: boolean;
  position: string;
  status: string;
}

export interface HeadToHeadMatch {
  gameId: string;
  date: string;
  team1Name: string;
  team2Name: string;
  team1Score: number;
  team2Score: number;
  p1TeamName: string;
  p2TeamName: string;
  p1Goals: number;
  p1Assists: number;
  p2Goals: number;
  p2Assists: number;
  p1Won: boolean;
  p2Won: boolean;
  draw: boolean;
  sameTeam: boolean;
  p1Mvp: boolean;
  p2Mvp: boolean;
  groupName?: string;
}

export interface HeadToHeadStats {
  totalGames: number;
  gamesAgainst: number;
  gamesTogether: number;
  p1WinsAgainst: number;
  p2WinsAgainst: number;
  drawsAgainst: number;
  p1WinsTogether: number;
  p2WinsTogether: number;
  drawsTogether: number;
  p1TotalGoals: number;
  p2TotalGoals: number;
  p1TotalAssists: number;
  p2TotalAssists: number;
  p1MvpCount: number;
  p2MvpCount: number;
  p1WinRate: number;
  p2WinRate: number;
  matches: HeadToHeadMatch[];
}

const CONFIRMATIONS_PAGE_SIZE = 500;
const MAX_CONFIRMATIONS_PAGES = 10;

export function resolveTeamResult(teamId: string, teams: TeamDoc[]): HeadToHeadResult {
  const team = teams.find((entry) => entry.id === teamId);
  if (!team || teams.length === 0) {
    return 'DRAW';
  }

  const scores = teams.map((entry) => entry.score);
  const maxScore = Math.max(...scores);
  const minScore = Math.min(...scores);

  if (maxScore === minScore) {
    return 'DRAW';
  }

  if (team.score === maxScore) {
    return 'WIN';
  }

  if (team.score === minScore) {
    return 'LOSS';
  }

  return 'DRAW';
}

export function resolveHeadToHeadResults(
  player1TeamId: string,
  player2TeamId: string,
  teams: TeamDoc[]
): { p1Result: HeadToHeadResult; p2Result: HeadToHeadResult } {
  return {
    p1Result: resolveTeamResult(player1TeamId, teams),
    p2Result: resolveTeamResult(player2TeamId, teams),
  };
}

export function calculateHeadToHeadWinRates(
  stats: Pick<HeadToHeadStats, 'gamesAgainst' | 'p1WinsAgainst' | 'p2WinsAgainst'>
) {
  if (stats.gamesAgainst <= 0) {
    return { p1WinRate: 0, p2WinRate: 0 };
  }

  return {
    p1WinRate: Math.round((stats.p1WinsAgainst / stats.gamesAgainst) * 100),
    p2WinRate: Math.round((stats.p2WinsAgainst / stats.gamesAgainst) * 100),
  };
}

export async function fetchConfirmedConfirmationDocs(userId: string) {
  const docs: QueryDocumentSnapshot<DocumentData>[] = [];
  let lastDoc: QueryDocumentSnapshot<DocumentData> | null = null;
  let hasMore = true;
  let page = 0;

  while (hasMore && page < MAX_CONFIRMATIONS_PAGES) {
    const constraints = [
      where('user_id', '==', userId),
      where('status', '==', 'CONFIRMED'),
      orderBy('game_id'),
      limit(CONFIRMATIONS_PAGE_SIZE),
    ];

    const snapshot: QuerySnapshot<DocumentData> = await getDocs(query(
      collection(db, 'confirmations'),
      ...(lastDoc ? [...constraints, startAfter(lastDoc)] : constraints)
    ));

    docs.push(...snapshot.docs);
    page++;

    hasMore = snapshot.docs.length === CONFIRMATIONS_PAGE_SIZE;
    lastDoc = hasMore ? snapshot.docs[snapshot.docs.length - 1] : null;
  }

  return docs;
}

interface RawHeadToHeadMatch extends HeadToHeadMatch {
  dateTime?: { toDate?: () => Date };
}

function createEmptyHeadToHeadStats(): HeadToHeadStats {
  return {
    totalGames: 0,
    gamesAgainst: 0,
    gamesTogether: 0,
    p1WinsAgainst: 0,
    p2WinsAgainst: 0,
    drawsAgainst: 0,
    p1WinsTogether: 0,
    p2WinsTogether: 0,
    drawsTogether: 0,
    p1TotalGoals: 0,
    p2TotalGoals: 0,
    p1TotalAssists: 0,
    p2TotalAssists: 0,
    p1MvpCount: 0,
    p2MvpCount: 0,
    p1WinRate: 0,
    p2WinRate: 0,
    matches: [],
  };
}

function summarizeHeadToHeadMatches(
  rawMatches: RawHeadToHeadMatch[],
  period: HeadToHeadPeriod
): HeadToHeadStats {
  const stats = createEmptyHeadToHeadStats();
  const filtered: HeadToHeadMatch[] = [];

  for (const item of rawMatches) {
    if (!isGameWithinHeadToHeadPeriod({ date: item.date, dateTime: item.dateTime }, period)) {
      continue;
    }

    const match: HeadToHeadMatch = {
      gameId: item.gameId,
      date: item.date,
      team1Name: item.team1Name,
      team2Name: item.team2Name,
      team1Score: item.team1Score,
      team2Score: item.team2Score,
      p1TeamName: item.p1TeamName,
      p2TeamName: item.p2TeamName,
      p1Goals: item.p1Goals,
      p1Assists: item.p1Assists,
      p2Goals: item.p2Goals,
      p2Assists: item.p2Assists,
      p1Won: item.p1Won,
      p2Won: item.p2Won,
      draw: item.draw,
      sameTeam: item.sameTeam,
      p1Mvp: item.p1Mvp,
      p2Mvp: item.p2Mvp,
      groupName: item.groupName,
    };
    filtered.push(match);
    stats.totalGames++;
    stats.p1TotalGoals += match.p1Goals;
    stats.p2TotalGoals += match.p2Goals;
    stats.p1TotalAssists += match.p1Assists;
    stats.p2TotalAssists += match.p2Assists;
    if (match.p1Mvp) stats.p1MvpCount++;
    if (match.p2Mvp) stats.p2MvpCount++;

    if (match.sameTeam) {
      stats.gamesTogether++;
      if (match.draw) {
        stats.drawsTogether++;
      } else if (match.p1Won) {
        stats.p1WinsTogether++;
        stats.p2WinsTogether++;
      }
    } else {
      stats.gamesAgainst++;
      if (match.draw) {
        stats.drawsAgainst++;
      } else if (match.p1Won) {
        stats.p1WinsAgainst++;
      } else if (match.p2Won) {
        stats.p2WinsAgainst++;
      }
    }
  }

  stats.matches = filtered;
  const { p1WinRate, p2WinRate } = calculateHeadToHeadWinRates(stats);
  stats.p1WinRate = p1WinRate;
  stats.p2WinRate = p2WinRate;
  return stats;
}

async function fetchRawHeadToHeadMatches(
  player1Id: string,
  player2Id: string
): Promise<RawHeadToHeadMatch[]> {

  const [p1ConfDocs, p2ConfDocs] = await Promise.all([
    fetchConfirmedConfirmationDocs(player1Id),
    fetchConfirmedConfirmationDocs(player2Id),
  ]);

  const p1GameIds = new Set(p1ConfDocs.map((d) => d.data().game_id as string));
  const p2GameIds = new Set(p2ConfDocs.map((d) => d.data().game_id as string));

  const sharedGameIds = [...p1GameIds].filter((id) => p2GameIds.has(id));

  if (sharedGameIds.length === 0) return [];

  const gameChunks: string[][] = [];
  for (let i = 0; i < sharedGameIds.length; i += 10) {
    gameChunks.push(sharedGameIds.slice(i, i + 10));
  }

  const gameDocsMap = new Map<string, GameDoc>();
  const gameResults = await Promise.allSettled(
    gameChunks.map((chunk) =>
      getDocs(query(collection(db, 'games'), where(documentId(), 'in', chunk)))
    )
  );

  for (const result of gameResults) {
    if (result.status === 'rejected') {
      logger.error('Failed to fetch game chunk:', result.reason);
      continue;
    }
    for (const doc of result.value.docs) {
      const raw = doc.data();
      const data = snakeToCamel(raw) as Record<string, unknown>;
      gameDocsMap.set(doc.id, {
        id: doc.id,
        date: (data.date as string) || (raw.date as string) || '',
        time: (data.time as string) || (raw.time as string) || '',
        status: (data.status as string) || 'FINISHED',
        team1Name: (data.team1Name as string) || (raw.team1_name as string) || 'Time 1',
        team2Name: (data.team2Name as string) || (raw.team2_name as string) || 'Time 2',
        team1Score: (data.team1Score as number) ?? (raw.team1_score as number) ?? 0,
        team2Score: (data.team2Score as number) ?? (raw.team2_score as number) ?? 0,
        groupId: (data.groupId as string) || (raw.group_id as string) || undefined,
        groupName: (data.groupName as string) || (raw.group_name as string) || undefined,
        dateTime: data.dateTime as GameDoc['dateTime'],
      });
    }
  }

  const finishedGameIds = [...gameDocsMap.entries()]
    .filter(([, g]) => g.status === 'FINISHED')
    .map(([id]) => id);

  if (finishedGameIds.length === 0) return [];

  const teamChunks: string[][] = [];
  for (let i = 0; i < finishedGameIds.length; i += 10) {
    teamChunks.push(finishedGameIds.slice(i, i + 10));
  }

  const teamDocsMap = new Map<string, TeamDoc[]>();
  const teamResults = await Promise.allSettled(
    teamChunks.map((chunk) =>
      getDocs(query(collection(db, 'teams'), where('game_id', 'in', chunk)))
    )
  );

  for (const result of teamResults) {
    if (result.status === 'rejected') {
      logger.error('Failed to fetch teams chunk:', result.reason);
      continue;
    }
    for (const doc of result.value.docs) {
      const raw = doc.data();
      const gameId = (raw.game_id as string) || '';
      const playerIds = (raw.player_ids as string[]) || [];
      const team: TeamDoc = {
        id: doc.id,
        gameId,
        name: (raw.name as string) || 'Time',
        color: (raw.color as string) || '',
        playerIds,
        score: (raw.score as number) || 0,
      };
      const existing = teamDocsMap.get(gameId) || [];
      existing.push(team);
      teamDocsMap.set(gameId, existing);
    }
  }

  const finishedGameIdSet = new Set(finishedGameIds);

  const p1ConfMap = new Map<string, ConfirmationDoc>();
  for (const doc of p1ConfDocs) {
    const raw = doc.data();
    const gameId = (raw.game_id as string) || '';
    if (finishedGameIdSet.has(gameId)) {
      p1ConfMap.set(gameId, {
        id: doc.id,
        gameId,
        userId: (raw.user_id as string) || '',
        goals: (raw.goals as number) || 0,
        assists: (raw.assists as number) || 0,
        saves: (raw.saves as number) || 0,
        isMvp: (raw.is_mvp as boolean) || false,
        isBestGk: (raw.is_best_gk as boolean) || false,
        position: (raw.position as string) || 'FIELD',
        status: (raw.status as string) || 'CONFIRMED',
      });
    }
  }

  const p2ConfMap = new Map<string, ConfirmationDoc>();
  for (const doc of p2ConfDocs) {
    const raw = doc.data();
    const gameId = (raw.game_id as string) || '';
    if (finishedGameIdSet.has(gameId)) {
      p2ConfMap.set(gameId, {
        id: doc.id,
        gameId,
        userId: (raw.user_id as string) || '',
        goals: (raw.goals as number) || 0,
        assists: (raw.assists as number) || 0,
        saves: (raw.saves as number) || 0,
        isMvp: (raw.is_mvp as boolean) || false,
        isBestGk: (raw.is_best_gk as boolean) || false,
        position: (raw.position as string) || 'FIELD',
        status: (raw.status as string) || 'CONFIRMED',
      });
    }
  }

  const rawMatches: RawHeadToHeadMatch[] = [];

  for (const gameId of finishedGameIds) {
    const game = gameDocsMap.get(gameId);
    if (!game) continue;

    const p1Conf = p1ConfMap.get(gameId);
    const p2Conf = p2ConfMap.get(gameId);
    if (!p1Conf || !p2Conf) continue;

    const teams = teamDocsMap.get(gameId) || [];
    const p1Team = teams.find((t) => t.playerIds.includes(player1Id));
    const p2Team = teams.find((t) => t.playerIds.includes(player2Id));
    if (!p1Team || !p2Team) continue;

    const sameTeam = p1Team.id === p2Team.id;

    const { p1Result, p2Result } = resolveHeadToHeadResults(
      p1Team.id,
      p2Team.id,
      teams
    );

    rawMatches.push({
      gameId,
      date: game.date,
      dateTime: game.dateTime,
      team1Name: game.team1Name,
      team2Name: game.team2Name,
      team1Score: game.team1Score,
      team2Score: game.team2Score,
      p1TeamName: p1Team.name,
      p2TeamName: p2Team.name,
      p1Goals: p1Conf.goals,
      p1Assists: p1Conf.assists,
      p2Goals: p2Conf.goals,
      p2Assists: p2Conf.assists,
      p1Won: p1Result === 'WIN',
      p2Won: p2Result === 'WIN',
      draw: p1Result === 'DRAW',
      sameTeam,
      p1Mvp: p1Conf.isMvp,
      p2Mvp: p2Conf.isMvp,
      groupName: game.groupName,
    });
  }

  rawMatches.sort((a, b) => b.date.localeCompare(a.date));
  return rawMatches;
}

export function useHeadToHead(player1Id?: string, player2Id?: string, period: HeadToHeadPeriod = 'all') {
  const enabled = !!player1Id && !!player2Id && player1Id !== player2Id;

  const { data: rawMatches, isLoading, error, refetch } = useQuery<RawHeadToHeadMatch[], Error>({
    queryKey: ['headToHead', player1Id, player2Id],
    queryFn: () => fetchRawHeadToHeadMatches(player1Id!, player2Id!),
    enabled,
    staleTime: 5 * 60 * 1000,
    gcTime: 15 * 60 * 1000,
  });

  const stats = useMemo(
    () => (rawMatches ? summarizeHeadToHeadMatches(rawMatches, period) : null),
    [rawMatches, period],
  );

  return {
    stats,
    loading: isLoading,
    error: error ? error.message : null,
    refetch,
  };
}
