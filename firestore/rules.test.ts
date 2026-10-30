import { readFileSync } from "node:fs";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
  type RulesTestEnvironment,
} from "@firebase/rules-unit-testing";
import {
  Timestamp,
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  query,
  setDoc,
  updateDoc,
  where,
} from "firebase/firestore";
import { afterAll, beforeAll, beforeEach, describe, it } from "vitest";

const HUB = "uid-hub";
const MEMBER = "uid-member";
const STRANGER = "uid-stranger";
const HOME = "home1";
const KEY = "k".repeat(43);

let env: RulesTestEnvironment;

beforeAll(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-famiro-rules",
    firestore: {
      rules: readFileSync(new URL("./firestore.rules", import.meta.url), "utf8"),
      host: "127.0.0.1",
      port: 8180,
    },
  });
});

afterAll(async () => {
  await env.cleanup();
});

beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, `homes/${HOME}`), { hubUid: HUB, hubKey: KEY, members: [MEMBER] });
    await setDoc(doc(db, "commands/c1"), { home: HOME, hubUid: HUB, uid: MEMBER, env: "x", expireAt: soon() });
    await setDoc(doc(db, "replies/r1"), { home: HOME, uid: MEMBER, env: "x", expireAt: soon() });
    await setDoc(doc(db, "pairings/p1"), {
      home: HOME, hubUid: HUB, uid: STRANGER, pub: KEY, name: "phone", mac: KEY, expireAt: soon(),
    });
  });
});

const soon = () => Timestamp.fromMillis(Date.now() + 24 * 3600_000);
const as = (uid: string) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();

const command = (uid: string, extra: Record<string, unknown> = {}) => ({
  home: HOME, hubUid: HUB, uid, env: "ciphertext", expireAt: soon(), ...extra,
});
const reply = (extra: Record<string, unknown> = {}) => ({
  home: HOME, uid: MEMBER, env: "ciphertext", expireAt: soon(), ...extra,
});
const pairing = (uid: string, extra: Record<string, unknown> = {}) => ({
  home: HOME, hubUid: HUB, uid, pub: KEY, name: "phone", mac: KEY, expireAt: soon(), ...extra,
});

describe("homes", () => {
  it("a signed-in user can get a home by id but not list homes", async () => {
    await assertSucceeds(getDoc(doc(as(STRANGER), `homes/${HOME}`)));
    await assertFails(getDocs(collection(as(STRANGER), "homes")));
    await assertFails(getDoc(doc(anon(), `homes/${HOME}`)));
  });

  it("a hub creates its own home only", async () => {
    await assertSucceeds(setDoc(doc(as(HUB), "homes/h2"), { hubUid: HUB, hubKey: KEY, members: [] }));
    await assertFails(setDoc(doc(as(STRANGER), "homes/h3"), { hubUid: HUB, hubKey: KEY, members: [] }));
    await assertFails(setDoc(doc(as(HUB), "homes/h4"), { hubUid: HUB, hubKey: KEY, members: [], extra: 1 }));
  });

  it("only the hub changes members", async () => {
    await assertSucceeds(updateDoc(doc(as(HUB), `homes/${HOME}`), { members: [MEMBER, STRANGER] }));
    await assertFails(updateDoc(doc(as(MEMBER), `homes/${HOME}`), { members: [MEMBER, STRANGER] }));
    await assertFails(updateDoc(doc(as(STRANGER), `homes/${HOME}`), { members: [STRANGER] }));
  });

  it("the hub cannot hand its home to another uid", async () => {
    await assertFails(updateDoc(doc(as(HUB), `homes/${HOME}`), { hubUid: STRANGER }));
  });
});

describe("commands", () => {
  it("a member sends a command as itself", async () => {
    await assertSucceeds(setDoc(doc(as(MEMBER), "commands/c2"), command(MEMBER)));
  });

  it("a member cannot send as someone else", async () => {
    await assertFails(setDoc(doc(as(MEMBER), "commands/c2"), command(STRANGER)));
  });

  it("a non-member cannot send", async () => {
    await assertFails(setDoc(doc(as(STRANGER), "commands/c2"), command(STRANGER)));
  });

  it("a command must name the home's real hub", async () => {
    await assertFails(setDoc(doc(as(MEMBER), "commands/c2"), command(MEMBER, { hubUid: STRANGER })));
  });

  it("a command for a missing home is refused", async () => {
    await assertFails(setDoc(doc(as(MEMBER), "commands/c2"), command(MEMBER, { home: "nope" })));
  });

  it("oversized, extra-field or long-lived commands are refused", async () => {
    await assertFails(setDoc(doc(as(MEMBER), "commands/c2"), command(MEMBER, { env: "x".repeat(2049) })));
    await assertFails(setDoc(doc(as(MEMBER), "commands/c2"), command(MEMBER, { extra: 1 })));
    const late = Timestamp.fromMillis(Date.now() + 3 * 24 * 3600_000);
    await assertFails(setDoc(doc(as(MEMBER), "commands/c2"), command(MEMBER, { expireAt: late })));
  });

  it("only the hub reads and deletes commands", async () => {
    await assertSucceeds(getDocs(query(collection(as(HUB), "commands"), where("hubUid", "==", HUB))));
    await assertSucceeds(deleteDoc(doc(as(HUB), "commands/c1")));
    await assertFails(getDoc(doc(as(MEMBER), "commands/c1")));
    await assertFails(getDocs(query(collection(as(STRANGER), "commands"), where("hubUid", "==", HUB))));
  });

  it("commands cannot be edited", async () => {
    await assertFails(updateDoc(doc(as(HUB), "commands/c1"), { env: "y" }));
    await assertFails(updateDoc(doc(as(MEMBER), "commands/c1"), { env: "y" }));
  });
});

describe("replies", () => {
  it("only the hub of the home writes replies", async () => {
    await assertSucceeds(setDoc(doc(as(HUB), "replies/r2"), reply()));
    await assertFails(setDoc(doc(as(MEMBER), "replies/r2"), reply()));
    await assertFails(setDoc(doc(as(STRANGER), "replies/r2"), reply()));
  });

  it("a client reads and deletes only its own replies", async () => {
    await assertSucceeds(getDocs(query(collection(as(MEMBER), "replies"), where("uid", "==", MEMBER))));
    await assertSucceeds(deleteDoc(doc(as(MEMBER), "replies/r1")));
    await assertFails(getDocs(query(collection(as(STRANGER), "replies"), where("uid", "==", MEMBER))));
  });
});

describe("pairings", () => {
  it("anyone signed in with the home id can ask to pair, as itself", async () => {
    await assertSucceeds(setDoc(doc(as(STRANGER), "pairings/p2"), pairing(STRANGER)));
    await assertFails(setDoc(doc(as(STRANGER), "pairings/p2"), pairing(MEMBER)));
    await assertFails(setDoc(doc(anon(), "pairings/p2"), pairing(STRANGER)));
  });

  it("a pairing must name the home's real hub", async () => {
    await assertFails(setDoc(doc(as(STRANGER), "pairings/p2"), pairing(STRANGER, { hubUid: STRANGER })));
  });

  it("only the hub reads and deletes pairings", async () => {
    await assertSucceeds(getDocs(query(collection(as(HUB), "pairings"), where("hubUid", "==", HUB))));
    await assertSucceeds(deleteDoc(doc(as(HUB), "pairings/p1")));
    await assertFails(getDoc(doc(as(STRANGER), "pairings/p1")));
  });
});
