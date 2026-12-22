# Jonobarta Android

Native Android app for [Jonobarta](https://jonobarta.com) — "The People's Voice".
Not a WebView: built in native Java with no external libraries, reading news from
the WordPress REST API and the LedgerPress App plugin endpoints.

## Features
- Latest/category feeds, lead story, search, saved bookmarks
- Article page with Key Points, AI Summary, Open Questions, share, font size
- Light/dark theme, dashed-ring loading, 60s silent auto-refresh
- New-news notifications + manual push via LedgerPress App Control plugin
- Smooth on slow connections: instant cached render, fast feed endpoint, image cache

## Repository layout
- `src/` — Java source (current version)
- `res/` — Android resources
- `plugin/ledgerpress-app/` — WordPress control plugin source
- `releases/` — APK/AAB for every version, one commit + tag per version
- `play-store/` — Play Store listing copy and graphics
- `CHANGELOG.md` — what changed in each version

## Build
`build-release.sh` builds and release-signs the APK/AAB. The upload keystore and
its credentials are kept offline and are NOT in this repository.

## License
All rights reserved. See LICENSE.
