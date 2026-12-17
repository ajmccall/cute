import type { GoogleClaims } from './google.js';

const graphemes = new Intl.Segmenter('und', { granularity: 'grapheme' });
const forbidden = /[\p{Cc}\p{Cf}\p{Cs}\p{Co}\p{Cn}\p{Zl}\p{Zp}]/u;
const allowed = /^[\p{L}\p{M}\p{Nd} '\u2019.\-]+$/u;
const letterOrDigit = /[\p{L}\p{Nd}]/u;

// NFKC, trim and collapse whitespace before judging the name. Control, format and separator
// characters are refused rather than silently normalised away.
export function parseName(raw: string): { name: string; key: string } | null {
  if (typeof raw !== 'string' || forbidden.test(raw)) return null;
  const normalized = raw.normalize('NFKC');
  if (forbidden.test(normalized)) return null;
  const name = normalized.replace(/^\s+|\s+$/gu, '').replace(/\s+/gu, ' ');
  if (!name || !allowed.test(name) || !letterOrDigit.test(name)) return null;
  const count = [...graphemes.segment(name)].length;
  if (count < 1 || count > 20) return null;
  return { name, key: nameKey(name) };
}

// Default Unicode (non-Turkic) full case folding: upper-then-lower handles ß -> ss, final sigma
// and İ -> i + dot; dotless ı is kept distinct from i, and uppercase ẞ lowers to ß before folding.
export function caseFold(value: string): string {
  return value.normalize('NFKC')
    .split('\u0131')
    .map(part => part.toUpperCase().toLowerCase().replace(/\u00df/g, 'ss'))
    .join('\u0131')
    .normalize('NFKC')
    .replace(/\s+/gu, ' ')
    .trim();
}

export function nameKey(name: string): string {
  return caseFold(name.normalize('NFKC').replace(/\s+/gu, ' ').trim());
}

// Creation-only suggestion: given_name, then full name, then nothing; never truncated.
export function suggestedName(claims: GoogleClaims): string | null {
  for (const claim of [claims.given_name, claims.name]) {
    if (typeof claim !== 'string') continue;
    const parsed = parseName(claim);
    if (parsed) return parsed.name;
  }
  return null;
}
