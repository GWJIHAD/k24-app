# k24-app

Android rewards app for **k24-consol**. Users watch offers in Chrome, get points, and request a manual bKash cash-out (minimum 50 taka, paid once a month). 100 points = 1 taka.

- **Package name:** `com.k24.rewards`
- **Language:** Kotlin, one module (`app`), min Android 8.0 (API 26)
- **Server:** `https://cloud-console-server-production.up.railway.app`
- **Admin page:** `https://cloud-console-gray.vercel.app/admin.html` → **Ads App** tab

The app has **no WebView**. Offer links open in Chrome, or the system browser if Chrome is missing.

---

## 1. Firebase console (do this first)

1. Open the Firebase console → project **k24-consol** → Project settings → **Add app** → **Android**.
2. Package name: `com.k24.rewards`. App nickname: `k24`. Register the app.
3. Authentication → Sign-in method → **Google** → Enable → Save.
4. After your first build, run `./gradlew signingReport` and copy the **SHA1** under `Variant: debug`. Add it in Project settings → Your Android app → **Add fingerprint**. (Google Sign-In fails without the right SHA-1.)
5. Download **google-services.json**. Keep it private. This project does not use the Google Services Gradle plugin, so the file is not committed; you only copy three values from it.

Open `app/src/main/java/com/k24/rewards/AppConfig.kt` and replace the three `PASTE_...` values:

| In `AppConfig.kt` | Find it in `google-services.json` |
| --- | --- |
| `FIREBASE_API_KEY` | `client[0].api_key[0].current_key` |
| `FIREBASE_APP_ID` | `client[0].client_info.mobilesdk_app_id` (looks like `1:417249442161:android:...`) |
| `GOOGLE_WEB_CLIENT_ID` | the `oauth_client` entry with `client_type: 3` → `client_id` |

Project id, auth domain, storage bucket and sender id are already filled for `k24-consol`. If a value is still blank or starts with `PASTE_`, the app shows a Bangla setup message and does not crash.

## 2. Firestore rules

Firebase console → Firestore Database → **Rules** → paste the full text of [`firestore.rules`](firestore.rules) → **Publish**. It keeps the existing site and admin page working, and blocks every client write to points, locks, ledger, payouts, postbacks and IP records.

## 3. Railway (server)

In the Railway service for `GWJIHAD/cloud-console-server` → **Variables**, add:

| Variable | Value |
| --- | --- |
| `FIREBASE_SERVICE_ACCOUNT` | Firebase console → Project settings → Service accounts → Generate new private key. Paste the whole JSON **as one line**. |
| `POSTBACK_SECRET` | A new random value, 32+ characters. Same value goes in the network postback URL. |
| `OGADS_API_KEY` | OGAds Offer API key (add when your OGAds account is ready). |
| `BKASH_NUMBER` | Your bKash number, for example `01712345678`. |
| `USD_BDT_RATE` | `120` (change if you want another rate). |
| `PUBLIC_BASE_URL` | `https://cloud-console-server-production.up.railway.app` |
| `OFFER_NETWORKS` | Optional. Default `ogads`. |
| `OFFERS_JSON` | Optional fallback offers as a JSON array. |

Keep the existing `CONSOLE_SECRET` and `ALLOW_ORIGIN=*`. Push the server code to `main`; Railway redeploys by itself. Test: `curl https://cloud-console-server-production.up.railway.app/health` returns `ok: true`.

## 4. Admin page

1. Open `admin.html` → **Server** → check the Railway URL and secret → **Test connection**.
2. Open the new **Ads App** tab. It uses the same saved server URL and secret.
3. Fill **bKash number**, **Network list** (`ogads`), and (if not set in Railway) **OGAds API key** and **Postback secret** → **Save settings**.
4. Copy the **Postback URL** shown. It looks like:

   ```
   https://cloud-console-server-production.up.railway.app/postback/ogads?secret=...&user={aff_sub4}&txn={aff_sub5}&payout={payout}&offer={offer_id}&ip={session_ip}
   ```

   Paste it in the OGAds postback setting. When you add offers, every offer link already carries `aff_sub4=<Firebase uid>` and a fresh `aff_sub5` click id. **Check the macro names in your OGAds dashboard** (`{aff_sub4}`, `{aff_sub5}`, `{payout}`, `{offer_id}`, `{session_ip}`); if OGAds uses different names, replace them, but keep the `secret`, `user`, `txn`, `payout` meaning. A postback with an unreplaced `{...}` macro is rejected, never credited.

In the same tab you can see users, **Reset device lock** (only the owner can do this), and pending payouts with a **Paid** button. Send the bKash money first, then press **Paid**.

## 5. Build the APK

You need JDK 17 and the Android SDK (platform 35, build-tools 35.0.0). On a computer:

```bash
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

After the first build, run `./gradlew signingReport`, add the debug SHA1 in Firebase (step 1.4), and install the same APK again. If you build on another computer, its debug SHA1 is different, so add that SHA1 too or use your own keystore.

## Money and rules

- Points are added **only** by `POST /postback/ogads` after the network confirms a conversion. The phone cannot add points.
- `payout` is USD. `gross taka = payout × USD_BDT_RATE`. The user gets 50% as points; the owner gets 50%, recorded in `ledger` with `source: "owner_share"`.
- One phone = one Google account, forever. The server stores a device hash (`device_locks/{deviceId}`) and a fingerprint hash (model, screen, timezone, locale). Only the admin **Reset device lock** clears it.
- Dual-space / clone apps are refused by the app (secondary Android user check) and by the server (`CLONE_DETECTED`).
- VPN / datacenter IPs are blocked for 24 hours, for that IP and that account; the block lifts by itself after 24 hours. Max 2 accounts per IP; a third account is held for 24 hours, then released once.
- 2 hours earning, then 2 hours break, counted on the server clock (`sessionStartAt`, `breakUntil`). Conversions that arrive during a break are recorded as rejected and are not credited.
- Cash-out minimum: 50 taka (5000 points). The full taka amount is deducted when the request is created; paid once a month, manually by bKash.

## API (server)

App routes use `Authorization: Bearer <Firebase ID token>`:

- `POST /api/device/bind` — body `{androidId, fingerprint:{model,screen,timezone,locale}, clone}`. Refuses with `এই ফোনে অন্য একাউন্ট চলবে না`.
- `POST /api/session/heartbeat` — server clock; `?payouts=1` also returns recent requests.
- `GET /api/offers` — rotated offers, empty during a break.
- `POST /api/cashout` — body `{bkashNumber}`.

Network route: `GET|POST /postback/:network` with `secret` (or `X-Postback-Secret`), `user`, `txn`, `payout` (USD), optional `offer`, `ip`.

Admin routes use `X-Console-Secret`: `GET/POST /admin/ads/settings`, `GET /admin/ads/users`, `POST /admin/ads/users/:uid/reset-device`, `GET /admin/ads/payouts?status=requested`, `POST /admin/ads/payouts/:id/status`.

## Not done yet

- Real Firebase project values, google-services.json, released APK (you must do steps 1, 2 and 5).
- OGAds account, real Offer API key and live postback test.
- Reward ad SDK (AdMob etc.) is not integrated; earning comes from CPA/offerwall links only.
- Monthly automatic payout and bKash API: payouts are manual.
- Admin **Reject payout** button: the server endpoint supports `status: "rejected"`, the page only has **Paid**.
