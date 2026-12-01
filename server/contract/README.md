# Online game v1 wire contract

`openapi.json` is the OpenAPI 3.1 contract for both phone clients. The fixtures are independent request/response examples; `seat` in a fixture's request denotes the bearer credential to use, not a wire field. They contain no credentials. The preassigned game starts at revision 0; the move commits revision 1. Wrong-seat is against revision 0, stale-revision against revision 1. The retry repeats the accepted action exactly after a lost response. The server can return a newer game on a later retry while preserving `acceptedRevision`.

Invite issuance, replacement, provisioning and reset are private operator operations, not HTTP endpoints. After reset, authenticated old seats and an accepted join receive `gameRemoved`; no old board is returned. Invite and credential format, expiry, atomic claim, and retry semantics are specified in [the approved service spec](../../docs/online-game-service.md).
