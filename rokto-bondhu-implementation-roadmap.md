# Rokto-Bondhu — Implementation Roadmap

This turns the architecture you've already designed (Docker + Cloudflare Tunnel backend, PostGIS matching, WebRTC/PSTN masked calling, Facebook ingestion, Kotlin low-end client) into a build order for a solo developer. The sequencing matters more than the individual pieces — the goal is a working pilot in Dhaka before the full architecture is built out.

## 0. The one decision to make before writing code

Your design doc describes the *mature* system: H3 + Redis spatial indexing, WebRTC + coturn + PSTN masked relay, Facebook Graph API Lead Ads ingestion, all running simultaneously. Building all of it before you have a single real donor is the most common way solo projects stall for a year.

Recommended MVP cuts — build the simple version first, upgrade only when a real bottleneck shows up:

| Component | Full architecture (doc) | MVP v1 (build this first) | Upgrade trigger |
|---|---|---|---|
| Matching | H3 hexagon index + Redis GEOADD | Plain PostgreSQL + PostGIS `ST_DWithin` query | Donor table exceeds ~20k rows or query latency shows up in logs |
| Calling | WebRTC + coturn + PSTN masked fallback | Twilio Proxy (phone-to-phone masking, no app-side audio code) | You have paying/scaled usage and want to cut per-minute relay cost |
| Requester verification | OTP + requisition photo | OTP only, photo upload optional | Fake-request complaints start coming in |
| Facebook ingestion | Facebook Lead Ads + Graph API webhook (needs Meta app review) | A single pinned Google Form → Apps Script → your `/api/v1/external-request` endpoint | You've validated demand and want to remove the manual form step |
| SMS/OTP | Local Bangladeshi SMS gateway | Firebase Phone Auth | Firebase costs become material, or you need it to work without Google Play services |

Everything below assumes these MVP choices. The doc's fuller versions are noted as "v2" where relevant.

## Phase 1 (Weeks 1–2): Foundation

- Provision the Ubuntu server, install Docker + Docker Compose, set up `cloudflared` and a domain (`api.yourdomain.com`).
- Repo layout: `/backend` (Go or Node API), `/android` (Kotlin client), `/infra` (docker-compose.yml, coturn config, migrations).
- Minimal `docker-compose.yml`: `postgres/postgis`, `api_server`, `cloudflared`. Skip Redis and coturn for now — nothing needs them yet.
- Add `deploy.resources.limits.memory` on every service from day one so this can't take down whatever else runs on the same box.

## Phase 2 (Weeks 3–5): Backend core

- Create the `donors` and `blood_requests` tables from your schema, including the proxy-request columns (`is_proxy_request`, `creator_user_id`, `patient_name`, `hospital_attendant_phone`) from the start — retrofitting these later means a painful migration on live data.
- Add GIST spatial indexes on both `location` columns immediately.
- Auth: Firebase Phone Auth for OTP (fastest to integrate, free tier is generous).
- Core REST endpoints:
  - `POST /register` — name, blood group, phone, location
  - `PATCH /donor/availability` — toggle available/cooldown
  - `POST /requests` — create request, `for_self` or `for_other` (proxy fields)
  - `GET /requests/nearby` — `ST_DWithin` query filtered by blood group + `last_donated_at > 90 days` + `is_available`
  - `POST /requests/{id}/accept`, `POST /requests/{id}/complete`
  - Self-matching lockout: `WHERE donor_id != request_creator_id AND donor_phone != patient_contact_phone`
- FCM integration for push (this one you can't skip or defer — it's how donors get woken up on low-end phones with sleeping background processes).

## Phase 3 (Weeks 6–9): Android client MVP

- Kotlin, XML views (no Compose), single-activity + fragments, ConstraintLayout only — this is where the <5MB / low-RAM discipline has to start, not get retrofitted later.
- Screens to build in this order: OTP onboarding → home dashboard (donor toggle + emergency button) → 3-tap request flow (blood group → for self/other → location+broadcast) → nearby donor list → accept/match screen.
- For the call button in v1: don't build WebRTC yet. Have "I Can Donate" trigger a backend call to Twilio Proxy, which returns a masked number pair — the app just dials it like a normal phone call. This gets you 100% of the privacy benefit with none of the WebRTC/coturn/STUN complexity.
- Wire up FCM receipt → local notification with the heartbeat chime.
- Test on an actual 2GB RAM device (or an emulator profile matching one) from the first working build, not at the end.

## Phase 4 (Weeks 10–12): Safety, verification, proxy flow

- Requisition slip upload via CameraX → Cloudflare R2 (cheap, S3-compatible, no egress fees).
- Pre-donation 5-second checklist (antibiotics, fever, tattoo/piercing, pregnancy) as a mandatory tap-through before "Accept."
- Proxy request UI ("Myself" vs "Someone Else" with attendant phone + ward number).
- Bangla speech-to-text for the location field (Android's native Speech Recognizer) — this is a small addition with outsized impact on the illiteracy-barrier problem you flagged.

## Phase 5 (Weeks 13–14): Retention & gamification

- Digital Donor Card screen (units donated, badges, cooldown countdown).
- Scheduled push reminder job: "You're eligible today — 3 patients near you need your blood group."
- Share-to-Facebook card export — cheap viral loop given your target demographic is already Facebook-native.

## Phase 6 (Weeks 15–16): Hardening

- Enable R8 full-mode shrinking, confirm APK size, split by ABI (arm64-v8a / armeabi-v7a).
- Add Firebase Crashlytics.
- Basic rate limiting on `/requests` and OTP endpoints (prevent prank-request spam without waiting for it to become a real problem).
- Load-test the nearby-donor query with a seeded dataset of ~5–10k fake donors to sanity-check PostGIS before you need Redis/H3.

## Phase 7 (Weeks 17–18): Facebook ingestion (MVP version)

- Pin a single Google Form in the target Facebook group. Apps Script pushes JSON to `/api/v1/external-request` on submit.
- Geocode the typed hospital name via OpenStreetMap Nominatim (free) rather than Google Geocoding to start.
- Defer the full Facebook Lead Ads / Graph API webhook (Option A in your doc) — it requires Meta app review and isn't worth the approval overhead until the form-based version proves the ingestion pipeline works.

## Phase 8: Pilot launch

- Launch in one district: Dhaka University campus + Shahbagh hospital belt, matching your own Phase-1 roadmap.
- Reach out to Badhan and Sandhani for donor roster digitization rather than cold hospital outreach — this sidesteps the "Dalal" resistance problem by routing around hospital lobby politics entirely.
- Track one metric only for this phase: match time under 15 minutes. Everything else is noise until that number is real.

## Phase 9: Scale triggers (build only when actually needed)

- Add Redis + Uber H3 indexing once donor count or request volume actually strains the plain PostGIS query — not before.
- Add WebRTC in-app calling (with free Google STUN + OpenRelay/Metered TURN fallback, per your Cloudflare Tunnel research) once you want to cut Twilio per-minute costs at volume.
- Add the local Bangladeshi SMS gateway as an OTP fallback once Firebase costs or reliability become a measured issue.
- Pursue DGHS formal endorsement (your Phase 3) only after you have real telemetry from Phases 1–2 to present.

## This week — 3 concrete actions

1. Provision the Ubuntu server, install Docker, set up the Cloudflare Tunnel and domain.
2. Init the repo (`/backend`, `/android`, `/infra`) and commit a minimal `docker-compose.yml` with just Postgres/PostGIS + the API skeleton.
3. Write the migration for `donors` and `blood_requests` (with proxy-request columns included from the start) and get one endpoint (`POST /register`) responding end-to-end.

## Carried-over risk checklist

- **Fake requests / prank calls**: OTP is enough for v1; add requisition-photo requirement only if abuse actually shows up.
- **Donor retention**: the 90-day cooldown reminder push is your main lever — build it in Phase 5, don't skip it.
- **Female donor participation**: surface "your number is never shown to anyone" as a first-run message, not buried in settings.
- **Dalal resistance**: onboard through Badhan/Sandhani/university networks, not hospital administration.
- **Illiteracy barrier**: voice input for location is a small build (Phase 4) relative to its impact — don't deprioritize it.
