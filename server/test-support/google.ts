import { generateKeyPairSync, sign, type KeyObject } from 'node:crypto';
import { createGoogleVerifier, type GoogleVerifier } from '../src/google.js';

export type TestKey = { kid: string; privateKey: KeyObject; jwk: JsonWebKey };

export function createKey(kid = `kid-${Math.random().toString(36).slice(2)}`): TestKey {
  const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
  const jwk = { ...(publicKey.export({ format: 'jwk' }) as JsonWebKey), kid, alg: 'RS256', use: 'sig' };
  return { kid, privateKey, jwk };
}

export function signIdToken(key: TestKey, claims: Record<string, unknown>): string {
  const header = Buffer.from(JSON.stringify({ alg: 'RS256', kid: key.kid, typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(JSON.stringify(claims)).toString('base64url');
  const signature = sign('RSA-SHA256', Buffer.from(`${header}.${payload}`), key.privateKey).toString('base64url');
  return `${header}.${payload}.${signature}`;
}

export type TestGoogle = {
  verifier: GoogleVerifier;
  audience: string;
  sign(nonce: string, claims?: Record<string, unknown>, options?: { key?: TestKey; nowMs?: number }): string;
  rotate(keys?: TestKey[]): TestKey[];
  readonly current: TestKey[];
  readonly fetches: number;
};

export function createTestGoogle(options: { audience?: string; keys?: TestKey[]; maxAgeSeconds?: number } = {}): TestGoogle {
  const audience = options.audience ?? 'test-client-id';
  let current = options.keys ?? [createKey()];
  let fetches = 0;
  const verifier = createGoogleVerifier({
    audience,
    fetchKeys: async () => { fetches++; return { keys: current.map(key => key.jwk), maxAgeSeconds: options.maxAgeSeconds ?? 3600 }; },
  });
  return {
    verifier,
    audience,
    sign(nonce, claims = {}, signOptions = {}) {
      const key = signOptions.key ?? current[0];
      const exp = Math.floor((signOptions.nowMs ?? Date.now()) / 1000) + 3600;
      return signIdToken(key, {
        iss: 'https://accounts.google.com',
        aud: audience,
        exp,
        sub: 'subject-default',
        nonce,
        ...claims,
      });
    },
    rotate(keys) { current = keys ?? [createKey()]; return current; },
    get current() { return current; },
    get fetches() { return fetches; },
  };
}
