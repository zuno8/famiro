import { type FirebaseApp, initializeApp } from 'firebase/app';
import { getAuth, signInAnonymously } from 'firebase/auth';
import {
  doc,
  type Firestore,
  FirestoreError,
  getDoc,
  getDocFromServer,
  getFirestore,
  onSnapshot,
  setDoc,
  Timestamp,
} from 'firebase/firestore';
import { config } from './config';
import { Mailbox, nextSlotCount, type SlotCount, utcDay } from './core/wire';

let ready: Promise<Firestore> | null = null;
const counts = new Map<string, SlotCount | null>();
let writing: Promise<unknown> = Promise.resolve();

function firestore(): Promise<Firestore> {
  ready ??= connect();
  return ready;
}

async function connect(): Promise<Firestore> {
  const app: FirebaseApp = initializeApp({ projectId: config.projectId, apiKey: config.apiKey, appId: config.appId });
  const auth = getAuth(app);
  await auth.authStateReady();
  if (!auth.currentUser) await signInAnonymously(auth);
  return getFirestore(app, config.database);
}

const ref = async (id: string) => doc(await firestore(), Mailbox.collection, id);

export async function put(id: string, text: string): Promise<void> {
  await setDoc(await ref(id), { env: text, expireAt: Timestamp.fromMillis(Date.now() + Mailbox.ttlMs) });
}

export async function read(id: string): Promise<string | null> {
  const snapshot = await getDoc(await ref(id));
  return snapshot.exists() ? ((snapshot.get('env') as string | undefined) ?? null) : null;
}

export function send(id: string, text: string, nowMs: number): Promise<boolean> {
  const next = writing.then(() => writeSlot(id, text, utcDay(nowMs)));
  writing = next.catch(() => undefined);
  return next;
}

async function writeSlot(id: string, text: string, today: string): Promise<boolean> {
  const known = counts.has(id) ? (counts.get(id) ?? null) : await stored(id);
  try {
    return await putSlot(id, text, known, today);
  } catch (error) {
    if (!(error instanceof FirestoreError) || error.code !== 'permission-denied') throw error;
    return putSlot(id, text, await stored(id), today);
  }
}

async function putSlot(id: string, text: string, last: SlotCount | null, today: string): Promise<boolean> {
  const next = nextSlotCount(last, today);
  if (!next) return false;
  await setDoc(await ref(id), { env: text, day: next.day, n: next.n });
  counts.set(id, next);
  return true;
}

async function stored(id: string): Promise<SlotCount | null> {
  const snapshot = await getDocFromServer(await ref(id));
  const day = snapshot.get('day') as string | undefined;
  const n = snapshot.get('n') as number | undefined;
  const count = day !== undefined && n !== undefined ? { day, n } : null;
  counts.set(id, count);
  return count;
}

export async function listen(
  id: string,
  onMessage: (text: string) => void,
  onError: (error: Error) => void = () => undefined
): Promise<() => void> {
  return onSnapshot(
    await ref(id),
    (snapshot) => {
      if (!snapshot.exists() || snapshot.metadata.hasPendingWrites) return;
      const text = snapshot.get('env') as string | undefined;
      if (text) onMessage(text);
    },
    onError
  );
}
