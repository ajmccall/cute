import { cloudflareTest } from '@cloudflare/vitest-plugin';
import { defineConfig } from 'vitest/config';

// These run in Node: two drive a served instance, and one runs the deploy command. Every other test runs in Workers' own runtime.
const node = ['test/served.test.ts', 'test/lost-join-proxy.test.ts', 'test/deploy.test.ts'];

export default defineConfig({
  test: {
    projects: [
      {
        plugins: [cloudflareTest({ wrangler: { configPath: './wrangler.jsonc' }, miniflare: { bindings: { GOOGLE_CLIENT_ID: 'test-client-id' } } })],
        test: { name: 'workers', include: ['test/*.test.ts'], exclude: node },
      },
      { test: { name: 'node', include: node, testTimeout: 30_000 } },
    ],
  },
});
