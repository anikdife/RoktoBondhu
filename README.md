# Rokto-Bondhu — Backend (MVP)

This is the Phase 1-2 build from `rokto-bondhu-implementation-roadmap.md`: the Ubuntu/Docker foundation and the core Go API (donor registration, availability, blood requests, matching, masked calling, push notifications, external form ingestion). The Android client (Phase 3) is now built too -- see `android/README.md`.

## Important: this was written without a local Go toolchain

I built this in a sandboxed environment that has no root access (so no `apt install golang-go`) and no network access to `go.dev` / `dl.google.com` (so no manual Go install either). That means **none of this Go code has been compiled or run** — it's been written and manually reviewed carefully, but you should treat first-build errors as expected, not alarming. Before you rely on this:

```bash
cd backend
go mod tidy   # generates go.sum -- needs internet access
go build ./...
go vet ./...
```

Fix whatever `go build` surfaces (should be minor — import typos, that class of thing) before moving on. I'd recommend treating this as a strong first draft that needs one real compile-and-fix pass on a machine with Go installed, not as finished, verified code.

## Repo layout

```
rokto/
  backend/
    cmd/api/main.go              -- entrypoint, wires everything together
    internal/
      config/                    -- env var loading
      db/                        -- pgxpool connection
      models/                    -- Donor, BloodRequest structs
      auth/                      -- Firebase phone-auth token verification (stdlib only, no SDK)
      store/                     -- all SQL lives here
      notify/                    -- FCM push (stdlib-only service-account OAuth2 + HTTP v1 send)
      calling/                   -- Twilio Proxy masked-calling client
      geo/                       -- Nominatim geocoding
      api/                       -- HTTP routing, middleware, handlers
    migrations/0001_init_schema.sql
    Dockerfile
    go.mod
  infra/
    docker-compose.yml
    secrets/                     -- put firebase-service-account.json here (gitignored)
  .env.example
```

## What was deliberately simplified vs. the full design doc

Per the roadmap's Phase 0 scoping call: this uses plain PostgreSQL/PostGIS `ST_DWithin` for matching (no Redis/H3 yet — add that only once you actually have scale), and Twilio Proxy for masked calling as the *primary* mechanism (no WebRTC/coturn signaling server yet — that's a v2 upgrade). Facebook ingestion is the simple webhook path (Option B), not the Facebook Lead Ads/Graph API integration, which needs a Meta app review you don't want to block on yet.

## Accounts you need to create before this actually works end-to-end

1. **Firebase project** (free tier is fine): console.firebase.google.com → create project → Authentication → Sign-in method → enable **Phone**. Then Project Settings → Service Accounts → **Generate new private key** → save as `infra/secrets/firebase-service-account.json`. This key is used server-side for two things: verifying phone-auth ID tokens (project ID only, no key needed) and sending FCM push (needs the key).
2. **Twilio account** (optional to start — leave blank and the app runs with masked calling disabled/stubbed): console.twilio.com → create a **Proxy Service** under Proxy → Services → copy its SID, your Account SID, and Auth Token into `.env`.
3. Nothing else needs an account — Nominatim (geocoding) is free/keyless, and there's no Facebook step until you get to Phase 7 of the roadmap.

## Running locally without Docker

```bash
cd backend
go mod tidy
export DATABASE_URL="postgres://postgres:yourpassword@localhost:5432/roktobondhu?sslmode=disable"
export FIREBASE_PROJECT_ID="your-firebase-project-id"
export GOOGLE_SERVICE_ACCOUNT_FILE="../infra/secrets/firebase-service-account.json"  # optional
go run ./cmd/api
```

You'll need a Postgres+PostGIS instance reachable at that `DATABASE_URL` with `migrations/0001_init_schema.sql` applied — easiest is to just run the Docker Compose Postgres service alone (`docker compose up postgres`) and point at `localhost:5432`.

## Running with Docker Compose

```bash
cp .env.example infra/.env
# edit infra/.env with real values
# put your firebase-service-account.json in infra/secrets/

cd infra
docker compose --env-file .env up -d --build
curl http://localhost:8080/healthz
```

## Cloudflare Tunnel

Once you have a tunnel token (Cloudflare dashboard → Zero Trust → Networks → Tunnels → create → note the token), uncomment the `cloudflared` service block in `infra/docker-compose.yml`, set `CLOUDFLARE_TUNNEL_TOKEN` in `infra/.env`, and point the tunnel's public hostname at `http://api:8080` (Docker's internal network — no port needs to be open on your firewall).

## API reference

All endpoints except `/healthz` and `/api/v1/external-request` require `Authorization: Bearer <firebase-id-token>` (the ID token your Android client gets back from Firebase phone-auth sign-in).

| Method & Path | Purpose |
|---|---|
| `GET /healthz` | Liveness check, no auth |
| `POST /api/v1/register` | Create/update your donor profile: `{full_name, blood_group, lat, lng, fcm_token}` |
| `GET /api/v1/donor/me` | Your profile + cooldown days remaining |
| `PATCH /api/v1/donor/availability` | Toggle donor availability: `{is_available, lat, lng, fcm_token}` |
| `POST /api/v1/requests` | Broadcast an emergency request: `{for_self, patient_name?, attendant_phone?, hospital_name, blood_group, bags_needed, lat, lng}` |
| `GET /api/v1/requests/nearby?lat=&lng=&radius_km=` | Pending requests matching your blood group near you |
| `GET /api/v1/requests/mine` | Requests you created |
| `POST /api/v1/requests/{id}/accept` | "I Can Donate" — matches you, opens a masked-calling session |
| `POST /api/v1/requests/{id}/complete` | "Mark as Completed" — closes the call, advances your 90-day cooldown |
| `POST /api/v1/external-request` | Google Form/Apps Script webhook ingestion. Requires `X-Webhook-Secret` header |

## Trying the full flow with curl

Firebase ID tokens are normally minted client-side after a phone-auth sign-in — for manual testing without an Android app yet, use the [Firebase Auth REST API](https://firebase.google.com/docs/reference/rest/auth) with a test phone number (Firebase lets you configure test numbers with a fixed OTP in the console, under Authentication → Sign-in method → Phone numbers for testing, so you're not sending real SMS while developing).

```bash
TOKEN_DONOR="<firebase id token for donor's phone>"
TOKEN_REQUESTER="<firebase id token for requester's phone>"

# Register a donor
curl -X POST localhost:8080/api/v1/register \
  -H "Authorization: Bearer $TOKEN_DONOR" -H "Content-Type: application/json" \
  -d '{"full_name":"Karim","blood_group":"O+","lat":23.7280,"lng":90.3900,"fcm_token":"dummy-token"}'

# Register a requester and immediately broadcast a request
curl -X POST localhost:8080/api/v1/register \
  -H "Authorization: Bearer $TOKEN_REQUESTER" -H "Content-Type: application/json" \
  -d '{"full_name":"Sadia","blood_group":"A+","lat":23.7290,"lng":90.3910,"fcm_token":"dummy-token-2"}'

curl -X POST localhost:8080/api/v1/requests \
  -H "Authorization: Bearer $TOKEN_REQUESTER" -H "Content-Type: application/json" \
  -d '{"for_self":true,"hospital_name":"Dhaka Medical College Hospital","blood_group":"O+","bags_needed":1,"lat":23.7285,"lng":90.3905}'

# Donor sees it nearby
curl "localhost:8080/api/v1/requests/nearby?lat=23.7280&lng=90.3900" -H "Authorization: Bearer $TOKEN_DONOR"

# Donor accepts (use the id from the previous response)
curl -X POST localhost:8080/api/v1/requests/<id>/accept -H "Authorization: Bearer $TOKEN_DONOR"

# Donor marks complete
curl -X POST localhost:8080/api/v1/requests/<id>/complete -H "Authorization: Bearer $TOKEN_DONOR"
```

## Known limitations to fix before a real pilot

The rate limiter is in-memory and per-process (fine for one instance, resets on restart — revisit if you ever run multiple API replicas). There's no automated migration tool beyond the first-boot SQL bootstrap — schema changes after that need `golang-migrate` or similar. There are no automated tests yet. None of this has been load-tested. All of this is expected for an MVP pass and is called out explicitly in the roadmap's Phase 6 (hardening) and Phase 9 (scale triggers).

## What's next

See `rokto-bondhu-implementation-roadmap.md`, Phase 3 onward: the Android client (Kotlin, low-end device targets), the requisition-photo/pre-screening safety flow, gamification, and the pilot launch plan.
