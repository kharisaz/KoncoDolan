export const DEFAULT_ROOM_TTL_MS = 24 * 60 * 60 * 1000; // 24 jam
export const FINISHED_ROOM_RETENTION_MS = 2 * 60 * 60 * 1000; // 2 jam setelah FINISHED

/**
 * Menentukan apakah sebuah room sudah kedaluwarsa dan aman dihapus demi privasi & kebersihan DB.
 */
export function isRoomExpired(
  roomData,
  nowMs = Date.now(),
  ttlMs = DEFAULT_ROOM_TTL_MS,
  finishedRetentionMs = FINISHED_ROOM_RETENTION_MS
) {
  if (!roomData || typeof roomData !== "object") return true;
  const meta = roomData.meta || {};
  const members = roomData.members || {};

  let latestActivityMs = Number(meta.createdAt) || 0;
  for (const m of Object.values(members)) {
    const ts = Number(m?.lastUpdated) || 0;
    if (ts > latestActivityMs) latestActivityMs = ts;
  }

  if (meta.status === "FINISHED") {
    if (Object.keys(members).length === 0) {
      return latestActivityMs === 0 || nowMs - latestActivityMs >= finishedRetentionMs;
    }
    return nowMs - latestActivityMs >= finishedRetentionMs;
  }

  if (latestActivityMs <= 0) return true;
  return nowMs - latestActivityMs >= ttlMs;
}
