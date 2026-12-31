// What wrangler.jsonc binds, and the two values that are given when the service starts.
interface Env {
  SERVICE: DurableObjectNamespace<import('./worker.js').OnlineGame>;
  DASHBOARD: Fetcher;
  // The Google web OAuth client ID: the audience of the ID tokens both apps send.
  GOOGLE_CLIENT_ID: string;
  // The dashboard's password. Without it there is no dashboard.
  ADMIN_PASSWORD?: string;
}
declare namespace Cloudflare {
  interface Env extends globalThis.Env {}
  interface GlobalProps { mainModule: typeof import('./worker.js') }
}
