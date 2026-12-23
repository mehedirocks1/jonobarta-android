# Changelog

All versions pushed one by one; each version has its own commit and tag.

## v1.0
- First native app (no WebView), tiny ~29KB APK, WordPress REST news feed, cache/offline, new-news notification check.

## v2.0
- Thumbnails fixed (_embedded), Prothom Alo-style masthead, LIVE ticker, category tabs, lead story, row thumbnails, animations, bottom nav, article font/share/save, pull refresh.

## v2.1
- Proper release signing (upload key), targetSdk 36 / Android 16, edge-to-edge, Play Store AAB + listing assets.

## v3.0
- Splash with site logo + loading animation, full-fill app icon, Home from everywhere, responsive layouts, Aa font-size control, custom vector icons, notification scheduling fix.

## v4.0
- Clean non-stretched icons, proper moon/sun light-dark icon, varied-direction card/loading animations.

## v5.0
- Uncropped padded site logo, faster splash decode.

## v6.0
- Circle full-fill adaptive app icon (no white ring), system splash.

## v7.0
- Logo centred in article header, dark/light toggle inside articles, predictive back to previous screen instead of exiting.

## v8.0
- Separate SplashActivity launcher so splash always shows.

## v9.0
- Splash default bright/light, then follows reader light/dark choice; loading dots close under logo.

## v10.0
- App Control plugin groundwork / remote config groundwork.

## v11.0
- LedgerPress App Control plugin 2.0 full controls (ticker, maintenance, announcement, force update, categories, notifications, manual push, promo, drawer links); splash dots fix; less-flat thumbnail ratios.

## v12.0
- No forced notification-permission popup at launch; drawer opt-in instead.

## v13.0
- Dark/light switching no longer closes app; push clicks deep-link to article; first manual push campaign delivered.

## v14.0
- Latest feed refreshes on push click/return; Cloudflare HTML challenge no longer poisons API cache.

## v15.0
- Saved bookmark filled red + 'Saved' label; Saved tab shows only bookmarks; selected category tab stays visibly selected.

## v16.0
- Latest auto-refresh every 60s in foreground, resume always refreshes, cache-busting on every request, 'New stories' pill instead of scroll jump.

## v17.0
- Fast loading: instant cached render, single fast app-feed endpoint (plugin 2.1.0) with REST fallback, smaller first page, separate image pool, tighter timeouts.

## v18.0
- Dashed-ring loading splash around Jonobarta icon; content shown only after full load; top loading bar removed from feed loads.

## v19.0
- Dashed-ring loading when opening any post / moving between posts, incl. push deep-links; back cancels cleanly.

## v20.0
- Single continuous opening splash (no double load/restart); pull-down-to-refresh removed (auto-refresh covers it).

## v21.0
- Ring loading on all navigation (post->home, categories, tabs, drawer, search, load more); article formatting fixed (bold, headings, red tappable links, lists, quotes, tables); post-page features: Key Points, AI Summary, Open Questions, byline/date/reading time, image caption/credit, share bar (related stories and tags intentionally excluded). Plugin 2.2.0 app-article endpoint.

## v22.0
- No loading ring for bottom Sections tab or left navbar/drawer opening (nothing loads); ring kept for home/category/latest/saved/search/article/load-more and drawer item navigation.

## v23.0
- Share bar icon-only buttons (WhatsApp/Facebook/X/Copy/More); Key Points fixed (theme meta, in-body list, AI-summary fallback); native Promise Clock, Rumor Check, Price Truth and Dhaka Live (Traffic + Load Shedding) screens. Plugin 2.3.0 app-features endpoint.

## v24.0
- App update check from GitHub: checks github.com/mehedirocks1/jonobarta-android latest Release (tags fallback), shows an Update available dialog on app open and one background notification per new version, with download link to the GitHub APK / jonobarta.com/app/. Later snoozes 24h; checks throttled (6h foreground, 12h background).

## v25.0
- Article text fix: justified without big word gaps (full hyphenation + balanced line breaking), no side clipping, responsive padding/font for small and large phones.
