import { readFileSync } from "node:fs";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
  type RulesTestEnvironment,
} from "@firebase/rules-unit-testing";
import { Timestamp, collection, deleteDoc, doc, getDoc, getDocs, setDoc } from "firebase/firestore";
import { afterAll, beforeAll, beforeEach, describe, it } from "vitest";

const HOME = "H".repeat(22);
const CLIENT = "C".repeat(22);
const COMMAND = `mailbox/${HOME}_c_${CLIENT}`;
const REPLY = `mailbox/${HOME}_r_${CLIENT}`;
const PAIRING = `mailbox/${HOME}_p`;
const OFFER = `mailbox/${HOME}_o`;
const REQUEST = `mailbox/${HOME}_q_${CLIENT}`;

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
    await assertSucceeds(setDoc(doc(user(), REQUEST), message()));
    await assertSucceeds(getDoc(doc(user(), OFFER)));
    await assertSucceeds(getDoc(doc(user(), REPLY)));
    await assertSucceeds(deleteDoc(doc(user(), REPLY)));
  });

  it("an existing message can be replaced", async () => {
    await assertSucceeds(setDoc(doc(user(), REPLY), message({ env: "newer" })));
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
