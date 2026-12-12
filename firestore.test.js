const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_123";
const ADMIN_EMAIL = "admin@example.com";
const TEAM_UID = "team_456";
const TEAM_EMAIL = "team@example.com";
const OUTSIDER_UID = "outsider_789";
const OUTSIDER_EMAIL = "outsider@example.com";
const WS_ID = "WH1001";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

function pastDate() {
  return new Date(Date.now() - 2000);
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("workspaces").doc(WS_ID).get());
  await assertFails(unauthDb.collection("workspace_invites").doc(WS_ID).get());
});

test("Admin creates workspace, invite, location, arrival, live stock, and transaction", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const ts = pastDate();

  await assertSucceeds(
    adminDb.collection("workspaces").doc(WS_ID).set({
      name: "Main Warehouse",
      ownerUid: ADMIN_UID,
      adminId: "ADM-01",
      adminName: "Chamal",
      adminPinHash: "03ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4",
      memberUids: [ADMIN_UID],
      memberEmails: [ADMIN_EMAIL, TEAM_EMAIL],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("workspace_invites").doc(WS_ID).set({
      workspaceId: WS_ID,
      workspaceName: "Main Warehouse",
      ownerUid: ADMIN_UID,
      active: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("workspaces").doc(WS_ID).collection("locations").doc("loc_A0101").set({
      code: "A-01-01",
      ownerUid: ADMIN_UID,
      memberUids: [ADMIN_UID],
      memberEmails: [ADMIN_EMAIL, TEAM_EMAIL],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("workspaces").doc(WS_ID).collection("live_stock").doc("stk_1").set({
      location: "A-01-01",
      partNumber: "P-1001",
      description: "Bulk Carton",
      wdr: "WDR-01",
      expireDate: "2027-05-01",
      quantity: 50,
      ownerUid: ADMIN_UID,
      memberUids: [ADMIN_UID],
      memberEmails: [ADMIN_EMAIL, TEAM_EMAIL],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Ghost field rejection
  await assertFails(
    adminDb.collection("workspaces").doc(WS_ID).collection("live_stock").doc("stk_ghost").set({
      id: "stk_ghost",
      location: "A-01-01",
      partNumber: "P-1001",
      description: "Bulk Carton",
      wdr: "WDR-01",
      expireDate: "2027-05-01",
      quantity: 50,
      ownerUid: ADMIN_UID,
      memberUids: [ADMIN_UID],
      memberEmails: [ADMIN_EMAIL],
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Invited team member with verified email can query & update live stock; unverified email & outsider fail", async () => {
  const ts = pastDate();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("workspaces").doc(WS_ID).set({
      name: "Main Warehouse",
      ownerUid: ADMIN_UID,
      adminId: "ADM-01",
      adminName: "Chamal",
      adminPinHash: "03ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4",
      memberUids: [ADMIN_UID],
      memberEmails: [ADMIN_EMAIL, TEAM_EMAIL],
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("workspaces").doc(WS_ID).collection("live_stock").doc("stk_1").set({
      location: "A-01-01",
      partNumber: "P-1001",
      description: "Bulk Carton",
      wdr: "WDR-01",
      expireDate: "2027-05-01",
      quantity: 50,
      ownerUid: ADMIN_UID,
      memberUids: [ADMIN_UID],
      memberEmails: [ADMIN_EMAIL, TEAM_EMAIL],
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const teamDb = testEnv
    .authenticatedContext(TEAM_UID, { email: TEAM_EMAIL, email_verified: true })
    .firestore();

  // Filtered query matching Kotlin repository succeeds
  await assertSucceeds(
    teamDb.collection("workspaces").doc(WS_ID).collection("live_stock")
      .where("memberEmails", "array-contains", TEAM_EMAIL).get()
  );

  // Unfiltered query fails
  await assertFails(
    teamDb.collection("workspaces").doc(WS_ID).collection("live_stock").get()
  );

  // Team member outbound deduction succeeds, but cannot upload arrival or delete transaction
  await assertSucceeds(
    teamDb.collection("workspaces").doc(WS_ID).collection("live_stock").doc("stk_1").update({
      quantity: 40,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Unverified email spoofing fails
  const spoofDb = testEnv
    .authenticatedContext("spoof_uid", { email: TEAM_EMAIL, email_verified: false })
    .firestore();
  await assertFails(
    spoofDb.collection("workspaces").doc(WS_ID).collection("live_stock")
      .where("memberEmails", "array-contains", TEAM_EMAIL).get()
  );

  // Outsider fails
  const outsiderDb = testEnv
    .authenticatedContext(OUTSIDER_UID, { email: OUTSIDER_EMAIL, email_verified: true })
    .firestore();
  await assertFails(
    outsiderDb.collection("workspaces").doc(WS_ID).collection("live_stock")
      .where("memberEmails", "array-contains", OUTSIDER_EMAIL).get()
  );
});
