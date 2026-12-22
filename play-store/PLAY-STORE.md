# Jonobarta — Google Play submission pack (v2.1, versionCode 3)

## Files
- `../jonobarta-2.1.aab` — upload this to Play Console (signed with upload key)
- `../jonobarta-2.1-release.apk` — same release build for direct install/testing
- `icon-512.png` — store icon (512×512)
- `feature-graphic-1024x500.png` — feature graphic
- Screenshots: still needed — take 2–8 phone screenshots from the installed app
  (home feed, article, category tabs, dark mode). Min 320px, max 3840px side.

## Signing — READ THIS
- Upload keystore: `../release/upload-keystore.jks`, alias `jonobarta-upload`,
  password in `../release/keystore-credentials.txt`.
- **Back both files up offline (pendrive/Drive private folder) NOW.** Every future
  update must be signed with this same upload key.
- In Play Console choose **Play App Signing** (default): Google keeps the final
  app signing key; this keystore is only the upload key. If it is ever lost,
  Google can reset the upload key after identity verification — so risk is low,
  but backup anyway.
- Certificate SHA-256: `10755b1633a681bda0f690f5e15d597fe100f45f86d367bed62c5782a362966d`
- Note: release APK will NOT install over the earlier debug-signed v1/v2
  (different signature). Uninstall the old app first, then install release.

## Technical facts (verified)
- Package `com.jonobarta.app`, versionName 2.1, versionCode 3
- minSdk 24 (Android 7+), **targetSdk 36 (Android 16)** — meets Play's
  31 Aug 2026 requirement for new apps
- Edge-to-edge insets handled; no native code (16 KB page-size rule N/A)
- Permissions: INTERNET, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED only
- No ads SDK, no analytics SDK, no account/login, no in-app purchases

## Store listing copy (ready to paste)
- App name: **Jonobarta**
- Short description (≤80 chars):
  `Bangladesh and world news, fast on slow networks. Independent. Fearless. Free.`
- Full description:
  > Jonobarta — The People's Voice. Independent English news from Bangladesh
  > and around the world: politics, business, sports, entertainment,
  > technology, education, diaspora and fact-checks.
  >
  > Built to stay fast on slow mobile networks: tiny app size, smart caching
  > and offline reading of stories you have opened. Breaking-news ticker,
  > category tabs, search, bookmarks, dark mode, adjustable text size and
  > notifications for new headlines.
  >
  > Independent. Fearless. Free. — jonobarta.com
- Category: News & Magazines
- Tags: news, Bangladesh, breaking news
- Contact email: info@jonobarta.com · Website: https://jonobarta.com
- Privacy policy URL: https://jonobarta.com/privacy-policy/

## Play Console declarations (answers)
- App access: all functionality available without login/restrictions
- Ads: **No**, app contains no ads
- Content rating: News app; no violence/sexual content of its own (news
  reporting only) — answer questionnaire honestly, expect Everyone/Teen
- Target audience: 18+ (news) — avoids Families policy obligations
- Data safety: **No data collected, no data shared.** App only fetches public
  news from jonobarta.com; bookmarks/settings stay on device; notifications
  are generated locally (15-min polling, no push token). No account deletion
  needed (no accounts).
- News apps policy: original reporting/aggregation with named sources,
  contact info on site (info@jonobarta.com) — keep About/Contact pages live.
- Government/financial/health declarations: No.

## Account steps only Mehedi can do
1. Google Play Developer account: one-time **US$25**, identity verification
   (personal account: government ID + address).
2. Personal accounts created after 13 Nov 2023 must run a **closed test with
   at least 12 testers opted in for 14 continuous days** before production
   access. Plan testers early (friends/family Gmail addresses).
3. Create app in Play Console → upload `jonobarta-2.1.aab` to Closed testing,
   fill listing + declarations above, add screenshots.
4. After 14 days apply for production access, then roll out.

## Future updates
Run `./build-release.sh` after bumping versionCode/versionName in
AndroidManifest.xml. It reuses the same upload keystore automatically.
