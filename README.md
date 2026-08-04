# Pinterest POC

Standalone connect-and-post proof of concept for Pinterest API v5, built to be merged into the
BloomSocial backend once it is proven.

- **Backend** — Spring Boot 4 / Java 25, port **8081**
- **Frontend** — Vite + React 19 + TypeScript, port **5174**

Both ports are deliberately offset from the real BloomSocial stack (8080 / 5173) so this can run
alongside it.

For why it is built this way and exactly what changes on merge, see
[docs/ARCHITECTURE_NOTES.md](docs/ARCHITECTURE_NOTES.md).

---

## What it does

1. Connect a Pinterest account over OAuth.
2. List that account's boards (and a board's sections).
3. Create a Pin from an image URL or an uploaded file.
4. Browse already-posted Pins, filtered by board.

Tokens are stored in a JSON file, not a database. **Sandbox is the default**, so testing cannot touch
real boards until you deliberately switch hosts.

---

## Prerequisites

- JDK 25 and Maven 3.9+
- Node 20+
- A Pinterest app from the [developer dashboard](https://developers.pinterest.com/apps/), with
  **`http://localhost:8081/api/auth/pinterest/callback`** added as a redirect URI

The redirect URI has to match byte for byte — a trailing slash difference is enough for Pinterest to
reject the authorize request.

---

## Running it

### 1. Backend

```bash
cd backend
cp .env.example .env      # then fill in PINTEREST_CLIENT_ID and PINTEREST_CLIENT_SECRET

./run.ps1                 # PowerShell
./run.sh                  # bash
```

The run scripts load `.env` into the environment and then call `mvn spring-boot:run`. Spring Boot
does not read `.env` files by itself, and the POC deliberately adds no dependency the main backend
does not already have — so the loading lives in the script rather than in the app. Setting the two
variables by hand and running `mvn spring-boot:run` directly works exactly as well.

The scripts also refuse to start if port 8081 is already taken, which is the usual reason a rebuild
fails: a backend left running from an earlier session holds `target/classes`, so Maven cannot
overwrite it.

Check it came up: <http://localhost:8081/api/auth/pinterest/status>

### 2. Frontend

```bash
cd frontend
cp .env.example .env      # optional — defaults to http://localhost:8081
npm install
npm run dev
```

Open <http://localhost:5174>, click **Connect Pinterest**, approve, and you land back on the Connect
page with the account shown. Then go to **Compose** to create a Pin.

---

## Configuration

Everything is environment-driven; defaults live in
[`backend/src/main/resources/application.yml`](backend/src/main/resources/application.yml).

| Variable                        | Default                                                | Notes                                                     |
| ------------------------------- | ------------------------------------------------------ | --------------------------------------------------------- |
| `PINTEREST_CLIENT_ID`           | _(empty)_                                              | Required                                                   |
| `PINTEREST_CLIENT_SECRET`       | _(empty)_                                              | Required                                                   |
| `PINTEREST_REDIRECT_URI`        | `http://localhost:8081/api/auth/pinterest/callback`    | Must match the app dashboard exactly                       |
| `PINTEREST_API_BASE`            | `https://api-sandbox.pinterest.com`                    | Set to `https://api.pinterest.com` once the app has Standard access |
| `PINTEREST_AUTH_BASE`           | `https://www.pinterest.com`                            | No sandbox variant exists                                  |
| `PINTEREST_CONTINUOUS_REFRESH`  | `true`                                                 | Needed by apps created before 2025-09-25 for rolling refresh |
| `PINTEREST_TOKEN_STORE_PATH`    | `./data/pinterest-accounts.json`                       | Gitignored — holds live tokens                             |
| `APP_FRONTEND_URL`              | `http://localhost:5174`                                | Where the OAuth callback redirects back to                 |
| `SERVER_PORT`                   | `8081`                                                 |                                                            |

### Sandbox vs production — read this before debugging an empty board list

**Sandbox is the default**, because a new Pinterest app has **Trial access** and Pinterest refuses
Pin creation in production for those apps:

> Apps with Trial access may not create Pins in production — use API Sandbox instead.

Reads against production work on the same token, so boards and profile load fine and only the first
*write* fails. There is no single environment where a Trial-access app can both see your real boards
and post. Sandbox is the only place the full flow runs.

Sandbox has its own **initially empty** account: your real boards and Pins are not there. Use
**Create a board** on the Compose page to bootstrap it — that button appears whenever the account has
no boards.

Switch to production with `PINTEREST_API_BASE=https://api.pinterest.com` once your app has Standard
access. Either switch requires reconnecting; tokens are not portable between environments. The
Connect page shows a badge whenever sandbox is active.

Two other causes of an empty board list, both confirmed against a live account:

- **Pinterest's newer *private* boards are invisible to API v5.** The `privacy` filter accepts
  `all, protected, public, public_and_secret, secret` — there is no "private", and such a board is
  missing under every value while `user_account` reports `board_count: 0`. Use a public or classic
  secret board.
- **A personal and a linked business profile are separate accounts** and can share a display name.
  The OAuth consent screen picks one.

Note that `.env` is only read by `run.ps1` / `run.sh`. Starting the app from your IDE or with a bare
`mvn spring-boot:run` silently uses the `application.yml` defaults instead.

---

## API

| Method   | Path                                            | Purpose                                        |
| -------- | ----------------------------------------------- | ---------------------------------------------- |
| `GET`    | `/api/auth/pinterest/status`                    | Configured? connected? which host?             |
| `GET`    | `/api/auth/pinterest/login-url`                 | Authorize URL to send the browser to           |
| `GET`    | `/api/auth/pinterest/callback`                  | Pinterest redirects here; 302s to the frontend |
| `DELETE` | `/api/auth/pinterest/disconnect`                | Forgets the stored tokens (local only)         |
| `GET`    | `/api/pinterest/accounts`                       | Connected accounts, without tokens             |
| `GET`    | `/api/pinterest/boards`                         | Boards, paginated by `bookmark`                |
| `POST`   | `/api/pinterest/boards`                         | Create a board (bootstraps an empty sandbox)   |
| `GET`    | `/api/pinterest/boards/{boardId}/sections`      | Sections of one board                          |
| `GET`    | `/api/pinterest/pins`                           | Posted Pins; optional `boardId`, paged by `bookmark` |
| `POST`   | `/api/pinterest/pins`                           | Create a Pin                                   |
| `GET`    | `/api/pinterest/pins/{pinId}`                   | Read a Pin back                                |

Errors all use one envelope. The field that matters is `reconnectRequired` — it means the token
cannot be refreshed and the user has to run the connect flow again:

```json
{
  "status": 401,
  "error": "Unauthorized",
  "message": "The Pinterest refresh token has expired. Reconnect the account.",
  "provider": "PINTEREST",
  "reconnectRequired": true,
  "timestamp": "2026-08-03T07:25:12Z",
  "path": "/api/pinterest/boards"
}
```

### Creating a Pin

```bash
curl -X POST http://localhost:8081/api/pinterest/pins \
  -H "Content-Type: application/json" \
  -d '{
        "boardId": "<board id>",
        "title": "Hello from BloomSocial",
        "description": "Posted via the Pinterest POC",
        "link": "https://bloomsocial.ai",
        "altText": "A test image",
        "imageUrl": "https://images.example.com/photo.jpg"
      }'
```

Supply **exactly one** image source: `imageUrl` (Pinterest fetches it, so it must be publicly
reachable — localhost will not work) or `imageBase64` + `imageContentType` (`image/jpeg`,
`image/png`, `image/gif`). Sending both, or neither, is a 400.

---

## Tests

```bash
cd backend && mvn test
```

45 tests covering the OAuth state machine, token refresh (including the non-rotating-refresh case
that would otherwise strand an account), the `media_source` union, response mapping, and the token
store's crash-safety and round-tripping.

---

## Security notes

- `backend/data/` is gitignored and holds **live access and refresh tokens in plaintext**. Do not
  commit it, and delete it when you are done testing.
- The POC has no authentication — every endpoint is open, because the single stored Pinterest account
  is effectively the session. Do not expose it beyond localhost.
- Disconnect is local only. Pinterest v5 has no revocation endpoint, so to actually revoke the grant
  remove the app from your Pinterest account settings.
