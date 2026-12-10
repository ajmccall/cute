# Online game v1 wire contract

`openapi.json` is the OpenAPI 3.1 contract for both phone clients. The fixtures are independent request/response examples; `seat` in a fixture's request denotes the bearer credential to use, not a wire field. They contain no credentials. The preassigned game starts at revision 0; the move commits revision 1. Wrong-seat is against revision 0, stale-revision against revision 1. The retry repeats the accepted action exactly after a lost response. The server can return a newer game on a later retry while preserving `acceptedRevision`.

Preassigned provisioning and reset are private operator operations, not HTTP endpoints. Invite issuance and invite-only provisioning are no longer supported. After reset, authenticated old seats and an accepted join receive `gameRemoved`; no old board is returned. Accepted invite claim retry semantics are specified in [the approved service spec](../../docs/online-game-service.md).

## Matchmaking extension

`openapi.json` also specifies the three #93 routes, their credentials, bodies, responses and errors. [Matchmaking extension](../../docs/online-game-service.md#matchmaking-extension-for-93) describes secure persistence, retry, legacy association, expiry, cancellation races and the version 1 or 2 to 3 database upgrade. The legacy invite endpoint confirms accepted claims only; game and action endpoints remain supported. In particular, installation secrets and per-game seat credentials are distinct; do not send one in place of the other or expose them in logs.
