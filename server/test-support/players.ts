import { randomUUID } from 'node:crypto';
import type { FastifyInstance } from 'fastify';
import type { TestGoogle } from './google.js';
import type { Color, Target } from '../src/store.js';

export type SignedIn = { token: string; sub: string; name: string | null; suggestedName: string | null; game: any };

export async function signIn(app: FastifyInstance, google: TestGoogle, options: { sub?: string; claims?: Record<string, unknown>; nonce?: string } = {}): Promise<{ status: number; body: any; token: string; sub: string }> {
  const nonce = options.nonce ?? randomUUID();
  const sub = options.sub ?? `subject-${randomUUID()}`;
  const idToken = google.sign(nonce, { sub, ...options.claims });
  const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
  return { status: reply.statusCode, body: reply.json(), token: reply.json()?.playerToken ?? '', sub };
}

export async function namedPlayer(app: FastifyInstance, google: TestGoogle, name: string, options: { sub?: string; claims?: Record<string, unknown> } = {}): Promise<SignedIn> {
  const signed = await signIn(app, google, options);
  if (signed.status !== 200) throw new Error(`sign-in failed: ${signed.status} ${JSON.stringify(signed.body)}`);
  const named = await app.inject({ method: 'PUT', url: '/v1/me/name', headers: { authorization: `Bearer ${signed.token}` }, payload: { name } });
  if (named.statusCode !== 200) throw new Error(`name failed: ${named.statusCode} ${named.body}`);
  return { token: signed.token, sub: signed.sub, name, suggestedName: signed.body.suggestedName, game: signed.body.game };
}

export function auth(token: string) { return { authorization: `Bearer ${token}` }; }

export async function join(app: FastifyInstance, token: string, joinId = randomUUID(), target: Target = 15) {
  const reply = await app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(token), payload: { joinId, target } });
  return { status: reply.statusCode, body: reply.json(), joinId, target };
}

// Create a matching pair known to hold white and black with captured names.
export async function playableGame(app: FastifyInstance, google: TestGoogle, names: Record<Color, string> = { white: 'Ada', black: 'Grace' }, target: Target = 15) {
  const white = await namedPlayer(app, google, names.white);
  const black = await namedPlayer(app, google, names.black);
  // Matching assigns the creator a random colour; use the waiting creator's colour and swap names if needed.
  for (let attempt = 0; attempt < 100; attempt++) {
    const first = await join(app, black.token, randomUUID(), target);
    if (first.status !== 200) throw new Error(`join failed: ${first.status} ${JSON.stringify(first.body)}`);
    if (first.body.seat === 'black') {
      const second = await join(app, white.token, randomUUID(), target);
      if (second.status !== 200) throw new Error(`join failed: ${second.status} ${JSON.stringify(second.body)}`);
      return { white, black, game: second.body.game, revision: second.body.game.revision, joinIds: { white: second.joinId, black: first.joinId } };
    }
    const cancelled = await app.inject({ method: 'POST', url: '/v1/me/cancel-waiting', headers: auth(black.token), payload: { cancelId: randomUUID() } });
    if (cancelled.statusCode !== 200 || cancelled.json().outcome !== 'cancelled') throw new Error(`cancel failed: ${cancelled.statusCode} ${cancelled.body}`);
  }
  throw new Error('could not create black-creator waiting game');
}
