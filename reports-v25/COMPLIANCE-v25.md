# Shabakaty Master Prompt — Compliance Matrix v25

Every phase, batch and deliverable in the master prompt, with status.
Nothing is silently skipped: unfinished items are named with reason.

## Phases
1. Source/feature audit — DONE (AUDIT-v25.md; inventory, feature
   matrix in audit, architecture/reliability findings with evidence).
2. VPN engine — PARTIAL: lifecycle/packet/TCP/UDP/UID/speed reviewed;
   fixed API24-28 fail-open, download-after-block, live speed cap,
   UDP stale cleanup. NOT DONE: full TCP retransmission/window/MSS,
   IPv4 fragmentation reassembly, UDP>MTU fragmentation, upload
   pacing off TUN reader, generation guard, usage snapshot refactor.
   Reason: each needs device/network validation to avoid regressions;
   named as v26 work in TESTS-RISKS-v25.md.
3. Router engine — PARTIAL: reviewed all 13 Router files; fixed
   self-block guard, masked-password false success, dead schedule
   receivers. NOT DONE: returned-field block read-back comparison,
   ACL SourceIP/firewall-enable confirmation, private-IP host
   validation, RSA key TOFU, multi-router capability model.
   Reason: needs Zizo's real VMG3625-T50B to validate safely.
4. Family/sync — PARTIAL: owner gate + pinned owner, replay defence,
   command-ts blocking fix, code minimum, state clearing. NOT DONE:
   Ed25519 owner identity (NSC2), PBKDF2/HKDF KDF. Reason: protocol
   migration must keep v24 phones working; staged for v26.
5. Cloud security — PARTIAL: HTTPS-only, no redirects, bounded reads.
   NOT DONE: NSCLOUD2 with HKDF subkeys + AAD. Same migration reason.
6. Update engine — DONE for v25 scope: HTTPS manifest + mandatory
   SHA-256, no redirects, bounded reads, offer anti-poisoning cap,
   pre-install package/version/signer verification, offer cleared
   on success. Metadata signing (signed manifest) NOT DONE: needs
   release key, which waits for Zizo on his laptop.
7. Android platform/manifest — PARTIAL: API24/25 guards everywhere,
   BootReceiver action check, schedule receivers declared, Gradle
   version synced. NOT DONE: cleartext narrowing via
   networkSecurityConfig (needs real-router validation), removing
   unused permissions (CHANGE_WIFI_MULTICAST_STATE/ACCESS_WIFI_STATE
   kept until device trial confirms no OEM need), targetSdk raise.
8. Architecture/refactoring — NOT DONE as a restructure: MainActivity
   (2875 lines) not split. Reason: approved design must stay exact
   and no device trial is available here; splitting blind risks the
   UI Zizo approved. Small separations only (startServiceCompat).
9. Storage/migration — PARTIAL: peer ts persisted with backward-
   compatible appended field, family state clearing, commit() for
   command ts. NOT DONE: family_code encryption at rest, PIN KDF
   upgrade, settings export allowlist. Named for next batch.
10. UI/UX/state — PRESERVED exact approved design; truthful status
    improved (masked password = unverified, refused self-block,
    refused invalid update). Accessibility/localization audit NOT
    DONE beyond existing Arabic/RTL; needs device screenshots.
11. Logging/diagnostics — VERIFIED: no Log/println in app, router
    diagnostics carry step names/HTTP codes only, no secrets.
    Crash reporting NOT DONE (no external service chosen by Zizo).
12. Testing/QA — PARTIAL: 79 unit tests run and passed in both
    builds (baseline 73). NOT DONE: instrumentation/device tests,
    real-router tests, two-phone tests, performance measurement.
    Reason: no emulator/device/router in this environment.
13. Build/release — PARTIAL: manual builds reproducible, versions
    unified, apksigner verify passed, same cert as v24. NOT DONE:
    official release signing/AAB/R8. Reason: release key is Zizo's,
    created with him on his laptop; minify stays off until then.
14. Security/threat model — DONE in audit + risks reports with
    residual risks named; not claimed fully secure.
15. Roadmap — DONE: v25 delivered; v26/v27 candidates in reports.

## Batches 1-8
1 Baseline/audit DONE. 2 Critical reliability DONE (API24 crash,
self-block, replay, command blocking). 3 VPN PARTIAL (above).
4 Router PARTIAL (above). 5 Family/cloud PARTIAL (above).
6 Update DONE (above). 7 Architecture/UI PRESERVED, restructure
NOT DONE (reason above). 8 Final validation PARTIAL: unit tests +
builds + signature verify done; device/router validation pending
Zizo's trial.

## Deliverables A-G
A Baseline audit DONE. B Change report DONE. C Updated project DONE
(source on GitHub main + both APKs). D Test report DONE with limits.
E Migration/compatibility notes DONE in CHANGES-v25.md.
F Release checklist PARTIAL: build/security/permissions/update done;
performance/regression on device pending. G Roadmap DONE.
