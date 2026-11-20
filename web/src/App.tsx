import { useEffect, useMemo, useState } from 'preact/hooks';
import { Dial, Dialog, Pill, TextButton } from './components';
import type { Controller, State } from './controller';
import { macSafari, platform } from './device';
import { format, t } from './i18n';
import { Icon, type IconName } from './icons';
import { canPrompt, justInstalled, onInstallChange, promptInstall } from './install';
import { Scanner } from './scanner';

export function App({ controller, home }: { controller: Controller; home: boolean }) {
  const [state, setState] = useState<State>(controller.current);
  useEffect(() => controller.subscribe(setState), [controller]);
  useEffect(() => {
    if (!home) return;
    const onVisibility = () => {
      if (!document.hidden) controller.refresh();
    };
    document.addEventListener('visibilitychange', onVisibility);
    return () => document.removeEventListener('visibilitychange', onVisibility);
  }, [controller, home]);

  if (home && state.loading) return <main />;
  return (
    <main>
      <header>Famiro</header>
      {home && state.paired ? (
        <DoorScreen state={state} controller={controller} />
      ) : (
        <PairScreen state={state} controller={controller} home={home} />
      )}
    </main>
  );
}

function DoorScreen({ state, controller }: { state: State; controller: Controller }) {
  const tone = state.door === 'locked' ? 'locked' : state.door === 'unlocked' ? 'unlocked' : 'unknown';
  const action = state.door === 'locked' ? 'unlock' : 'lock';
  const actionTone = state.door === 'locked' ? 'unlocked' : 'locked';
  return (
    <section class="panel">
      <Dial tone={tone} busy={state.busy}>
        <Icon name={state.door === 'unlocked' ? 'lockOpen' : 'lock'} size={64} />
      </Dial>
      <p class="door">{t[state.door]}</p>
      <StatusLine state={state} />
      <button type="button" class="outline" disabled={state.busy} onClick={controller.refresh}>
        <Icon name="refresh" size={18} />
        {t.refresh}
      </button>
      <Pill
        tone={actionTone}
        disabled={state.busy || state.door === 'unknown' || !state.paid}
        onClick={controller.toggle}
      >
        {t[action]}
      </Pill>
      <p class="note">{!state.paid && state.updatedAt !== null ? t.notActivated : state.update ? t.hubUpdate : ''}</p>
    </section>
  );
}

function StatusLine({ state }: { state: State }) {
  const time =
    state.updatedAt === null
      ? ''
      : new Date(state.updatedAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  const text = state.problem ? t[`problem_${state.problem}`] : time ? format(t.updated, time) : '';
  return <p class={state.problem ? 'status danger' : 'status'}>{text}</p>;
}

function PairScreen({ state, controller, home }: { state: State; controller: Controller; home: boolean }) {
  const [scanning, setScanning] = useState(false);
  const [entering, setEntering] = useState(false);
  const [promptable, setPromptable] = useState(canPrompt());
  const [installedNow, setInstalledNow] = useState(justInstalled());
  useEffect(
    () =>
      onInstallChange(() => {
        setPromptable(canPrompt());
        setInstalledNow(justInstalled());
      }),
    []
  );
  const onCode = useMemo(
    () => (text: string) => {
      setScanning(false);
      controller.pairWithLink(text);
    },
    [controller]
  );

  return (
    <>
      <section class="panel">
        <Dial tone="accent" busy={state.busy}>
          <Icon name="qr" size={64} />
        </Dial>
        <StatusLine state={state} />
        {home ? (
          <>
            <Pill tone="accent" disabled={state.busy} onClick={() => setScanning(true)}>
              {t.scan}
            </Pill>
            <TextButton disabled={state.busy} onClick={() => setEntering(true)}>
              {t.enterCode}
            </TextButton>
          </>
        ) : (
          <InstallHint promptable={promptable} installedNow={installedNow} />
        )}
      </section>
      <ul class="help">
        {t.pairHelp.map((line) => (
          <li key={line}>{line}</li>
        ))}
      </ul>
      <footer>
        <a href={t.termsUrl}>{t.terms}</a>
        <a href={t.privacyUrl}>{t.privacy}</a>
        <a href="/hub">Famiro Hub</a>
      </footer>
      {scanning && <Scanner onCode={onCode} onClose={() => setScanning(false)} />}
      {entering && (
        <CodeDialog
          onSubmit={(code) => {
            setEntering(false);
            controller.pairWithCode(code);
          }}
          onClose={() => setEntering(false)}
        />
      )}
    </>
  );
}

const PROMPT_WAIT_MS = 3000;

function InstallHint({ promptable, installedNow }: { promptable: boolean; installedNow: boolean }) {
  const [waited, setWaited] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => setWaited(true), PROMPT_WAIT_MS);
    return () => clearTimeout(timer);
  }, []);
  const steps =
    platform() === 'ios' ? (
      <Steps labels={t.iosSteps} icons={['share', null, 'addBox']} after={[null, 'chevronDown', null]} />
    ) : macSafari() ? (
      <Steps labels={t.macSteps} icons={[null, null]} />
    ) : null;
  return (
    <>
      <p class="muted center">{installedNow ? t.openInstalled : t.installHelp}</p>
      {steps ??
        (waited && !promptable && !installedNow ? (
          <p class="muted center steps">{t.otherInstall}</p>
        ) : (
          <Pill tone="accent" disabled={!promptable || installedNow} onClick={promptInstall}>
            {installedNow ? t.installed : t.install}
          </Pill>
        ))}
    </>
  );
}

function Steps({
  labels,
  icons,
  after = [],
}: {
  labels: string[];
  icons: (IconName | null)[];
  after?: (IconName | null)[];
}) {
  return (
    <div class="steps">
      {labels.map((label, i) => (
        <span class="step" key={label}>
          {i > 0 && <span aria-hidden="true">›</span>}
          <span class="chip">
            {icons[i] && <Icon name={icons[i]} size={18} />}
            {label}
            {after[i] && <Icon name={after[i]} size={18} />}
          </span>
        </span>
      ))}
    </div>
  );
}

function CodeDialog({ onSubmit, onClose }: { onSubmit: (code: string) => void; onClose: () => void }) {
  const [code, setCode] = useState('');
  return (
    <Dialog
      buttons={
        <>
          <TextButton onClick={onClose}>{t.cancel}</TextButton>
          <TextButton disabled={!code.trim()} onClick={() => onSubmit(code)}>
            {t.ok}
          </TextButton>
        </>
      }
    >
      <label class="field">
        <span>{t.hubCode}</span>
        <input
          value={code}
          maxLength={14}
          autoCapitalize="characters"
          autoComplete="off"
          spellcheck={false}
          onInput={(event) => setCode((event.target as HTMLInputElement).value.toUpperCase())}
        />
      </label>
    </Dialog>
  );
}
