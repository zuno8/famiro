import type { ComponentChildren } from 'preact';

export function Dial({ tone, busy, children }: { tone: string; busy: boolean; children: ComponentChildren }) {
  return (
    <div class={`dial ${tone}`}>
      <svg class="ring" viewBox="0 0 100 100" aria-hidden="true">
        <circle class="track" cx="50" cy="50" r="47" />
        {busy && <circle class="arc" cx="50" cy="50" r="47" />}
      </svg>
      <div class="glyph">{children}</div>
    </div>
  );
}

export function Pill({
  tone,
  disabled,
  onClick,
  children,
}: {
  tone: string;
  disabled?: boolean;
  onClick: () => void;
  children: ComponentChildren;
}) {
  return (
    <button type="button" class={`pill ${tone}`} disabled={disabled} onClick={onClick}>
      {children}
    </button>
  );
}

export function Dialog({
  title,
  buttons,
  children,
}: {
  title?: string;
  buttons: ComponentChildren;
  children?: ComponentChildren;
}) {
  return (
    <div class="scrim">
      <div class="dialog" role="dialog" aria-modal="true">
        {title && <h2>{title}</h2>}
        {children}
        <div class="buttons">{buttons}</div>
      </div>
    </div>
  );
}

export function TextButton({
  tone = 'accent',
  disabled,
  onClick,
  children,
}: {
  tone?: string;
  disabled?: boolean;
  onClick: () => void;
  children: ComponentChildren;
}) {
  return (
    <button type="button" class={`text ${tone}`} disabled={disabled} onClick={onClick}>
      {children}
    </button>
  );
}
