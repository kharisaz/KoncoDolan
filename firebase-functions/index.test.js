import test from "node:test";
import assert from "node:assert/strict";
import { isRoomExpired } from "./ttl.js";

test("isRoomExpired keeps active recent rooms and purges stale/finished rooms", () => {
  const now = 1_750_000_000_000;

  assert.equal(
    isRoomExpired(
      { meta: { status: "ACTIVE", createdAt: now - 3_600_000 }, members: { u1: { lastUpdated: now - 600_000 } } },
      now
    ),
    false
  );

  assert.equal(
    isRoomExpired(
      { meta: { status: "ACTIVE", createdAt: now - 30 * 3_600_000 }, members: { u1: { lastUpdated: now - 25 * 3_600_000 } } },
      now
    ),
    true
  );

  assert.equal(
    isRoomExpired({ meta: { status: "FINISHED", createdAt: now - 3 * 3_600_000 } }, now),
    true
  );

  // Konvoi 3 jam yang baru saja selesai (finishedAt 5 menit lalu, members sudah dibersihkan)
  // harus tetap dipertahankan selama 2 jam agar anggota yang reconnect bisa menerima status FINISHED.
  assert.equal(
    isRoomExpired(
      { meta: { status: "FINISHED", createdAt: now - 3 * 3_600_000, finishedAt: now - 5 * 60_000 } },
      now
    ),
    false
  );

  assert.equal(
    isRoomExpired(
      { meta: { status: "FINISHED", createdAt: now - 5 * 3_600_000, finishedAt: now - 130 * 60_000 } },
      now
    ),
    true
  );
});
