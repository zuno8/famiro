import { describe, expect, it } from 'vitest';
import { markdown } from './markdown';

describe('markdown', () => {
  it('renders the subset the legal pages use', () => {
    expect(markdown('# Title\n\nSome **bold** and [a link](/terms).')).toBe(
      '<h1>Title</h1>\n<p>Some <strong>bold</strong> and <a href="/terms">a link</a>.</p>'
    );
    expect(markdown('- one\n- two')).toBe('<ul><li>one</li><li>two</li></ul>');
    expect(markdown('1. first\n   more\n2. second')).toBe('<ol><li>first more</li><li>second</li></ol>');
    expect(markdown('| a | b |\n|---|---|\n| 1 | 2 |')).toBe(
      '<table><thead><tr><th>a</th><th>b</th></tr></thead><tbody><tr><td>1</td><td>2</td></tr></tbody></table>'
    );
  });

  it('escapes html', () => {
    expect(markdown('<script>')).toBe('<p>&lt;script&gt;</p>');
  });
});
