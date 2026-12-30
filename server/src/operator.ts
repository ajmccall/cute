import { timingSafeEqual } from 'node:crypto';
import type { Store } from './store.js';

// The dashboard's files, by the path each is served at.
const files: Record<string, string> = { '/admin': '/', '/admin/dashboard.css': '/dashboard.css', '/admin/dashboard.js': '/dashboard.js' };

// The operator's read-only dashboard and its two reads: everything under /admin. Without a password it doesn't exist.
export function createOperator(store: Store, dashboard: Fetcher, password = '') {
  const expected = Buffer.from(Buffer.from(`operator:${password}`).toString('base64'));
  const reply = (status: number, body: BodyInit | null, headers: Record<string, string> = {}) => new Response(body, {
    status, headers: { 'Cache-Control': 'no-store', 'Content-Security-Policy': "default-src 'self'; frame-ancestors 'none'; base-uri 'none'", ...headers },
  });
  const json = (status: number, body: object, headers = {}) => reply(status, JSON.stringify(body), { 'Content-Type': 'application/json; charset=utf-8', ...headers });

  return async (request: Request, pathname: string): Promise<Response> => {
    if (!password.trim()) return reply(404, null);
    const supplied = Buffer.from(/^Basic +(.+)$/i.exec(request.headers.get('Authorization') ?? '')?.[1] ?? '');
    if (supplied.length !== expected.length || !timingSafeEqual(supplied, expected)) {
      return json(401, { error: 'invalidCredential' }, { 'WWW-Authenticate': 'Basic realm="Admin", charset="UTF-8"' });
    }
    if (request.method !== 'GET') return reply(404, null);
    if (pathname === '/admin/api/open-matches') return json(200, { matches: store.openMatches() });
    if (pathname === '/admin/api/players') return json(200, { players: store.players() });
    if (!Object.hasOwn(files, pathname)) return reply(404, null);
    const file = await dashboard.fetch(new URL(files[pathname], request.url));
    return reply(200, file.body, { 'Content-Type': file.headers.get('Content-Type')! });
  };
}
