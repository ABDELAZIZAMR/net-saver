# Shabakaty v25 — Test Report & Remaining Risks

## Tests
- Baseline before changes: 73 unit tests passed, owner APK built.
- v25: 79 unit tests (6 new V25Test: summary freshness/replay,
  update-code cap, short code rejection, cloud HTTPS-only,
  manifest HTTPS+SHA, Arabic-name family/cloud round-trip on the
  API-24-safe codec). Two pre-existing manifest tests updated to
  the new mandatory-SHA behaviour.
- Owner and family APKs built with the manual scripts, unit tests
  run inside the build, apksigner verify passed, aapt2 version
  check recorded in the delivery summary.

## NOT tested (honest limits)
- No emulator/device run in this environment: visual design,
  VPN enforcement, and notifications need Zizo's phone trial.
- No real-router trial: Wi-Fi password change, guest network and
  effective blocking on the VMG3625-T50B remain unproven.
- No two-phone trial: activation pinning, sync and remote control
  between owner v25 and family-1.1 need a real second phone.

## Remaining risks / roadmap
- v25 residual: family code keys HMAC/AES directly (no PBKDF2/
  HKDF yet); LAN summaries/commands are signed but not encrypted;
  owner pinning is TOFU, not cryptographic identity (NSC2 with
  Ed25519 owner key is the planned v26 step); cleartext traffic
  stays enabled for the local router HTTP interface (narrowing via
  networkSecurityConfig needs real-router validation); PIN hash is
  unsalted SHA-256 (local only); official release signing waits
  for Zizo's key on his laptop.
- v26 candidates: NSC2 owner-signed commands, HKDF subkeys +
  NSCLOUD2, per-app fair queueing in the speed limiter, router
  capability model for more models.
- v27 candidates: usage insights from real collected data only.

## Deep-audit residual risks (documented, not hidden)
- Router block via returned-field path still lacks read-back
  comparison; ACL verification does not yet require SourceIP match
  or confirmed firewall enable. Next batch.
- Router address accepts any host; RSA key unauthenticated (protocol
  limit); sessionkey in URL. Private-IP validation + key TOFU next.
- TCP stack limits: no retransmission/window/MSS handling, FIN
  half-close, seq wrap. Documented; staged fixes planned.
- Speed pacing sleeps on the TUN reader for uploads; fair queueing
  is the v26 design item.
- Usage query explosion every 15s; single-snapshot refactor next.
- MainActivity refresh generation race and rotation state loss.
