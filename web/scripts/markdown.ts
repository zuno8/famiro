const escapeHtml = (text: string): string => text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

const inline = (text: string): string =>
  escapeHtml(text)
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, '<a href="$2">$1</a>')
    .replace(/ {2}$/gm, '<br>');

const cells = (row: string): string[] =>
  row
    .trim()
    .replace(/^\||\|$/g, '')
    .split('|')
    .map((cell) => cell.trim());

function block(lines: string[]): string {
  const first = lines[0] ?? '';
  const heading = /^(#{1,3}) (.*)$/.exec(first);
  if (heading) return `<h${heading[1]?.length}>${inline(heading[2] ?? '')}</h${heading[1]?.length}>`;
  if (lines.every((line) => line.startsWith('- ')))
    return `<ul>${lines.map((line) => `<li>${inline(line.slice(2))}</li>`).join('')}</ul>`;
  if (lines.every((line) => /^\d+\. /.test(line) || /^ {2,}\S/.test(line))) {
    const items = lines
      .join('\n')
      .split(/\n(?=\d+\. )/)
      .map((item) => item.replace(/^\d+\. /, ''));
    return `<ol>${items.map((item) => `<li>${inline(item.replace(/\n\s+/g, ' '))}</li>`).join('')}</ol>`;
  }
  if (first.startsWith('|')) {
    const [head, , ...rows] = lines;
    const th = cells(head ?? '')
      .map((cell) => `<th>${inline(cell)}</th>`)
      .join('');
    const tr = rows
      .map(
        (row) =>
          `<tr>${cells(row)
            .map((cell) => `<td>${inline(cell)}</td>`)
            .join('')}</tr>`
      )
      .join('');
    return `<table><thead><tr>${th}</tr></thead><tbody>${tr}</tbody></table>`;
  }
  return `<p>${inline(lines.join('\n'))}</p>`;
}

export function markdown(source: string): string {
  return source
    .trim()
    .split(/\n\s*\n/)
    .map((chunk) => chunk.split('\n'))
    .flatMap((lines) => {
      const heading = lines.findIndex((line, index) => index > 0 && /^#{1,3} /.test(line));
      return heading > 0 ? [lines.slice(0, heading), lines.slice(heading)] : [lines];
    })
    .map(block)
    .join('\n');
}
