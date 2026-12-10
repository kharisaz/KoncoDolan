import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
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

test("isRoomExpired handles null/corrupted data, exact boundaries, and multi-member activity", () => {
  const now = 1_750_000_000_000;
  const ttl = 24 * 60 * 60 * 1000;
  const finRet = 2 * 60 * 60 * 1000;

  // Null / non-object / missing timestamps -> safely expired
  assert.equal(isRoomExpired(null, now), true);
  assert.equal(isRoomExpired(undefined, now), true);
  assert.equal(isRoomExpired({}, now), true);
  assert.equal(isRoomExpired({ meta: { status: "ACTIVE", createdAt: "NaN" } }, now), true);

  // Exact TTL boundary: ttl - 1ms is alive, ttl is expired
  assert.equal(isRoomExpired({ meta: { status: "WAITING", createdAt: now - (ttl - 1) } }, now), false);
  assert.equal(isRoomExpired({ meta: { status: "WAITING", createdAt: now - ttl } }, now), true);

  // Exact FINISHED retention boundary
  assert.equal(
    isRoomExpired({ meta: { status: "FINISHED", finishedAt: now - (finRet - 1) } }, now),
    false
  );
  assert.equal(
    isRoomExpired({ meta: { status: "FINISHED", finishedAt: now - finRet } }, now),
    true
  );

  // Multi-member: 1 stale member + 1 active member -> room stays alive
  assert.equal(
    isRoomExpired(
      {
        meta: { status: "ACTIVE", createdAt: now - 30 * 3_600_000 },
        members: {
          u1: { lastUpdated: now - 28 * 3_600_000 },
          u2: { lastUpdated: now - 5 * 60_000 },
        },
      },
      now
    ),
    false
  );
});

test("database.rules.json enforces root deny, member privacy, auth spoofing protection, and limits", () => {
  const __dirname = path.dirname(fileURLToPath(import.meta.url));
  const rulesPath = path.resolve(__dirname, "..", "database.rules.json");
  const parsed = JSON.parse(fs.readFileSync(rulesPath, "utf8"));
  const root = parsed.rules;

  assert.equal(root[".read"], false, "Root .read must be closed");
  assert.equal(root[".write"], false, "Root .write must be closed");

  const room = root.rooms.$roomCode;
  assert.ok(room.meta[".write"].includes("120000"), "Host failover must require >= 2 minutes offline");
  assert.ok(room.members[".read"].includes("data.child(auth.uid).exists()"), "members .read must require membership");
  for (const node of ["transits", "hazards", "broadcasts", "voice_clips"]) {
    assert.ok(
      room[node][".read"].includes("members').child(auth.uid).exists()"),
      `${node} .read must require room membership`
    );
  }

  // Payload validation alignment with FirebaseRoomManager.java
  assert.ok(room.members.$uid[".validate"].includes("newData.child('uid').val() === $uid"));
  assert.ok(room.members.$uid[".validate"].includes("newData.child('speed').val() <= 400"));
  assert.ok(room.hazards.$hazardId[".validate"].includes("newData.child('reportedByUid').val() === auth.uid"));
  assert.ok(room.broadcasts.$msgId[".validate"].includes("newData.child('senderUid').val() === auth.uid"));
  assert.ok(room.voice_clips.$clipId[".validate"].includes("newData.child('senderUid').val() === auth.uid"));
  assert.ok(room.voice_clips.$clipId[".validate"].includes("<= 32000"));
  assert.ok(room.voice_clips.$clipId[".validate"].includes("<= 8000"));
});
