import {describe, expect, it} from "vitest";
import {readFileSync} from "fs";
import {dirname, resolve} from "path";
import {fileURLToPath} from "url";

type IndexField = {
  fieldPath: string;
  order?: "ASCENDING" | "DESCENDING";
  arrayConfig?: "CONTAINS";
};

type CompositeIndex = {
  collectionGroup: string;
  queryScope: "COLLECTION" | "COLLECTION_GROUP";
  fields: IndexField[];
};

type FieldOverride = {
  collectionGroup: string;
  fieldPath: string;
  ttl?: boolean;
  indexes: unknown[];
};

const __dirname = dirname(fileURLToPath(import.meta.url));
const config = JSON.parse(
  readFileSync(resolve(__dirname, "../../firestore.indexes.json"), "utf8"),
) as {indexes: CompositeIndex[]; fieldOverrides: FieldOverride[]};

function indexSignature(index: CompositeIndex): string {
  return [
    index.collectionGroup,
    index.queryScope,
    ...index.fields.map((field) =>
      `${field.fieldPath}:${field.order ?? field.arrayConfig}`),
  ].join("|");
}

describe("firestore.indexes.json — contratos operacionais", () => {
  it("mantém o índice exato do fallback de reminders para jogos legados", () => {
    expect(config.indexes.some((index) =>
      indexSignature(index) === [
        "games",
        "COLLECTION",
        "dateTime:ASCENDING",
        "date:ASCENDING",
        "__name__:ASCENDING",
      ].join("|"),
    )).toBe(true);
  });

  it("mantém os índices usados na reconstrução financeira mensal", () => {
    const requiredSignatures = [
      [
        "games",
        "COLLECTION",
        "group_id:ASCENDING",
        "date:ASCENDING",
      ].join("|"),
      [
        "games",
        "COLLECTION",
        "group_id:ASCENDING",
        "recurrence:ASCENDING",
        "date:DESCENDING",
      ].join("|"),
      [
        "schedules",
        "COLLECTION",
        "group_id:ASCENDING",
        "day_of_week:ASCENDING",
      ].join("|"),
      [
        "settlements",
        "COLLECTION",
        "payer_id:ASCENDING",
        "status:ASCENDING",
        "payment_sequence:DESCENDING",
      ].join("|"),
    ];
    const actualSignatures = new Set(config.indexes.map(indexSignature));

    for (const signature of requiredSignatures) {
      expect(actualSignatures.has(signature), signature).toBe(true);
    }
  });

  it("mantém o índice usado para validar grupos compartilhados em DMs", () => {
    expect(config.indexes.some((index) =>
      indexSignature(index) === [
        "members",
        "COLLECTION_GROUP",
        "status:ASCENDING",
        "user_id:ASCENDING",
      ].join("|"),
    )).toBe(true);
  });

  it("habilita TTL para claims de deduplicação de notificações", () => {
    expect(config.fieldOverrides).toContainEqual({
      collectionGroup: "notif_dedup",
      fieldPath: "expires_at",
      ttl: true,
      indexes: [],
    });
  });

  it("habilita collection-group para as queries por uid (#4113)", () => {
    // Sem o índice COLLECTION_GROUP a query falha com FAILED_PRECONDITION:
    // - cashbox.created_by e reviews.user_id: anonimização do onUserDeleted
    //   (account-cleanup.ts); a falha deixaria a PII viva após a exclusão.
    // - members.user_id: findUpcomingOpenGameForUser (gamification-nudges.ts).
    // Os índices de COLLECTION são mantidos para não desligar as queries por
    // coleção que já existiam.
    for (const [collectionGroup, fieldPath] of [
      ["cashbox", "created_by"],
      ["reviews", "user_id"],
      ["members", "user_id"],
    ]) {
      const override = config.fieldOverrides.find(
        (candidate) =>
          candidate.collectionGroup === collectionGroup &&
          candidate.fieldPath === fieldPath,
      );
      expect(override, `${collectionGroup}.${fieldPath}`).toBeDefined();
      const indexes = (override?.indexes ?? []) as Array<{
        queryScope?: string;
        order?: string;
        arrayConfig?: string;
      }>;
      const scopes = indexes.map(
        (index) => `${index.queryScope}:${index.order ?? index.arrayConfig}`,
      );
      expect(scopes).toEqual(expect.arrayContaining([
        "COLLECTION:ASCENDING",
        "COLLECTION:DESCENDING",
        "COLLECTION:CONTAINS",
        "COLLECTION_GROUP:ASCENDING",
      ]));
    }
  });

  it("mantém os índices de ranking da liga em season_participation sem user_id", () => {
    const requiredSignatures = [
      [
        "season_participation",
        "COLLECTION",
        "season_id:ASCENDING",
        "points:DESCENDING",
      ].join("|"),
      [
        "season_participation",
        "COLLECTION",
        "season_id:ASCENDING",
        "group_id:ASCENDING",
        "points:DESCENDING",
      ].join("|"),
    ];
    const actualSignatures = new Set(config.indexes.map(indexSignature));

    for (const signature of requiredSignatures) {
      expect(actualSignatures.has(signature), signature).toBe(true);
    }
  });

  it("contém os índices adicionados para XP, ranking deltas, badges, gênero, jogos e notificações", () => {
    const requiredSignatures = [
      ["xp_logs", "COLLECTION", "user_id:ASCENDING", "source:ASCENDING", "created_at:DESCENDING"].join("|"),
      ["xp_logs", "COLLECTION", "user_id:ASCENDING", "game_status:ASCENDING", "source:ASCENDING", "created_at:DESCENDING"].join("|"),
      ["ranking_deltas", "COLLECTION", "period:ASCENDING", "period_key:ASCENDING", "goals_added:DESCENDING"].join("|"),
      ["ranking_deltas", "COLLECTION", "period:ASCENDING", "period_key:ASCENDING", "assists_added:DESCENDING"].join("|"),
      ["ranking_deltas", "COLLECTION", "period:ASCENDING", "period_key:ASCENDING", "saves_added:DESCENDING"].join("|"),
      ["ranking_deltas", "COLLECTION", "period:ASCENDING", "period_key:ASCENDING", "wins_added:DESCENDING"].join("|"),
      ["ranking_deltas", "COLLECTION", "period:ASCENDING", "period_key:ASCENDING", "mvp_added:DESCENDING"].join("|"),
      ["user_badges", "COLLECTION", "user_id:ASCENDING", "unlocked_at:DESCENDING"].join("|"),
      ["season_participation", "COLLECTION", "season_id:ASCENDING", "by_gender.MALE.points:DESCENDING"].join("|"),
      ["season_participation", "COLLECTION", "season_id:ASCENDING", "group_id:ASCENDING", "by_gender.MALE.points:DESCENDING"].join("|"),
      ["season_participation", "COLLECTION", "season_id:ASCENDING", "by_gender.FEMALE.points:DESCENDING"].join("|"),
      ["season_participation", "COLLECTION", "season_id:ASCENDING", "group_id:ASCENDING", "by_gender.FEMALE.points:DESCENDING"].join("|"),
      ["season_participation", "COLLECTION", "season_id:ASCENDING", "by_gender.MIXED.points:DESCENDING"].join("|"),
      ["season_participation", "COLLECTION", "season_id:ASCENDING", "group_id:ASCENDING", "by_gender.MIXED.points:DESCENDING"].join("|"),
      ["games", "COLLECTION", "visibility:ASCENDING", "location_name:ASCENDING"].join("|"),
      ["games", "COLLECTION", "owner_id:ASCENDING", "status:ASCENDING", "date:DESCENDING"].join("|"),
      ["games", "COLLECTION", "field_id:ASCENDING", "date:DESCENDING"].join("|"),
      ["groups", "COLLECTION", "is_public:ASCENDING", "name:ASCENDING"].join("|"),
      ["notifications", "COLLECTION", "user_id:ASCENDING", "created_at:ASCENDING"].join("|"),
      ["blackouts", "COLLECTION", "field_id:ASCENDING", "date:ASCENDING"].join("|"),
      ["correction_reports", "COLLECTION", "status:ASCENDING", "created_at:DESCENDING"].join("|"),
    ];
    const actualSignatures = new Set(config.indexes.map(indexSignature));

    for (const signature of requiredSignatures) {
      expect(actualSignatures.has(signature), signature).toBe(true);
    }
  });

  it("remove índices órfãos comprovados de payments, statistics, invites e games", () => {
    const removedSignatures = [
      ["payments", "COLLECTION", "user_id:ASCENDING", "created_at:DESCENDING"].join("|"),
      ["statistics", "COLLECTION", "group_id:ASCENDING", "player_id:ASCENDING"].join("|"),
      ["statistics", "COLLECTION", "group_id:ASCENDING", "games_played:DESCENDING"].join("|"),
      ["statistics", "COLLECTION", "group_id:ASCENDING", "goals:DESCENDING"].join("|"),
      ["invites", "COLLECTION", "code:ASCENDING", "used:ASCENDING"].join("|"),
      ["games", "COLLECTION", "confirmed_players:CONTAINS", "status:ASCENDING", "date:ASCENDING"].join("|"),
      ["games", "COLLECTION", "xp_processing_error:ASCENDING", "updated_at:DESCENDING"].join("|"),
    ];
    const actualSignatures = new Set(config.indexes.map(indexSignature));

    for (const signature of removedSignatures) {
      expect(actualSignatures.has(signature), signature).toBe(false);
    }
  });

  it("desativa indexação single-field para campos pesados de cache/payload", () => {
    for (const [collectionGroup, fieldPath] of [
      ["cache_leaderboard", "rankings"],
      ["chunks", "players"],
      ["weekly-rankings", "rankings"],
      ["error_logs", "stack"],
      ["live_scores", "scores"],
      ["games", "validation_signals_summary"],
      ["games", "validation_reasons"],
      ["games", "vote_result_reactions"],
      ["audit_logs", "changes"],
      ["locations", "external_data"],
    ]) {
      const override = config.fieldOverrides.find(
        (candidate) =>
          candidate.collectionGroup === collectionGroup &&
          candidate.fieldPath === fieldPath,
      );
      expect(override, `${collectionGroup}.${fieldPath}`).toBeDefined();
      expect(override?.indexes).toEqual([]);
    }
  });

  it("não contém índices compostos duplicados", () => {
    const signatures = config.indexes.map(indexSignature);
    expect(new Set(signatures).size).toBe(signatures.length);
  });

  it("não contém overrides duplicados para o mesmo campo", () => {
    const signatures = config.fieldOverrides.map(
      (override) => `${override.collectionGroup}|${override.fieldPath}`,
    );
    expect(new Set(signatures).size).toBe(signatures.length);
  });
});
