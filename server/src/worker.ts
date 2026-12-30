import { DurableObject } from 'cloudflare:workers';
import { createGoogleVerifier } from './google.js';
import { createService, type Service } from './service.js';

// Raise it when a build stores data differently: the name picks the object, so the new version starts on an empty one
// and never meets the old one's data.
const storedDataVersion = 10;

export default {
  fetch: (request, env) => env.SERVICE.getByName(`storage-v${storedDataVersion}`, { locationHint: 'weur' }).fetch(request),
} satisfies ExportedHandler<Env>;

export class OnlineGame extends DurableObject<Env> {
  private readonly service: Service;
  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.service = createService({
      storage: ctx.storage, dashboard: env.DASHBOARD, adminPassword: env.ADMIN_PASSWORD,
      google: createGoogleVerifier({ audience: env.GOOGLE_CLIENT_ID }),
    });
  }
  fetch(request: Request) { return this.service(request); }
}
