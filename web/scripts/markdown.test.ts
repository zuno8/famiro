import { describe, expect, it } from 'vitest';
import { markdown } from './markdown';

describe('markdown', () => {
  it('renders the subset the site pages use', () => {
    expect(markdown('# Title\n\nSome **bold** and [a link](/terms).')).toBe(
      '<h1>Title</h1>\n<p>Some <strong>bold</strong> and <a href="/terms">a link</a>.</p>'
    );
    expect(markdown('- one\n- two')).toBe('<ul><li>one</li><li>two</li></ul>');
    expect(markdown('1. first\n   more\n2. second')).toBe('<ol><li>first more</li><li>second</li></ol>');
  });

  it('escapes html', () => {
    expect(markdown('<script>')).toBe('<p>&lt;script&gt;</p>');
  });
});
