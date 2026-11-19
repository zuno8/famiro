interface InstallPrompt extends Event {
  prompt(): Promise<void>;
}

let deferred: InstallPrompt | null = null;
let done = false;
const listeners = new Set<() => void>();
const notify = () => {
  for (const listener of listeners) listener();
};

addEventListener('beforeinstallprompt', (event) => {
  event.preventDefault();
  deferred = event as InstallPrompt;
  notify();
});

addEventListener('appinstalled', () => {
  deferred = null;
  done = true;
  notify();
});

export const canPrompt = (): boolean => deferred !== null;

export const justInstalled = (): boolean => done;

export function onInstallChange(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export async function promptInstall(): Promise<void> {
  const prompt = deferred;
  deferred = null;
  await prompt?.prompt();
}
