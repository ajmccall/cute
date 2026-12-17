import { createPublicKey, verify, type KeyObject } from 'node:crypto';

export type GoogleClaims = {
  sub: string;
  nonce: string;
  aud: string | string[];
  iss: string;
  exp: number;
  given_name?: unknown;
  name?: unknown;
};

export type GoogleKeySet = { keys: JsonWebKey[]; maxAgeSeconds?: number };
export type GoogleVerifier = { verify(idToken: string, nowMs: number): Promise<GoogleClaims> };

export class InvalidGoogleCredential extends Error {}

export const GOOGLE_JWKS_URL = 'https://www.googleapis.com/oauth2/v3/certs';
const DEFAULT_MAX_AGE_SECONDS = 3600;

type FetchKeys = () => Promise<GoogleKeySet>;

async function fetchGoogleKeys(): Promise<GoogleKeySet> {
  const response = await fetch(GOOGLE_JWKS_URL, { headers: { accept: 'application/json' } });
  if (!response.ok) throw new Error(`Google keys request failed (${response.status})`);
  const body = await response.json() as { keys?: JsonWebKey[] };
  if (!body || !Array.isArray(body.keys)) throw new Error('Google keys response was malformed');
  const cacheControl = response.headers.get('cache-control') ?? '';
  const maxAge = /max-age=(\d+)/i.exec(cacheControl)?.[1];
  return { keys: body.keys, ...(maxAge ? { maxAgeSeconds: Number(maxAge) } : {}) };
}

function decode(part: string): Buffer {
  if (!part || !/^[A-Za-z0-9_-]+$/.test(part)) throw new InvalidGoogleCredential();
  const decoded = Buffer.from(part, 'base64url');
  if (decoded.toString('base64url') !== part) throw new InvalidGoogleCredential();
  return decoded;
}

function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new InvalidGoogleCredential();
  return value as Record<string, unknown>;
}

export function createGoogleVerifier(options: { audience: string; fetchKeys?: FetchKeys }): GoogleVerifier {
  if (typeof options.audience !== 'string' || options.audience.trim() === '') throw new Error('A Google web OAuth client ID audience is required');
  const audience = options.audience;
  const fetchKeys = options.fetchKeys ?? fetchGoogleKeys;
  let cache: { keys: Map<string, KeyObject>; expiresAt: number } | null = null;
  let inflight: Promise<{ keys: Map<string, KeyObject>; expiresAt: number }> | null = null;

  async function refresh(nowMs: number) {
    const result = await fetchKeys();
    const keys = new Map<string, KeyObject>();
    for (const jwk of result.keys) {
      if (!jwk || typeof jwk !== 'object' || (jwk as { kty?: unknown }).kty !== 'RSA') continue;
      const kid = (jwk as { kid?: unknown }).kid;
      if (typeof kid !== 'string' || !kid) continue;
      keys.set(kid, createPublicKey({ key: jwk, format: 'jwk' }));
    }
    const maxAge = Number.isFinite(result.maxAgeSeconds) ? Number(result.maxAgeSeconds) : DEFAULT_MAX_AGE_SECONDS;
    cache = { keys, expiresAt: nowMs + Math.max(0, maxAge) * 1000 };
    return cache;
  }

  async function keyFor(kid: string, nowMs: number): Promise<KeyObject | undefined> {
    let current = cache && nowMs < cache.expiresAt ? cache : null;
    let fetched = false;
    if (!current) {
      // Share one in-flight fetch between concurrent sign-ins.
      if (!inflight) inflight = refresh(nowMs).finally(() => { inflight = null; });
      current = await inflight;
      fetched = true;
    }
    let key = current.keys.get(kid);
    if (!key && !fetched) {
      // A miss on a cached key set refreshes once for key rotation.
      if (!inflight) inflight = refresh(nowMs).finally(() => { inflight = null; });
      current = await inflight;
      key = current.keys.get(kid);
    }
    return key;
  }

  return {
    async verify(idToken: string, nowMs: number): Promise<GoogleClaims> {
      if (typeof idToken !== 'string') throw new InvalidGoogleCredential();
      const parts = idToken.split('.');
      if (parts.length !== 3) throw new InvalidGoogleCredential();
      const [h, p, s] = parts;
      let header: Record<string, unknown>;
      let payload: Record<string, unknown>;
      try {
        header = object(JSON.parse(decode(h).toString('utf8')));
        payload = object(JSON.parse(decode(p).toString('utf8')));
      } catch (error) {
        if (error instanceof InvalidGoogleCredential) throw error;
        throw new InvalidGoogleCredential();
      }
      if (header.alg !== 'RS256') throw new InvalidGoogleCredential();
      const kid = header.kid;
      if (typeof kid !== 'string' || !kid) throw new InvalidGoogleCredential();
      const signature = decode(s);
      const key = await keyFor(kid, nowMs);
      if (!key || !verify('RSA-SHA256', Buffer.from(`${h}.${p}`), key, signature)) throw new InvalidGoogleCredential();

      const iss = payload.iss;
      if (iss !== 'https://accounts.google.com' && iss !== 'accounts.google.com') throw new InvalidGoogleCredential();
      const aud = payload.aud;
      const audiences = typeof aud === 'string' ? [aud] : Array.isArray(aud) ? aud.filter((value): value is string => typeof value === 'string') : [];
      if (!audience || !audiences.includes(audience)) throw new InvalidGoogleCredential();
      const normalizedAud: string | string[] = typeof aud === 'string' ? aud : audiences;
      const exp = payload.exp;
      if (typeof exp !== 'number' || !Number.isFinite(exp) || exp * 1000 <= nowMs) throw new InvalidGoogleCredential();
      const nonce = payload.nonce;
      if (typeof nonce !== 'string' || !nonce) throw new InvalidGoogleCredential();
      const sub = payload.sub;
      if (typeof sub !== 'string' || !sub) throw new InvalidGoogleCredential();

      return {
        sub,
        nonce,
        aud: normalizedAud,
        iss,
        exp,
        ...(typeof payload.given_name === 'string' ? { given_name: payload.given_name } : {}),
        ...(typeof payload.name === 'string' ? { name: payload.name } : {}),
      };
    },
  };
}
