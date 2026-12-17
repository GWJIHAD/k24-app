# k24-app

Two separate Android apps for **k24-consol** (owner: Jahidul Hasan Jiyad / GWJIHAD):

| | User app | Admin app |
| --- | --- | --- |
| Module | `app` | `adminapp` (new, same repo) |
| Package name | `com.k24.rewards` | `com.k24.rewards.admin` |
| App label | `CS EARNING HUB` | `CSCODEX ADMIN` |
| Purpose | Offers in the app's own browser, points, manual bKash cash-out | Owner only: users, pending cash-outs with **Paid**, settings, ad-network manager |
| Earning UI | Yes | **No** — no offers, no balance screen, no cash-out request |
| Admin code / admin secret | **None** | Server-side gate only; no console secret in the APK |
| Release APK (signed) | `app/build/outputs/apk/release/app-release.apk` | `adminapp/build/outputs/apk/release/adminapp-release.apk` |

The user app has **no admin code path**. The admin app has **no earning code**. Both use the same Firebase project **k24-consol** and the same server: `https://cloud-console-server-production.up.railway.app`.

The user app has **one WebView**, `AdBrowserActivity`: its own locked-down in-app browser for ads. Offer links open there, so the user does not need Chrome. The admin app has no WebView. The in-app browser allows https only, blocks file/content access, mixed content, new windows and SSL errors, uses no JavaScript bridge, and turns third-party cookies and geolocation off.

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
6. Add SHA-1 fingerprints: the release keystore SHA-1 `AE:AA:B6:1D:34:39:65:48:4F:67:B1:15:DE:6C:69:1E:0B:82:06:BC` (keystore `k24-signing.jks`, alias `k24`) must be registered for **both** Android apps in Firebase (Project settings → Your apps → Add fingerprint). Google Sign-In fails with code 10 without the right SHA-1.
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
| `IP_API_URL` | optional | Primary country lookup URL, default `https://ipwho.is/` (HTTPS, no key, client IP appended). |
| `IP_COUNTRY_URL` | optional | Fallback country lookup URL, default `https://api.country.is/`. |
| `IP_LOOKUP_TIMEOUT_MS` | optional | Default `3000`. |
| `ALLOWED_COUNTRY` | optional | Default `BD` (Bangladesh). Only this country may use the app; other countries get `403 FOREIGN_NETWORK`. Lookup failure = allow. |
| `IP_LOOKUP_DISABLED` | optional | `1` skips the country lookup. Use only for local tests. |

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
   - **Users** shows name, email, the 12-character Device ID, accounts on the device (`1/1`), Allow logout ON/OFF, points, last seen and earning-block flags. Search box finds a user by the Device ID code they send you (spaces/dashes are fine). **Allow logout** switch (default OFF) turns the user-app logout button on/off. **Reset lock** removes that user from the phone lock (the phone becomes free for one Gmail again) and clears root/emulator/Play Integrity earning blocks. Use it only if a genuine user is blocked by mistake.
   - **Pending payouts** shows email, bKash number and taka. Send the bKash money first, then press **Paid**.

## 5. Admin app gate and what it shows

- Sign in with Google. The app sends **only** its Firebase ID token to `GET /admin/ads/me`.
- The server checks `uid == OWNER_UID` **and** custom claim `admin == true`. If either is missing, the app signs out, shows **"Not allowed"** and loads nothing.
- Nothing in the APK decides admin. The app stores no console secret, network API key, postback secret or service account.
- After access is confirmed: **Users** (search by 12-character Device ID / name / email; each card shows name, email, Device ID, accounts on the phone `1/1`, Allow logout state, Earning blocked, points, last seen; buttons **Allow logout ON/OFF** and **Reset lock / earning block**), **Cash-outs** (pending list with **Paid**), **Settings** (bKash), **Networks** (Add network, Edit, Disable/Enable, Delete, Copy postback URL).
- The user app has no logout button by default. Only after **Allow logout ON** for that user, a **লগ আউট** button appears on the user app's **প্রোফাইল** tab. The server rejects `POST /api/logout` with `403 LOGOUT_NOT_ALLOWED` while the switch is OFF.
- To revoke access: Firebase console → Authentication → owner user → Custom claims, or set `admin=false` with the Admin SDK. The next token refresh (or app restart, which forces a fresh token) is denied.

## 6. Build the APKs

You need JDK 17 and Android SDK platform 35, build-tools 35.0.0.

Put the release keystore `k24-signing.jks` (alias `k24`) in `k24-app/` and create `k24-app/keystore.properties` (both are gitignored):

```properties
storeFile=k24-signing.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=k24
keyPassword=YOUR_KEY_PASSWORD
```

The same values can be given as `K24_RELEASE_STORE_FILE`, `K24_RELEASE_STORE_PASSWORD`, `K24_RELEASE_KEY_ALIAS`, `K24_RELEASE_KEY_PASSWORD`. Build the signed release APKs (R8 minify + resource shrink on):

```bash
cd k24-app
./gradlew assembleRelease
# user app:  app/build/outputs/apk/release/app-release.apk   (versionCode 29955583)
# admin app: adminapp/build/outputs/apk/release/adminapp-release.apk (versionCode 29955780)
```

Check the signer certificate before publishing:

```bash
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
# SHA-1 must be AE:AA:B6:1D:34:39:65:48:4F:67:B1:15:DE:6C:69:1E:0B:82:06:BC
```

Install with `adb install -r app/build/outputs/apk/release/app-release.apk` (same release key = update). An app signed with a different key (for example a debug build) must be uninstalled once before the first release install.

### Signature check (re-signed APK refuses to run)

Each app has `SignatureCheck.kt` (`app/.../SignatureCheck.kt`, `adminapp/.../SignatureCheck.kt`). `allowedSha256` holds the lowercase SHA-256 (no colons) of the release certificate `02272cd478fbb278b2b7f7aa2623e0b3a2a3cacd87beac0781ddd63819689944`.

- With the hash in the list: a release APK signed by another key, or a modified APK, fails the check, shows a security message and never initializes Firebase or loads data.
- Debug builds signed with the debug key are also rejected while the list holds only the release hash. Use release builds for testing Google Sign-In.

## 7. Play Integrity, root/emulator and money security

- **Play Integrity (user app):** before bind and before cash-out the app asks the server for a one-time nonce, computes `requestHash = base64url(SHA-256(nonce))`, and requests a standard integrity token from Google Play (`StandardIntegrityManager`). The server decodes the token with `playintegrity.googleapis.com/v1/com.k24.rewards:decodeIntegrityToken`, checks the package, time (10 min), request hash and consumes the nonce (5 min TTL, single use). `PLAY_RECOGNIZED` is required by default. To make this pass on real phones, enable the **Play Integrity API** in Google Cloud project `k24-consol` and distribute the user app through Google Play (internal testing is enough for testing); sideloaded debug APKs normally get `UNRECOGNIZED_VERSION`, which the strict default rejects. For local tests set `PLAY_INTEGRITY_REQUIRED=0`; you can also set `PLAY_INTEGRITY_ALLOW_SIDELOAD=1` temporarily for direct installs.
- **Root / emulator (user app):** `DeviceRiskDetector` checks common root paths, `Build.TAGS` test-keys and emulator Build values. It never throws and never blocks the whole app. The flags go to the server on bind; the server sets a sticky `earningBlocked` flag that blocks **offers and postbacks only** (sign-in, heartbeat and cash-out of already-earned points still work). The owner can clear it with **Reset lock / earning block**.
- **Money:** points, balances, 50/50 split, cash-outs and network keys live only on the server/Firestore with client writes denied. The app never computes a balance. 100 points = 1 taka. Minimum cash-out 50 taka. Daily earning allowance: 6 hours per Asia/Dhaka calendar day, usable at any time (no fixed earn/break cycle); server counts active time and resets at Dhaka midnight. **One Gmail per phone** (`device_locks/{deviceId}` holds one uid + bound email; any other Gmail gets `409 DEVICE_LOCKED`). One Gmail stays on one phone. There is **no per-IP account limit** and **no 24h IP/VPN ban**: the same Wi-Fi/network can have unlimited accounts on different phones. Postbacks are idempotent by network + txn and reject a wrong secret, placeholder macros, wrong currency or bad payout; postbacks are rejected with `daily_limit` when the day's 6 hours are used up.
- **Bangladesh-only network:** bind, heartbeat, offers and cash-out call `guardNetwork`. The server takes the real client IP (leftmost `X-Forwarded-For`), looks up the country with `https://ipwho.is/` (fallback `https://api.country.is/`) and blocks only when the country is known and not `BD` (`403 FOREIGN_NETWORK`, clear Bangla message). Free proxy/hosting flags are not trusted (they wrongly blocked normal BD mobile IPs), lookup failures allow the request, and nothing is written to `ip_accounts` or `bannedUntil`. So a normal Bangladeshi mobile/Wi-Fi user cannot be locked out for 24h. The app shows the error card and a "সংযোগ বন্ধ আছে" title with a retry button instead of a stuck loading timer.
- **Bound Gmail:** the first Gmail bound to a phone stays bound (`device_locks/{deviceId}.email`). Before sign-in the app calls `POST /api/device/who` with androidId + fingerprint. On the sign-in screen it shows "এই ফোনে বাঁধা Gmail: …". Tapping Google login tries silent sign-in first, so the same bound Gmail signs in again with one tap; any other Gmail returned by the chooser is rejected by the app and by the server (`device_bound_other_email`). The same Gmail on the same phone always logs in normally. Only **Reset lock** in the admin app releases the bound Gmail.
- **Device ID code:** the server creates one stable 12-character code per phone (`A-Z`, `2-9`; no `0/O/1/I/L`), stores it on `device_locks/{deviceId}` and `users/{uid}`. The user app shows it on the **প্রোফাইল** tab with a copy button; the admin app shows it on each Users card.
- **Logout:** no logout button in the user app by default. `users/{uid}.allowLogout` defaults to false. Only the admin app (owner claim) can flip it with `POST /admin/ads/users/:uid/allow-logout`. When ON the user can log out and sign in again any number of times; when OFF the server rejects `POST /api/logout`.
- **Rate limits:** every `/api`, `/postback` and `/admin/ads` request is limited per IP (`/api` 240/min; nonce 20/min; bind 20/10min; cashout 15/10min; postback 180/min; admin 240/min; claim-owner 10/10min). Responses carry `Retry-After` and `code=RATE_LIMITED` on 429.
- **Admin auth:** the web admin page uses `X-Console-Secret`; the admin Android app uses only `Authorization: Bearer <Firebase ID token>`. Owner-token access requires uid `qUZTS31AyqbpGRpiTeAKV7wVLVo1` AND claim `admin === true`. Only the web page (console secret) can call `POST /admin/ads/claim-owner`.
- **R8:** release builds have minify and resource shrink on; both modules have `proguard-rules.pro`.

## 8. Bangla — ফোনে যা করবেন

1. **ইউজার অ্যাপ:** নতুন `app-release.apk` ইনস্টল করুন (নতুন লোগো ও নাম **CS EARNING HUB**)। অ্যাপ খুলে **Google দিয়ে সাইন ইন করুন**।
2. **অ্যাডমিন অ্যাপ:** নতুন `adminapp-release.apk` ইনস্টল করুন (নতুন লোগো ও নাম **CSCODEX ADMIN**)। **owner Gmail** দিয়ে সাইন ইন করুন।
3. প্রথমবার "Not allowed" দেখালে: অ্যাডমিন পেজ → **Server** ট্যাবে URL আর secret সেভ/টেস্ট → **Ads App** ট্যাবে **Set owner admin claim** চাপুন → অ্যাডমিন অ্যাপে সাইন আউট করে আবার সাইন ইন করুন।
4. ইউজার অ্যাপে **প্রোফাইল** ট্যাবে (নিচের বাম দিকের পঞ্চম আইকন) ১২ অক্ষরের **ডিভাইস আইডি** দেখা যাবে, যেমন `ABCD 2345 EFGH`। পাশে **কোড কপি করুন** বাটন আছে। ইউজার এই কোডটি আপনাকে পাঠালে অ্যাডমিন অ্যাপের **Users** ট্যাবের সার্চ বক্সে বসিয়ে **Search** চাপুন।
5. অ্যাডমিন অ্যাপের **Users** ট্যাবে প্রতিটি ইউজারের নাম, ইমেইল, ডিভাইস আইডি, ওই ফোনে কতটি একাউন্ট (`1/1`), **Allow logout: OFF/ON**, আয় বন্ধ আছে কিনা, পয়েন্ট দেখা যাবে।
6. **Allow logout** বাটন চাপলে ডায়ালগ আসবে → **Allow** চাপলে ওই ইউজারের প্রোফাইলে **লগ আউট** বাটন চালু হবে; আবার চাপলে বন্ধ হবে। ডিফল্ট সব ইউজারের জন্য বন্ধ।
7. লগ আউট করে ইউজার আবার Google বাটনে চাপলে ওই একই Gmail দিয়েই সাইন ইন হবে। অন্য কোনো Gmail ওই ফোনে গ্রহণ হবে না। ফোনে নতুন Gmail দিয়ে আইডি খুলতে হলে আগে অ্যাডমিন অ্যাপ থেকে **Reset lock / earning block** চাপতে হবে।
8. **Reset lock / earning block** চাপলে ওই ইউজার ফোনের লক থেকে বের হবে (ফোনে ১টি একাউন্টের জায়গা খালি হবে, লিমিট ১টি)। রুট/এমুলেটরের কারণে আয় বন্ধ থাকলেও এটা আয় চালু করবে।
9. ইউজার অ্যাপে এখন লগ আউট বাটন নেই। অফার এখন অ্যাপের ভেতরের ব্রাউজারে খোলে; উপরে **বন্ধ করুন** চাপলে অ্যাপে ফিরবেন। Chrome লাগবে না।
10. দিনে ৬ ঘণ্টা যেকোনো সময় আয় করা যায়; ৬ ঘণ্টা শেষ হলে কাউন্টডাউন কাল রাত ১২টা পর্যন্ত দেখাবে।
11. অ্যাপ শুধু বাংলাদেশের নেটওয়ার্কে চলবে। বিদেশি নেটওয়ার্ক, VPN বা প্রক্সিতে স্পষ্ট বার্তা দেখাবে; সাধারণ বাংলাদেশি মোবাইল/Wi-Fi-তে ব্লক হবে না। একই Wi-Fi-তে যত ইচ্ছে আলাদা ফোনে আলাদা একাউন্ট খোলা যাবে।
12. Railway-তে নতুন কোনো ভ্যারিয়েবল লাগবে না। চাইলে `ALLOWED_COUNTRY=BD` (ডিফল্টই আছে) সেট করতে পারেন। `FIREBASE_SERVICE_ACCOUNT` আগের মতোই থাকবে। `firestore.rules` বদলায়নি।

## 9. What was not tested

- Real Google sign-in, real silent sign-in, real Play Integrity token verification, real OGAds offer API inside the WebView, real bKash payout and real-device install were **not** run (no device in the build environment). Server logic was tested locally with integration tests against Firebase Auth + Firestore emulators with `PLAY_INTEGRITY_REQUIRED=0`.
- Real Google sign-in on a phone was **not** run (no device in the build environment). The release APK is signed with `k24-signing.jks` (verified SHA-1 `AE:AA:B6:1D:34:39:65:48:4F:67:B1:15:DE:6C:69:1E:0B:82:06:BC`) and carries the web client ID `417249442161-shn1n1mitcm2kfpbkhognrbpgird4r27.apps.googleusercontent.com`; Firebase project k24-consol must have that release SHA-1 added for both Android apps.

---

## v3 additions (versionCode 29955583 / versionName 2.261217.003, user app only)

The admin app (CSCODEX ADMIN) is unchanged. The user app (CS EARNING HUB) added:

- **Offer guide (Part 1):** each offer card has a tappable **কীভাবে শেষ করবেন** section with numbered Bangla steps (`steps` from `/api/offers`, plus defaults). When the user returns from an offer, the app checks the server balance (immediately, then every ~25 s for up to 10 minutes). If points increased it shows **পয়েন্ট যোগ হয়েছে! +X পয়েন্ট (৳Y)** with the new balance. A **অফার যাচাই হচ্ছে...** card shows at the top of the Earn tab while checking. Points come only from the server.
- **Rewarded video (Part 2):** the Earn tab has a video ad card (`১৫ সেকেন্ডের ভিডিও`). `RewardedAdActivity` shows a visible countdown and loads the server rewarded page (`/ads/rewarded.html`). Points are credited ONLY by the server callback (`/api/ads/rewarded/callback`); the timer never credits.
- **Link locker (Part 2):** paste an https link; the app shows a clear **নিরাপদ https ✓** indicator instead of a blocking error. `LockerActivity` loads the CPAGrip locker page (id `1924404`, Aff ID `2569540`) with a visible countdown, and an option to finish a rewarded video to unlock. The server unlocks only after a CPAGrip postback or the rewarded callback.
- **Earn tab layout (Part 3):** Link Locker section, then Video Ads, then Server Offers — link lockers and server links sit on opposite sides of the video ads.
- **Smoll Earning tab + redeem codes (Part 4):** new bottom tab **Smoll Earning**. The server creates a device-bound, single-use redeem code (`K24-XXXX-XXXX`) automatically after a credited offer or an unlocked link; the app shows it in a dialog and lists it in the tab (copy / share). Another device gets `CODE_OTHER_DEVICE`. The app handles `https://cscodex1.freebuff.app/r/<code>` links and opens the tab with the code.
- **Kept unchanged:** login/device binding, daily earning rules, payout rules (100 points = 1 taka, min 50 taka, 50/50 split, manual bKash), postback logic (plus a late-postback fix on the server), admin app, white + navy design.

Server endpoints, env variables and the website (`GWJIHAD/adearning2.0-app-for-same-app-web`) are documented in `cloud-console-server/README.md` and the website repo's `README.md`.
