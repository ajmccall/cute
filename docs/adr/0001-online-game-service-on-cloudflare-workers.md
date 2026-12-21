# The online game service runs on Cloudflare Workers with one Durable Object

The online game service is to run on Cloudflare Workers, with all its data in one SQLite-backed Durable Object, instead of as a Node process with Fastify and a SQLite file. Alasdair chose it in [Choose Railway Hobby or Cloudflare Workers for the online game service](https://github.com/ajmccall/cute/issues/218). The free plan costs nothing and has a hard limit, and he wants to learn Cloudflare. The simpler path, Railway Hobby, would have run the service unchanged for about £4 a month.

## Considered Options

- **Railway Hobby:** about £4 a month at a fixed price, with a hard spending cap. It runs the service as it is, with plain HTTP behind Railway's TLS, and `alasdair.md`'s DNS stays at the registrar. Turned down because it costs money and teaches nothing new.
- **Fly.io, Northflank and Firebase's pay-as-you-go plan:** none of them has a hard spending cap.
- **Firebase's free Spark plan:** runs no server code, so the service's referee role would move into both apps.
- **Google Cloud Run with Turso:** Cloud Run's spending cap doesn't act at once, and the store would need an async rewrite across two providers.

## Consequences

- **Node and Fastify go.** Workers forbid the runtime code generation that Fastify's validation and serialization depend on. The routes move to a Worker, and the request checks are rewritten without that code generation.
- **One runtime.** The Node version is not kept alongside. Local instances run under `wrangler dev`, and the tests run in Workers' own runtime.
- **DNS moves to Cloudflare.** `alasdair.md`'s nameservers move to Cloudflare, because a Workers custom domain on the free plan needs the whole zone. Its GitHub Pages records stay "DNS only", so GitHub keeps issuing their certificates.
- **The free plan stops service, it never bills.** Over 100,000 requests in a day, the service stops until midnight UTC. Data may be stored outside the EU if EU storage is not free.
