# Architecture notes

Why this POC is shaped the way it is, and exactly what changes when it moves into the BloomSocial
backend.

---

## What it does

Connect a Pinterest account over OAuth, list its boards, and create a Pin. Nothing else. It is a
standalone Spring Boot app (port 8081) plus a small Vite/React frontend (port 5174), so it can run
next to the real BloomSocial stack without colliding with it.

Non-goals, deliberately: no analytics, no inbox, no scheduling, no board creation, no database.

---

## Package layout

The package structure is a copy of the main backend's per-provider layout
(`com.bloomsocial.threads.*`, `com.bloomsocial.x.*`):

```
com.bloomsocial.pinterest
├── client/      PinterestClient          — the only class that talks HTTP to Pinterest
├── config/      PinterestProperties      — @ConfigurationProperties, one per provider
│                SecurityConfig           — POC-only, deleted on merge
│                WebClientConfig          — POC-only, the main backend already has one
├── controller/  PinterestAuthController  — /api/auth/pinterest/*
│                PinterestController      — /api/pinterest/*
├── dto/         records, request + response
├── exception/   PinterestApiException, GlobalExceptionHandler
├── model/       PinterestAccount         — becomes a SocialAccount row on merge
└── service/     PinterestOAuthService    — connect flow + token refresh
                 PinterestBoardService    — board reads
                 PinterestContentService  — Pin reads
                 PinterestPostingService  — Pin writes
                 PinMapper                — shared Pin JSON → DTO mapping
                 TokenStore               — POC-only, replaced by SocialAccountRepository
```

Reads and writes are separate services on purpose — the main backend keeps the same split per
provider (`XContentService` / `XPostingService`), and `PinMapper` exists so a fix to Pin mapping
cannot land on only one of the two paths.

The layering rule is the one the main backend already follows: **controllers do no I/O, services own
the logic, and every outbound HTTP call goes through the client**. Keeping that boundary is what
makes the merge mechanical rather than a rewrite.

---

## Pinterest API v5 — the parts that shaped the code

**Sandbox is a different host, not a different flow.** `api-sandbox.pinterest.com` accepts the same
paths and the same browser OAuth, but its data is entirely separate: a sandbox token does not work
against production and vice versa. The authorize page is always `www.pinterest.com` — there is no
sandbox variant of it. That is why `PinterestProperties` has both `apiBase` and `authBase`.

**Trial access splits reads and writes across the two environments.** A new Pinterest app has *Trial*
access, and Pinterest rejects Pin creation in production for such apps:

```
Apps with Trial access may not create Pins in production https://api.pinterest.com
- use API Sandbox https://api-sandbox.pinterest.com instead.
```

Reads against production work fine on the same token, which is the trap: boards and profile load
correctly, and only the first write fails. There is no single environment where a Trial-access app
can both see real boards and create a Pin. Standard access (via Pinterest app review) removes the
restriction.

The default `apiBase` is therefore **sandbox** — for a connect-and-post POC, it is the only
environment where the whole flow runs. This flipped to production mid-development, on the reasoning
that sandbox's empty account made a working integration look broken; that was treating the symptom.
The real problem was that sandbox could not be bootstrapped, which `POST /api/pinterest/boards` now
solves.

**Token exchange authenticates with HTTP Basic**, not with credentials in the form body — Pinterest
differs from Meta and X here. See `PinterestClient.postToken`.

**Refresh must resend `scope`.** Omit it and Pinterest can return a token narrower than the one being
replaced, which then fails later on a `pins:write` that used to work.

**Refresh does not always rotate.** A refresh response contains a new `access_token` but only
contains a new `refresh_token` in continuous-refresh mode. `PinterestOAuthService.getValidAccessToken`
therefore only overwrites the stored refresh token when a new one actually arrives — writing `null`
over a working refresh token would strand the account with no way back except reconnecting.

**`continuous_refresh=true`** is required for apps created before 2025-09-25 to get a rolling refresh
token; it is the default for newer apps and harmless to send either way. Toggle via
`PINTEREST_CONTINUOUS_REFRESH`.

**Granted scopes can be narrower than requested.** Pinterest grants only what the account is eligible
for. The POC logs a warning at connect time for any requested-but-not-granted scope, because the
alternative is a confusing failure much later at post time.

**There is no token revocation endpoint.** Disconnect is local-only — it forgets the tokens. The grant
stays live until the user removes the app in their Pinterest settings. The UI says so.

**API v5 does not expose Pinterest's newer *private* boards.** The `privacy` filter accepts
`all, protected, public, public_and_secret, secret` — there is no "private". A board created through
the current Pinterest UI with "Make this board private" ticked is invisible to `GET /v5/boards` under
every one of those values, and `GET /v5/user_account` reports `board_count: 0` as though it does not
exist. Confirmed against a live account. Use a public or classic secret board; a private one is
indistinguishable from a broken integration.

**Listing Pins needs `include_protected_pins=true`.** Without it, `GET /v5/pins` silently omits Pins
that live on a secret board — which reads as "the app lost my Pins" rather than as a filter.

**Pin order is preserved, not re-sorted.** Pinterest pages by opaque cursor with no total count, so
sorting a single page by `created_at` would order that page while leaving the feed as a whole
unordered. `PinterestContentService` returns Pinterest's order as given.

**A Pin carries `board_id` but no board name.** The Pins page joins names client-side from the boards
it already fetched for the filter dropdown.

**`media_source` is a tagged union**: `{"source_type": "image_url", "url": …}` or
`{"source_type": "image_base64", "content_type": …, "data": …}`. Exactly one image source is allowed,
and `PinterestPostingService` rejects both-or-neither rather than silently picking one.

---

## Scopes

`user_accounts:read, boards:read, boards:write, pins:read, pins:write`

**`boards:write` is required to create a Pin**, which is not obvious and was originally left out here
as deliberate under-scoping — the POC never creates or edits a board, so asking for it looked like
over-scoping. Pinterest disagrees: it treats `POST /v5/pins` as a write to the destination board and
rejects the call with

```
401  Missing: ['boards:write']
```

even when `pins:write` is granted. Worth carrying into BloomSocial's scope list verbatim.

Changing this list invalidates every existing grant. A connected account keeps working for reads on
its old, narrower token and only fails at the first write, so a scope change has to be paired with a
forced reconnect rather than left to expire naturally.

---

## Wiring into BloomSocial

The POC's Maven dependencies are a strict subset of the main backend's (web, webflux, security,
validation, actuator, lombok — same Spring Boot 4 / Java 25 level). **Merging adds no dependency that
is not already there.**

There are exactly two seams. Everything else moves across unchanged.

### Seam 1 — token storage

`TokenStore` (a JSON file) becomes `SocialAccountRepository` (the `social_accounts` table).

Only four methods are ever called on it: `findByAccountId`, `findFirst`, `findAll`, `save`, `delete`.
`PinterestAccount` maps onto a `SocialAccount` row field for field:

| `PinterestAccount`      | `SocialAccount`                    |
| ----------------------- | ---------------------------------- |
| `accountId`             | `accountId`                        |
| `username`              | `displayName`                      |
| `accessToken`           | `accessToken`                      |
| `refreshToken`          | `refreshToken`                     |
| `expiresAt`             | `expiresAt`                        |
| `refreshTokenExpiresAt` | `metadata`                         |
| `accountType`           | `metadata`                         |
| `profileImage`          | `metadata`                         |
| `scopes`                | `metadata`                         |
| —                       | `provider` = `"PINTEREST"`         |
| —                       | `user` — see seam 2                |

`refreshTokenExpiresAt` is the one worth giving a real column rather than burying in `metadata`: it is
the difference between "refresh on the next call" and "the user must reconnect", and the UI already
distinguishes the two.

### Seam 2 — caller identity

The POC has no users. In BloomSocial:

- Every service method gains a `Long userId` first parameter, sourced in the controller from
  `((UserPrincipal) authentication.getPrincipal()).getId()` — exactly as `ThreadsAuthController` does.
- `PinterestOAuthService.stateStore` changes from `Map<String, Instant>` to `Map<String, State>` where
  `State` is `record State(Long userId, Instant createdAt)`, matching `ThreadsOAuthService`.
- `createAuthorizationUrl` calls `planService.enforceSocialAccountLimit(userId)` first, and the
  callback re-checks the limit before saving — same as the other providers.
- The `accountId` query parameter on `/api/pinterest/*` disappears; the account is looked up by
  `(userId, provider, accountId)`.

### Deleted on merge

- `SecurityConfig` — the main backend's JWT filter chain replaces it.
- `WebClientConfig` — `com.bloomsocial.config.WebClientConfig` already provides the same bean.
- `PinterestPocApplication` — there is already a `@SpringBootApplication`.
- `GlobalExceptionHandler` — the main backend has one; port the `PinterestApiException` handler
  branch into it, keeping the `reconnectRequired` flag, which the frontend's `client.ts` already
  understands.

### Unchanged on merge

`PinterestProperties`, `PinterestClient`, and every DTO move across as-is. `PinterestBoardService` and
`PinterestPostingService` change only by threading `userId` through.

---

## Deliberate simplifications

Things a POC gets to skip, listed so they are not mistaken for finished work:

- **Tokens are stored in plaintext.** The JSON store is gitignored, but the main backend should apply
  whatever at-rest encryption `social_accounts` already uses.
- **OAuth state is in-memory.** A restart mid-flow means the user clicks Connect again. Fine for one
  process; needs shared storage if the merged backend runs more than one instance.
- **No refresh locking.** Two concurrent calls on an expired token will both refresh. Harmless here;
  worth a per-account lock at real concurrency.
- **No rate-limit backoff.** A 429 is surfaced to the user rather than retried.
- **No PKCE.** Pinterest v5 supports the plain authorization-code flow with a client secret, and the
  secret never leaves the backend.
- **No pagination in the board picker UI.** The backend returns and forwards Pinterest's `bookmark`
  cursor, but the composer only renders the first page.
