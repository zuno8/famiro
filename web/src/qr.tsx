import qrcode from 'qrcode-generator';

export function QrCode({ text }: { text: string }) {
  const code = qrcode(0, 'M');
  code.addData(text);
  code.make();
  const count = code.getModuleCount();
  let d = '';
  for (let row = 0; row < count; row++) {
    for (let col = 0; col < count; col++) if (code.isDark(row, col)) d += `M${col + 2} ${row + 2}h1v1h-1z`;
  }
  return (
    <svg class="qr" viewBox={`0 0 ${count + 4} ${count + 4}`} role="img" aria-label="QR">
      <rect width="100%" height="100%" fill="#fff" />
      <path d={d} fill="#000" />
    </svg>
  );
}
