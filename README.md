# k24-app

Two separate Android apps for **k24-consol** (owner: Jahidul Hasan Jiyad / GWJIHAD):

| | User app | Admin app |
| --- | --- | --- |
| Module | `app` | `adminapp` (new, same repo) |
| Package name | `com.k24.rewards` | `com.k24.rewards.admin` |
| App label | `k24` | `k24 Admin` |
| Purpose | Offers in Chrome, points, manual bKash cash-out | Owner only: users, pending cash-outs with **Paid**, settings, ad-network manager |
| Earning UI | Yes | **No** — no offers, no balance screen, no cash-out request |
| Admin code / admin secret | **None** | Server-side gate only; no console secret in the APK |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | `adminapp/build/outputs/apk/debug/adminapp-debug.apk` |

The user app has **no admin code path**. The admin app has **no earning code**. Both use the same Firebase project **k24-consol** and the same server: `https://cloud-console-server-production.up.railway.app`.

The user app has **no WebView**. Offer links open in Chrome, or the system browser if Chrome is missing.

---

## 1. Firebase console (project k24-consol — do not create a new project)

Keep the existing web app and its web config unchanged. Add **two Android apps**:

1. Firebase console → project **k24-consol** → Project settings → **Add app** → **Android**.
2. First app package: `com.k24.rewards` · nickname `k24` · Register app.
3. Second app package: `com.k24.rewards.admin` · nickname `k24 Admin` · Register app.
4. Download **google-services.json** for each Android app and put it here (exact paths):
   - User app: `k24-app/app/google-services.json`
   - Admin app: `k24-app/adminapp/google-services.json`

   Both files are gitignored. Never commit them. The build uses the Google Services Gradle plugin when a file exists. Without the file, both modules still build and use the manual fallback constants in their `AppConfig.kt` (the app shows a Bangla/English setup message until Firebase values exist).
5. Authentication → Sign-in method → **Google** → Enable → Save.
6. Add SHA-1 fingerprints: from `k24-app` run `./gradlew signingReport`, copy the **SHA1** of the debug variant, and add it to **both** Android apps in Firebase (Project settings → Your apps → Add fingerprint). Add your release keystore SHA-1 too when you create one. Google Sign-In fails without the right SHA-1.
7. The web client ID (`client_type: 3` in `oauth_client`) is the same for both apps and is read automatically from each `google-services.json` (`default_web_client_id`).

If you truly cannot use `google-services.json`, fill the three `PASTE_` values in `AppConfig.kt` of each module. Do not put the web API key, console secret, OGAds key, postback secret or service account in either app.

## 2. Firestore rules

Firebase console → Firestore Database → **Rules** → replace everything with the full text of [`firestore.rules`](firestore.rules) → **Publish**.

The rules keep the existing site and admin page working and deny every client write/read to money, locks, ledger, payouts, postbacks, IP records, settings/ads_app and Play Integrity nonces. New in this phase: `integrity_nonces/{nonceHash}` is server-only.

## 3. Railway variables (cloud-console-server)

Keep your existing `CONSOLE_SECRET` (16+ characters), `ALLOW_ORIGIN=*` and `FIREBASE_SERVICE_ACCOUNT`. Set or check these:

| Variable | Required | Value / meaning |
| --- | --- | --- |
| `CONSOLE_SECRET` | yes | Existing long random secret. Used by the web admin page. Never put it in either APK. |
| `ALLOW_ORIGIN` | yes | `*` or your admin page URL. |
| `FIREBASE_SERVICE_ACCOUNT` | yes | Firebase console → Project settings → Service accounts → Generate new private key. Paste the whole JSON **as one line**. Needed by `/api/*` and `/admin/ads/*`. |
| `OWNER_UID` | optional | Default already `qUZTS31AyqbpGRpiTeAKV7wVLVo1`. Admin app tokens are accepted only for this uid **and** claim `admin === true`. |
| `PLAY_INTEGRITY_REQUIRED` | optional | Default `1` (enforced). Set `0` only for local tests or a temporary emergency pause. |
| `PLAY_INTEGRITY_ALLOW_SIDELOAD` | optional | Default off. `1` accepts `UNRECOGNIZED_VERSION` / `UNEVALUATED` app verdicts (only if you intentionally allow non-Play installs). Device verdict is still checked for the earning block. |
| `PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER` | optional | Default `417249442161` (project k24-consol). Returned to the app with each nonce. |
| `APP_PACKAGE_NAME` | optional | Default `com.k24.rewards` (the user app package that Play Integrity verifies). |
| `OGADS_API_KEY` | optional | OGAds Offer API key. Wins over the OGAds key saved in the admin page. |
| `POSTBACK_SECRET` | optional | OGAds postback secret override (16+ chars). Wins over the OGAds secret saved in the admin page. |
| `OGADS_API_URL` | optional | Default `https://appcomplete.org/api/v2`. |
| `OGADS_CTYPE` | optional | Default `1\|2` (CPI + CPA). |
| `BKASH_NUMBER` | optional | Shown/saved in Ads App settings. Wins over the admin-page value. |
| `USD_BDT_RATE` | optional | Default `120`. |
| `PUBLIC_BASE_URL` | optional | `https://cloud-console-server-production.up.railway.app`; used to build postback URLs. |
| `OFFERS_JSON` | optional | Fallback offers JSON array when OGAds has no live offers: `[{"id":"1","title":"...","description":"...","url":"https://...","payout":0.50}]`. |
| `IP_API_URL` | optional | Default `http://ip-api.com/json/`. |
| `IP_LOOKUP_DISABLED` | optional | `1` skips the VPN/datacenter lookup. Use only for local tests. |

`OFFER_NETWORKS` is no longer used. Networks now live in Firestore (`settings/ads_app.networks`) and are managed from the admin page or admin app. OGAds stays entry 1. The server reads the list for offers, postbacks and the admin apps. `OGADS_API_KEY`, `POSTBACK_SECRET` and `BKASH_NUMBER` env values override the saved OGAds/bKash values only.

Push the server to `main`; Railway redeploys. Check:

```sh
curl https://cloud-console-server-production.up.railway.app/health
# and, with your console secret:
curl https://cloud-console-server-production.up.railway.app/admin/ads/settings -H "X-Console-Secret: YOUR_SECRET"
```

## 4. Admin page steps (cloud-console, `admin.html`)

1. Open `/admin` (or `/admin.html`) and sign in with the owner admin.
2. **Server** tab → **My Server**: enter the Railway URL and `CONSOLE_SECRET` → **Save** → **Test connection**.
3. **Ads App** tab:
   - **Set owner admin claim**: the owner must have signed in once with the owner Gmail in the user app or admin app. Press the button. The server sets `admin=true` on uid `qUZTS31AyqbpGRpiTeAKV7wVLVo1` only. Then sign out and sign in again in the admin app.
   - **bKash number** → enter `01XXXXXXXXX` → **Save bKash settings**.
   - **Ad networks** → **+ Add network** → fill Network name, API key, Postback secret (16+ characters), Enabled → **Save network**.
   - Each network card shows **Edit**, **Disable/Enable**, **Delete**, masked API key/secret, source (env or saved), its **postback URL** and a **Copy postback URL** button. Disabling blocks that network's postback; deleting removes its postback (the last network cannot be deleted).
   - Paste each network's postback URL into that network's postback setting. URL shape:
     ```
     https://cloud-console-server-production.up.railway.app/postback/<networkId>?secret=<its secret>&user={aff_sub4}&txn={aff_sub5}&payout={payout}&offer={offer_id}&ip={session_ip}
     ```
     Every offer link already carries `aff_sub4=<Firebase uid>` and a fresh `aff_sub5` click id. **Check macro names in your network dashboard**; keep the meaning of `secret`, `user`, `txn`, `payout`. A postback with an unreplaced `{...}` macro, a wrong secret, a disabled network or a bad payout is rejected and never credited.
   - **Users** shows points, device hash, last seen, earning-block flags, and **Reset device lock** (also clears an earning block from root/emulator/Play Integrity). Use it only if a genuine user is blocked by mistake.
   - **Pending payouts** shows email, bKash number and taka. Send the bKash money first, then press **Paid**.

## 5. Admin app gate and what it shows

- Sign in with Google. The app sends **only** its Firebase ID token to `GET /admin/ads/me`.
- The server checks `uid == OWNER_UID` **and** custom claim `admin == true`. If either is missing, the app signs out, shows **"Not allowed"** and loads nothing.
- Nothing in the APK decides admin. The app stores no console secret, network API key, postback secret or service account.
- After access is confirmed: **Users** (with **Reset lock / earning block**), **Cash-outs** (pending list with **Paid**), **Settings** (bKash), **Networks** (Add network, Edit, Disable/Enable, Delete, Copy postback URL).
- To revoke access: Firebase console → Authentication → owner user → Custom claims, or set `admin=false` with the Admin SDK. The next token refresh (or app restart, which forces a fresh token) is denied.

## 6. Build the APKs

You need JDK 17 and Android SDK platform 35, build-tools 35.0.0.

```bash
cd k24-app
./gradlew assembleDebug
# user app:  app/build/outputs/apk/debug/app-debug.apk
# admin app: adminapp/build/outputs/apk/debug/adminapp-debug.apk
```

After the first build, run `./gradlew signingReport`, add the debug SHA1 to both Firebase Android apps, then install:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r adminapp/build/outputs/apk/debug/adminapp-debug.apk
```

Release builds have **R8 minify + resource shrink** on for both modules (`assembleRelease`). They are unsigned until you add your own signing config:

```bash
./gradlew assembleRelease
# app/build/outputs/apk/release/app-release-unsigned.apk
# adminapp/build/outputs/apk/release/adminapp-release-unsigned.apk
```

### Signature check (re-signed APK refuses to run)

Each app has `SignatureCheck.kt` (`app/.../SignatureCheck.kt`, `adminapp/.../SignatureCheck.kt`). Paste the lowercase SHA-256 (no colons) of **your** signing certificate into `allowedSha256` before shipping a release build. Find it with:

```bash
keytool -list -v -keystore YOUR_KEYSTORE.jks -alias YOUR_ALIAS | grep -i SHA256
# or on a signed APK:
apksigner verify --print-certs app-release.apk
```

- While the list is empty: **debug** builds skip the check (so the debug APK runs), **release** builds refuse to run.
- With your hash in the list: a re-signed or modified APK fails the check, shows a security message and never initializes Firebase or loads data.
- Add both the user-app and admin-app certificate hashes if they are signed with different keys.

## 7. Play Integrity, root/emulator and money security

- **Play Integrity (user app):** before bind and before cash-out the app asks the server for a one-time nonce, computes `requestHash = base64url(SHA-256(nonce))`, and requests a standard integrity token from Google Play (`StandardIntegrityManager`). The server decodes the token with `playintegrity.googleapis.com/v1/com.k24.rewards:decodeIntegrityToken`, checks the package, time (10 min), request hash and consumes the nonce (5 min TTL, single use). `PLAY_RECOGNIZED` is required by default. To make this pass on real phones, enable the **Play Integrity API** in Google Cloud project `k24-consol` and distribute the user app through Google Play (internal testing is enough for testing); sideloaded debug APKs normally get `UNRECOGNIZED_VERSION`, which the strict default rejects. For local tests set `PLAY_INTEGRITY_REQUIRED=0`; you can also set `PLAY_INTEGRITY_ALLOW_SIDELOAD=1` temporarily for direct installs.
- **Root / emulator (user app):** `DeviceRiskDetector` checks common root paths, `Build.TAGS` test-keys and emulator Build values. It never throws and never blocks the whole app. The flags go to the server on bind; the server sets a sticky `earningBlocked` flag that blocks **offers and postbacks only** (sign-in, heartbeat and cash-out of already-earned points still work). The owner can clear it with **Reset lock / earning block**.
- **Money:** points, balances, 50/50 split, cash-outs and network keys live only on the server/Firestore with client writes denied. The app never computes a balance. 100 points = 1 taka. Minimum cash-out 50 taka. 2 hours earn / 2 hours break by server clock. One phone ↔ one Google account. Max 2 accounts per IP; a third is held 24h. VPN/datacenter IP and account blocked 24h. Postbacks are idempotent by network + txn and reject a wrong secret, placeholder macros, wrong currency or bad payout.
- **Rate limits:** every `/api`, `/postback` and `/admin/ads` request is limited per IP (`/api` 240/min; nonce 20/min; bind 20/10min; cashout 15/10min; postback 180/min; admin 240/min; claim-owner 10/10min). Responses carry `Retry-After` and `code=RATE_LIMITED` on 429.
- **Admin auth:** the web admin page uses `X-Console-Secret`; the admin Android app uses only `Authorization: Bearer <Firebase ID token>`. Owner-token access requires uid `qUZTS31AyqbpGRpiTeAKV7wVLVo1` AND claim `admin === true`. Only the web page (console secret) can call `POST /admin/ads/claim-owner`.
- **R8:** release builds have minify and resource shrink on; both modules have `proguard-rules.pro`.

## 8. Bangla — ফোনে যা করবেন

1. **ইউজার অ্যাপ:** `app-debug.apk` ফোনে ইনস্টল করুন। অ্যাপ খুলে **Google দিয়ে সাইন ইন করুন** (আপনার নিজের Google একাউন্ট)।
2. **অ্যাডমিন অ্যাপ:** `adminapp-debug.apk` ইনস্টল করুন। **owner Gmail** দিয়ে সাইন ইন করুন।
3. প্রথমবার "Not allowed" দেখালে: কম্পিউটারে অ্যাডমিন পেজ খুলুন → **Server** ট্যাবে URL আর secret সেভ/টেস্ট করুন → **Ads App** ট্যাবে **Set owner admin claim** চাপুন → অ্যাডমিন অ্যাপে সাইন আউট করে আবার সাইন ইন করুন।
4. অ্যাডমিন অ্যাপে **Users**, **Cash-outs** (টাকা পাঠিয়ে **Paid** চাপুন), **Settings**, **Networks** (নতুন নেটওয়ার্ক যোগ, Edit, Disable, Delete, postback URL কপি) দেখাবে।
5. ইউজার অ্যাপে রুট করা বা এমুলেটর ফোনে সাইন ইন করলে আয় বন্ধ হবে; দরকার হলে অ্যাডমিন অ্যাপের **Users** থেকে **Reset lock / earning block** চাপুন।

## 9. What was not tested

- Real Google sign-in, real Play Integrity token verification, real OGAds offer API, real bKash payout and real-device install were **not** run (no Play Console/API setup, no real `google-services.json`, no OGAds account, no device in the build environment). Server logic was tested locally with 56 integration tests against Firebase Auth + Firestore emulators with `PLAY_INTEGRITY_REQUIRED=0`.
- Release APKs are **unsigned** and the signature hash list is empty, so release builds intentionally refuse to run until you add your certificate SHA-256 and sign them.
