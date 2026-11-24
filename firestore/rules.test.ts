import { readFileSync } from "node:fs";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
  type RulesTestEnvironment,
} from "@firebase/rules-unit-testing";
import {
  Timestamp,
  addDoc,
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  runTransaction,
  setDoc,
} from "firebase/firestore";
import { afterAll, beforeAll, beforeEach, describe, expect, it } from "vitest";

const HOME = "H".repeat(22);
const CLIENT = "C".repeat(22);
const COMMAND = `mailbox/${HOME}_c_${CLIENT}`;
const REPLY = `mailbox/${HOME}_r_${CLIENT}`;
const PAIRING = `mailbox/${HOME}_p`;
const OFFER = `mailbox/${HOME}_o`;
const RETIRED = `mailbox/${HOME}_q_${CLIENT}`;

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
    await setDoc(doc(ctx.firestore(), REPLY), message());
  });
});

const message = (extra: Record<string, unknown> = {}) => ({
  env: "ciphertext",
  expireAt: Timestamp.fromMillis(Date.now() + 5 * 60_000),
  ...extra,
});
const user = () => env.authenticatedContext("uid-any").firestore();
const anon = () => env.unauthenticatedContext().firestore();

describe("mailbox", () => {
  it("a signed-in user writes, reads and deletes by id", async () => {
    await assertSucceeds(setDoc(doc(user(), COMMAND), message()));
    await assertSucceeds(setDoc(doc(user(), PAIRING), message()));
    await assertSucceeds(setDoc(doc(user(), OFFER), message()));
    await assertSucceeds(getDoc(doc(user(), OFFER)));
    await assertSucceeds(getDoc(doc(user(), REPLY)));
    await assertSucceeds(deleteDoc(doc(user(), REPLY)));
  });

  it("an existing message can be replaced", async () => {
    await assertSucceeds(setDoc(doc(user(), REPLY), message({ env: "newer" })));
  });

  it("a reader deletes only the message it read", async () => {
    const db = user();
    const consume = (text: string) =>
      runTransaction(db, async (transaction) => {
        const current = await transaction.get(doc(db, REPLY));
        if (current.get("env") === text) transaction.delete(doc(db, REPLY));
      });
    await setDoc(doc(db, REPLY), message({ env: "newer" }));
    await assertSucceeds(consume("ciphertext"));
    expect((await getDoc(doc(db, REPLY))).get("env")).toBe("newer");
    await assertSucceeds(consume("newer"));
    expect((await getDoc(doc(db, REPLY))).exists()).toBe(false);
  });

  it("nobody can list the mailbox", async () => {
    await assertFails(getDocs(collection(user(), "mailbox")));
  });

  it("signed-out users get nothing", async () => {
    await assertFails(getDoc(doc(anon(), REPLY)));
    await assertFails(setDoc(doc(anon(), COMMAND), message()));
    await assertFails(deleteDoc(doc(anon(), REPLY)));
  });

  it("ids outside the mailbox shape are refused", async () => {
    await assertFails(setDoc(doc(user(), "mailbox/short_p"), message()));
    await assertFails(setDoc(doc(user(), `mailbox/${HOME}_x_${CLIENT}`), message()));
    await assertFails(setDoc(doc(user(), `mailbox/${HOME}_c_short`), message()));
    await assertFails(setDoc(doc(user(), `mailbox/${HOME}_o_${CLIENT}`), message()));
    await assertFails(setDoc(doc(user(), `mailbox/${HOME}_q`), message()));
    await assertFails(getDoc(doc(user(), "mailbox/anything")));
  });

  it("only ciphertext and an expiry are stored", async () => {
    await assertFails(setDoc(doc(user(), COMMAND), message({ uid: "x" })));
    await assertFails(setDoc(doc(user(), COMMAND), { env: "ciphertext" }));
    await assertFails(setDoc(doc(user(), COMMAND), message({ env: "" })));
    await assertFails(setDoc(doc(user(), COMMAND), message({ env: "x".repeat(2049) })));
  });

  it("messages must expire within ten minutes", async () => {
    await assertFails(setDoc(doc(user(), COMMAND), message({ expireAt: Timestamp.fromMillis(Date.now() + 11 * 60_000) })));
    await assertFails(setDoc(doc(user(), COMMAND), message({ expireAt: Timestamp.fromMillis(Date.now() - 1_000) })));
  });

  it("other collections are closed", async () => {
    await assertFails(setDoc(doc(user(), "homes/h1"), { hubUid: "x" }));
    await assertFails(getDoc(doc(user(), "homes/h1")));
  });
});

describe("retired ids", () => {
  it("the old admin reset mailbox is closed", async () => {
    await assertFails(setDoc(doc(user(), RETIRED), message()));
  });
});

describe("stats", () => {
  const stat = (extra: Record<string, unknown> = {}) => ({
    home: "h".repeat(43),
    platform: "ios",
    day: "2026-11-24",
    ...extra,
  });

  it("a signed-in hub adds a pairing record", async () => {
    await assertSucceeds(addDoc(collection(user(), "stats"), stat()));
  });

  it("only the three fields with known values are accepted", async () => {
    await assertFails(addDoc(collection(user(), "stats"), stat({ name: "Khai's iPhone" })));
    await assertFails(addDoc(collection(user(), "stats"), stat({ platform: "windows" })));
    await assertFails(addDoc(collection(user(), "stats"), stat({ home: "short" })));
    await assertFails(addDoc(collection(user(), "stats"), stat({ day: "yesterday" })));
    await assertFails(addDoc(collection(anon(), "stats"), stat()));
  });

  it("records cannot be read, changed or deleted from the apps", async () => {
    const id = "s1";
    await env.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), `stats/${id}`), stat());
    });
    await assertFails(getDoc(doc(user(), `stats/${id}`)));
    await assertFails(getDocs(collection(user(), "stats")));
    await assertFails(setDoc(doc(user(), `stats/${id}`), stat({ platform: "android" })));
    await assertFails(deleteDoc(doc(user(), `stats/${id}`)));
  });
});
