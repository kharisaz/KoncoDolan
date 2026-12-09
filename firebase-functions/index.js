import { onSchedule } from "firebase-functions/v2/scheduler";
import { initializeApp, getApps } from "firebase-admin/app";
import { getDatabase } from "firebase-admin/database";
import { isRoomExpired } from "./ttl.js";

export { isRoomExpired, DEFAULT_ROOM_TTL_MS, FINISHED_ROOM_RETENTION_MS } from "./ttl.js";

/**
 * Cloud Function terjadwal setiap 60 menit untuk menghapus room FINISHED / tidak aktif > 24 jam.
 * Deploy: `cd firebase-functions && npm install && firebase deploy --only functions`
 */
export const cleanupExpiredRooms = onSchedule("every 60 minutes", async () => {
  if (getApps().length === 0) {
    initializeApp();
  }
  const db = getDatabase();
  const roomsRef = db.ref("rooms");
  const snapshot = await roomsRef.once("value");
  const allRooms = snapshot.val();
  if (!allRooms || typeof allRooms !== "object") return;

  const now = Date.now();
  const updates = {};
  let removedCount = 0;

  for (const [roomCode, roomData] of Object.entries(allRooms)) {
    if (isRoomExpired(roomData, now)) {
      updates[roomCode] = null;
      removedCount++;
    }
  }

  if (removedCount > 0) {
    await roomsRef.update(updates);
    console.log(`[KoncoDalan TTL] Menghapus ${removedCount} room kedaluwarsa.`);
  }
});
