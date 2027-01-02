# Shabakaty v25 — Baseline Audit (2027-01-02)

Baseline inspected: owner v24 / 3.7 + family v1, 27 Kotlin files
(~10,146 lines main), 1 test file, minSdk 24 / targetSdk 34,
compileSdk 34, AGP 8.5.2, Kotlin 1.9.24, manual kotlinc build scripts
(authoritative) + Gradle files. Baseline: 73 unit tests passed,
owner APK built and signature-verified before any change.

## Verified findings (severity, evidence)
1. HIGH — API 24/25 crash: `java.util.Base64` (API 26+) used in
   Family.kt and Cloud.kt while minSdk=24. Family sync/cloud would
   throw NoClassDefFoundError on Android 7 devices.
2. HIGH — Activation/control trust: any holder of the family code
   could send activate/control commands; no owner identity check;
   sendRemote had no owner gate.
3. HIGH — Summary replay: Family.decode/handlePayload never checked
   summary timestamp freshness; a replayed LAN packet could revive
   ghost devices, fake "control stopped" alerts, and poison the
   update offer with a huge versionCode (offer was monotonic and
   never cleared, freezing legitimate updates).
4. HIGH — Command blocking: command ts was consumed before
   authorization/argument validation, so forged invalid commands
   could block the owner's real commands.
5. MEDIUM — Update channel: manifest URL not required HTTPS, SHA-256
   optional/unvalidated, redirects followed, unbounded response
   reads, no pre-install package/version/signer verification.
6. MEDIUM — Cloud relay: custom base URL accepted plain HTTP
   (topic/timing leak, MITM replay/block), redirects followed,
   unbounded poll read (OOM).
7. MEDIUM — Weak family code accepted: validCode allowed 8 chars
   (e.g. 12345678) keying HMAC/AES directly; generated code is
   12 chars (~59.5-bit). No KDF (documented residual risk).
8. MEDIUM — UDP stale flows below 256 entries never evicted; reader
   threads blocked indefinitely.
9. LOW — Gradle versionCode/versionName (1/1.0) disagreed with the
   manual scripts (24/3.7); peer storage dropped summary ts;
   peer list unbounded; receive buffer 4096 could truncate NS5;
   leaving/joining a family carried activation/ownership state;
   update offer never cleared after successful install.

## Preserved
All v24 features and the approved design; NS1–NS5 decode
compatibility; NSCLOUD1 format; router read/write/read-back rules;
no fake data; unavailable shown as «غير متاح».
