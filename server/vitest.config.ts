import { cloudflareTest } from '@cloudflare/vitest-plugin';
import { defineConfig } from 'vitest/config';

// These drive a served instance from Node. Every other test runs in Workers' own runtime.
const served = ['test/served.test.ts', 'test/lost-join-proxy.test.ts'];

export default defineConfig({
  test: {
    projects: [
      {
        plugins: [cloudflareTest({ wrangler: { configPath: './wrangler.jsonc' }, miniflare: { bindings: { GOOGLE_CLIENT_ID: 'test-client-id' } } })],
        test: { name: 'workers', include: ['test/*.test.ts'], exclude: served },
      },
      { test: { name: 'served', include: served } },
    ],
  },
});
