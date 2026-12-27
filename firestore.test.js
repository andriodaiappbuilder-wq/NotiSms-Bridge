const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_host_uid";
const BOB_UID = "bob_partner_uid";
const EVE_UID = "eve_outsider_uid";
const CODE = "AB7K9P";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

async function seedActivePairing() {
  const created = pastDate(10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("pairings").doc(CODE).set({
      hostUid: ALICE_UID,
      hostDisplayName: "Alice",
      hostDeviceName: "Pixel 9",
      partnerUid: BOB_UID,
      partnerDisplayName: "Bob",
      partnerDeviceName: "Galaxy S25",
      memberUids: [ALICE_UID, BOB_UID],
      status: "ACTIVE",
      createdAt: created,
      updatedAt: pastDate(5000),
    });
  });
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const now = pastDate();

  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Anon",
      deviceName: "Phone",
      shareAlertsEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(db.collection("pairings").doc(CODE).get());
  await assertFails(db.collection("pairings").get());
  await assertFails(
    db.collection("pairings").doc(CODE).collection("messages").get()
  );
});

test("User profile: owner CRUD succeeds, cross-user and extra keys fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(8000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      deviceName: "Pixel 9",
      shareAlertsEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update preserving createdAt
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      deviceName: "Pixel 9 Pro",
      shareAlertsEnabled: false,
      updatedAt: pastDate(1000),
    })
  );

  // Reject cross-user read/write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      deviceName: "Hacked",
      updatedAt: pastDate(1000),
    })
  );

  // Reject shadow field / role injection
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(1000),
    })
  );
});

test("Pairing lifecycle: host creates OPEN, partner joins ACTIVE, self-join & outsider list fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const created = pastDate(5000);

  // Reject invalid lowercase pairing code
  await assertFails(
    aliceDb.collection("pairings").doc("ab7k9p").set({
      hostUid: ALICE_UID,
      hostDisplayName: "Alice",
      hostDeviceName: "Pixel 9",
      memberUids: [ALICE_UID],
      status: "OPEN",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid host create
  await assertSucceeds(
    aliceDb.collection("pairings").doc(CODE).set({
      hostUid: ALICE_UID,
      hostDisplayName: "Alice",
      hostDeviceName: "Pixel 9",
      memberUids: [ALICE_UID],
      status: "OPEN",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Host cannot join own pairing
  await assertFails(
    aliceDb.collection("pairings").doc(CODE).update({
      partnerUid: ALICE_UID,
      partnerDisplayName: "Alice",
      partnerDeviceName: "Pixel 9",
      memberUids: [ALICE_UID, ALICE_UID],
      status: "ACTIVE",
      updatedAt: pastDate(1000),
    })
  );

  // Unfiltered list query denied
  await assertFails(eveDb.collection("pairings").get());

  // Partner can fetch OPEN code by exact ID and join
  await assertSucceeds(bobDb.collection("pairings").doc(CODE).get());
  await assertSucceeds(
    bobDb.collection("pairings").doc(CODE).update({
      partnerUid: BOB_UID,
      partnerDisplayName: "Bob",
      partnerDeviceName: "Galaxy S25",
      memberUids: [ALICE_UID, BOB_UID],
      status: "ACTIVE",
      updatedAt: pastDate(1000),
    })
  );

  // Outsider can no longer read ACTIVE pairing
  await assertFails(eveDb.collection("pairings").doc(CODE).get());

  // Filtered memberUids queries match Kotlin repository
  await assertSucceeds(
    aliceDb
      .collection("pairings")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertSucceeds(
    bobDb
      .collection("pairings")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
});

test("Shared messages: valid create/list/ack/delete succeed; spoofing, future timestamp & outsider fail", async () => {
  await seedActivePairing();

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const created = pastDate(3000);

  // Valid message from Alice (no @DocumentId `id` field)
  await assertSucceeds(
    aliceDb.collection("pairings").doc(CODE).collection("messages").doc("msg_1").set({
      pairingId: CODE,
      senderUid: ALICE_UID,
      senderDeviceName: "Pixel 9",
      memberUids: [ALICE_UID, BOB_UID],
      category: "NOTIFICATION",
      title: "Messages · Sam",
      body: "Running 10 minutes late!",
      sourceApp: "Messages",
      acknowledged: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("pairings").doc(CODE).collection("messages").doc("msg_future").set({
      pairingId: CODE,
      senderUid: ALICE_UID,
      senderDeviceName: "Pixel 9",
      memberUids: [ALICE_UID, BOB_UID],
      category: "TEXT",
      title: "Future",
      body: "Tampered clock",
      acknowledged: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject sender spoofing
  await assertFails(
    bobDb.collection("pairings").doc(CODE).collection("messages").doc("msg_spoof").set({
      pairingId: CODE,
      senderUid: ALICE_UID,
      senderDeviceName: "Pixel 9",
      memberUids: [ALICE_UID, BOB_UID],
      category: "URGENT",
      title: "Spoof",
      body: "Not Alice",
      acknowledged: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Filtered member query succeeds for Bob and returns Alice's message
  const bobSnap = await assertSucceeds(
    bobDb
      .collection("pairings")
      .doc(CODE)
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  if (bobSnap.size !== 1) {
    throw new Error(`Expected Bob to see 1 message, got ${bobSnap.size}`);
  }

  // Self-scoped query for Eve returns 0 documents (cannot leak Alice/Bob's messages)
  const eveSnap = await assertSucceeds(
    eveDb
      .collection("pairings")
      .doc(CODE)
      .collection("messages")
      .where("memberUids", "array-contains", EVE_UID)
      .get()
  );
  if (eveSnap.size !== 0) {
    throw new Error(`Expected Eve to see 0 messages, got ${eveSnap.size}`);
  }

  // Unfiltered, cross-user, and direct document reads all fail for Eve
  await assertFails(
    eveDb.collection("pairings").doc(CODE).collection("messages").get()
  );
  await assertFails(
    eveDb
      .collection("pairings")
      .doc(CODE)
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    eveDb.collection("pairings").doc(CODE).collection("messages").doc("msg_1").get()
  );

  // Bob can acknowledge message, but cannot rewrite body
  await assertSucceeds(
    bobDb.collection("pairings").doc(CODE).collection("messages").doc("msg_1").update({
      acknowledged: true,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    bobDb.collection("pairings").doc(CODE).collection("messages").doc("msg_1").update({
      body: "Altered message",
      updatedAt: pastDate(500),
    })
  );

  // Reject delete by outsider, allow delete by member
  await assertFails(
    eveDb.collection("pairings").doc(CODE).collection("messages").doc("msg_1").delete()
  );
  await assertSucceeds(
    aliceDb.collection("pairings").doc(CODE).collection("messages").doc("msg_1").delete()
  );
});

test("Revoked pairing locks updates and blocks new relayed messages", async () => {
  await seedActivePairing();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Revoke pairing
  await assertSucceeds(
    aliceDb.collection("pairings").doc(CODE).update({
      status: "REVOKED",
      updatedAt: pastDate(1000),
    })
  );

  // Terminal state lock prevents reopening
  await assertFails(
    bobDb.collection("pairings").doc(CODE).update({
      status: "ACTIVE",
      updatedAt: pastDate(500),
    })
  );

  // Messages cannot be posted to a revoked pairing
  const now = pastDate(500);
  await assertFails(
    bobDb.collection("pairings").doc(CODE).collection("messages").doc("msg_after_revoke").set({
      pairingId: CODE,
      senderUid: BOB_UID,
      senderDeviceName: "Galaxy S25",
      memberUids: [ALICE_UID, BOB_UID],
      category: "TEXT",
      title: "Too late",
      body: "Should fail",
      acknowledged: false,
      createdAt: now,
      updatedAt: now,
    })
  );
});
