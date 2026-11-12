import { useEffect, useMemo, useState } from 'preact/hooks';
import { Dial, Dialog, Pill, TextButton } from './components';
import type { Controller, State } from './controller';
import { installed, platform } from './device';
import { format, t } from './i18n';
import { Icon } from './icons';
import { canPrompt, onPromptReady, promptInstall } from './install';
import { QrCode } from './qr';
import { Scanner } from './scanner';

export function App({ controller }: { controller: Controller }) {
  const [state, setState] = useState<State>(controller.current);
  useEffect(() => controller.subscribe(setState), [controller]);
  useEffect(() => {
    const onVisibility = () => (document.hidden ? controller.background() : controller.foreground());
    document.addEventListener('visibilitychange', onVisibility);
    return () => document.removeEventListener('visibilitychange', onVisibility);
  }, [controller]);

  if (state.loading) return <main />;
  return (
    <main>
      <header>Famiro</header>
      {state.paired ? (
        <DoorScreen state={state} controller={controller} />
      ) : (
        <PairScreen state={state} controller={controller} />
      )}
      {state.reset && <ResetPrompt code={state.reset.code} onAnswer={controller.answerReset} />}
      {state.invite && (
        <InviteDialog uri={state.invite.uri} code={state.invite.code} onClose={controller.closeInvite} />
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
      <TextButton disabled={state.busy} onClick={controller.invite}>
        {t.addPhone}
      </TextButton>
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

function PairScreen({ state, controller }: { state: State; controller: Controller }) {
  const [scanning, setScanning] = useState(false);
  const [entering, setEntering] = useState(false);
  const [promptable, setPromptable] = useState(canPrompt());
  useEffect(() => onPromptReady(() => setPromptable(true)), []);
  const home = useMemo(installed, []);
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
          <InstallHint promptable={promptable} />
        )}
      </section>
      <p class="help">{t.pairHelp}</p>
      <p class="help">{t.pairAgain}</p>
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

function InstallHint({ promptable }: { promptable: boolean }) {
  return (
    <>
      <p class="muted center">{t.installHelp}</p>
      {platform() === 'ios' ? (
        <p class="muted center">{t.iosInstall}</p>
      ) : (
        <Pill tone="accent" disabled={!promptable} onClick={promptInstall}>
          {t.install}
        </Pill>
      )}
    </>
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

function ResetPrompt({ code, onAnswer }: { code: string; onAnswer: (approve: boolean) => void }) {
  return (
    <Dialog
      title={t.resetTitle}
      buttons={
        <>
          <TextButton tone="danger" onClick={() => onAnswer(false)}>
            {t.decline}
          </TextButton>
          <TextButton onClick={() => onAnswer(true)}>{t.approve}</TextButton>
        </>
      }
    >
      <p>{t.resetBody}</p>
      <p class="code">{code}</p>
    </Dialog>
  );
}

function InviteDialog({ uri, code, onClose }: { uri: string; code: string; onClose: () => void }) {
  return (
    <Dialog title={t.addPhone} buttons={<TextButton onClick={onClose}>{t.close}</TextButton>}>
      <QrCode text={uri} />
      <p class="code small">{code}</p>
    </Dialog>
  );
}
