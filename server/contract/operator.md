# Operator contract

This is separate from the [Player API](README.md), at the same address under `/admin`. All of it, including `GET /admin` (the dashboard), `/admin/dashboard.css` and `/admin/dashboard.js`, requires HTTP Basic authentication: username `operator`, password from the `ADMIN_PASSWORD` setting (see [Dashboard](../README.md#dashboard)). With no password set, every request under `/admin` gets `404`. No Player credential grants access. Responses are `Cache-Control: no-store`.

## `GET /admin/api/open-matches`

No body or parameters. `200 application/json` returns the [complete current list](open-matches.json), newest original match creation first (newest insertion first on ties). `{"matches":[]}` is a successful empty list. Repeating or overlapping reads, including retry after a lost reply, simply reads again: no changes to play, readiness, deadlines or storage, including no expiry cleanup.

```json
{
  "matches": [
    {
      "matchId": "84e4d5f4-e481-4128-acac-c291540b884d",
      "gameId": "825df777-d7d9-450a-a87f-12526bf6957b",
      "createdAt": "2026-01-02T03:04:05.000Z",
      "white": { "name": "Ada", "points": 1.5 },
      "black": { "name": "Grace", "points": 0.5 },
      "stake": 2,
      "status": "blackToMove"
    }
  ]
}
```

One row per unfinished match, excluding removals, cancellations and waits at or past their deadline. Paired matches never time out. Reaching the Target or conceding ends the match even without a Game result.

- `matchId` and `gameId` are UUIDs. `createdAt` is UTC ISO 8601 with milliseconds. The current Game remains the completed one between Games; starting the next Game changes `gameId`, not creation time or `matchId`.
- `white` and `black` are current Seats. Each is `null` if vacant, otherwise exactly the captured display `name` and that Player’s Match score in `points` (including halves). `stake` is the current whole-point stake, not a proposed double.
- `status` is one of `waiting`, `whiteToMove`, `blackToMove`, `awaitingDouble`, `awaitingAutomatic`, `betweenGames`. A Game with an open draw offer shows whose move it is; the offer itself is not reported. Clocks are not reported either: a Game whose Clock has run out keeps its last committed status here until one of its Players’ phones next contacts the service. No identities beyond display names, authentication data, readiness, answer information or other fields are returned.

## `GET /admin/api/players`

No body or parameters. `200 application/json` returns the [complete current list](players.json): one entry per Player who has signed in with Google, named or not, newest sign-up first (the order Players were first stored). `{"players":[]}` is a successful empty list. Reads behave as Open matches reads do: repeating, overlapping or retrying one changes no play, deadlines or storage, and triggers no expiry cleanup. Everything is derived from data already stored.

```json
{
  "players": [
    { "name": null, "matchesFinished": 0, "matchesWon": 0, "now": null },
    { "name": "Grace", "matchesFinished": 3, "matchesWon": 2, "now": "waiting" },
    { "name": "Ada", "matchesFinished": 4, "matchesWon": 1, "now": "playing" }
  ]
}
```

- `name` is the display name, or `null` if the Player has not chosen one yet.
- `matchesFinished` counts the Player's Matches that ended by reaching the Target or by concession, with or without a Game result. Cancelled, expired and removed Matches never count, and nor do Open matches. Counts are per Match, never per Game.
- `matchesWon` counts those finished Matches the Player won. A conceded Match is won by the opponent. A Match that ends level is finished for both Players and won by neither.
- `now` is `waiting` when the Player is in a Waiting match still within its deadline, `playing` when in any other Open match (the same rule as `GET /admin/api/open-matches`), otherwise `null`.
- No other fields are returned: no Google subject, internal Player ID, token, Match ID, date or other identity or authentication data.

## Errors

Missing or invalid credentials: `401` with `WWW-Authenticate: Basic realm="Admin", charset="UTF-8"` and `{"error":"invalidCredential"}`, before anything of the page is sent. An unknown path or any method but `GET`: `404`. An internal read failure returns `500 {"error":"internalError"}`, never an empty list. On failure retain the last successful view, if any, and retry. There are no write operations: [removing a match](../README.md#remove-a-match) is done outside the service.
