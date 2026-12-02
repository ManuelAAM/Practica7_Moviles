import test, { before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} from "@firebase/rules-unit-testing";
import {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  collection,
  getDocs,
} from "firebase/firestore";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const RULES_PATH = path.resolve(__dirname, "..", "firestore.rules");

let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: "demo-escom-practica7",
    firestore: {
      rules: fs.readFileSync(RULES_PATH, "utf8"),
      host: "127.0.0.1",
      port: 8080,
    },
  });
});

beforeEach(async () => {
  await testEnv.clearFirestore();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "users", "uid_user_a"), {
      uid: "uid_user_a",
      email: "user.a@alumno.ipn.mx",
      displayName: "Usuario A",
      phone: "5511223344",
      academicGroup: "7CV4",
      role: "user",
      status: "active",
      themePreference: "IPN_GUINDA",
      darkModePreference: "SYSTEM",
      createdAt: "2026-12-01T00:00:00Z",
      updatedAt: "2026-12-01T00:00:00Z",
    });
    await setDoc(doc(db, "users", "uid_user_b"), {
      uid: "uid_user_b",
      email: "user.b@alumno.ipn.mx",
      displayName: "Usuario B",
      phone: "5599887766",
      academicGroup: "7CV4",
      role: "user",
      status: "active",
      themePreference: "ESCOM_AZUL",
      darkModePreference: "DARK",
      createdAt: "2026-12-01T00:00:00Z",
      updatedAt: "2026-12-01T00:00:00Z",
    });
    await setDoc(doc(db, "users", "uid_user_a", "inbox", "notif_000001"), {
      notificationId: "notif_000001",
      recipientUid: "uid_user_a",
      title: "Aviso ESCOM",
      body: "Revisión programada.",
      deliveryStatus: "ACCEPTED_BY_FCM",
      readStatus: "UNREAD",
      isRead: false,
      readAt: null,
      createdAt: "2026-12-01T12:00:00Z",
    });
    await setDoc(doc(db, "notifications", "notif_000001"), {
      notificationId: "notif_000001",
      title: "Aviso ESCOM",
      body: "Revisión programada.",
      createdByUid: "uid_admin_01",
    });
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

test("unauthenticated client is denied read and write everywhere", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(getDoc(doc(unauthDb, "users", "uid_user_a")));
  await assertFails(getDoc(doc(unauthDb, "notifications", "notif_000001")));
  await assertFails(
    setDoc(doc(unauthDb, "users", "uid_anon"), {
      uid: "uid_anon",
      role: "admin",
    })
  );
});

test("normal user can read and update ONLY authorized fields of their own profile", async () => {
  const userADb = testEnv.authenticatedContext("uid_user_a", { role: "user", admin: false }).firestore();

  const snap = await assertSucceeds(getDoc(doc(userADb, "users", "uid_user_a")));
  assert.equal(snap.data().displayName, "Usuario A");

  await assertSucceeds(
    updateDoc(doc(userADb, "users", "uid_user_a"), {
      displayName: "Manuel Actualizado",
      themePreference: "ESCOM_AZUL",
      darkModePreference: "DARK",
      updatedAt: "2026-12-01T13:00:00Z",
    })
  );
});

test("normal user self-assigning admin role on update or create is REJECTED", async () => {
  const userADb = testEnv.authenticatedContext("uid_user_a", { role: "user", admin: false }).firestore();

  // Attempt 1: Privilege escalation via profile update
  await assertFails(
    updateDoc(doc(userADb, "users", "uid_user_a"), {
      role: "admin",
    })
  );

  // Attempt 2: Privilege escalation via new profile creation with role=admin
  const newUserDb = testEnv.authenticatedContext("uid_new_attacker", { role: "user" }).firestore();
  await assertFails(
    setDoc(doc(newUserDb, "users", "uid_new_attacker"), {
      uid: "uid_new_attacker",
      email: "attacker@alumno.ipn.mx",
      displayName: "Attacker",
      phone: "",
      academicGroup: "7CV4",
      role: "admin",
      status: "active",
      themePreference: "IPN_GUINDA",
      darkModePreference: "SYSTEM",
      createdAt: "2026-12-01T13:00:00Z",
      updatedAt: "2026-12-01T13:00:00Z",
    })
  );
});

test("normal user reading or editing another user's profile or inbox is REJECTED", async () => {
  const userADb = testEnv.authenticatedContext("uid_user_a", { role: "user", admin: false }).firestore();

  await assertFails(getDoc(doc(userADb, "users", "uid_user_b")));
  await assertFails(getDocs(collection(userADb, "users")));
  await assertFails(
    updateDoc(doc(userADb, "users", "uid_user_b"), {
      displayName: "Tampered B",
    })
  );
  await assertFails(deleteDoc(doc(userADb, "users", "uid_user_a")));

  // User B cannot read User A's inbox
  const userBDb = testEnv.authenticatedContext("uid_user_b", { role: "user", admin: false }).firestore();
  await assertFails(getDoc(doc(userBDb, "users", "uid_user_a", "inbox", "notif_000001")));
});

test("normal user cannot forge inbox notifications or alter title/body, but CAN mark own notification READ", async () => {
  const userADb = testEnv.authenticatedContext("uid_user_a", { role: "user", admin: false }).firestore();

  // Cannot create fake notification in own inbox
  await assertFails(
    setDoc(doc(userADb, "users", "uid_user_a", "inbox", "notif_forged"), {
      notificationId: "notif_forged",
      title: "Fake",
      body: "Forged",
    })
  );

  // Cannot edit title/body of delivered notification
  await assertFails(
    updateDoc(doc(userADb, "users", "uid_user_a", "inbox", "notif_000001"), {
      title: "Tampered Title",
      isRead: true,
      readStatus: "READ",
      readAt: "2026-12-01T14:00:00Z",
    })
  );

  // CAN mark own notification as READ
  await assertSucceeds(
    updateDoc(doc(userADb, "users", "uid_user_a", "inbox", "notif_000001"), {
      isRead: true,
      readStatus: "READ",
      readAt: "2026-12-01T14:00:00Z",
    })
  );
});

test("verified admin custom claim can read user directory and audit log, but cannot forge notifications from client", async () => {
  const adminDb = testEnv.authenticatedContext("uid_admin_01", { role: "admin", admin: true }).firestore();

  await assertSucceeds(getDocs(collection(adminDb, "users")));
  await assertSucceeds(getDoc(doc(adminDb, "notifications", "notif_000001")));

  // Even admin clients must dispatch via trusted backend Admin SDK, NOT direct Firestore client write
  await assertFails(
    setDoc(doc(adminDb, "notifications", "notif_direct_write"), {
      notificationId: "notif_direct_write",
      title: "Bypass",
    })
  );
});
