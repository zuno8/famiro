import { decode, encode } from './core/b64';
import { type KeyPair, keyPairFromPrivate } from './core/crypto';

export interface Paired {
  homeId: string;
  hubPublic: Uint8Array;
  keys: KeyPair;
}

interface Saved {
  homeId: string;
  hubPublic: string;
  privateKey: string;
  seq: number;
  offset?: number;
  lastReply?: number;
}

const DB = 'famiro';
const STORE = 'state';
const KEY = 'paired';

function database(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

async function run<T>(mode: IDBTransactionMode, action: (store: IDBObjectStore) => IDBRequest): Promise<T> {
  const db = await database();
  return new Promise((resolve, reject) => {
    const request = action(db.transaction(STORE, mode).objectStore(STORE));
    request.onsuccess = () => resolve(request.result as T);
    request.onerror = () => reject(request.error);
  });
}

const load = () => run<Saved | undefined>('readonly', (store) => store.get(KEY));
const save = (saved: Saved) => run<unknown>('readwrite', (store) => store.put(saved, KEY));

export async function loadPaired(): Promise<Paired | null> {
  const saved = await load();
  if (!saved) return null;
  return {
    homeId: saved.homeId,
    hubPublic: decode(saved.hubPublic),
    keys: keyPairFromPrivate(decode(saved.privateKey)),
  };
}

export async function savePaired(paired: Paired): Promise<void> {
  await save({
    homeId: paired.homeId,
    hubPublic: encode(paired.hubPublic),
    privateKey: encode(paired.keys.privateKey),
    seq: Date.now(),
  });
}

export async function nextSeq(): Promise<number> {
  const saved = await load();
  if (!saved) throw new Error('not paired');
  const seq = Math.max(saved.seq + 1, Date.now());
  await save({ ...saved, seq });
  return seq;
}

export async function offset(): Promise<number> {
  return (await load())?.offset ?? 0;
}

export async function lastReply(): Promise<number | null> {
  return (await load())?.lastReply ?? null;
}

export async function saveReply(offset: number, at: number): Promise<void> {
  const saved = await load();
  if (saved) await save({ ...saved, offset, lastReply: at });
}

export async function forget(): Promise<void> {
  await run<unknown>('readwrite', (store) => store.delete(KEY));
}

export async function keepStorage(): Promise<void> {
  await navigator.storage?.persist?.().catch(() => false);
}
