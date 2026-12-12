const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validPresetPayload(userId, nowDate = new Date(Date.now() - 2000)) {
  return {
    userId,
    name: "极速单点方案",
    description: "高频稳定单点配置，含轻微防检测偏移",
    mode: "SINGLE",
    intervalMs: 100,
    pressDurationMs: 35,
    randomOffsetPx: 12,
    randomIntervalJitterMs: 15,
    stopMode: "TIMER",
    stopDurationSec: 60,
    stopCount: 500,
    antiDetectEnabled: true,
    favorite: false,
    points: [
      {
        xRatio: 0.5,
        yRatio: 0.5,
        delayMs: 0,
        label: "点位 1",
      },
    ],
    createdAt: nowDate,
    updatedAt: nowDate,
  };
}

function validPrefsPayload(userId, nowDate = new Date(Date.now() - 2000)) {
  return {
    userId,
    themeMode: "DARK",
    hapticFeedback: true,
    soundFeedback: false,
    onboardingCompleted: true,
    floatingPanelOpacity: 0.9,
    hideTargetsInStealth: true,
    createdAt: nowDate,
    updatedAt: nowDate,
  };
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

test("Unauthenticated users cannot read or write presets or preferences", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("presets").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("presets")
      .doc("preset_1")
      .set(validPresetPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("preferences")
      .doc("default")
      .set(validPrefsPayload(ALICE_UID))
  );
});

test("Authenticated owner can create, list, get, partially update, and delete presets", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const presetRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("presets")
    .doc("preset_fast_1");

  // List on empty user subcollection succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("presets").get()
  );

  // Create preset mirroring Kotlin ClickPresetRepository
  await assertSucceeds(presetRef.set(validPresetPayload(ALICE_UID, created)));

  // Get single preset
  await assertSucceeds(presetRef.get());

  // Partial update: toggle favorite
  await assertSucceeds(
    presetRef.update({
      favorite: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update: full configuration update preserving createdAt & userId
  await assertSucceeds(
    presetRef.update({
      name: "防检测多点连点",
      mode: "MULTI",
      intervalMs: 250,
      randomOffsetPx: 24,
      randomIntervalJitterMs: 40,
      points: [
        { xRatio: 0.3, yRatio: 0.4, delayMs: 0, label: "点位 1" },
        { xRatio: 0.7, yRatio: 0.6, delayMs: 120, label: "点位 2" },
      ],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Delete preset
  await assertSucceeds(presetRef.delete());
});

test("Cross-user access to presets and preferences is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("presets")
      .doc("bob_preset")
      .set(validPresetPayload(BOB_UID));
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("preferences")
      .doc("default")
      .set(validPrefsPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("presets").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("presets")
      .doc("bob_preset")
      .get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("presets")
      .doc("bob_preset")
      .update({ favorite: true, updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("presets")
      .doc("bob_preset")
      .delete()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("preferences")
      .doc("default")
      .get()
  );
});

test("Schema validation blocks shadow fields, @DocumentId 'id', immutable mutations, and out-of-bounds values", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const presetsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("presets");

  // Reject extra 'id' field (must use @DocumentId only)
  await assertFails(
    presetsCol.doc("p_bad_id").set({
      ...validPresetPayload(ALICE_UID),
      id: "p_bad_id",
    })
  );

  // Reject shadow/ghost field
  await assertFails(
    presetsCol.doc("p_ghost").set({
      ...validPresetPayload(ALICE_UID),
      isAdmin: true,
    })
  );

  // Reject spoofed userId
  await assertFails(
    presetsCol.doc("p_spoof").set(validPresetPayload(BOB_UID))
  );

  // Allow 5ms high-speed preset matching PresetBounds (200 CPS max)
  await assertSucceeds(
    presetsCol.doc("p_fast_200cps").set({
      ...validPresetPayload(ALICE_UID),
      intervalMs: 5,
      pressDurationMs: 5,
    })
  );

  // Reject interval below safe 5ms bound
  await assertFails(
    presetsCol.doc("p_too_fast").set({
      ...validPresetPayload(ALICE_UID),
      intervalMs: 2,
    })
  );

  // Reject future timestamp (> request.time)
  await assertFails(
    presetsCol.doc("p_future").set({
      ...validPresetPayload(ALICE_UID),
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject empty points array
  await assertFails(
    presetsCol.doc("p_empty_pts").set({
      ...validPresetPayload(ALICE_UID),
      points: [],
    })
  );

  // Create valid preset then attempt immutable createdAt modification
  const created = new Date(Date.now() - 10000);
  await assertSucceeds(
    presetsCol.doc("p_immut").set(validPresetPayload(ALICE_UID, created))
  );
  await assertFails(
    presetsCol.doc("p_immut").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Preferences document enforces 'default' doc ID, bounds, and ownership", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const prefsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("preferences");

  // Non-'default' doc ID rejected
  await assertFails(prefsCol.doc("other").set(validPrefsPayload(ALICE_UID)));

  // Valid create & update
  const created = new Date(Date.now() - 5000);
  await assertSucceeds(
    prefsCol.doc("default").set(validPrefsPayload(ALICE_UID, created))
  );
  await assertSucceeds(
    prefsCol.doc("default").update({
      themeMode: "LIGHT",
      floatingPanelOpacity: 0.75,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid themeMode rejected
  await assertFails(
    prefsCol.doc("default").update({
      themeMode: "NEON",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
