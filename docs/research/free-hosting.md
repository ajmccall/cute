# Free and cheap hosts for the online game service

Research for [#217](https://github.com/ajmccall/cute/issues/217), part of the map
[#216 Host the online game service on a public address](https://github.com/ajmccall/cute/issues/216).
The question is which hosts could run the service for a small private playtest for
free, or for at most about £5 a month, and what each would require of the service
and of a deploy.

Everything here was read on 2026-12-21 from each provider's own pricing, docs and
changelog pages. Each claim links its source. Free terms change often, and several
changed in the last few months (Fly.io's Free plan on 2026-11-23, Google's Cloud
Run spend caps on 2026-10-12, Hetzner's prices in 2026, Oracle's Ampere allowance).
Claims I could not confirm from a primary source are marked "Unconfirmed:". Some
providers' pages refused automated reads (oracle.com and scaleway.com returned
HTTP 403); claims resting on them say so. Nothing was signed up for or created.

The service, as of `7cbbdcf`: one Node 24.15+ process (Fastify 5, TypeScript via
`tsx`, chess.js), the bundled `node:sqlite` `DatabaseSync` driver over one SQLite
file in WAL mode, serving HTTPS itself today. Two to six phones poll every two
seconds while a game is open, about 3,600 small JSON requests an hour per game,
for a few hours a day. No background timer.

## Summary

- **Fly.io is the best fit.** Its Free plan (new accounts since 2026-11-23) gives
  $5 of usage a month once a card is on file. One `shared-cpu-1x` Machine in
  London (`lhr`) plus a 1 GB volume is about $2.70 a month at 256 MB, or about
  $4.35 at 512 MB, so it bills $0. The service runs as it is in a `node:24`
  container with its SQLite file on the volume. Fly terminates TLS and issues a
  Let's Encrypt certificate for a CNAME'd subdomain. Deploys are `fly deploy`,
  locally or from GitHub Actions with a long-lived deploy token: Fly has no
  keyless sign-in for CI.
- **The biggest caveat with Fly.io is that it has no hard spending cap.** Alerts
  only, and if a month's usage passes $5 the whole month is billed from the first
  cent. At our load that would still be a few dollars, inside the £5 ceiling.
- **Northflank is the free EU alternative.** Its Sandbox gives up to $20 a month of
  resources, always on, with volumes and custom domains, in the Netherlands or
  Frankfurt (no UK). A card is required. Its limits and over-allowance behaviour
  are less documented, and keyless GitHub sign-in arrived on 2026-12-15 but is
  unconfirmed on the free plan.
- **Railway Hobby is the paid fallback**: $5 a month flat (about £4), Amsterdam,
  and the only host here with a real hard spending cap. Railway's Free plan can't
  put a custom domain on a container service.
- **Cloudflare Workers with one SQLite-backed Durable Object is the best free
  option if the architecture changes.** Free with a hard cap, and its synchronous
  SQL API keeps `store.ts`'s SQL and transactions almost as they are. But Fastify
  has to become a fetch handler, and a custom subdomain on the Free plan means
  moving `alasdair.md`'s DNS to Cloudflare (or using a `workers.dev` address).
- **VMs are either not free or not safe.** Oracle Always Free is free, in the
  UK/EU and hard-capped, but this service meets Oracle's published idle-reclamation
  test. Google's e2-micro is US-only and its in-use IPv4 costs about $3.65 a
  month. Paid EU VMs (OVH about £4, Hetzner now about £5.50-6 with VAT) work, but
  every VM adds OS updates, a systemd unit, Caddy and our own backups.
- **Ruled out:** Render (free has no disk; paid is $7.25), Koyeb (no volumes on
  free; volumes are a preview "only suitable for testing"), Cloud Run with SQLite
  on its filesystem or a Cloud Storage FUSE volume (lost on stop; no file
  locking), Deno Deploy ("will be sunset in April 2027").

## Ranked recommendation

Against the settled constraints: simplicity first, free first, UK/EU preferred
(US acceptable if free), at most about £5 a month.

1. **Fly.io, Free plan, London (`lhr`).** £0 at our load. It keeps the service as
   it is (Node + one SQLite file), needs only the changes every container host
   needs (below), and has the fewest moving parts: one account, one CLI, one
   `fly.toml`, a CNAME and a certificate. Use a 512 MB Machine unless 256 MB is
   shown to be enough (`tsx` compiles at start-up). Set a spend alert at $5. A
   long-lived deploy token as a GitHub secret is the one place it misses the
   map's keyless preference.
2. **Northflank Sandbox, Netherlands or Frankfurt.** Same shape and same service
   changes, free, EU, always on. Second because its free-plan limits are partly
   undocumented, it has no UK region, and the very small default compute (0.1-0.2
   vCPU) may make start-up slow. If its new keyless GitHub sign-in works on
   Sandbox, it beats Fly on that point.
3. **Railway Hobby, Amsterdam.** About £4 a month flat, inside budget, with a hard
   cap. Choose it if a hard cap matters more than being free.
4. **Cloudflare Workers + one SQLite Durable Object.** Free with a hard cap, but a
   runtime port of `server.ts` from Fastify and a DNS move to Cloudflare. Choose it
   only if the product owner wants zero cost with a hard cap more than he wants to
   keep the service and the DNS as they are.
5. **Everything else** (Cloud Run with Firestore or Turso, any VM) costs a storage
   rewrite or ongoing server upkeep for no gain over the options above.

**Would rule a candidate out:** no persistent disk on the free terms (Render,
Koyeb, Cloud Run alone); no custom domain on the free terms (Railway Free,
Cloudflare Free unless DNS moves); a free resource that is reclaimed when idle
(Oracle); a platform being shut down (Deno Deploy).

## Comparison

| Candidate | Cost at our load | First limit to bind | Hard cap? | UK/EU on these terms | Service change | Custom subdomain, DNS at registrar | Deploy sign-in |
|---|---|---|---|---|---|---|---|
| Fly.io Free (`lhr`) | $0 (~$2.70-4.35 of a $5 allowance) | The $5 allowance | No, alerts only | London | Container changes only | Yes, CNAME + managed Let's Encrypt | Long-lived token |
| Northflank Sandbox | $0 (~$3-6 of a $20 allowance) | The $20 allowance | Unconfirmed | Netherlands, Frankfurt | Container changes only | Yes, TXT + CNAME, managed cert | Token; keyless new, unconfirmed on Sandbox |
| Railway Hobby | $5/month flat | The subscription | Yes | Amsterdam | Container changes only | Yes, CNAME + TXT | Long-lived token |
| Railway Free | $0 | No custom domain for containers | Stops at $5 | No region choice | n/a | **No** | n/a |
| Render | $7.25/month (free has no disk) | Price | No | Frankfurt | Container changes only | Yes | Deploy-hook URL |
| Koyeb | Unknown; volumes may need $29 Pro | No volume on free | No | Frankfurt | n/a | Yes | Unconfirmed |
| Workers + Durable Object | $0 | 5M rows read/day (needs an index), then 100k requests/day | Yes | EU jurisdiction, unconfirmed on Free | Runtime port; `store.ts` near-mechanical | Only if DNS moves to Cloudflare | Long-lived token |
| Workers + D1 | $0 | 5M rows read/day | Yes | EU jurisdiction, unconfirmed on Free | Runtime port + async, batch-only rewrite | Only if DNS moves to Cloudflare | Long-lived token |
| Cloud Run + Firestore | ~$0 (pennies of egress and reads) | Firestore 50k reads/day (~1.5 games/day) | Cloud Run yes, Firestore no | europe-west1 (Tier 1) | Rewrite of `store.ts` | Preview domain mapping or Firebase Hosting | Keyless (WIF) |
| Cloud Run + Turso | ~$0 | Turso 500M rows read/month | Turso yes | Dublin, Frankfurt | Async rewrite of `store.ts` | As above | Keyless for Google, Turso token |
| Oracle Always Free VM | $0 | Idle reclamation | Yes, unless upgraded | Probably London (unconfirmed) | None + Caddy, systemd | Yes, Caddy | SSH key |
| GCP e2-micro VM | ~$3.65/month (IPv4) | IPv4 charge, then 1 GB egress | No for Compute Engine | **US only** | None + Caddy, systemd | Yes, Caddy | Keyless (WIF) + `gcloud compute ssh` |
| OVH VPS-1 | £3.97/month incl. VAT | Price | Fixed price | UK site unconfirmed | None + Caddy, systemd | Yes, Caddy | SSH key |
| Hetzner CPX02/CX23 | €5.49-5.99 excl. VAT | Price | Fixed price | Germany, Finland | None + Caddy, systemd | Yes, Caddy | SSH key |

## What any choice asks of the service

Container and serverless hosts all terminate TLS themselves, so on any of them the
service needs:

- **Plain HTTP** behind the platform's TLS. `createServer` in `server.ts` already
  starts without `https` when given no certificate, but `cli.ts serve` requires
  `--key` and `--cert`, so the CLI needs a small change. It listens on `0.0.0.0`
  and the port the platform gives (`$PORT` or a fixed internal port).
- **A Dockerfile** on `node:24` (Fly, Northflank, Koyeb) or a Node version pin for a
  buildpack (Railway, Render). Render's default Node is 24.24.0.
- **The database path** on the volume's mount point, for example `/data/match-v5.sqlite`.
- **The operator dashboard** listens on `127.0.0.1` on a second port. On Fly it
  could stay as it is and be reached with `fly proxy`; unconfirmed, not checked
  here. Serverless hosts expose one port, so there it would become a protected
  path on the main listener.

Every host with a volume runs one instance and has a few seconds of downtime on
each deploy, which a manual-deploy playtest can accept.

A VM needs none of these, but adds its own upkeep (see Shape 1).

### A side finding about the store

Every poll runs `expire()` inside a write transaction, and its two `UPDATE`s filter
`matchmaking` on `reason` and `deadline`, which have no index. Matches are flagged
`removed` but never deleted, so each poll scans the whole `matchmaking` table
twice. This costs nothing on a VM or container host. On hosts that bill scanned
rows (D1, Durable Objects, Turso) it is the first limit to bind: at 100 matches of
history, a busy day reads about 6.6M rows against a 5M daily free limit. An index
on `matchmaking(reason, deadline)` brings that under 0.4M. It matters only if the
choice is serverless.

## Shape 1: an always-on VM

The service runs unchanged on a small Linux VM: Node 24 under a systemd unit, the SQLite file on the VM's disk, and Caddy in front on ports 80/443 getting a Let's Encrypt certificate for `cute.<owner's domain>`.

All sources below were read on 2026-12-21. Pages that failed to load are named as such, and claims that rest on them are marked "Unconfirmed:".

### Load assumed for every candidate

- About 3,600 requests/hour per open game. Each response is 1-2 KB of JSON plus HTTP headers and TLS framing, so call it about 2 KB on the wire. That is about 7 MB/hour per game.
- One game for 3 hours a day for 30 days comes to about 90 hours, or about 0.65 GB/month of egress. Two games at once would be about 1.3 GB/month. Ingress (requests, OS updates, deploy uploads) is not billed by any candidate here.
- CPU and memory are negligible: a Node process plus Caddy fits in 1 GB of RAM.

### Common to every VM (applies to all candidates below)

- **Node 24.15+ and `node:sqlite`.** Yes. Official Linux tarballs exist for x64 and arm64 (`node-v24.24.0-linux-x64.tar.xz`, `node-v24.24.0-linux-arm64.tar.xz`) ([nodejs.org/dist/latest-v24.x](https://nodejs.org/dist/latest-v24.x/), read 2026-12-21). Node 24 is still LTS, though 26.x is now the "Latest LTS" ([nodejs.org/en/download](https://nodejs.org/en/download), read 2026-12-21). `node:sqlite` needs no flag in 24.x and became "Release candidate" (stability 1.2) in v24.15.0 ([Node 24 sqlite docs](https://nodejs.org/docs/latest-v24.x/api/sqlite.html), read 2026-12-21). NodeSource's apt repo lists Node 24 for Debian 10-12 and Ubuntu 20.04-24.04 on amd64 and arm64, but its README is stale and still calls 24 "Current" ([NodeSource DEV_README](https://raw.githubusercontent.com/nodesource/distributions/master/DEV_README.md), read 2026-12-21). The official tarball is the simpler route.
- **SQLite persistence.** Yes. The file sits on the VM's boot disk and survives restarts and redeploys, provided a deploy replaces code only and leaves the data directory alone. The caveat is that nothing backs it up unless we add a cron copy or the provider's disk snapshots.
- **TLS.** Caddy needs the domain's A/AAAA records pointing at the server, ports 80 and 443 open, and a writable, persistent data directory. It uses Let's Encrypt with ZeroSSL as fallback and renews in the background ([Caddy automatic HTTPS](https://caddyserver.com/docs/automatic-https), read 2026-12-21). The registrar needs only an A record for the VM's IPv4, plus an AAAA record if the VM has IPv6.
- **IPv6-only.** Going IPv6-only saves the IPv4 charge where there is one, but phones on IPv4-only Wi-Fi or mobile networks could not reach the service. It isn't viable for a playtest across arbitrary networks unless a proxy that has IPv4 sits in front. The proxy needed is out of scope here.
- **Maintenance burden.** We would own the following, and it is the main cost of this shape:
  - Choosing an OS image and turning on unattended security upgrades, which still occasionally need a reboot.
  - A systemd unit for the service, with restart on failure.
  - Installing Caddy and writing a two-line Caddyfile.
  - A host firewall or the provider's firewall rules (22, 80, 443).
  - SSH key hygiene.
  - Upgrading Node by hand when 24.x needs a patch.
  - Our own backups of the SQLite file.

  None of it is hard. All of it is ours to remember, and a VM left untouched for months drifts. In practice this is roughly a one-hour setup script, then a few minutes a month.
- **Deploy.** For every candidate other than GCP, the deploy is SSH/rsync with a long-lived SSH private key, either stored as a GitHub Actions secret or kept on the Mac for a local script. Of the candidates here, only GCP offers a documented keyless OIDC path that ends in SSH access to the VM.

### Google Cloud Free Tier e2-micro

| Field | Finding |
|---|---|
| Free allowance | One non-preemptible e2-micro per month, counted by hours across all your e2-micros. It is free only in us-west1 (Oregon), us-central1 (Iowa) and us-east1 (South Carolina). The allowance also includes 30 GB-months of standard persistent disk and 1 GB/month of outbound data transfer from North America (excluding China and Australia). Google can change the terms with 30 days' notice. Sources: [free-cloud-features](https://docs.cloud.google.com/free/docs/free-cloud-features) and [gcp-free-tier](https://docs.cloud.google.com/free/docs/gcp-free-tier), both read 2026-12-21. Your belief is confirmed: US regions only. |
| Machine | 2 shared vCPUs at 12.5% each (25% total), bursting to 100% for short periods, with 1 GB of memory ([general-purpose machines](https://docs.cloud.google.com/compute/docs/general-purpose-machines), read 2026-12-21). That is ample for this service. |
| External IPv4 | **Not covered by the free tier, as far as primary sources show.** In-use static or ephemeral IPv4 on a standard VM costs $0.005/hour, about $3.65/month. The IP free tier is "limited to one hour per month per account" ([network pricing](https://cloud.google.com/vpc/network-pricing) and [VPC pricing](https://cloud.google.com/vpc/pricing), both read 2026-12-21). The Free Tier pages say nothing about external IPs. External IPv6 on a VM is free (VPC pricing). Unconfirmed: whether Google waives the IPv4 charge in practice for a free-tier e2-micro. I found no primary source saying it does. |
| Cost at our load | About $3.65/month (roughly £2.75) for the IPv4, the binding cost. Egress comes next: one game at 3 h/day uses about 0.65 GB of the 1 GB free; above 1 GiB, Premium Tier to North America is $0.12/GiB ([network pricing](https://cloud.google.com/vpc/network-pricing), read 2026-12-21), so a heavy month costs cents. The disk is free if it is a standard persistent disk of 30 GB or less. Unconfirmed: whether the console's default boot disk type is "balanced", which the free tier would not cover; choose "standard" explicitly. Unconfirmed: whether UK VAT is added. |
| Spending cap / alert | Budgets are alerts only and "[don't] automatically cap" spending. The new spend-cap budgets cover only the Gemini API, Vertex/Agent Platform, Cloud Run and Cloud Run functions, not Compute Engine. A cap can be built by hand by disabling billing from a Pub/Sub budget notification. Sources: [budgets](https://docs.cloud.google.com/billing/docs/how-to/budgets) and [spend caps](https://docs.cloud.google.com/billing/docs/how-to/budgets-spend-caps), both read 2026-12-21. |
| UK/EU on free terms | No. The free terms apply in US regions only. Latency from the UK to us-east1 is fine for 2-second polling. |
| Persistence | Yes, on the persistent boot disk. |
| Deploy | Keyless OIDC is supported. The [google-github-actions/auth](https://github.com/google-github-actions/auth) action (v3) supports direct Workload Identity Federation or service-account impersonation, and needs `id-token: write` (read 2026-12-21). GitHub's guide requires an attribute condition restricting the pool to the repo ([GitHub OIDC for GCP](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-google-cloud-platform), read 2026-12-21). `gcloud compute ssh`/`scp` manage the SSH keys themselves and work with OS Login. They need `roles/compute.osLogin` or `osAdminLogin`, `roles/iam.serviceAccountUser` if the VM has a service account, and a firewall rule for port 22 ([standard SSH](https://docs.cloud.google.com/compute/docs/connect/standard-ssh) and [OS Login setup](https://docs.cloud.google.com/compute/docs/oslogin/set-up-oslogin), both read 2026-12-21). Unconfirmed: the OS Login page does not say explicitly that a federated principal from GitHub can `gcloud compute ssh`; it only notes that federated users must sign in to gcloud first. Impersonating a service account is the safer bet. The local route is `gcloud compute scp` plus `gcloud compute ssh` to restart the unit. |
| Account friction | A billing account is required even for the Free Tier, and the Free Trial needs a card. When the 90-day, $300 trial ends without an upgrade, the trial billing account closes and its resources stop ([free-cloud-features](https://docs.cloud.google.com/free/docs/free-cloud-features), read 2026-12-21). To keep the VM you must upgrade to a full billing account, which has no cap. The IPv4 charge has applied since 2024 (not re-verified here). |

**Rules out / caveats:** Not actually free: the IPv4 costs about $3.65/month, and the only way around it is IPv6-only, which breaks phones on IPv4-only networks. US only. There is no hard cap on Compute Engine. In its favour, it has the cleanest keyless deploy of any VM option, and nothing is reclaimed for being idle.

### Oracle Cloud Always Free

| Field | Finding |
|---|---|
| Free allowance | Two VM.Standard.E2.1.Micro (AMD) instances, each with one VNIC, one public IP and up to 50 Mbps. On Ampere A1, the first 1,500 OCPU-hours and 9,000 GB-hours per month are free, "equivalent to 2 OCPUs and 12 GB of memory" for Always Free tenancies. Also free: 200 GB of block storage in total (boot volumes default to 50 GB), five volume backups, 10 TB/month outbound and one 10 Mbps Flexible Load Balancer ([Always Free Resources](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm), read 2026-12-21). Unconfirmed: the A1 figure is half the familiar 4 OCPU / 24 GB. Oracle forum threads report a cut announced around July 2026 and say paid tenancies keep 3,000/18,000. I could not load the official notice or price list (oracle.com returned HTTP 403). Unconfirmed: the Micro shape's OCPU and memory, which the docs page I read does not state. |
| Cost at our load | £0. Nothing binds: 10 TB egress dwarfs 1 GB, and the public IPv4 is included with the instance. |
| Spending cap / alert | In effect a hard cap. "Your credit card will not be charged unless you upgrade your account" ([Free Tier](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier.htm), read 2026-12-21). Budgets are "soft limits" with email alerts evaluated every 24 hours ([Budgets overview](https://docs.oracle.com/en-us/iaas/Content/Billing/Concepts/budgetsoverview.htm), read 2026-12-21). |
| UK/EU on free terms | Probably yes. Always Free compute must be created in the home region chosen at sign-up, and trial and free tenancies are limited to one subscribed region ([Free Tier](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier.htm) and [Regions](https://docs.oracle.com/en-us/iaas/Content/General/Concepts/regions.htm), both read 2026-12-21). UK South (London, uk-london-1, 3 ADs), UK West (Newport, uk-cardiff-1) and many EU regions exist, and the only A1 exclusion named is Chuncheon. Unconfirmed: Oracle's per-region "Always Free Cloud Services" table on oracle.com returned 403, so London and Newport are not confirmed. A1 "out of capacity" is a known, documented temporary condition; forum users report long shortages in Frankfurt, Ashburn and other regions, which is not primary evidence. |
| Idle reclamation | "Idle Always Free compute instances may be reclaimed by Oracle." An instance counts as idle if, over 7 days, CPU utilisation at the 95th percentile is below 20%, network utilisation is below 20%, and memory utilisation is below 20% (A1 only) ([Always Free Resources](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm), read 2026-12-21). **This service would meet all three.** It uses a few percent of CPU and well under 20% of the network allowance, and about 100-200 MB of a 12 GB A1 easily satisfies the memory test. The docs do not say what "reclaimed" means: stopped, or deleted. Users report that the instance is stopped and can be restarted, which is unconfirmed by a primary source. |
| Pay-As-You-Go upgrade | Upgrading keeps access to all resources, and PAYG has no commitment ([Free Tier](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier.htm), read 2026-12-21). Unconfirmed: whether PAYG exempts an instance from idle reclamation. No primary source I could read says so (the FAQ at oracle.com/cloud/free/faq returned 403). The risk is that PAYG removes the hard cap: anything provisioned beyond Always Free limits is billed, and budgets only send alerts. |
| Persistence | Yes, on the boot volume. If reclamation deletes the instance rather than stopping it, the data goes with it; that is unconfirmed. Keep an off-box backup. |
| Deploy | Use SSH with a key: a GitHub secret or a local script. OCI does have workload identity federation: JWT-to-UPST or JWT-to-RPST token exchange, with GitHub Actions named as an example workload ([Workload Identity Federation](https://docs.oracle.com/en-us/iaas//Content/Identity/api-getstarted/token_exchange_grant_type.htm), read 2026-12-21). But the documented JWT-to-UPST flow needs a confidential app whose client ID and secret call the token endpoint, so a long-lived secret remains ([JWT to UPST](https://docs.oracle.com/en-us/iaas/Content/Identity/api-getstarted/json_web_token_exchange.htm), read 2026-12-21). It would only get us to the OCI API anyway, not to SSH on the VM, so it buys nothing for a VM deploy. There is no official Oracle GitHub Action for it, only community ones. |
| Account friction | "Most users need a mobile phone number and a credit card to create an account" ([Free Tier](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier.htm), read 2026-12-21). The home region cannot be changed afterwards. If the tenancy holds more A1 than the Always Free amount when the 30-day trial ends, all A1 instances are disabled and then deleted after 30 days (same page). |

**Rules out / caveats:** It is the only genuinely free VM with a UK/EU region and a built-in hard cap, but this service is exactly the kind of instance the idle rule targets. Staying free means either accepting periodic reclamation or adding artificial load, which works against simplicity. A1 capacity may be unobtainable, and the A1 allowance appears to have been halved in 2026. Treat it as a gamble.

### Hetzner Cloud (EU)

| Field | Finding |
|---|---|
| Cheapest shapes (EUR/month excl. VAT, "Price incl. IPv4") | **CPX02** (new): 1 AMD vCPU, 1 GB, 20 GB NVMe, 20 TB traffic. €5.49 in HEL1, €6.49 in FSN1/NBG1 ([Regular Performance](https://www.hetzner.com/cloud/regular-performance/), read 2026-12-21). **CX23**: 2 vCPU, 4 GB, 40 GB, 20 TB, €5.99. **CAX11** (Arm): 2 vCPU, 4 GB, 40 GB, 20 TB, €6.49 ([Cost-Optimized](https://www.hetzner.com/cloud/cost-optimized/), read 2026-12-21). A Primary IPv4 is €0.50/month and IPv6 is free ([IPv4 pricing](https://docs.hetzner.com/general/infrastructure-and-availability/ipv4-pricing/) and [billing FAQ](https://docs.hetzner.com/cloud/billing/faq/), both read 2026-12-21). So an IPv6-only CPX02 in HEL1 would be about €4.99. |
| 2025/2026 changes | On 16 Oct 2025, CX23/33/43/53 and CPX12-62 were introduced, and CX22-52 and CPX11-51 could no longer be ordered in the EU from 1 Jan 2026 ([API changelog](https://docs.hetzner.cloud/changelog), read 2026-12-21). Price increases took effect on 1 Apr 2026 for new and existing products ([statement](https://www.hetzner.com/pressroom/statement-price-adjustment/), read 2026-12-21). A further adjustment for new orders and rescales took effect on 15 Jun 2026, citing hardware procurement costs ([standardisation](https://www.hetzner.com/pressroom/standardization-and-price-adjustment-of-our-server-products/), read 2026-12-21). On 10 Nov 2026, CPX and CCX became 15% cheaper in Helsinki for new orders ([Helsinki](https://www.hetzner.com/pressroom/price-reduction-cloud-servers-in-helsinki-now-15-percent-cheaper/), read 2026-12-21). None of the press releases give per-plan figures. |
| Availability | Every plan on both product pages showed "This product is currently unavailable. Please check back later." on 2026-12-21. A status incident restricting new cloud servers "for both new customers and some of our existing customers" ran from 26 Jun 2026 and is marked resolved on 27 Nov 2026 ([status incident](https://status.hetzner.com/incident/0a75c7ae-3377-41dc-aabe-601063724d24), read 2026-12-21). Unconfirmed: whether a new customer can create a server today. The pages may render availability client-side. |
| Cost at our load | €5.49-5.99/month excl. VAT. 20 TB of included traffic means traffic never binds. Unconfirmed: the VAT Hetzner charges a UK consumer. At 20% it would be about €6.59-7.19, roughly £5.50-6.00, just over the ~£5 ceiling. |
| Spending cap / alert | No hard cap. Cost alerts are "a convenience feature rather than a spending limit" ([billing FAQ](https://docs.hetzner.com/cloud/billing/faq/), read 2026-12-21). Each server's bill "will never exceed its monthly price cap", so with one server and 20 TB of traffic the bill is effectively bounded. |
| UK/EU | EU: Falkenstein and Nuremberg (Germany), Helsinki (Finland). No UK location. |
| Persistence | Yes, on local NVMe. Backups and snapshots are paid extras; prices were not checked. |
| Deploy | SSH key only: a GitHub secret or a local script. No OIDC. |
| Account friction | Sign-up needs an email, contact details and a billing address; a phone number is optional ([getting started](https://docs.hetzner.com/general/billing-and-account-management/account-getting-started/), read 2026-12-21). Hetzner runs a risk assessment and may ask for an ID document "in individual cases" via iDenfy, or a card prepayment instead ([fraud prevention FAQ](https://docs.hetzner.com/general/security-and-identify/fraud-prevention-faq/), read 2026-12-21; the privacy-policy detail is from search results only, Unconfirmed). Nothing is reclaimed for being idle. |

**Rules out / caveats:** It is no longer the cheap option. After the 2026 increases, the cheapest server with IPv4 is €5.49 excl. VAT, and with VAT that is likely above £5. On 2026-12-21 the product pages showed every plan as unavailable. It is simple and predictable otherwise.

### Other options (brief)

- **OVHcloud VPS-1**: 2 vCores, 4 GB RAM, 40 GB NVMe, unlimited traffic at 500 Mbps, weekly backup included. £3.31/month excl. VAT, £3.97 incl. VAT ([OVH VPS UK](https://www.ovhcloud.com/en-gb/vps/), read 2026-12-21). OVH has a London (Erith) region ([regions](https://www.ovhcloud.com/en-gb/about-us/global-infrastructure/regions/), from search results). Unconfirmed: whether VPS-1 can be ordered in London rather than France or Germany, whether one IPv4 is included (normally it is, but the page I read didn't say), and the commitment or setup terms. Deploy uses SSH keys, and OVH has no OIDC. **If the unconfirmed points check out, this is the cheapest UK/EU VM within budget, and it is better value than Hetzner.**
- **Scaleway Stardust (STARDUST1-S)**: 1 vCPU, 1 GB, listed at €0.0006/hour (about €0.43/month). A public IPv4 is extra at €0.004-0.005/hour (about €2.9-3.65/month), and storage is extra. The price rises to €0.000669/hour from 1 Jan 2027. Regions are Paris, Amsterdam and Warsaw. Unconfirmed: every Scaleway page returned HTTP 403, so these figures come only from search-result snippets of scaleway.com. The total is roughly €4-5/month excl. VAT, and Stardust has historically been often out of stock.
- **AWS**: new accounts since 15 Jul 2025 get up to $200 in credits. On the free plan, the account closes 6 months after opening or when the credits run out ([AWS Free Tier](https://aws.amazon.com/free/), read 2026-12-21; the date is from AWS pricing pages in search results). That makes it no long-term free host. Lightsail costs $5/month with a public IPv4 (512 MB, 2 vCPU, 20 GB, 1 TB transfer) or $3.50 IPv6-only ([Lightsail pricing](https://aws.amazon.com/lightsail/pricing/), read 2026-12-21). Unconfirmed: whether London and Frankfurt carry the same price, and any free-trial months. AWS supports GitHub OIDC; I did not verify it here. Lightsail SSH is key-based.
- **netcup**: not checked.

### Summary for shape 1

No VM option is both free and low-risk:

- **Oracle** is free, can be in the UK/EU and is hard-capped, but this service's low load meets the published idle-reclamation criteria.
- **Google's e2-micro** is reliable and has the cleanest keyless deploy (WIF plus `gcloud compute ssh`), but it is US-only and the in-use IPv4 costs about $3.65/month. Primary sources do not show the free tier covering it.
- **Paid EU VMs:**
  - OVH VPS-1 at £3.97/month incl. VAT looks best on price, if a London location and an included IPv4 are confirmed.
  - Hetzner now starts at €5.49 excl. VAT and showed as unavailable on 2026-12-21.

Every VM carries the same ongoing chores: OS updates, the systemd unit, Caddy and backups.

## Shape 2: a container host with a persistent volume

All prices are in USD as the providers publish them. GBP figures are rough conversions at about 0.75-0.80 GBP per USD; the exchange rate itself was not checked against a primary source. All sources were read on 2026-12-21.

Load assumed for the cost lines: one process, at most a few games a day, about 3,600 small JSON requests an hour per game, so well under 2 GB of egress a month. None of these providers charges per request, so the binding limit is always instance hours or RAM, never requests or egress.

### Fly.io

| Field | Finding |
|---|---|
| Free or cheapest terms | New accounts start on the Free plan (announced 2026-11-23). Without a card: a one-time $1 credit that expires after 7 days, and Machines are stopped after 5 minutes of continuous runtime. With a card: $5 of usage every month, covering Machines, volumes and data transfer. Free plan limits: 1 member, up to 3 Machines (no performance Machines), volumes up to 5 GB each. The old "bills under $5 waived" rule applies only to existing personal orgs on Developer; new orgs don't get it. |
| Cost at our load | `shared-cpu-1x` 256 MB in London (`lhr`) is $2.49 per 30 days always-on (Amsterdam `ams` $2.28, Frankfurt `fra` $2.53). A 1 GB volume is $0.15/month, with no regional markup. Egress is $0.02/GB in Europe, so about $0.04. The first 10 single-hostname certificates are free, and shared IPv4 is free. Total about $2.70/month always-on, inside the $5 allowance, so $0 billed. A 512 MB Machine works out at about $4.19 in `lhr` (Ashburn $3.69 x the 1.135 multiplier), still under $5. Auto-stop lowers this further: a stopped Machine pays only for rootfs at $0.15/GB-month. |
| Binding limit | The $5 allowance, set by RAM size and hours. If usage passes $5, the org moves to Developer automatically and the whole month is billed at standard rates from the first cent, not just the excess. At our load that would still be a few dollars. |
| Spending cap | No hard cap. Spend alerts email admins at 90% and 100% of a chosen amount, work on the Free plan, and "don't stop anything". Orgs created since 2026-12-09 can also be charged mid-month when usage reaches a threshold. |
| Region | All regions appear open on Free; the docs state no region restriction. London `lhr`, Amsterdam, Paris, Frankfurt and Stockholm are listed with prices. |
| Persistence | A volume is NVMe on the Machine's own host, attached to one Machine, and survives restarts and deploys. A single Machine with one volume has downtime on every deploy. Daily snapshots are kept 5 days by default (1-60 configurable), and the first 10 GB of snapshots are free. The volume isn't replicated, so a host drive failure loses data newer than the last snapshot. Auto-stop and auto-start are per app (`auto_stop_machines = "stop"` or `"suspend"`). The docs don't directly state that Machines with volumes can auto-stop. Unconfirmed: whether auto-stop and auto-start work with a volume-backed Machine (no restriction is documented). Cold start is "about 2 seconds or more" from stop, or "a few hundred milliseconds" from suspend. |
| Running the service | Any OCI image: a Dockerfile on `node:24` (or `fly launch`'s generated one) runs Node 24.15+ with `node:sqlite` unchanged. The app must listen on `0.0.0.0` (or `::`) on the internal port set in `fly.toml`. Fly's proxy terminates TLS and forwards plain HTTP. |
| TLS / custom domain | `fly certs add cute.example.com`, then CNAME the subdomain to the app's unique `.fly.dev` target. Certificates come from Let's Encrypt, validated by TLS-ALPN or HTTP-01. Issuance needs one of: an AAAA record reaching the app (an IPv6 address allocated to the app), an `_acme-challenge` CNAME, or a `_fly-ownership` TXT. No plan restriction is documented. |
| Deploy | Local `fly deploy`, or GitHub Actions with `superfly/flyctl-actions/setup-flyctl` and a long-lived deploy token (`fly tokens create deploy`) stored as the `FLY_API_TOKEN` secret. No documented GitHub OIDC (keyless) sign-in for deploys. Fly's own OIDC issues tokens to Machines, not to CI. |
| Account friction | A card is needed to get the $5 monthly allowance, and each card can back only one org's Free plan. The Free plan is new (Nov 2026), and Fly changed plans in Oct 2024 and again in late 2026, so terms move often. |

Sources (all read 2026-12-21):
- https://fly.io/pricing.md
- https://docs.fly.io/about/pricing
- https://docs.fly.io/about/free-trial (the Free plan doc)
- https://fly.io/changelog/introducing-the-free-plan/
- https://docs.fly.io/about/free-waiver
- https://docs.fly.io/about/billing
- https://docs.fly.io/about/cost-management
- https://docs.fly.io/volumes/overview
- https://docs.fly.io/launch/autostop-autostart
- https://docs.fly.io/networking/custom-domain.md
- https://docs.fly.io/launch/continuous-deployment-with-github-actions

Rules out / caveats: Nothing rules it out. Caveats: there's no hard spending cap; a card must be on file to get the allowance; deploys have brief downtime; the volume isn't replicated, so rely on the daily snapshots or a simple backup; and 256 MB may be tight for tsx, though 512 MB is still under $5.

### Railway

| Field | Finding |
|---|---|
| Free or cheapest terms | **Free plan:** $0, $5 of usage a month, no card. 1 project, 3 services, 0.5 GB RAM and 1 vCPU per service, 1 volume of 0.5 GB. Services sleep 5-10 minutes after their last outbound traffic. **Container services can't have a custom domain on Free.** No region choice on Free. When the $5 runs out, services stop until the next cycle. **Trial:** a one-time $5 grant for 30 days, with 1 custom domain and 500 MB volumes. **Hobby:** $5/month including $5 of usage, card required. 5 GB volumes, 2 custom domains. |
| Cost at our load | Memory $10/GB-month, CPU $20/vCPU-month (both billed per second), volume $0.15/GB-month, egress $0.05/GB. A Node process at about 150 MB always-on is about $1.50, plus low CPU (unconfirmed: actual average CPU), a $0.15 volume and about $0.10 of egress, so about $2 of usage. That is inside Hobby's included $5, so the total is $5/month (about GBP 4). |
| Binding limit | On Free: the custom-domain rule, not cost. On Hobby: the $5 subscription itself; usage stays under the included credit. |
| Spending cap | Yes, a hard limit. Railway emails at 75% and 90% and takes the workspace's workloads offline at 100%. A separate email-only alert is also available. Set either on the usage page or with `railway usage limit set`. |
| Region | Regions: EU West Metal (Amsterdam), US East (Virginia), US West (California), Southeast Asia (Singapore). Free has no region choice ("Railway picks the region for services without a volume"). The regions page doesn't say Hobby is restricted; unconfirmed that Hobby can choose Amsterdam, but no restriction is documented. No UK region. |
| Persistence | A volume persists across runs. "a small amount of downtime when re-deploying a service that has a volume attached". Replicas can't be used with volumes, and each service has one volume. Manual and automated backups are supported. Non-root images need `RAILWAY_RUN_UID=0` to write to the volume. Sleeping ("Serverless") wakes on inbound traffic, but the first request may return a 502. Unconfirmed: whether Serverless sleeping is offered on Hobby and works with volumes (the docs don't say). With 2-second polling the service wouldn't sleep during a game anyway. |
| Running the service | Railpack picks the Node version from `RAILPACK_NODE_VERSION`, `engines.node`, `.nvmrc` or `.node-version`, and defaults to `lts`. The page doesn't name 24 but supports maintained LTS versions, and 24 is still a maintained LTS line (26 is now the latest). A Dockerfile is also accepted. The app listens on `$PORT`. Unconfirmed from the fetched pages: host binding (use `0.0.0.0` or `::`). |
| TLS / custom domain | Add the CNAME and TXT records Railway shows. Free SSL is "automatically provisioned and renewed". The issuing CA isn't stated. Free: 0 custom domains for container services; Trial 1; Hobby 2. |
| Deploy | Local `railway up`, or GitHub Actions with the `ghcr.io/railwayapp/cli` image and a project token in the `RAILWAY_TOKEN` secret. No OIDC or keyless CI sign-in is documented: OIDC appears only for SSO and "Login with Railway". |
| Account friction | Free and Trial need no card; Hobby needs a card. Free-plan volume data is deleted 30 days after the plan expires; Hobby's 60 days after cancellation. Plans were restructured into Free/Trial/Hobby. Unconfirmed: the date of the latest change. |

Sources (all read 2026-12-21):
- https://railway.com/pricing
- https://docs.railway.com/reference/pricing/plans
- https://docs.railway.com/pricing/free-plan
- https://docs.railway.com/reference/volumes
- https://docs.railway.com/reference/regions
- https://docs.railway.com/reference/app-sleeping
- https://docs.railway.com/guides/public-networking
- https://railway.com/features/authentication-and-access
- https://railway.com/guides/github-actions (seen via search listing, not fetched in full)
- https://railpack.com/languages/node

Rules out / caveats: The Free plan is ruled out because container services can't take a custom domain, and the Trial lasts only 30 days. Hobby works for a flat $5/month (about GBP 4), with an EU region and a real hard cap, but it isn't free.

### Render

| Field | Finding |
|---|---|
| Free or cheapest terms | Free web service: $0, 512 MB. It spins down after 15 minutes without inbound traffic, takes "about one minute" to spin up, and gets 750 instance hours per workspace per month. **No persistent disks**, and the filesystem is ephemeral: changes are lost on redeploy, restart or spin-down. The cheapest paid web service is $7/month (512 MB, "less than 1 CPU"). Persistent disk is $0.25/GB-month and needs a paid instance. The Hobby workspace is $0 plus compute. |
| Cost at our load | $7 + $0.25 for 1 GB is $7.25/month (about GBP 5.50-5.80). Bandwidth: Hobby includes 5 GB, then $0.15/GB, so it's covered. |
| Binding limit | On Free, the lack of a disk (the SQLite file would be lost every spin-down). On paid, price, which is just over the GBP 5 ceiling. |
| Spending cap | No workspace-wide compute cap found. A spend limit exists only for build pipeline minutes. Free-tier usage emails warn as you approach limits. |
| Region | Oregon, Ohio, Virginia, Frankfurt, Singapore. Frankfurt is the EU option. Unconfirmed: whether Free is allowed in every region (not stated). |
| Persistence | A disk survives deploys and restarts, but only under its mount path. Single instance only, and a disk "prevents zero-downtime deploys". Automatic daily snapshots are kept 7 days. Paid instances don't spin down, so there is no cold start. |
| Running the service | Native Node runtime. The default is Node 24.24.0, set via `NODE_VERSION`, `.node-version`, `.nvmrc` or `engines`. No Dockerfile is needed, though Docker is supported. The app listens on `$PORT` over plain HTTP behind Render's TLS. |
| TLS / custom domain | Custom domains are supported on Free, and Hobby includes 2. Managed TLS. Unconfirmed: which CA issues the certificates (not on the pages read). |
| Deploy | A secret deploy-hook URL (`RENDER_DEPLOY_HOOK_URL`) that you curl from GitHub Actions, or auto-deploy on push. No OIDC is documented. |
| Account friction | A payment method is needed for paid instances. Free services can be suspended for the month if hours or bandwidth run out. |

Sources (all read 2026-12-21):
- https://render.com/pricing
- https://render.com/docs/free
- https://render.com/docs/disks
- https://render.com/docs/regions
- https://render.com/docs/node-version
- https://render.com/docs/deploy-hooks
- https://render.com/docs/build-pipeline (via search result summary)

Rules out / caveats: Free is ruled out because it has no disk and the SQLite file would be wiped. Paid works, in Frankfurt, but at $7.25/month it is just over the about-GBP-5 ceiling and has no spend cap. Choose it only if every other option fails.

### Koyeb

| Field | Finding |
|---|---|
| Free or cheapest terms | One free instance per organization: 512 MB, 0.1 vCPU, 2 GB SSD, Frankfurt or Washington DC only. It scales to zero after 1 hour without traffic. **Free instances "can't be used with Volumes".** Volumes attach only to standard and GPU instances, not `eco-*` or `free`. The cheapest standard instance is nano, 0.25 vCPU and 256 MB, at $2.68/month. Plans: Starter (pay-as-you-go, no base fee), Pro $29/month (includes $10 compute). The pricing page lists "NVMe Volumes and Snapshots" under Pro. Unconfirmed: whether Starter can use volumes, and the per-GB volume price (neither is published on the pages read). |
| Cost at our load | If Starter can use volumes: about $2.68 plus an unknown volume price. If volumes need Pro: $29+/month. |
| Spending cap | No spending limits: "We are working on a spending limits feature". Billing alerts exist, with a $5 minimum threshold. |
| Region | Frankfurt and Paris among core regions. Volumes only in Washington DC and Frankfurt. |
| Persistence | Volumes are in **public preview, "currently only suitable for testing"**. 1-10 GB, scale of one only, and possible downtime on redeploy. Scale-to-zero with a volume isn't documented. |
| Running the service | A Dockerfile or buildpack. Unconfirmed: Node 24 in the buildpack (not checked). Listen on `$PORT`. |
| TLS / custom domain | Ten custom domains free, then $0.20/month each. Unconfirmed: the CA, and whether the free instance can use them. |
| Deploy | Unconfirmed: CI auth. Not checked on primary pages; believed to be API token only. |
| Account friction | A card is required, with a $29 pre-authorization hold. The company announced it is joining Mistral AI (blog, 2026-02-17), which is a direction risk for a hobby tier. |

Sources (all read 2026-12-21):
- https://www.koyeb.com/pricing
- https://www.koyeb.com/docs/reference/instances
- https://www.koyeb.com/docs/reference/volumes
- https://www.koyeb.com/docs/faqs/pricing
- https://www.koyeb.com/docs/reference/organizations
- https://www.koyeb.com/docs/reference/regions
- https://www.koyeb.com/blog

Rules out / caveats: Ruled out. The free instance can't have a volume, volumes are a preview "only suitable for testing", and the volume price and plan eligibility aren't published.

### Northflank

| Field | Finding |
|---|---|
| Free or cheapest terms | The Sandbox (free) plan gives "Up to $20 a month of free resources on Northflank Cloud, across 2 services, 2 jobs, and 1 database". It is "Always on, no sleeping", and **a valid payment method is required**. Volumes and custom domains are listed as included on every plan, Sandbox included. Smallest compute plans, from Northflank's public plans API: `nf-compute-10` (0.1 vCPU, 256 MB) $2.70/month, `nf-compute-20` (0.2 vCPU, 512 MB) $5.40/month. Persistent disk is $0.11657/GiB-month. Egress is $0.06/GB. |
| Cost at our load | `nf-compute-20` + 1 GiB disk is about $5.52/month, or `nf-compute-10` + 1 GiB about $2.82, both inside the $20 free allowance, so $0. Unconfirmed: whether a Sandbox volume has a minimum size (only multi-RW volumes are documented at 5 GB minimum). |
| Binding limit | The $20/month resource allowance (far above our need). Unconfirmed: what happens above $20 (billing vs stopping is not stated). |
| Spending cap | None found on the pricing page. Unconfirmed: whether billing alerts or caps exist. |
| Region | Project region is chosen at creation and can't be changed. Europe West, Europe West Frankfurt, Europe West Netherlands and Europe West Zurich are offered. No UK region for general compute (London is mentioned only for new GPU capacity). The docs state no Sandbox region restriction. Unconfirmed: that every region is open to Sandbox. |
| Persistence | Volumes "persist data across restarts". A single read/write volume limits the service to 1 instance. "During restarts, the running container will always be terminated before the new one starts", so there is brief downtime on deploy. No scale-to-zero; the service is always on, so there is no cold start. |
| Running the service | Builds from a Dockerfile or buildpack, or deploys an image. A Dockerfile on `node:24` is the simple route. Unconfirmed: buildpack Node 24 selection (not checked). Listen on the configured port over plain HTTP. |
| TLS / custom domain | Verify the domain by TXT, then CNAME the subdomain. Certificates are generated automatically. Unconfirmed: the CA (not named on the page read). Custom domains are included on all plans. |
| Deploy | The GitHub Action `northflank/deploy-to-northflank@v1` with a long-lived `NORTHFLANK_API_KEY` secret, or the CLI (`nf login --token`). The November-December 2026 changelog (dated 2026-12-15) adds Workload Identity Federation, short-lived API tokens issued inside GitHub Actions, i.e. keyless OIDC. Unconfirmed: whether it is available on Sandbox, and the exact setup steps (the GitHub Actions doc page doesn't mention it yet). Builds can also run on Northflank from a linked GitHub repo. |
| Account friction | Card required. Sandbox has 2 projects, 2 services and 1 database. Free projects have "separate limits" that aren't listed. |

Sources (all read 2026-12-21):
- https://northflank.com/pricing
- https://api.northflank.com/v1/plans (public plans list, no account)
- https://northflank.com/docs/v1/application/billing/resource-plans-and-quotas
- https://northflank.com/docs/v1/application/databases-and-persistence/add-a-volume
- https://northflank.com/docs/v1/application/getting-started/create-a-project
- https://northflank.com/cloud/northflank
- https://northflank.com/docs/v1/application/domains/add-a-domain-to-your-account
- https://northflank.com/docs/v1/application/infrastructure-as-code/use-github-actions-with-northflank
- https://northflank.com/changelog/november-and-december-2026

Rules out / caveats: Nothing rules it out. It is free, always on, in the EU (Netherlands or Frankfurt), with a volume and custom domain, and possibly keyless OIDC deploys. Caveats: a card is required; there is no documented spend cap and no documented behaviour above $20; the Sandbox's own limits are only partly documented; and 0.1-0.2 vCPU may make tsx start-up slow.

### Brief extra: Sliplane

EU-based (Germany) container host. The cheapest App Runtime plan is EUR 9 (1 vCPU, 1 GB, 20 GB NVMe with daily volume backups). The only free option is a demo server deleted after 48 hours without a payment method. Unconfirmed: custom domains (only "Free SSL certificates" is stated). Source: https://sliplane.io/pricing (read 2026-12-21). Ruled out on price.

### Shape 2 summary

- **Free and workable:** Fly.io (Free plan with a card, London `lhr`, about $2.70/month inside the $5 allowance) and Northflank (Sandbox with a card, Netherlands or Frankfurt, about $3-6/month inside the $20 allowance).
- **Paid but simple:** Railway Hobby, $5/month flat, Amsterdam, with a real hard spending cap.
- **Ruled out:** Render free (no disk; paid is $7.25, over budget), Koyeb (no volumes on free, volumes in preview), Railway Free (no custom domain on container services).
- None of the five caps spend hard on a free tier. Only Railway (Hobby) has a hard cap.
- Every option with a volume runs a single instance and has a few seconds of downtime per deploy, which is acceptable for a manual-deploy playtest.

## Shape 3: a serverless runtime with a hosted or built-in database

All sources below were read on 2026-12-21. Claims I could not confirm from a primary source are marked "Unconfirmed:".

### Load model used for the arithmetic

- One game: 2 phones polling every 2 s = 3,600 requests/hour. At 3 hours a day that is 10,800 requests/day, about 324,000/month.
- Busy day: 6 phones = 3 games at once, 10,800 requests/hour, 32,400 requests/day, about 972,000/month.
- Moves are writes; a game has at most a few hundred. Writes are never the binding limit below.
- Rows scanned per poll, measured from the current code (`server/src/store.ts` at `7cbbdcf`): `lookup()` runs in a `BEGIN IMMEDIATE` transaction and calls `expire()`, whose two `UPDATE` statements filter `matchmaking` on `reason` and `deadline`, which have no index. Each poll therefore scans the whole `matchmaking` table twice, plus about 3 indexed row reads. Rows are never deleted, only flagged `removed`, so with M matches ever created a poll scans about 2M + 3 rows. This matters for every provider that bills scanned rows (D1, Durable Objects SQL, Turso):
  - With M = 100: about 203 rows per poll. That is about 2.2M rows/day for one game and about 6.6M rows/day for three.
  - With an index on `matchmaking(reason, deadline)`, or by deleting old rows, a poll scans roughly 5 to 10 rows. That is under 0.4M rows/day even on a busy day.
  - The index is a one-line schema change plus a storage-version bump. It is worth making on any of these candidates.
- Changes every candidate in this shape needs, whatever the database:
  - Drop the in-process TLS. Every platform here terminates TLS itself; the Cloud Run contract says the container "shouldn't implement any transport layer security directly" ([container contract](https://docs.cloud.google.com/run/docs/container-contract), read 2026-12-21).
  - Listen on the address and port the platform gives.
  - Move the operator dashboard. It currently listens on 127.0.0.1 on a second port, and none of these platforms exposes a second port, so it must become a password-protected path on the main listener.
  - Sized together: small.

### Google Cloud Run + Firestore

- **Cost at our load:**
  - Cloud Run's free tier is aggregated per billing account and applied "as a spending-based discount using Tier 1 pricing". It applies to request-based billing ([Cloud Run pricing](https://cloud.google.com/run/pricing), read 2026-12-21):
    - 180,000 vCPU-seconds, 360,000 GiB-seconds and 2 million requests a month.
    - Billable time is "rounded up to the nearest 100 milliseconds" and counts only while starting, shutting down or handling a request.
  - Worst case on a busy day (each request billed separately at 100 ms, 1 vCPU, 512 MiB):
    - 972,000 × 0.1 s = 97,200 vCPU-s and 48,600 GiB-s a month.
    - 972k requests a month.
    - All of this is inside the free tier.
  - Region tiers: europe-west1 (Belgium) is Tier 1 and europe-west2 (London) is Tier 2 (same page).
    - Unconfirmed: how much faster Tier 2 usage uses up the Tier 1-priced discount. At our load it probably still fits.
  - Egress is the one likely charge, and it is small:
    - The Cloud Run page says the free 1 GiB of data transfer is "within North America". The network pricing Premium table "TO Europe" lists "0 gibibyte to 1 gibibyte: $0.00 (Free)", then $0.12/GiB ([network pricing](https://cloud.google.com/vpc/network-pricing), read 2026-12-21).
    - Unconfirmed: the average response size. At about 2 KB including headers, a busy month is about 1.9 GiB, which is about USD 0.11.
  - Firestore free quota ([Firestore pricing](https://cloud.google.com/firestore/pricing), read 2026-12-21):
    - 50,000 document reads/day, 20,000 writes/day, 20,000 deletes/day, 1 GiB stored and 10 GiB egress a month, resetting around midnight Pacific time.
    - "Firestore allows exactly one free database per project"; named databases "do not qualify for the free quota".
    - "There is a minimum charge of one document read for each query that you perform, even if the query returns no results."
- **Binding limit: Firestore reads.**
  - A ported poll needs at least 3 reads: find the player by token hash (a query), read the match document, and run the expiry check (a query that costs at least 1 read even when empty). That gives about 32,400 reads/day for one 3-hour game, and about 97,200 on a busy day.
  - So the free quota covers about one and a half 3-hour games a day. Beyond that it bills per read.
  - Unconfirmed: the exact per-read price for European locations (I did not read the location table). At list prices of a few US cents per 100k reads, the overage would be well under GBP 1/month.
  - Firestore is not covered by the spend cap (see Spending cap below).
- **Spending cap:** budgets alone only alert: "Setting an alerts-only budget doesn't automatically cap ... spending" ([budgets](https://docs.cloud.google.com/billing/docs/how-to/budgets), read 2026-12-21).
  - Spend cap budgets exist for Cloud Run and Cloud Run functions (also the Gemini API and Vertex), but not Firestore ([spend caps](https://docs.cloud.google.com/billing/docs/how-to/budgets-spend-caps), read 2026-12-21).
  - Cloud Run spend-cap support went GA on 2026-10-12 ([Cloud Run release notes](https://docs.cloud.google.com/run/docs/release-notes), read 2026-12-21).
  - Enforcement "isn't instant and any cost overages are billed as normal".
- **UK/EU on free terms:**
  - europe-west1 is Tier 1. europe-west2 (London) is Tier 2.
  - The Firestore free quota is not tied to a location on the pricing page. Unconfirmed: that a London or EU multi-region default database gets the full free quota.
- **Persistence and cold starts:**
  - Firestore is durable.
  - Cloud Run with min-instances 0 scales to zero. An idle instance is kept no longer than 15 minutes ([container contract](https://docs.cloud.google.com/run/docs/container-contract), read 2026-12-21), so the first poll after a quiet spell pays a container start. During a game the 2-second polls keep it warm.
  - Unconfirmed: typical cold-start time for this container.
- **Porting work: a rewrite of store.ts.** All 7 tables become documents, every method becomes async, `BEGIN IMMEDIATE` becomes Firestore transactions, and the expiry and open-matches queries need composite indexes. google.ts, chess.js and Fastify stay as they are. A Node 24 container is standard; Node.js 26 runtime support also went GA on 2026-11-23 (release notes above).
- **TLS on a custom subdomain with DNS at the registrar** ([mapping custom domains](https://docs.cloud.google.com/run/docs/mapping-custom-domains), read 2026-12-21). The page lists three options:
  - Cloud Run domain mapping:
    - It is "Limited availability and Preview", and the page says "Due to latency issues, they are not production-ready".
    - Supported regions are asia-east1, asia-northeast1, asia-southeast1, europe-north1, europe-west1, europe-west4, us-central1, us-east1, us-east4 and us-west1. europe-west2 is not on the list.
    - It needs Search Console verification of the base domain, then an A/AAAA/CNAME record at the registrar. TLS is managed and takes 15 minutes to 24 hours.
  - Global external Application Load Balancer: the "Recommended" option. Unconfirmed: its cost, which I did not read but it is a paid resource that would break the free target.
  - Firebase Hosting rewrites ([Firebase Hosting + Cloud Run](https://firebase.google.com/docs/hosting/cloud-run), read 2026-12-21):
    - Supports europe-west2. It has a 60-second timeout and moves the project to the Blaze plan.
    - Hosting is free up to 360 MB/day of transfer ([Firebase pricing](https://firebase.google.com/pricing), read 2026-12-21). A busy day is about 65 MB.
    - Dynamic responses are not cached by default, and Hosting adds `Authorization` to `Vary` ([manage cache](https://firebase.google.com/docs/hosting/manage-cache), read 2026-12-21). Unconfirmed: the page does not say outright that `Authorization` is forwarded to Cloud Run.
  - Free with DNS at the registrar: domain mapping in europe-west1 (Preview) or Firebase Hosting (any region).
- **Deploy:** keyless GitHub OIDC is supported. `google-github-actions/auth` uses Workload Identity Federation; its README says it "is recommended over Service Account Keys" and asks for an attribute condition on the pool ([google-github-actions/auth](https://github.com/google-github-actions/auth), read 2026-12-21). Locally, use `gcloud run deploy`.
- **Account friction:** Cloud Run needs a Cloud Billing account, so a card; Firebase says linking billing upgrades the project to Blaze (Firebase Hosting + Cloud Run page). Setup means a GCP project, billing, WIF pool and provider, Firestore database, and domain verification.
- **Rules out / caveats:** Free in practice, but only with a card on file. The spend cap does not cover Firestore. Firestore reads bind first, at about 1.5 games a day. It needs a full rewrite of store.ts, and the custom domain is either a Preview feature or a Firebase detour.

### Google Cloud Run + Turso (libSQL)

- **Cost at our load:**
  - Cloud Run is as above: free in europe-west1 apart from pennies of egress.
  - Turso Free ([Turso pricing](https://turso.tech/pricing.md), read 2026-12-21):
    - 500 million rows read and 10 million rows written a month, 5 GB, 100 databases, 1-day point-in-time restore, "no credit card required" ([turso.tech/pricing](https://turso.tech/pricing), read 2026-12-21).
    - Turso counts scanned rows, not returned rows; updates "scan each row they modify" ([usage and billing](https://docs.turso.tech/help/usage-and-billing), read 2026-12-21).
- **Binding limit:** rows read, but only with the current unindexed `expire()`.
  - Busy days at M = 100 cost about 6.6M rows/day, about 200M a month: inside 500M.
  - The limit becomes a risk as the match history grows past a few hundred matches. Adding the index removes it.
  - On Free, over-limit means "your databases are blocked". It is a hard stop, not a bill.
- **Spending cap:** Turso Free is a hard cap. Cloud Run is as above.
- **UK/EU:**
  - Turso regions include Dublin (aws-eu-west-1), Frankfurt (aws-eu-central-1, new) and Stockholm. There is no London ([Turso blog, 2026-11-04](https://turso.tech/blog/turso-cloud-now-runs-in-singapore-and-frankfurt), read 2026-12-21).
  - Unconfirmed: whether every region is offered on the Free plan.
- **Persistence and cold starts:**
  - The data is durable.
  - The Cloud Run cold start is as above.
  - Unconfirmed: whether idle Free databases are archived or cold-started; the pricing page says only "Idle databases cost only storage".
  - Unconfirmed: the latency per statement from Cloud Run Belgium to AWS Dublin. Every statement is a network round trip, and a poll runs about 5 statements inside a write transaction.
- **Porting work: a rewrite of store.ts, keeping the SQL.**
  - `@libsql/client` is async, so all ~30 prepared-statement call sites and their callers become `await`, and `BEGIN IMMEDIATE` becomes an interactive write transaction.
  - Unconfirmed: whether `PRAGMA user_version` works on Turso Cloud; a one-row meta table avoids the question.
  - server.ts and google.ts are unchanged apart from the shared changes above.
- **TLS and custom domain:** as Cloud Run above.
- **Deploy:** as Cloud Run above. The Turso auth token is a long-lived secret held in Cloud Run.
- **Account friction:** two providers. Google needs a card; Turso does not.
- **Rules out / caveats:** It keeps SQL but still means an async rewrite, two accounts, a database across a cloud boundary, and the same custom-domain detour. It has no clear advantage over Firestore except keeping SQL.

### Google Cloud Run + SQLite on a Cloud Storage FUSE volume (or the container filesystem)

- The container filesystem "is an in-memory file system" and "Data written to the file system doesn't persist when the instance stops" ([container contract](https://docs.cloud.google.com/run/docs/container-contract), read 2026-12-21). With min-instances 0 the database would be lost within 15 minutes of idleness.
- Cloud Storage FUSE volume mounts ([volume mounts](https://docs.cloud.google.com/run/docs/configuring/services/cloud-storage-volume-mounts), read 2026-12-21):
  - "Cloud Storage FUSE does not provide concurrency control for multiple writes (file locking) to the same file."
  - "the last write wins and all previous writes are lost".
  - It "is not a fully POSIX-compliant file system".
  - The page does not mention SQLite, but SQLite's WAL mode and locking need what it denies. I treat this as not viable.
- **Rules out / caveats:** Ruled out. A replication tool such as Litestream to a bucket would make this work, but it is extra moving parts. Unconfirmed: I did not check bucket free-tier regions for it.

### Cloudflare Workers + D1

- **Cost at our load:**
  - Workers Free has a "daily request limit of 100,000 requests, resetting at midnight UTC", 10 ms CPU per HTTP request (network waits excluded) and 128 MB memory ([Workers limits](https://developers.cloudflare.com/workers/platform/limits/), read 2026-12-21).
  - D1 Free ([D1 pricing](https://developers.cloudflare.com/d1/platform/pricing/), read 2026-12-21):
    - 5 million rows read/day, 100,000 rows written/day and 5 GB, resetting 00:00 UTC.
    - "Rows read measure how many rows a query reads (scans)".
    - Paid is USD 5/month for the account ([Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/), read 2026-12-21).
- **Binding limit:**
  - Requests: 32,400 on a busy day against 100,000.
  - Rows read: at M = 100 with today's `expire()`, about 6.6M/day on a busy day, which is over the 5M limit. One game a day (about 2.2M) fits. With the index, reads are about 0.3M/day.
  - CPU: the 10 ms CPU per request may bind on move requests that run chess.js. Unconfirmed: actual CPU per move.
- **Spending cap:** a hard cap.
  - Over the Workers limit, "Cloudflare returns Error 1027" (fail open or closed per route).
  - On D1, "When your account hits the daily read and/or write limits, you will not be able to run queries against D1".
  - Unconfirmed: the Workers pricing page does not state outright that a Free account can never be billed.
- **UK/EU:**
  - D1 supports `--jurisdiction eu` at creation, and a best-effort `--location=weur` hint ([D1 data location](https://developers.cloudflare.com/d1/configuration/data-location/), read 2026-12-21).
  - Unconfirmed: that jurisdictions are available on Free. The page states no plan restriction or cost.
- **Persistence and cold starts:** durable. Unconfirmed: Worker start latency (I read no figure).
- **Porting work: a runtime port plus an async rewrite of store.ts without interactive transactions.**
  - Node and Fastify:
    - `node:sqlite` is only a "non-functional stub" on Workers ([Node.js compatibility](https://developers.cloudflare.com/workers/runtime-apis/nodejs/), read 2026-12-21).
    - Workers can run `node:http` servers through `httpServerHandler` ([node:http](https://developers.cloudflare.com/workers/runtime-apis/nodejs/http/), read 2026-12-21). Fastify is not mentioned, and Workers disallow `eval()` and `new Function` "For security reasons" ([web standards](https://developers.cloudflare.com/workers/runtime-apis/web-standards/), read 2026-12-21). Fastify's Ajv schema compilation relies on those. Unconfirmed: whether Fastify runs at all. Plan on porting the 7 routes to a plain fetch handler (or Hono) with hand-written or precompiled validation.
  - Transactions:
    - D1's `batch()` "runs the statements in order in one SQLite transaction", but transaction control statements are rejected ([D1 Database API](https://developers.cloudflare.com/d1/worker-api/d1-database/), read 2026-12-21).
    - store.ts's read-decide-write transactions (`act`, `join`, `cancelWaiting`, `signIn`) need restructuring into conditional statements in a batch. Unconfirmed: whether D1 offers interactive transactions; the page describes none.
- **TLS and custom domain with DNS at the registrar:** see the Cloudflare domain note under the next candidate. It applies to both.
- **Deploy:** `cloudflare/wrangler-action` with `CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID` as secrets. The docs mention no OIDC or keyless option ([GitHub Actions](https://developers.cloudflare.com/workers/ci-cd/external-cicd/github-actions/), read 2026-12-21). Locally, use `wrangler deploy`.
- **Account friction:** Unconfirmed: whether a card is needed for Workers Free. The pages I read do not say.
- **Rules out / caveats:** It is the worst fit of the Cloudflare pair, needing both a runtime port and an async rewrite with batch-only transactions. Durable Objects below gives the same free terms with a synchronous API.

### Cloudflare Workers + SQLite-backed Durable Objects

- **Cost at our load:** Durable Objects Free ([Durable Objects pricing](https://developers.cloudflare.com/durable-objects/platform/pricing/), read 2026-12-21):
  - "Only Durable Objects with SQLite storage backend are available" on Free.
  - Limits: 100,000 requests/day, 13,000 GB-s/day, 5 million SQL rows read/day, 100,000 rows written/day and 5 GB stored, resetting 00:00 UTC.
  - Duration is billed at a fixed 128 MB "while the Durable Object is actively running". Objects idle and eligible for hibernation are not billed.
  - Durable Objects became usable "with zero commitment on the Workers Free plan" ([changelog 2025-04-07](https://developers.cloudflare.com/changelog/post/2025-04-07-durable-objects-free-tier/), read 2026-12-21).
  - Per-object storage is 1 GB on Free ([Durable Objects limits](https://developers.cloudflare.com/durable-objects/platform/limits/), read 2026-12-21).
- **Binding limit:** design it as one object named `main` holding the whole database, which is the same shape as today's one SQLite file.
  - Requests: each poll is one Worker request and one object request, so 32,400 of each on a busy day against 100,000. The ceiling is about 27 game-hours a day.
  - Unconfirmed: whether the Worker-to-object call also counts against the Worker's 100k.
  - Duration: if the object stayed resident for 3 busy hours, that is 10,800 s × 0.128 GB = 1,382 GB-s against 13,000.
  - Rows read: as D1. About 6.6M/day on a busy day at M = 100 with today's `expire()`, which breaks the 5M limit; under 0.4M with the index. This is the first limit to bind, and the index fixes it.
  - CPU: the 10 ms Workers Free CPU limit applies to the thin Worker. The object's limit is "30 seconds (default)" per request on the limits page, which gives no separate Free value. Unconfirmed: that Free objects get the 30 s default.
- **Spending cap:** a hard cap. "If you exceed any one of the free tier limits, further operations on your Durable Objects may fail with an error." Upgrading is USD 5/month (about GBP 4), within the stated ceiling.
- **UK/EU:**
  - `env.MY_DURABLE_OBJECT.jurisdiction("eu")` constrains where the object runs and stores data. A `locationHint: "weur"` is best effort ([data location](https://developers.cloudflare.com/durable-objects/reference/data-location/), read 2026-12-21).
  - Unconfirmed: that the EU jurisdiction is available on Free and at no cost. Neither the data-location page nor the pricing page mentions plan or cost.
- **Persistence and cold starts:**
  - Durable SQLite storage, with no scale-to-zero data loss.
  - Unconfirmed: object and Worker start latency after idleness (I read no figures).
- **Porting work: a runtime port, with a near-mechanical store.ts port.**
  - `ctx.storage.sql.exec()` queries "complete synchronously", and `transactionSync(callback)` rolls back if the callback throws ([SQLite storage API](https://developers.cloudflare.com/durable-objects/api/sqlite-storage-api/), read 2026-12-21). So `db.prepare(sql).get/all/run(...)` maps closely to `sql.exec(sql, ...)`, and the private `transaction()` helper maps to `transactionSync`. Schema and SQL text stay.
  - `sql.exec()` "cannot execute transaction-related statements like BEGIN TRANSACTION", so the schema bootstrap's `BEGIN IMMEDIATE ... COMMIT` goes inside `transactionSync`.
  - Unconfirmed: whether `PRAGMA user_version` is allowed. The docs do not say; a one-row meta table is the fallback.
  - server.ts: the Fastify routes (7 public plus the operator's 2) become a fetch handler, or Hono, in the Worker or the object. Fastify itself is unconfirmed on Workers and its Ajv compilation hits the `new Function` ban (see D1 above). This is the main work; the route bodies already only call store methods.
  - google.ts:
    - Workers docs say "All `node:crypto` APIs are fully supported in Workers" except DSA/DH key generation, argon2, randomUUIDv7, ed448/x448 and FIPS toggling ([node:crypto](https://developers.cloudflare.com/workers/runtime-apis/nodejs/crypto/), read 2026-12-21). So `createPublicKey({ format: 'jwk' })` with `verify('RSA-SHA256', ...)` should work under `nodejs_compat`, which is on by default for compatibility dates from 2026-08-04 (Node.js compatibility page).
    - Unconfirmed by test; Web Crypto is the fallback.
    - The JWKS cache lives per isolate, which is fine.
  - chess.js is pure JavaScript. Unconfirmed: that it runs unmodified (very likely).
  - The CLI `reset` command becomes an operator route.
- **TLS on a custom subdomain with DNS at the registrar (applies to all Cloudflare options):**
  - A Workers Custom Domain needs "An active Cloudflare zone", and "You cannot create a Custom Domain on a hostname with an existing CNAME DNS record or on a zone you do not own" ([custom domains](https://developers.cloudflare.com/workers/configuration/routing/custom-domains/), read 2026-12-21).
  - On Free, a full (primary) setup is "the only one available for Free or Pro plans" ([full setup](https://developers.cloudflare.com/dns/zone-setups/full-setup/), read 2026-12-21). That means moving the domain's nameservers to Cloudflare, though the registration can stay where it is.
  - A partial CNAME setup "is only available to customers on a Business or Enterprise plan" ([partial setup](https://developers.cloudflare.com/dns/zone-setups/partial-setup/), read 2026-12-21). Subdomain-only zones are Enterprise ([subdomain setup](https://developers.cloudflare.com/dns/zone-setups/subdomain-setup/), read 2026-12-21).
  - Cloudflare for SaaS custom hostnames are on Free with 100 included ([SaaS plans](https://developers.cloudflare.com/cloudflare-for-platforms/cloudflare-for-saas/plans/), read 2026-12-21). They need a separate zone on Cloudflare to host them, which means a second domain, and they add complexity. Unconfirmed: whether a Free account can serve a Worker on such a hostname.
  - Unconfirmed: whether a registrar CNAME to `*.workers.dev` works. The docs do not address it, and the certificate would not cover the custom name.
  - The free fallback is the `<worker>.<account>.workers.dev` URL ([workers.dev](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/), read 2026-12-21):
    - It is "intended for personal or hobby projects".
    - Browser Integrity Check cannot be disabled on it, and some default library User-Agents get error 1010, so the apps should send a descriptive User-Agent.
    - Unconfirmed: that page does not state HTTPS-by-default.
  - So for a custom subdomain on Free, either the domain's DNS moves to Cloudflare or the playtest uses workers.dev.
- **Deploy:** wrangler-action with a long-lived API token. The docs mention no OIDC. Locally, use `wrangler deploy`.
- **Account friction:** Unconfirmed: card requirement for Free, as above. There is one account, and no separate database product to set up.
- **Rules out / caveats:**
  - It is free with a hard cap, and the closest store port of any serverless option.
  - It needs a real runtime port away from Fastify.
  - A custom subdomain needs DNS moved to Cloudflare, otherwise use workers.dev.
  - The EU jurisdiction on Free is unconfirmed.
  - The unindexed `expire()` scan would hit the 5M rows/day limit as history grows, so add the index.

### Others, briefly

- **Deno Deploy:**
  - Free gives 1M requests/month, 10 h active CPU, 1 GiB KV, 1M KV reads/month and 5 custom domains ([Deno Deploy pricing](https://deno.com/deploy/pricing), read 2026-12-21).
  - The same page says "Deno Deploy will be sunset in April 2027".
  - KV is the only store listed, so this would be a store rewrite on a platform about to close. Ruled out.
- **Neon (free Postgres) behind any runtime:**
  - Free gives 100 CU-hours/project/month, 1 GB storage, no card, and scale to zero after 5 minutes with restarts "typically within a few hundred milliseconds" ([Neon pricing](https://neon.com/pricing), read 2026-12-21).
  - Unconfirmed: EU regions on Free (the page does not list them). It would also be an async Postgres rewrite of store.ts.
  - It is not simpler than the options above.
- **Vercel, Netlify functions, Val Town, Supabase:** not researched further. Each needs an external database and an async rewrite, and none is evidently simpler than Durable Objects or Cloud Run.

### Summary for this shape

| Candidate | Cost at our load | First limit to bind | Change needed | Custom subdomain, DNS at registrar | Deploy auth |
|---|---|---|---|---|---|
| Cloud Run + Firestore | Free plus pennies of egress; Firestore overage pennies | Firestore 50k reads/day (about 1.5 games/day) | Rewrite of store.ts | Domain mapping (Preview, europe-west1) or Firebase Hosting | OIDC (WIF) |
| Cloud Run + Turso | Free plus pennies | Turso 500M rows/month, only with unindexed scans | Async rewrite of store.ts, SQL kept | Same as above | OIDC for Google, Turso token |
| Cloud Run + SQLite on FUSE | n/a | Data loss and locking | Not viable | n/a | n/a |
| Workers + D1 | Free, hard cap | D1 5M rows read/day (needs the index) | Runtime port plus async batch-only rewrite | Needs DNS on Cloudflare, else workers.dev | API token |
| Workers + Durable Objects | Free, hard cap | DO 5M rows read/day (needs the index), then 100k requests/day | Runtime port; store.ts near-mechanical | Needs DNS on Cloudflare, else workers.dev | API token |

Cloudflare Workers with one SQLite-backed Durable Object is the best fit within this shape:

- It is free with a hard cap and no surprise bill.
- Its synchronous SQL API keeps store.ts's SQL and transaction shape.
- It needs only one account.

The cost is a Fastify-to-fetch-handler port and either moving the domain's DNS to Cloudflare or accepting a workers.dev URL.

Cloud Run is the best fit if keeping Fastify and the registrar DNS matter more. It still needs a full store.ts rewrite to Firestore or Turso, a card on file, and a Preview domain mapping in europe-west1.
