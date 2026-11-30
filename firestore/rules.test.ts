import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
  type RulesTestEnvironment,
} from "@firebase/rules-unit-testing";
import { addDoc, collection, deleteDoc, doc, getDoc, getDocs, setDoc } from "firebase/firestore";
import { afterAll, beforeAll, beforeEach, describe, it } from "vitest";

const HOME = "MzMzMzMzMzMzMzMzMzMzMw";
const OTHER_HOME = "NDQ0NDQ0NDQ0NDQ0NDQ0NA";
const CLIENT = "0Zvz8IJ4LIe3g_5xNGmK7w";
const OTHER_CLIENT = "C".repeat(22);
const hash = (homeId: string) => createHash("sha256").update(homeId).digest("base64url");
const COMMAND = `mailbox/${HOME}_c_${CLIENT}`;
const REPLY = `mailbox/${HOME}_r_${CLIENT}`;
const PAIRING = `mailbox/${HOME}_p`;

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
});

const today = () => new Date().toISOString().slice(0, 10);
const slot = (n = 1, extra: Record<string, unknown> = {}) => ({ env: "ciphertext", day: today(), n, ...extra });

const hub = (clients = [CLIENT], home = HOME) =>
  env.authenticatedContext("owner", { home: hash(home), clients, email: "o@example.com", email_verified: true }).firestore();
const phone = (client = CLIENT, home = HOME) =>
  env.authenticatedContext(client, { home: hash(home), client }).firestore();
const plain = () => env.authenticatedContext("uid-any").firestore();
const anonymous = () =>
  env.authenticatedContext("anon", { firebase: { sign_in_provider: "anonymous" } }).firestore();
const signedOut = () => env.unauthenticatedContext().firestore();

async function seed(path: string, data: Record<string, unknown>) {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), path), data);
  });
}

describe("command slot", () => {
  it("the phone writes it, the hub reads it", async () => {
    await assertSucceeds(setDoc(doc(phone(), COMMAND), slot()));
    await assertSucceeds(getDoc(doc(hub(), COMMAND)));
    await assertSucceeds(getDoc(doc(phone(), COMMAND)));
  });

  it("the hub cannot write it", async () => {
    await assertFails(setDoc(doc(hub(), COMMAND), slot()));
  });

  it("another phone or another home's sign-in cannot reach it", async () => {
    await assertFails(setDoc(doc(phone(OTHER_CLIENT), COMMAND), slot()));
    await assertFails(getDoc(doc(phone(OTHER_CLIENT), COMMAND)));
    await assertFails(setDoc(doc(phone(CLIENT, OTHER_HOME), COMMAND), slot()));
    await assertFails(getDoc(doc(hub([CLIENT], OTHER_HOME), COMMAND)));
  });

  it("a hub reads only the phones in its sign-in", async () => {
    await assertFails(getDoc(doc(hub([OTHER_CLIENT]), COMMAND)));
  });
});

describe("reply slot", () => {
  it("the hub writes it for its phones, the phone reads it", async () => {
    await assertSucceeds(setDoc(doc(hub(), REPLY), slot()));
    await assertSucceeds(getDoc(doc(phone(), REPLY)));
    await assertSucceeds(getDoc(doc(hub(), REPLY)));
  });

  it("the phone cannot write it, nor the hub for a phone it lost", async () => {
    await assertFails(setDoc(doc(phone(), REPLY), slot()));
    await assertFails(setDoc(doc(hub([]), REPLY), slot()));
  });
});

describe("daily count", () => {
  it("counts up by one on the same day", async () => {
    await seed(COMMAND, slot(7));
    await assertSucceeds(setDoc(doc(phone(), COMMAND), slot(8)));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(8)));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(10)));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(1)));
  });

  it("starts at one on a new day", async () => {
    await seed(COMMAND, slot(150, { day: "2000-01-01" }));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(151)));
    await assertSucceeds(setDoc(doc(phone(), COMMAND), slot(1)));
  });

  it("stops at 200 a day", async () => {
    await seed(COMMAND, slot(199));
    await assertSucceeds(setDoc(doc(phone(), COMMAND), slot(200)));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(201)));
  });

  it("the day must be today in UTC", async () => {
    await assertFails(setDoc(doc(phone(), COMMAND), slot(1, { day: "2000-01-01" })));
  });
});

describe("slot shape", () => {
  it("only env, day and n are stored", async () => {
    await assertFails(setDoc(doc(phone(), COMMAND), slot(1, { uid: "x" })));
    await assertFails(setDoc(doc(phone(), COMMAND), { env: "ciphertext", day: today() }));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(1, { env: "" })));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(1, { env: "x".repeat(2049) })));
    await assertFails(setDoc(doc(phone(), COMMAND), slot(1, { n: "1" })));
  });

  it("ids outside the slot shape are refused", async () => {
    await assertFails(setDoc(doc(phone(), `mailbox/${HOME}_x_${CLIENT}`), slot()));
    await assertFails(setDoc(doc(phone(), `mailbox/${HOME}_c_short`), slot()));
    await assertFails(setDoc(doc(phone(), `mailbox/${HOME}_o`), slot()));
  });
});

describe("pairing slot", () => {
  it("only the hub reads it and nobody writes it", async () => {
    await seed(PAIRING, { env: "request", expireAt: new Date() });
    await assertSucceeds(getDoc(doc(hub(), PAIRING)));
    await assertFails(getDoc(doc(phone(), PAIRING)));
    await assertFails(getDoc(doc(hub([CLIENT], OTHER_HOME), PAIRING)));
    await assertFails(setDoc(doc(hub(), PAIRING), { env: "x" }));
    await assertFails(setDoc(doc(phone(), PAIRING), { env: "x" }));
  });
});

describe("closed to everything else", () => {
  it("nobody deletes or lists", async () => {
    await seed(COMMAND, slot());
    await assertFails(deleteDoc(doc(phone(), COMMAND)));
    await assertFails(deleteDoc(doc(hub(), COMMAND)));
    await assertFails(getDocs(collection(hub(), "mailbox")));
  });

  it("sign-ins without famiro-api claims get nothing", async () => {
    await seed(REPLY, slot());
    for (const db of [plain(), anonymous(), signedOut()]) {
      await assertFails(getDoc(doc(db, REPLY)));
      await assertFails(setDoc(doc(db, COMMAND), slot()));
    }
  });

  it("famiro-api's collections and stats are closed to the apps", async () => {
    for (const path of ["homes/h", "passes/p", "grants/g", "offers/o", "stats/s"]) {
      await assertFails(getDoc(doc(hub(), path)));
      await assertFails(setDoc(doc(hub(), path), { x: 1 }));
    }
    await assertFails(addDoc(collection(hub(), "stats"), { home: hash(HOME), platform: "ios", day: today() }));
  });
});
