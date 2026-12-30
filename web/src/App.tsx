import { useEffect, useMemo, useState } from 'preact/hooks';
import { version } from '../package.json';
import { Dial, Dialog, Pill, TextButton } from './components';
import type { Controller, State } from './controller';
import { freeDisplay, freeEndingSoon } from './core/time';
import { macSafari, platform } from './device';
import { format, t } from './i18n';
import { Icon, type IconName } from './icons';
import { canPrompt, justInstalled, onInstallChange, promptInstall } from './install';
import { Scanner } from './scanner';
import { Turnstile } from './turnstile';

export function App({ controller, home }: { controller: Controller; home: boolean }) {
  const [state, setState] = useState<State>(controller.current);
  useEffect(() => controller.subscribe(setState), [controller]);
  useEffect(() => {
    if (!home) return;
    const onVisibility = () => {
      if (document.hidden) controller.pause();
      else controller.resume();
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
      <VersionLine hub={home && state.paired ? state.hub : null} />
    </main>
  );
}

function VersionLine({ hub }: { hub: string | null }) {
  const app = format(t.versionApp, version);
  return <p class="version">{hub ? `${app} · ${format(t.versionHub, hub)}` : app}</p>;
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
        disabled={state.busy || state.held || state.door === 'unknown' || !state.paid}
        onClick={controller.toggle}
      >
        {t[action]}
      </Pill>
      <div class="notes">
        {state.paid && state.until ? <FreeLine until={state.until} /> : null}
        <p class="note">{noteOf(state)}</p>
      </div>
    </section>
  );
}

function noteOf(state: State): string {
  if (state.problem === 'offline' && state.lastReply !== null) {
    const at = new Date(state.lastReply).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' });
    return format(t.lastReply, at);
  }
  if (!state.paid && state.updatedAt !== null) return t.notActivated;
  return state.update ? t.hubUpdate : '';
}

function FreeLine({ until }: { until: string }) {
  return (
    <p class={freeEndingSoon(until, Date.now()) ? 'free ending' : 'free'}>{format(t.freeUntil, freeDisplay(until))}</p>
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
      <p class="help">
        <HubLine template={home ? t.showCode : t.worksWith} />
      </p>
      <footer>
        <a href={t.termsUrl}>{t.terms}</a>
        <a href={t.privacyUrl}>{t.privacy}</a>
      </footer>
      {scanning && <Scanner onCode={onCode} onClose={() => setScanning(false)} />}
      {entering && (
        <CodeDialog
          onSubmit={(code, turnstile) => {
            setEntering(false);
            controller.pairWithCode(code, turnstile);
          }}
          onClose={() => setEntering(false)}
        />
      )}
    </>
  );
}

function HubLine({ template }: { template: string }) {
  return (
    <>
      {template.split('|').map((phrase) => {
        const [before, after] = phrase.split('{0}');
        return (
          <span class="phrase" key={phrase}>
            {before}
            {after !== undefined && (
              <>
                <a href="/hub">Famiro Hub</a>
                {after}
              </>
            )}
          </span>
        );
      })}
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
      <Steps labels={t.macSteps} />
    ) : null;
  return (
    <>
      <p class="muted center">{installedNow ? t.openInstalled : t.installHelp}</p>
      {steps ??
        (waited && !promptable && !installedNow ? (
          <Steps labels={t.otherSteps} />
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
  icons = [],
  after = [],
}: {
  labels: string[];
  icons?: (IconName | null)[];
  after?: (IconName | null)[];
}) {
  return (
    <ol class="steps">
      {labels.map((label, i) => (
        <li class="step" key={label}>
          {icons[i] && <Icon name={icons[i]} size={18} />}
          {label}
          {after[i] && <Icon name={after[i]} size={18} />}
        </li>
      ))}
    </ol>
  );
}

function CodeDialog({
  onSubmit,
  onClose,
}: {
  onSubmit: (code: string, turnstile: string) => void;
  onClose: () => void;
}) {
  const [code, setCode] = useState('');
  const [turnstile, setTurnstile] = useState('');
  return (
    <Dialog
      buttons={
        <>
          <TextButton onClick={onClose}>{t.cancel}</TextButton>
          <TextButton disabled={!code.trim() || !turnstile} onClick={() => onSubmit(code, turnstile)}>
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
      <Turnstile onToken={setTurnstile} />
    </Dialog>
  );
}
