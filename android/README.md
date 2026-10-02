# Rokto-Bondhu — Android Client (MVP)

The Phase 3 build from the roadmap: Kotlin, XML views (no Compose), single-Activity-per-screen. This talks to the `backend/` API from the previous pass.

## Important: this was written without an Android SDK / Gradle in the sandbox

Same caveat as the backend: I built this without being able to run Gradle, so **none of this has been built or run on a device/emulator**. I did do what verification I could without the toolchain:

- Parsed all 20 XML files to confirm they're well-formed (caught and fixed one real bug this way -- an XML comment containing `--`, which is illegal in XML and would have failed the build).
- Checked every Kotlin file for balanced braces/parens/brackets.
- Cross-checked every `binding.viewId` reference in every Activity/Adapter against the actual `android:id` values in its layout XML -- no mismatches.
- Cross-checked every `R.string.*` / `R.color.*` / `R.drawable.*` reference against what's actually declared in `values/` and `drawable/`.
- Cross-checked the manifest's activity/service class names against the actual Kotlin files and packages.

That catches structural mistakes but not everything a real Gradle sync + build would (dependency version conflicts, deprecated API usage, resource linking edge cases). Open this in Android Studio and let Gradle sync before assuming it's clean -- and lean on the Gradle/AGP upgrade assistant if it suggests newer versions than the ones pinned here.

## Why no Retrofit/OkHttp/Moshi/Compose/Navigation

Every dependency in `app/build.gradle.kts` is either unavoidable (Firebase Auth + Messaging for phone-OTP and push, Play Services Location for GPS) or bare AndroidX UI essentials (core-ktx, appcompat, material, constraintlayout, recyclerview). Networking is a hand-rolled `ApiClient` over `HttpURLConnection` + `org.json` instead of Retrofit/OkHttp/Moshi/Gson -- this matches the design doc's extreme-size philosophy, and just as importantly, it's a smaller surface for a hand-written-without-a-compiler mistake to hide in than a stack of annotation-processed libraries whose exact current APIs I can't verify against by actually building. Same logic for skipping Jetpack Navigation (plain `startActivity`/`Intent` between 7 Activities) and Coroutines (plain background-thread-+ `Handler.post` callbacks in `ApiClient`).

## Before you can actually run this

1. **Firebase app registration.** `app/google-services.json` targets Firebase project `rokto-bondhu-790d8` and Android application ID `com.roktobondhu.android`. In Firebase Console → Project Settings → Your apps → `com.roktobondhu.android`, register the SHA-1 and SHA-256 fingerprint for every certificate used to sign an installed build, then download a fresh `google-services.json` after making changes. The Firebase project must match the backend's `FIREBASE_PROJECT_ID`.
   - Local debug certificate: SHA-1 `9E:E5:1D:E6:E8:3F:70:31:CE:76:83:A9:8E:3E:E4:DA:96:9A:50:E6`; SHA-256 `F1:63:0B:1E:E1:3A:C8:25:75:F0:ED:54:5A:78:8A:EC:25:24:08:DC:B2:B6:D2:3F:FD:A8:B9:8F:DF:1A:BB:AE`.
   - Local release APK certificate: SHA-1 `5B:4A:F0:CC:97:24:75:BF:18:26:EA:69:9F:94:E5:E3:4E:32:DA:9E`; SHA-256 `ED:99:EF:F9:19:E2:28:C4:27:25:D2:38:ED:3D:53:82:DE:18:D4:13:D3:6C:A4:BC:02:75:95:19:A2:D8:1B:41`.
   - For a Google Play testing build, also copy both fingerprints from Play Console → Setup → App integrity → App signing key certificate. Play signs delivered builds with its app-signing certificate, which is different from the local upload/release certificate.
2. **Backend endpoint.** Debug and release builds currently use `https://rokto.scholarpath.au`. Confirm that this endpoint is reachable before testing sign-in beyond the Firebase OTP step.
3. **Firebase Console → Authentication → Sign-in method → Phone**, and add a couple of test phone numbers with fixed OTPs there while developing, so you're not burning real SMS.

## What's deliberately not built yet

Requisition-slip photo upload (CameraX + Cloudflare R2) isn't wired up -- the backend doesn't have a file-upload endpoint yet either, so this was left out on both ends rather than building a UI with nowhere to send the file. The pre-donation 5-second safety checklist (antibiotics/fever/tattoo/pregnancy) from roadmap Phase 4 isn't in this pass. There's no real-time push-driven status update on the broadcast/match screens -- `BroadcastStatusActivity` polls `GET /requests/mine` every 5 seconds instead, which is simple and works but isn't instant. No QR code on the Digital Donor Card (decorative feature, didn't want to add a dependency just for that in an MVP). No automated tests, no ProGuard/R8 rules beyond the defaults.

## Screens built (matches the design doc's 5-screen UI blueprint)

`PhoneAuthActivity` (OTP sign-in) → `RegisterActivity` (name, blood group grid, GPS capture) → `HomeActivity` (Tactical Home Dashboard: availability toggle, emergency CTA, nearby requests feed, donor card summary) → `CreateRequestActivity` (3-step blood-group → self/other → hospital+location broadcast, with Bangla voice input on the hospital field) → `BroadcastStatusActivity` (radar-style waiting screen) → `MatchActivity` (masked call via `ACTION_DIAL`, mark-completed) → `DonorCardActivity` (badges, lives impacted, cooldown, share).

## Next steps

Open `android/` as a project in a recent Android Studio, let it sync, fix whatever the real Gradle/Kotlin compiler surfaces (expect this to be minor), swap in your real `google-services.json`, and run it against your docker-compose backend via an emulator. Then work through the "what's deliberately not built yet" list above, roughly in the order the roadmap's Phase 4-6 lay out.
