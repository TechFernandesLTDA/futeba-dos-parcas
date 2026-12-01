import {
  ACCEPTED_VIDEO_CONTENT_TYPE,
  ACTIVE_VIDEO_STATUSES,
  ensureStorageDownloadToken,
  firebaseDownloadUrl,
  firstStorageDownloadToken,
  GAME_VIDEOS_QUERY_LIMIT,
  MAX_VIDEO_DURATION_SEC,
  MAX_VIDEO_SIZE_BYTES,
  MAX_VIDEOS_PER_GAME,
  MAX_VIDEOS_PER_USER_PER_GAME,
  parseGameVideoPath,
} from "../src/storage/game-video-policy";

describe("storage/game-video-policy", () => {
  describe("policy constants", () => {
    it("defines expected upload and quota bounds", () => {
      expect(MAX_VIDEO_SIZE_BYTES).toBe(25 * 1024 * 1024);
      expect(MAX_VIDEO_DURATION_SEC).toBe(30);
      expect(MAX_VIDEOS_PER_GAME).toBe(10);
      expect(MAX_VIDEOS_PER_USER_PER_GAME).toBe(3);
      expect(ACCEPTED_VIDEO_CONTENT_TYPE).toBe("video/mp4");
      expect(GAME_VIDEOS_QUERY_LIMIT).toBe(50);
      expect(ACTIVE_VIDEO_STATUSES).toEqual(["PROCESSING", "READY"]);
    });
  });

  describe("parseGameVideoPath", () => {
    it("parses valid game video object paths", () => {
      expect(parseGameVideoPath("games/game-1/videos/user-9/clip_01.mp4")).toEqual({
        gameId: "game-1",
        uploaderId: "user-9",
        fileName: "clip_01.mp4",
      });
    });

    it("returns null for non-matching paths, wrong extensions, or invalid characters", () => {
      expect(parseGameVideoPath("users/u1/avatar.mp4")).toBeNull();
      expect(parseGameVideoPath("games/game-1/videos/user-9/clip.mov")).toBeNull();
      expect(parseGameVideoPath("games/game-1/videos/user-9/sub/clip.mp4")).toBeNull();
      expect(parseGameVideoPath("games/game-1/videos/user-9/bad name.mp4")).toBeNull();
      expect(parseGameVideoPath("")).toBeNull();
    });
  });

  describe("firstStorageDownloadToken", () => {
    it("extracts the first trimmed token from comma-separated metadata", () => {
      expect(firstStorageDownloadToken("tok-1")).toBe("tok-1");
      expect(firstStorageDownloadToken(" tok-1 , tok-2 ")).toBe("tok-1");
      expect(firstStorageDownloadToken(", , tok-3")).toBeNull();
    });

    it("returns null for non-string or blank token values", () => {
      expect(firstStorageDownloadToken("")).toBeNull();
      expect(firstStorageDownloadToken("   ,  ")).toBeNull();
      expect(firstStorageDownloadToken(null)).toBeNull();
      expect(firstStorageDownloadToken(undefined)).toBeNull();
      expect(firstStorageDownloadToken(123)).toBeNull();
    });
  });

  describe("ensureStorageDownloadToken", () => {
    it("reuses an existing token without mutating metadata", () => {
      const metadata: Record<string, unknown> = {
        firebaseStorageDownloadTokens: "existing-tok-1, existing-tok-2",
      };
      expect(ensureStorageDownloadToken(metadata)).toBe("existing-tok-1");
      expect(metadata.firebaseStorageDownloadTokens).toBe(
        "existing-tok-1, existing-tok-2",
      );
    });

    it("generates a UUID token when missing without mutating input", () => {
      const metadata: Record<string, unknown> = {};
      const token = ensureStorageDownloadToken(metadata);
      expect(token).toMatch(
        /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i,
      );
      expect(metadata.firebaseStorageDownloadTokens).toBeUndefined();
    });
  });

  describe("firebaseDownloadUrl", () => {
    it("builds a properly URL-encoded Firebase Storage download URL", () => {
      const url = firebaseDownloadUrl(
        "my-bucket.appspot.com",
        "games/g1/videos/u1/clip.mp4",
        "tok+1/2",
      );
      expect(url).toBe(
        "https://firebasestorage.googleapis.com/v0/b/my-bucket.appspot.com/o/games%2Fg1%2Fvideos%2Fu1%2Fclip.mp4?alt=media&token=tok%2B1%2F2",
      );
    });
  });
});
