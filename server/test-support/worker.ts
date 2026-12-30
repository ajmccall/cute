import { DurableObject } from 'cloudflare:workers';
import { createGoogleVerifier } from '../src/google.js';
import { createService, type Service } from '../src/service.js';

// Test only: the same service, with two settings that the deployed entry, src/worker.ts, doesn't have.
type TestEnv = Env & {
  // The public key, as a JWK, that ID tokens are checked with. Without it, Google's own keys are used.
  TEST_GOOGLE_KEY?: string;
  // The length of each Player's Clock in a new game. Without it, 10 minutes.
  CLOCK_SECONDS?: string;
};

export { default } from '../src/worker.js';

export class OnlineGame extends DurableObject<TestEnv> {
  private readonly service: Service;
  constructor(ctx: DurableObjectState, env: TestEnv) {
    super(ctx, env);
    const { TEST_GOOGLE_KEY: key, CLOCK_SECONDS: seconds } = env;
    if (seconds !== undefined && !/^[1-9]\d*$/.test(seconds)) throw new Error('CLOCK_SECONDS must be a whole number of seconds');
    this.service = createService({
      storage: ctx.storage, dashboard: env.DASHBOARD, adminPassword: env.ADMIN_PASSWORD,
      google: createGoogleVerifier({ audience: env.GOOGLE_CLIENT_ID, ...(key && { fetchKeys: async () => ({ keys: [JSON.parse(key)] }) }) }),
      ...(seconds && { clockMs: Number(seconds) * 1000 }),
    });
  }
  fetch(request: Request) { return this.service(request); }
}
