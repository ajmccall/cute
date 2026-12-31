import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import https from 'node:https';

export function certificate(dir: string, name = 'IP:127.0.0.1') {
  const key = join(dir, 'key.pem'), cert = join(dir, 'cert.pem');
  const certgen = spawnSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', key, '-out', cert, '-days', '1', '-subj', '/CN=localhost', '-addext', `subjectAltName=${name}`], { encoding: 'utf8' });
  assert.equal(certgen.status, 0, certgen.stderr);
  return { key, cert, tls: { key: readFileSync(key), cert: readFileSync(cert) } };
}

export function request(method: string, url: string, options: { authorization?: string; token?: string; body?: object; ca?: Buffer } = {}) {
  return new Promise<{ status: number; headers: Record<string, string | string[] | undefined>; body: any; text: string }>((resolve, reject) => {
    const payload = options.body ? JSON.stringify(options.body) : undefined;
    const req = https.request(url, {
      method, ca: options.ca, rejectUnauthorized: true, timeout: 3000,
      headers: {
        ...(options.authorization ? { authorization: options.authorization } : {}),
        ...(options.token ? { authorization: `Bearer ${options.token}` } : {}),
        ...(payload ? { 'content-type': 'application/json' } : {}),
      },
    }, res => {
      let text = '';
      res.setEncoding('utf8');
      res.on('data', chunk => { text += chunk; });
      res.on('end', () => resolve({ status: res.statusCode ?? 0, headers: res.headers, body: res.headers['content-type']?.startsWith('application/json') ? JSON.parse(text) : null, text }));
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.end(payload);
  });
}
