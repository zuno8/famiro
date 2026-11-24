import { type FirebaseApp, initializeApp } from 'firebase/app';
import { getAuth, signInAnonymously } from 'firebase/auth';
import {
  type DocumentReference,
  doc,
  type Firestore,
  getDoc,
  getFirestore,
  onSnapshot,
  runTransaction,
  setDoc,
  Timestamp,
} from 'firebase/firestore';
import { config } from './config';
import { Mailbox } from './core/wire';

let ready: Promise<Firestore> | null = null;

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

export async function watch(id: string, onMessage: (text: string) => void): Promise<() => void> {
  const target = await ref(id);
  return onSnapshot(target, (snapshot) => {
    if (!snapshot.exists() || snapshot.metadata.hasPendingWrites) return;
    const text = snapshot.get('env') as string | undefined;
    if (!text) return;
    take(snapshot.ref.firestore, snapshot.ref, text).catch(() => undefined);
    onMessage(text);
  });
}

function take(db: Firestore, target: DocumentReference, text: string): Promise<boolean> {
  return runTransaction(db, async (transaction) => {
    const current = await transaction.get(target);
    if (current.get('env') !== text) return false;
    transaction.delete(target);
    return true;
  });
}

export function awaitMessage<T>(
  id: string,
  timeoutMs: number,
  accept: (text: string) => T | null,
  giveUp?: Promise<boolean>
): Promise<T | null> {
  return new Promise((resolve, reject) => {
    let stop: (() => void) | null = null;
    let done = false;
    const timer = setTimeout(() => finish(null), timeoutMs);
    const finish = (value: T | null) => {
      if (done) return;
      done = true;
      clearTimeout(timer);
      stop?.();
      resolve(value);
    };
    giveUp?.then((yes) => yes && finish(null));
    watch(id, (text) => {
      const value = accept(text);
      if (value !== null) finish(value);
    })
      .then((unsubscribe) => {
        if (done) unsubscribe();
        else stop = unsubscribe;
      })
      .catch(reject);
  });
}

export async function withdraw(id: string, text: string): Promise<boolean> {
  const target = await ref(id);
  return take(target.firestore, target, text).catch(() => false);
}
