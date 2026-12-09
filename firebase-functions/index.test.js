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
});
