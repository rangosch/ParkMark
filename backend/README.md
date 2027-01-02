# KoaMark AI worker

Cloudflare Workers API for the existing Android cloud client. Uses Firebase ID
tokens, Firebase App Check, a tester UID allowlist and a SQLite Durable Object
to enforce three new requests per account per rolling 24 hours, and global
limits of 20/24h and 2/minute. One new request per UID per minute. Requests
that reach Gemini count even if it fails. No photos or notes are stored by
the Worker. The quota ledger holds SHA-256 UID hashes and timestamps.

## Why the previous Worker returned 401

The Worker was deployed with compatibility date 2026-12-01. Cloudflare
did not enable the fetch redirect error mode by default until 2026-12-22.
The old code called fetch with redirect: "error" before retrieving either
Google public key set. workerd reproduces the same TypeError before the
network call. Both Google fetches now use redirect: "manual" and reject
non-successful status codes without following redirects. This preserves
signature checks and prevents API-key forwarding. No Android rebuild needed.

## Deploy to the existing Worker (Windows PowerShell)

From the KoaMark repository root, with Node 22.19+ (Node 24 recommended),
the existing app/google-services.json, and the existing Wrangler login:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\backend\Deploy-ParkMark.ps1
```

The script generates a gitignored local configuration, runs all backend tests,
requires the existing deployment and required secret names, keeps remote
variables and deploys to the same Worker and quota namespace. It verifies
the public health revision. It does not change any billing or Android data.
The default mode is mock; use this to verify the allowance and the UID
authorization. Mock replies consume reservations but do not write notes.

If using a different Cloudflare account or Worker subdomain, pass explicit
-AccountId and -BackendUrl arguments. Do not deploy into a paid account
without reviewing costs. The checked-in template is disabled by default.

## Enable real Gemini only for synthetic test photos

Verify the project's eligibility and rate limits on Google AI Studio; do
not enable billing just to test. Use a dedicated Gemini API key restricted
to the Generative Language API. Set the key directly in Cloudflare; never
paste the key in chat, git, an APK, a command argument or a log.

```powershell
cd backend
npx wrangler secret put GEMINI_API_KEY --config wrangler.local.json
cd ..
powershell -NoProfile -ExecutionPolicy Bypass -File .\backend\Deploy-ParkMark.ps1 -Mode gemini -SyntheticImagesOnly
```

Only test with synthetic photos with no personal information, in an eligible
region and with adult testers. The free Gemini API terms restrict use of
personal data; the release AI flag stays off until privacy, billing, and
Play Integrity production requirements have been reviewed. The model is
gemini-3.5-flash-lite, as configured in the previous deployment; availability
and free-tier rates depend on the Google project.

To disable generation centrally:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\backend\Deploy-ParkMark.ps1 -Mode disabled
```

## Admin accounts

The optional `ADMIN_UIDS` secret (comma-separated Firebase UIDs) exempts those
accounts from the per-account, cooldown, global and paid monthly quotas. Paid
requests from an admin are billed without an app-side cap, so set a spend cap
in AI Studio. Never commit the UIDs.

## Testing

```sh
npm ci
npm test
npx wrangler deploy --dry-run
```

Tests cover JWT signatures, the project and App Check application identity,
quota boundaries, concurrent requests, failure modes, and the production
handler running inside actual workerd/Miniflare with a real SQLite Durable
Object and mock Google JWKS and Gemini server responses. No real tokens,
Google API keys, or personal photos are used. A real deployed end-to-end
test remains necessary after secrets and account access are configured.

From the backend directory, use `npx wrangler tail --config wrangler.local.json`
if debugging. Logs include safe fixed authentication stages and provider HTTP
status only. Do not log or share bearer tokens, App Check tokens, request
bodies, keys, tester UID lists or personal images.

Legacy direct Firebase AI Logic calls can bypass this backend; before
launch, disable that old route if not used elsewhere. Do not disable Auth,
App Check, Maps or the Generative Language API. Disable/revoke old debug
tokens after testing. Keep AI release disabled until requirements are met.

References:
- https://developers.cloudflare.com/workers/configuration/compatibility-flags/#reject-redirects-in-fetch
- https://firebase.google.com/docs/auth/admin/verify-id-tokens
- https://firebase.google.com/docs/app-check/custom-resource-backend
- https://ai.google.dev/gemini-api/terms

## Cloudflare GitHub automatic builds (existing Worker only)

Connect the existing `parkmark-ai` Worker in Settings > Builds (not Create Application).
Use repository `rangosch/ParkMark`, production branch `feature/firebase-auth`, root
directory `backend`, build command `npm test` and deploy command
`npx wrangler deploy --config wrangler.cloud.jsonc --keep-vars`.
Disable preview builds for this test Worker. Do not use the regular placeholder
`wrangler.jsonc` for automated production deployment. The cloud config declares
no runtime vars and preserves existing dashboard-managed vars via keep_vars,
including AI_MODE, Firebase IDs and quota limits. It requires TESTER_UIDS and
uses the existing Durable Object migration and binding. Configure runtime secrets
and mode only in Cloudflare; never commit credentials. Confirm the existing
Worker name, variables and secrets before connecting. Successful deployment
must be verified at /health and with an authenticated test account.

## Three-photo analysis and Android debug testing

The parking record can still hold five photos. Android sends only the first
three in display order; photos four and five remain local to the record.
Removing an earlier photo promotes the next photo into the AI selection.
The Worker rejects four or more input images before any quota reservation.

The Android debug app defaults to Gemini Free testing. Tap the debug-only mode selector to switch
between Mock (a fixed example; no network calls), Gemini Free (synthetic images
only), and Gemini Paid (separately approved adult testers). Restarting the
process returns to Gemini Free. Both real modes require authorization and consent. Existing server-side
mock mode and its quota behavior are unchanged.

The provider logs numerical token counts only when returned by Gemini; these
are diagnostics, not a dollar spending cap. Public AI and billing remain
disabled until separately reviewed and configured. Never log photos, notes,
vehicle details, or user identifiers in these metrics.

## Independent paid testing (disabled by default)

Use **different Google Cloud projects** for Gemini Free and Gemini Paid. Two
keys in the same billing-enabled project do not create separate free and paid
tiers. Keep the existing free project without billing and its key in
`GEMINI_API_KEY`. To prepare a separate paid test project, configure prepaid
billing and a small spend cap in AI Studio before enabling paid testing.
Do not enable automatic reload. Never use the future production project's
key for developer testing.

Set these only in the existing Worker dashboard after reviewing billing:
- `GEMINI_PAID_API_KEY`: secret from the separate billing-enabled test project.
- `GEMINI_PAID_MODEL`: e.g. `gemini-3.5-flash-lite`.
- `PAID_TESTER_UIDS`: secret containing only authorized adult tester Firebase UIDs.
- `PAID_TESTING_ENABLED`: `confirmed` (only after the prior steps).

The paid endpoints are `/v1/paid/allowance` and `/v1/paid/notes`. They require
Firebase Auth and App Check, use a separate quota ledger, never fall back to
the free endpoint/key, and allow at most 30 paid attempts per UTC calendar
month in total (including failed attempts), in addition to existing daily and
minute quotas. This request-count limit is not a guaranteed dollar spend cap.
Paid mode is unavailable if the same key is provided for both tiers.
Remove PAID_TESTING_ENABLED to turn off paid testing; AI_MODE=disabled stops
both live modes. There is no automatic switch from free to paid.
The release build remains disabled; paid test consent is separate from free
test consent and limited to the selected debug process/account.
