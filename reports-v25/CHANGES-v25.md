# Shabakaty v25 — Engineering Changes

Owner v25 / 3.8 (versionCode 25), family family-1.1 (versionCode 2).
Same signing certificate as v24 (installs as update).

1. API 24/25 fix: Family/Cloud now use the existing pure-Kotlin
   Base64 codec (Crypto.b64/unb64); no java.util.Base64 anywhere.
2. Owner trust: sendRemote requires familyOwner; receivers pin the
   owner device id on first activate (TOFU) and reject commands
   from any other sender afterwards; leaving/joining clears all
   family activation/ownership state.
3. Replay defence: summaries trusted only within -10min/+2min;
   a summary never overwrites a newer stored one (peer ts now
   persisted); peer list capped at 32; receive buffer 16KB.
4. Command ts consumed only after authorization + argument
   validation; lastCommandTs committed synchronously.
5. Update hardening: manifest must be HTTPS with a 64-hex SHA-256;
   redirects disabled; bounded manifest/poll reads; update offer
   capped at current+1000 (anti-poisoning) and cleared on install
   success; downloaded APK verified before installer (package =
   this app, versionCode newer and equal to offer, signer cert =
   installed cert) or refused with a clear Arabic message.
6. Cloud relay HTTPS-only (invalid/HTTP custom URL falls back to
   the default HTTPS relay instead of downgrading).
7. Family code minimum raised to 12 normalized chars (generated
   codes already 12); short human codes rejected at join.
8. UDP stale-flow eviction runs at any map size; idle UDP sockets
   time out after 120s so reader threads clean up.
9. Gradle version synced to 25/3.8; build scripts default to
   v25/family-1.1 and run the new V25Test suite.

Compatibility: NS1–NS5 and NSCLOUD1 unchanged on the wire. A phone
still on v24 keeps syncing; v25 phones reject its summaries only
if replayed/stale. Manifests without sha256 are now rejected —
publish-update.sh already generates the hash.

## Deep-audit batch (same v25)
10. Self-block hard guard: blockRouterDevice refuses blocking this
    phone itself (BlockingLogic.selfCheck now actually called).
11. Masked Wi-Fi password read-back is reported as unverified (⚠️),
    never as confirmed success.
12. Android 7 (API 24/25): NotificationChannel/Builder and
    startForegroundService guarded everywhere; BootReceiver checks
    BOOT_COMPLETED action.
13. API 24–28 (no owner lookup): device-wide budget/window/time and
    block-all profiles still enforce instead of failing open.
14. Existing TCP/UDP downloads re-check blocking per chunk and use
    the live speed cap, so a block/limit stops a running download.
15. Router schedule receivers declared in the manifest (schedule
    alarms were previously dead code).
