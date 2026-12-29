# Valkyr 12.0.0 Roadmap — "Finish the platform, harden the core, scale to any library"

> **Target release:** `v12.0.0` (Android `versionCode >= 116`), jumping directly from `v11.3.0` (`versionCode 115`, commit `b5212294`, 2026-12-04) with **no `11.4.x` intermediate releases**.
>
> **Companion audit:** [ROADMAP-12.0-AUDIT.md](ROADMAP-12.0-AUDIT.md) (full package inventory, test-coverage matrix, 860-issue lint-baseline triage, translation parity, and documentation drift).
> **Decisions locked (2026-12-29):** All 44 items (`V12-01`–`V12-44`, P0 and P1 and P2) are mandatory in 12.0.0 — nothing is deferred to 12.1.0. `CATEGORY_HOME` is an opt-in `<activity-alias>` inside Valkyr. The soak devices are the **AYN Odin 3** and **AYN Thor**. Existing releases and historical release notes (`v6.1.0`–`v6.3.0`) stay as they are. See §9.

**The pitch:** Versions `7.0` through `11.3.0` built an astonishing breadth of features — RomM sync, S3/SFTP/SMB cloud storage, RetroAchievements, save sync, Handheld Lab, Sources Tracker, Power Search, File Fingerprints, and 7-language parity — yet left real security gaps (`user_settings` and `dav_mirror` unexcluded from Android Auto Backup, `TlsTrust`/`FrontendCoversService` host mismatches, `JsonHttp` redirect defaults, untimed wakelock), correctness bugs (`ConsoleFormatter.consoleKey()` mangling bare IDs, `DownloadHistoryEntity` cross-console collisions, `MANUALS_CAP` overlapping rows, `HandheldLabScreen` focus trap), 100k-game scaling bottlenecks (startup full-table scans), unverified live targets (`10.0`–`11.3` have never soaked on a real handheld or NAS), and the final "Later / Bigger than 10.x" features. **Valkyr 12.0.0** is the release of the year: it closes every security, correctness, and scale hole, ships the remaining flagship capabilities (stored series search, arcade/MAME covers & non-commercial catalogue, non-RomM screenshots/title screens, multi-cloud `N`-target support, SMB Kerberos, expanded emulator saves & screenshot folders, streaming unpack, optional handheld launcher mode, and local Wi-Fi couch co-op check), and retires the technical, test, and documentation debt built up since 4.0.

---

## Contents

1. [Executive summary](#1-executive-summary)
2. [Baseline at 11.3.0](#2-baseline-at-1130)
3. [Complete audit findings](#3-complete-audit-findings)
4. [Summary of all 12.0.0 roadmap items](#4-summary-of-all-1200-roadmap-items)
5. [Roadmap items by theme](#5-roadmap-items-by-theme)
   - [Theme 1: Security, Privacy & Data Safety (`V12-01`–`V12-04`)](#theme-1-security-privacy--data-safety)
   - [Theme 2: Core Bug Fixes & Reliability (`V12-05`–`V12-09`)](#theme-2-core-bug-fixes--reliability)
   - [Theme 3: Finding, Browsing & Discovery (`V12-10`–`V12-13`)](#theme-3-finding-browsing--discovery)
   - [Theme 4: Downloads, Catalogue & Sources (`V12-14`–`V12-17`)](#theme-4-downloads-catalogue--sources)
   - [Theme 5: Playing, Emulators & Frontends (`V12-18`–`V12-22`)](#theme-5-playing-emulators--frontends)
   - [Theme 6: Cloud, Multi-Device Sync & Co-op (`V12-23`–`V12-27`)](#theme-6-cloud-multi-device-sync--co-op)
   - [Theme 7: Library Health & Scale (`V12-28`–`V12-30`)](#theme-7-library-health--scale-100k-games)
   - [Theme 8: UI/UX, Gamepad, TV & Accessibility (`V12-31`–`V12-34`)](#theme-8-uiux-gamepad-tv--accessibility)
   - [Theme 9: Performance & Profiling (`V12-35`–`V12-36`)](#theme-9-performance--profiling)
   - [Theme 10: Testing & Real-Device Verification (`V12-37`–`V12-40`)](#theme-10-testing--real-device-verification)
   - [Theme 11: Build, Cleanup, Release & Documentation (`V12-41`–`V12-44`)](#theme-11-build-cleanup-release--documentation)
6. [Phases and milestones](#6-phases-and-milestones)
7. [Cleanup and technical debt](#7-cleanup-and-technical-debt)
8. [Release checklist for 12.0.0](#8-release-checklist-for-1200)
9. [Decisions locked and remaining open questions](#9-decisions-locked-and-remaining-open-questions)

---

## 1. Executive summary

**Positioning in one sentence:** *Valkyr 12.0.0 turns a feature-rich handheld browser into a battle-hardened, 100k-game-ready platform — locking down keys and redirects, squashing cross-console and UI bugs, finishing arcade/series/art/multi-cloud/emulator gaps, and proving every release since 10.0 on real handhelds and servers.*

Top 15 headline deliverables in `12.0.0`:

1. **Keystore secret vault & Android Backup lockdown (`V12-01`)** — stop Android Auto Backup (`allowBackup="true"`) from exporting `user_settings.preferences_pb`, `dav_mirror.preferences_pb`, `dogmatix_db`, and `shared_prefs`; encrypt stored tokens/keys/passphrases via Android Keystore.
2. **TLS, redirect & ZIP-bomb hardening (`V12-02`, `V12-03`, `V12-04`)** — bind `TlsTrust.apply()` hostname verifier to `pinnedHost`, default `JsonHttp.request` `followRedirects = false`, replace `FrontendCoversService` `startsWith` with `ServerUrlGuard.isOnServer`, redact second-cloud secrets in `DiagnosticsService`, fix `WifiReceiveService` lockout race, and bound `DatService`/`RetroAchievementsService`/`RomPatcher` inputs.
3. **Core correctness sweep (`V12-05`–`V12-09`)** — fix `ConsoleFormatter.consoleKey()` & `RommPlatformMapper` bare-ID mangling (`pc_engine`, `neo_geo`, `virtual_boy`…), `RetroAchievements.Rule.NES` header size guard, `DownloadHistoryEntity` `(consoleId, fileName)` composite primary key + `sourceUrl` restoration, `MANUALS_CAP` overlapping `SettingRow`, and confirm dialogs on 12 instant destructive UI actions.
4. **100k-game scale & zero startup full-table scans (`V12-28`)** — add missing indices on `searchKey`, `searchWords`, `(consoleId, id)`, `game_metadata.source`, replace `LIKE '%...%'` and N+1 `WishlistRepository` queries, and move to keyset pagination.
5. **Stored `series` column & cross-title series discovery (`V12-10`, `V12-11`)** — persist normalized series in Room (`DogmatixDatabase` v19+) so *Group by series* works across pages and search finds franchises whose titles share no words, plus richer Power Search facets (`series:`, `ra:`, `played:`, `rating:`, `has:`).
6. **Non-RomM screenshots & title screens + full art attribution (`V12-13`)** — `game_art` table caching title screens and screenshots from ScreenScraper/Libretro/TGDB/IGDB on the game page, with provider attribution on every art slot.
7. **Arcade covers & optional freeware MAME catalogue (`V12-12`, `V12-15`)** — add MAME/FBNeo system IDs across cover providers and an opt-in non-commercial MAME freeware catalogue with a pre-download terms gate (`romsets.json` v3 + mirrors in `V12-14`).
8. **N-cloud targets & SMB Kerberos (`V12-23`, `V12-24`)** — generalize 1st + 2nd cloud into an ordered list of named cloud targets (`WebDAV`, `S3`, `SFTP`, `SMB`) plus optional SMB Kerberos/SPNEGO and encrypted SMB3 mode.
9. **Library lists conflict screen & Syncthing memory-card scheduler (`V12-25`)** — bring the three-way conflict preview to favourites, wishlist, and collections (no more silent union surprises) and schedule Syncthing folder-mode memory cards.
10. **Expanded emulator saves, screenshot folders & `.m3u` from setup (`V12-18`, `V12-19`, `V12-20`)** — add M64Plus FZ, Flycast, Redream, and Switch family save shapes; scan emulators' own screenshot folders with previewed trim; generate missing `.m3u` playlists straight from Setup steps and auto-update `NewHandheld`.
11. **Streaming / archive-direct launch & optional Handheld Launcher mode (`V12-21`, `V12-22`)** — launch zipped/7z ROMs without full unpack for emulators that accept them, and offer an opt-in `CATEGORY_HOME` launcher mode for dedicated handhelds.
12. **Couch co-op / local Wi-Fi netplay checklist (`V12-27`)** — serverless LAN check verifying matching emulator/core and ROM hash between two handhelds before starting RetroArch/emulator netplay.
13. **Handheld Lab, 400dp landscape, 200% font & RTL fixes (`V12-31`–`V12-33`)** — break the `PadView` D-pad focus trap in `HandheldLabScreen`, fix `SingleLineTags` RTL overflow positioning, honor `TextSize` in `SecondScreen`/`CreateShortcutActivity`, and pass a full 400dp/200%-font sweep.
14. **Real baseline profile + 100k scroll benchmark (`V12-35`, `V12-36`)** — fix broken `baseline-prof.txt` (`TagCategorizer` → `data/model` + `util/TagClassifier`), run `tools/benchmark` on real hardware, and publish measured 100k-game numbers in `docs/PROFILING.md`.
15. **Test & hardware verification milestone (`V12-37`–`V12-40`)** — enable Room `exportSchema = true` with `1→19` migration tests, add `MainActivity` Compose E2E tests and unit tests for destructive/7.0–11.3 services, clean `lint-baseline.xml` (860 → <100), and execute the real handheld + NAS soak backlog from `10.0`–`11.3`.

---

## 2. Baseline at 11.3.0

Verified at commit `b5212294` (`tag: v11.3.0`, 2026-12-04):

| Metric / Component | Observed Value at `11.3.0` | Source |
| --- | --- | --- |
| **App identity & SDK** | `com.tufein.valkyr`, `versionName = "11.3.0"`, `versionCode = 115`, `minSdk 29`, `targetSdk/compileSdk 36` | `app/build.gradle.kts:18-27` |
| **Toolchain** | AGP `9.1.0`, Kotlin `2.3.20`, Compose BOM `2026.03.01`, Hilt `2.59.2`, Room `2.8.4`, Gradle `9.3.1`, JDK `21` | `gradle/libs.versions.toml`, `gradle-wrapper.properties` |
| **Libraries** | Coil `2.7.0`, Gson `2.13.2`, jsoup `1.22.1`, JSch `2.28.8`, smbj `0.15.0`, libtorrent4j `2.1.0-39`, 7-Zip-JBinding `Release-16.02-2.03`, ZXing `3.5.3`, transitive `okhttp3` | `gradle/libs.versions.toml` |
| **Codebase size** | **1,174** `.kt` files / **167,190** lines (`802` `src/main`, `312` `src/test`, `49` `src/androidTest` `.kt` + `4` `.java`, `11` `src/debug`) | `find app/src -name '*.kt'` |
| **Room database** | `DogmatixDatabase` at **schema `18`**, **16 entities**, `exportSchema = false`, DB file `"dogmatix_db"` | `DogmatixDatabase.kt:35-40`, `DatabaseModule.kt:37` |
| **Preferences / DataStore** | `user_settings` (`SettingsDataStore`), `dav_device` (`CloudSettings`), `dav_mirror` (`CloudMirrorSettings`), `new_handheld`, `new_device_flow` + 7 `shared_prefs` | `SettingsDataStore.kt`, `CloudSettings.kt`, `CloudMirrorSettings.kt` |
| **Automated tests** | **2,501** JVM `@Test` (4 live `assumeTrue` files skipped in CI), **201** instrumented `@Test`, **9** Python release-policy tests | `app/src/test`, `app/src/androidTest`, `tools/test_release_policy.py` |
| **CI workflows** | `test.yml` (`test_release_policy.py`, `testDebugUnitTest`, `assembleDebug`, `lintDebug`, API 35 x86_64 `connectedDebugAndroidTest`); `release.yml` adds `assembleRelease` & cert verification | `.github/workflows/test.yml`, `.github/workflows/release.yml` |
| **Lint baseline** | `app/lint-baseline.xml`: **9,460 lines**, **860 issues** across **32 IDs** (`abortOnError = true`, `MissingTranslation`/`ExtraTranslation` disabled) | `app/lint-baseline.xml`, `app/build.gradle.kts:92-97` |
| **Translations** | **4,632** translatable resources (`4,434` `<string>`, `197` `<plurals>`, `1` `<string-array>`) in 7 languages (`en`, `nl`, `de`, `fr`, `es`, `it`, `pt`) — 0 missing keys | `app/src/main/res/values*` |
| **Release policy** | `tools/release_policy.py` `follows("v11.3.0", "v12.0.0")` = **`True`** (`v13.0.0` = `False`); `versionCode` must be `> 115` | `tools/release_policy.py:20-26`, verified with `python3` |

### Known stale documentation (at `11.3.0` before this run)
- `README.md:109` had `"wwhole"` typo and line `63` had a stray blank line splitting *Find games* (**fixed in this run**).
- `README.md:110` (and translations) still titles the cloud section *Your own cloud (WebDAV)*, omitting S3, SFTP, and SMB; `README.de.md:97` has `"Spieseiten"`; `README.de.md:182`, `README.fr.md:182`, `README.es.md:182` link to broken `#credits` anchor.
- `TECHNICAL.md` has a broken anchor (`#save-sync-with-romm-110-beta` at L129), describes pre-3.8 top tabs instead of `SideRail` + `Games/Downloads/Sources/More`, points tools under `Settings` instead of `Tools`/`More`, claims `"no OkHttp"`, says `5` accent presets instead of `12 + Material You`, says `over 2,200` unit tests instead of `2,501`, and omits `valkyr://`, `JSch`, and `smbj`.
- `FRONTENDS.md:12` links to broken `README.md#deep-links` (lives in `TECHNICAL.md#deep-links`).
- `docs/ROADMAP.md:56` cites `4,222` translatable resources (actual: `4,632`) and `L379` headings list `10.1–11.0` under `10.1–10.5` while omitting `11.1–11.3`.

---

## 3. Complete audit findings

Every `app/src/main` package, `test`, `androidTest`, `res`, `tools`, `.github`, and `docs` file was audited against `b5212294`. Clean/solid areas are explicitly listed in §3.2 and [ROADMAP-12.0-AUDIT.md §2](ROADMAP-12.0-AUDIT.md#2-package-by-package-audit-coverage--clean-areas).

### 3.1 Findings Register (`AUD-01` – `AUD-46`)

| ID | Area | Evidence (`file:line`) | Finding | Impact | Feeds |
| --- | --- | --- | --- | --- | --- |
| **AUD-01** | Security / Backup | `AndroidManifest.xml:96-99`, `res/xml/backup_rules.xml:4-6`, `data_extraction_rules.xml:5-12` | `allowBackup="true"` only excludes `dav_device` & `new_handheld`. Exposes `user_settings.preferences_pb` (API keys, RomM/RA tokens, PIN hash), `dav_mirror.preferences_pb` (2nd-cloud password/SFTP key+passphrase, contradicting `CloudMirrorSettings.kt:28-30`), `new_device_flow`, `dogmatix_db`, `source_track.json`, `shared_prefs`. | Cloud backup leaks credentials & breaks 25 MB Android Auto Backup quota on large libraries. | `V12-01` |
| **AUD-02** | Security / Secrets | `SettingsDataStore.kt:21-57`, `CloudSettings.kt:34,122`, `CloudMirrorSettings.kt:18,38` | All secrets (TorBox, Real-Debrid, RomM, RA, WebDAV/S3/SMB passwords, SFTP private keys + passphrases, `dav_passphrase`) sit in plaintext `.preferences_pb` files with no Android Keystore encryption. | Plaintext credential exposure on rooted/ADB/backup access. | `V12-01` |
| **AUD-03** | Security / Auth | `util/Profiles.kt:71-73, 85` | Legacy PINs (`!hash.startsWith("pbkdf2$")`) validate against static-salted SHA-256 (`"dogmatix-profile:$pin"`) and never auto-upgrade to PBKDF2 (`120_000` rounds) on login. | Weak offline brute-force resistance for legacy profiles. | `V12-01` |
| **AUD-04** | Security / TLS | `data/service/TlsTrust.kt:49-60` vs `89-93`, `36-46` | `TlsTrust.apply()` `HostnameVerifier` does not re-check `host.equals(pinnedHost, ignoreCase = true)` (unlike `liveHostnameVerifier`), and `configure()` writes 3 separate `@Volatile` fields non-atomically. | Pinned cert accepted if an `HttpsURLConnection` redirects off `pinnedHost`; brief torn read on reconfigure. | `V12-02` |
| **AUD-05** | Security / WebDAV | `data/service/WebDavClient.kt:273-279, 322-332` | `sameServer()` skips port checks on `http → https` upgrades while sending preemptive Basic `Authorization`; `clientFor()` `HostnameVerifier` omits host check. | Credential leak across ports on HTTP→HTTPS redirect. | `V12-02` |
| **AUD-06** | Security / HTTP | `data/service/JsonHttp.kt:38, 78-100`, `RommClient.kt:96..470`, `DownloadHttpClient.kt:40-55` | `JsonHttp.request()` defaults `followRedirects = true`; `JsonHttp.download()` & `DownloadHttpClient` also follow redirects without host guards across ~30 authenticated RomM/Debrid/SaveSync callers. | `Authorization` header / API tokens forwarded on cross-host HTTP redirects. | `V12-03` |
| **AUD-07** | Security / Covers | `data/service/FrontendCoversService.kt:348` | Uses `url.startsWith(rommBase)` instead of `ServerUrlGuard.isOnServer(rommBase, url)`. | `https://romm.lan.evil.com/...` receives `rommHeaders` (`Authorization`). | `V12-03` |
| **AUD-08** | Privacy / Redact | `data/service/DiagnosticsService.kt:55-93` | `secrets()` redacts primary `CloudSettings`, but never injects or redacts `CloudMirrorSettings` (2nd cloud server, username, password). | Second cloud URL/username/password can leak in Diagnostics / Report a problem. | `V12-03` |
| **AUD-09** | Security / LAN | `data/service/WifiReceiveService.kt:80-83, 132-133, 159`, `WifiReceive.kt:57` | `wrongPins` uses non-atomic `++wrongPins` (race past 5-attempt lock); `start()` has no mutex (double-tap leaks `ServerSocket`); unbounded per-socket coroutines; `?pin=` query param accepted. | PIN lockout bypass race, socket leak, LAN DoS. | `V12-03` |
| **AUD-10** | Security / ZIP | `data/service/DatService.kt:97-100`, `RetroAchievementsService.kt:149-155` | Unbounded `zip.readBytes()` / `z.readBytes()` reads entire uncompressed entry into heap with no size cap. | ZIP-bomb OOM crash on crafted `.zip` DAT or ROM. | `V12-04` |
| **AUD-11** | Reliability / Patch | `util/RomPatcher.kt:104,112,149-180`, `util/DatParser.kt:147-148`, `ArchiveExtractorService.kt:199` | `RomPatcher` varint overflow (`Long` → negative or truncated `.toInt()`), unchecked `sourceRel`/`targetRel` array indexing; `DatParser.unescape` calls `Character.toChars()` without `isValidCodePoint()`; `ArchiveExtractorService.extractToCache` lacks explicit `canonicalPath` assertion. | `NegativeArraySizeException`, `ArrayIndexOutOfBoundsException`, `IllegalArgumentException` on crafted patches/DATs. | `V12-04` |
| **AUD-12** | Correctness / Util | `util/ConsoleFormatter.kt:69-74`, `ConsoleFolderAliases.kt:16-35`, `RommPlatformMapper.kt:27` | `consoleKey()` & `RommPlatformMapper.suggest()` fall back to `substringAfter("_", id)` outside the 18/19-key table — mangling `pc_engine`→`engine`, `neo_geo`→`geo`, `mega_drive`→`drive`, `virtual_boy`→`boy`, `pokemon_mini`→`mini`, `game_gear`→`gear`, `wonderswan_color`→`color` (`pc_engine`, `virtual_boy`, `pokemon_mini`, `game_gear` and `wonderswan_color` are used as `consoleKey` in `assets/romsets.json`; `neo_geo`/`mega_drive` are not in that file — it uses `neo_geo_pocket`/`genesis`). | Wrong display names, missing folder aliases, broken RomM platform auto-mapping. | `V12-05` |
| **AUD-13** | Correctness / RA | `util/RetroAchievements.kt:69` | `Rule.NES` calls `rom.copyOfRange(16, rom.size)` after only checking 4-byte prefix (`startsWith`). | `IllegalArgumentException` crash on 4–15 byte corrupt NES/FDS files. | `V12-05` |
| **AUD-14** | Data / Downloads | `data/local/entity/DownloadHistoryEntity.kt:17, 45-55`, `DownloadableFileRepository.kt:79-91` | `DownloadHistoryEntity` PK is `fileName` alone (collides across consoles e.g. `Tetris.zip`); `toEntity()` drops `sourceUrl`; `searchFilesWithTags` drops `sourceUrl`, `searchKey`, `searchWords`, `isRomm`. | Cross-console download history overwrites, lost retry provenance, extra DB lookups & Kotlin recomputation. | `V12-06` |
| **AUD-15** | Lifecycle / FGS | `data/service/DownloadForegroundService.kt:65-67, 118-123` | `PARTIAL_WAKE_LOCK` calls `acquire()` with no timeout (`WakelockTimeout` lint); after 6h Android 15 `dataSync` `onTimeout()`, downloads drop foreground protection without WorkManager/user-initiated handoff. | Battery/wakelock leak risk on stalled state; Android 15+ background freeze after 6h. | `V12-07` |
| **AUD-16** | Reliability / DL | `TorrentDownloadService.kt:45-48`, `TorBoxClient.kt:54-56`, `RealDebridClient.kt:64`, `DownloadServiceTransfers.kt:175,224`, `DownloadService.kt:837,863` | `downloadMutexes` grows unbounded; `runCatching` swallows `CancellationException` in debrid polling; `autoRetries` cleared outside `startLock`. | Minor memory growth, delayed cancellation, tiny retry race. | `V12-07` |
| **AUD-17** | Concurrency / Repo | `SourceScanResults.kt:46-59`, `SettingsDataStore.kt:150-167`, `PendingListImport.kt:15`, `CollectionsRepository.kt:24-44`, `WishlistRepository.kt:115`, `AppSettings.kt:35-41` | `SourceScanResults` reads disk on singleton init and writes outside atomic update; `SettingsDataStore` unsafe `split(":")` destructuring; non-atomic `PendingListImport.consume()`; non-transactional check-then-act in repos; redundant `AppSettings` read. | Out-of-order scan persistence, potential `IndexOutOfBoundsException` on malformed prefs, duplicate collection/wishlist rows. | `V12-08` |
| **AUD-18** | UI / Layout Bug | `ui/screens/settings/SettingsCardsInterface.kt:302-322`, `SettingsKit.kt:476`, `SettingsScreen.kt:409-417` | `SettingsRow(key = SettingKeys.MANUALS_CAP)` emits two `SettingRow`s inside one `Box(propagateMinConstraints = true)`. | When `m.usedBytes > 0`, "Remove all manuals" overlaps directly on top of the "Manuals cap" row. | `V12-09` |
| **AUD-19** | UI / Safety | `SaveSyncScreen.kt:167-177,295-303`, `SettingsCardsInterface.kt:315-321`, `SettingsCardsDownloads.kt:372`, `RommPairingUi.kt:153`, `RommScreen.kt:205`, `CloudMirrorSection.kt:150`, `CloudBackupScreen.kt:501`, `DatScreen.kt:216`, `ProfilesScreen.kt:146`, `CollectionsScreen.kt:247`, `WishlistScreen.kt:298` | 12 destructive actions (remove emulator folder, apply held deletions, delete all manuals, forget TLS trust, clear mirror, mass cloud removal, delete DAT/profile/saved view/wishlist, unpair RomM, clear RA artwork) execute immediately on tap/D-pad A without a `ConfirmDialog`. | Accidental irreversible deletion or credential/pin wipe with one D-pad press. | `V12-09` |
| **AUD-20** | Scale / DB | `DogmatixApplication.kt:199`, `DownloadableFileDao.kt:57-73, 144, 155, 232-245`, `LibraryQueryBuilder.kt:157-194`, `WishlistRepository.kt:138-177` | Missing indices on `searchKey`, `(searchWords, searchKey)`, `(consoleId, id)`, `game_metadata.source`; startup full-table scans on empty `searchKey`/`searchWords`; leading-wildcard `LIKE '%...%'`; N+1 queries in `WishlistRepository`; `LIMIT/OFFSET` deep paging. | Sluggish cold startup, slow wishlist/search on 100k+ ROMs. | `V12-28` |
| **AUD-21** | Discovery / DB | `util/SeriesKey.kt:12`, `HomeViewModel.kt:641`, `docs/plans/7.9.md` | *Group by series* is computed in-memory on the current page only (no stored `series` column). | Series spanning page 1/2 split; search cannot match series across differing titles (e.g., *Yoshi's Island* ↔ *Super Mario World*). | `V12-10` |
| **AUD-22** | Covers / Arcade | `LibretroThumbnails.kt`, `ScreenScraper.kt`, `TheGamesDb.kt`, `Igdb.kt`, `assets/romsets.json` | 0 MAME/FBNeo/arcade system mappings in cover providers; 0 MAME freeware entries in `romsets.json` (`docs/ROADMAP.md:164-171`). | Arcade games have no cover lookup and no built-in freeware catalogue. | `V12-12`, `V12-15` |
| **AUD-23** | Metadata / Art | `docs/plans/7.7.md`, `9.2.md`, `FrontendCoversService.kt` | Non-RomM screenshots & title screens are not fetched/cached in DB (`game_art` missing), and art strips outside the main cover lack source attribution. | Offline/non-RomM libraries lack in-app screenshots/title screens & provider labels. | `V12-13` |
| **AUD-24** | Catalogue / Scan | `docs/plans/7.6.md`, `7.8.md`, `assets/romsets.json` | No `mirrors` fallback in `romsets.json`, no pre-download terms gate, limited Homebrew Hub systems, no RomM/Homebrew listing validator or byte scan budget. | Single catalogue host failure breaks built-in romsets; huge listings lack schema/size guards. | `V12-14`, `V12-16` |
| **AUD-25** | UI / Downloads | `ui/screens/download/DownloadItem.kt:319-390` | Completed row A/tap triggers `retry()` instead of `open()`; move up/down, start now, retry upload, and open lack D-pad access. | Gamepad users cannot manage individual download rows without touch. | `V12-17` |
| **AUD-26** | Saves / Shots | `EmulatorSaveFolders.kt:84-103`, `StatePreviewService.kt:25-56`, `docs/plans/7.3.md` | Missing save presets for M64Plus FZ, Flycast, Redream, Switch family, per-core RetroArch; Syncthing folder mode lacks memory cards/scheduler; emulator screenshot folders ignored. | Popular N64/Dreamcast/Switch emulators cannot sync saves or browse screenshots. | `V12-18`, `V12-19`, `V12-25` |
| **AUD-27** | Play / Setup | `GameLaunchService.kt:226`, `docs/plans/7.4.md`, `v9.7.0.md`, `AndroidManifest.xml` | Setup steps don't auto-create missing `.m3u` or auto-update `NewHandheld`; zipped games always unpack fully (`NEEDS_EXTRACT`); no optional `CATEGORY_HOME` launcher mode. | Extra manual steps on multi-disc/handheld setup; wasted space/wait on archive-capable cores. | `V12-20`–`V12-22` |
| **AUD-28** | Cloud / Sync | `CloudConnection.kt`, `CloudMirrorService.kt`, `SmbFs.kt:50-66`, `ProfileService.kt:69`, `DeviceSyncService.kt` | Hardcoded max 2 clouds; SMB lacks Kerberos/SPNEGO & require-encryption option; list sync (favourites/wishlist/collections) merges as union without conflict UI; PIN never syncs; no co-op/netplay pre-check. | Blocks >2 clouds, enterprise/AD SMB shares, intentional list removals, and zero-relay co-op prep. | `V12-23`–`V12-27` |
| **AUD-29** | Health / IA | `HealthService.kt`, `docs/plans/9.0.md:4-7`, `9.2.md:46-54` | Accessibility readiness line missing in `HealthService`; Internet Archive provider-terms distinction open. | Health screen omits accessibility status; IA attribution/terms blurred. | `V12-29` |
| **AUD-30** | Storage / Sync | `TrashService.kt:38,120-137`, `SaveSyncService.kt:303,975-994,1098`, `DownloadableFileDao.kt:205` | `TrashService` `makeRoomForPrevious` runs before `gate.lock`; `SaveSyncService.loadRecords` silently drops corrupt JSON and `localSafetyCopies` fails >5000 while `allSafetyCopies` truncates at 20k; `SourceDiff` loads entire source in RAM. | Small TOCTOU window, lost sync baseline on JSON error, inconsistent safety-copy cap. | `V12-30` |
| **AUD-31** | UI / Gamepad | `HandheldLabScreen.kt:384-486, 142-158`, `SourcesTrackerScreen.kt:71,114`, `CheatsSection.kt:131,146`, `RecoveryScreen.kt:295`, `ConsoleCard.kt:318,438` | `PadView` traps D-pad users away from "Measure drift"/"Done"; `SpeakerRow` adds empty focus stop; `StatGrid` missing `focusable = true`; raw `Switch` lacks `focusRing`; `ConsoleCard` buttons 36–40dp (<48dp). | D-pad dead end in Handheld Lab and broken initial focus in Sources Tracker. | `V12-31` |
| **AUD-32** | UI / Responsive | `HandheldLabScreen.kt:452,471,507`, `Kit.kt:299`, `CoverCard.kt:129-179`, `OnboardingScreen.kt:200-264`, `GamePage.kt:600-635`, `SecondScreen.kt:290`, `CreateShortcutActivity.kt:118`, `Shelves.kt:358`, `ContactScreen.kt:98`, `TvLayout.kt:42-67` | Non-scrolling `ControllerTest`, fixed `18.dp` TriggerBar, `StatTile`/`PrimaryButton` `maxLines = 1` clipping, non-wrapping `CoverCard` metadata, tall `GamePage` cover in 400dp landscape, missing `TextSize` in `SecondScreen`/`CreateShortcutActivity`, 9 uses of `LocalConfiguration.screenWidthDp/HeightDp`. | Text clipping/overflow at 200% font scale and 400dp landscape; deprecated WindowMetrics reads. | `V12-32` |
| **AUD-33** | UI / A11y / RTL | `Stepper.kt:75-86`, `SettingsParts.kt:402-411`, `HomeParts.kt:703`, `TagChip.kt:169-213`, `widget_dogmatix.xml`, `ContinueWidget.kt` | Missing `contentDescription` on `Stepper`/`AccentSwatch`/`FilterRail`/widget icons; `SingleLineTags` `+N` draws LTR in RTL; `widget_dogmatix.xml` uses `9sp`; `ContinueWidget` taps filter instead of launching. | Broken TalkBack labels, mangled RTL tag overflow, low-utility widgets. | `V12-33`, `V12-34` |
| **AUD-34** | Perf / Profile | `app/src/main/baseline-prof.txt:90`, `tools/benchmark/`, `docs/PROFILING.md` | `baseline-prof.txt:90` references non-existent `util/TagCategorizer` (`TagCategorizer` moved to `data/model/TagCategory.kt:21`, while `util/TagClassifier` is omitted); Macrobenchmark never built/run on hardware. | Baseline profile omits `TagClassifier` and uses unmeasured guesses instead of device ART profile. | `V12-35`, `V12-36` |
| **AUD-35** | Tests / Coverage | `app/src/test`, `app/src/androidTest`, `DogmatixDatabase.kt:37` | 353/802 `src/main` files have 0 direct test refs (incl. `TrashService`, `RecoveryHubService`, `ActionUndoService`, `PlayReminderService`, `FingerprintService`, `CloudMirrorService`, almost all ViewModels/UI, live-only `SftpFs`/`SmbFs`); `exportSchema = false`; 0 migration tests `1..12`; 0 `MainActivity` E2E tests. | Regressions in UI/services/migrations can slip past CI; schema diffs unverified. | `V12-37`–`V12-39` |
| **AUD-36** | Hardware Soak | `docs/release-notes/v10.0.0.md`–`v11.3.0.md`, `docs/plans/7.2`–`9.2` | Releases `10.0.0` through `11.3.0` state they have **never run on a real handheld**, real NAS/Windows/Samba/OpenSSH server, or two real devices. | Hardware/driver/storage/SMB/SFTP edge cases unverified outside emulators & impacket/asyncssh. | `V12-40` |
| **AUD-37** | Hygiene / Lint | `app/lint-baseline.xml`, `util/*.kt`, `values-{fr,pt}/*.xml`, `di/DataStoreModule.kt:12-22`, `DownloadableFileDao.kt:95,125`, `VersionPreferenceSettings.kt:40` | 860 baseline lint issues (9 stale resolved, 9 mid-file UTF-8 BOMs, 4 `ImpliedQuantity`, 81 `UnusedResources`, 2 `Typos`, `ModifierParameter`, `AutoboxingStateCreation`); unused `DataStoreModule` (`"settings_preferences"` vs `"user_settings"`); dead DAO/settings methods; `ExampleUnitTest`/`espresso-core`. | Stale baseline hides new issues; conflicting DataStore module trap; bloated APK resources. | `V12-41` |
| **AUD-38** | Build / Deps | `app/build.gradle.kts`, `gradle/libs.versions.toml`, `settings.gradle.kts:12,29`, `AndroidManifest.xml`, `res/layout/widget_dogmatix.xml` | `okhttp3.*` imported directly via Coil transitive without declaration; `settings.gradle.kts` `kotlin("jvm") "2.2.0"` vs `2.3.20`; legacy `dogmatix` names (`rootProject.name`, `DogmatixApplication`, `DogmatixDatabase`, `"dogmatix_db"`, `DogmatixTheme`, `DogmatixWidget`, `dogmatix://`, `DGXB1`). | Fragile transitive dependency; confusing legacy naming for contributors. | `V12-42` |
| **AUD-39** | Docs / Release | `TECHNICAL.md`, `FRONTENDS.md`, `README*.md`, `docs/ROADMAP.md`, `docs/release-notes/`, `.github/workflows/test.yml` | Extensive doc drift (broken anchors in `TECHNICAL.md:129`, `FRONTENDS.md:12`, `README.{de,fr,es}.md:182`; wrong test/string/accent counts; stale nav/menu paths; false "no OkHttp"; missing `v6.1–6.3` notes; `test_release_policy.py` lacks `v10+` tests). | Contributors and users hit broken links and wrong instructions. | `V12-43`, `V12-44` |

### 3.2 Checked & Verified Clean / Solid

The following areas were inspected and found **clean / well-engineered** (no bug-fix item required beyond routine testing/docs):

- **`data/model/`** (all 16 files) & **`data/state/`** (`RescanStateHolder.kt`, `PendingLibraryFilters.kt`) — clean immutable models and atomic state holders (`PendingListImport` tracked in `AUD-17`).
- **Room migration continuity (`1→18`)** (`DogmatixDatabase.kt:54-252`, `Migration15To16.kt`, `Migration16To17.kt`, `Migration17To18.kt`, `DatabaseModule.kt:38-40`) — zero `fallbackToDestructiveMigration()`, interrupted-migration safe (`columnsOf`), chunked `LOOKUP_CHUNK = 400` in `DownloadableFileRepository.kt`, atomic `SourceDiff` replacement.
- **Cryptography & XML parsers** — `BackupCrypto.kt` (AES-256-GCM + AAD + 600k PBKDF2, 32 MiB gunzip cap, cleared `PBEKeySpec`), `WebDavXml.kt:133-150` & `S3Xml.kt:37-47` (XXE disabled), `SftpFs.kt:55-100` (`StrictHostKeyChecking = "yes"` + TOFU SHA-256 pin), `Profiles.kt:76-91` (120k PBKDF2 + constant-time compare for new PINs).
- **Core archive & save extraction** — `ArchiveExtractorService.kt` + `ArchivePlan.kt` (entry cap, symlink/hardlink/anti-item rejection, NFC collision guard, streaming byte budget, SHA-256 readback), `EmulatorSaveLayouts.kt:381-405` & `DolphinSaveBundles.kt:153-163`.
- **Redirect discipline in `CoverApiGate` & `RommRemoteInstallService`** — explicit `followRedirects = false`, `CoverApis.sendsKeyTo`, and `RommClient.downloadServerFileTo` (`ServerUrlGuard.isOnServer`).
- **Threading & motion discipline** — 0 `GlobalScope` and 0 `Thread.sleep` across all 294 `util/` files; 100% `LocalReduceMotion` compliance across all animations in `ui/` and `widget/`; draw-phase focus rings in `FocusHighlight.kt`.
- **String & plural key parity** — 0 missing or extra translatable keys and 0 format-specifier mismatches across all 7 languages (`4,434` strings + `197` plurals + `1` array).
- **Manifest export boundaries** — all services/receivers/`FileProvider` non-exported (`exported="false"`) except `QueueTileService` behind `BIND_QUICK_SETTINGS_TILE`.
- **Release policy engine** — `tools/release_policy.py` correctly allows `v11.3.0 → v12.0.0` (verified with `python3`).

---

## 4. Summary of all 12.0.0 roadmap items

| ID | Title | Priority | Size | Theme | Phase |
| --- | --- | --- | --- | --- | --- |
| `V12-01` | Android Backup Exclusions, Keystore Secret Vault & PIN Upgrade | P0 | L (1–2w) | Security & Privacy | Phase 1 |
| `V12-02` | Host-Bound TLS Pinning & WebDAV Redirect Hardening | P0 | S (1d) | Security & Privacy | Phase 1 |
| `V12-03` | Safe HTTP Redirect Default, `ServerUrlGuard`, Mirror Redaction & Wi-Fi Lockout Fix | P0 | M (2–4d) | Security & Privacy | Phase 1 |
| `V12-04` | Archive, ZIP-Bomb & Patcher Bounds Hardening | P0 | S (1d) | Security & Privacy | Phase 1 |
| `V12-05` | Fix `ConsoleFormatter.consoleKey()`, `RommPlatformMapper` & `RetroAchievements` NES Header | P0 | S (1d) | Core Fixes & Reliability | Phase 1 |
| `V12-06` | Fix `DownloadHistoryEntity` Composite PK & Restore `sourceUrl` Provenance | P0 | M (2–4d) | Core Fixes & Reliability | Phase 1 |
| `V12-07` | Foreground Wakelock Renewal, Android 15+ Handoff & Debrid/Torrent Lifecycle Fixes | P0 | M (2–4d) | Core Fixes & Reliability | Phase 1 |
| `V12-08` | Fix `SourceScanResults` Concurrency, Repo Transactions & Safe Prefs Parsing | P0 | M (2–4d) | Core Fixes & Reliability | Phase 1 |
| `V12-09` | Fix `MANUALS_CAP` Overlapping Rows & Standardize 12 Destructive Confirmations | P0 | M (2–4d) | Core Fixes & Reliability | Phase 1 |
| `V12-10` | Stored `series` Column & Cross-Title Series Search | P1 | M (3–4d) | Finding & Discovery | Phase 3 |
| `V12-11` | Extended Power Search Facets & Cross-Console Smart Collections | P2 | M (3–4d) | Finding & Discovery | Phase 3 |
| `V12-12` | Arcade Covers for MAME & FBNeo Across All Cover Providers | P1 | M (3–4d) | Finding & Discovery | Phase 3 |
| `V12-13` | Non-RomM Screenshots & Title Screens (`game_art` Table) + Full Art Attribution | P1 | L (1–2w) | Finding & Discovery | Phase 3 |
| `V12-14` | Catalogue Mirrors (`romsets.json` v3), Provider Terms Gate & More Homebrew Hub Systems | P1 | M (3–4d) | Downloads & Sources | Phase 3 |
| `V12-15` | Opt-In Freeware MAME Catalogue with Pre-Download Terms Gate | P2 | M (3–4d) | Downloads & Sources | Phase 3 |
| `V12-16` | RomM & Homebrew Hub Listing Validator + Configurable Scan Budget | P1 | M (2–4d) | Downloads & Sources | Phase 2 |
| `V12-17` | Completed Download `Open` Action & Gamepad Row Action Menu | P1 | S (1–2d) | Downloads & Sources | Phase 2 |
| `V12-18` | Expanded Emulator Save Shapes (M64Plus FZ, Flycast, Redream, Switch, Per-Core RA) | P1 | L (1w) | Playing & Emulators | Phase 3 |
| `V12-19` | Emulator Screenshot Folders & Previewed Trim Cap | P2 | M (2–4d) | Playing & Emulators | Phase 3 |
| `V12-20` | `.m3u` Creation from Setup, Launch Recipe Report & `NewHandheld` Auto-Greening | P1 | M (2–4d) | Playing & Emulators | Phase 2 |
| `V12-21` | Archive-Direct / Streaming Launch Support & Expanded Launcher Layouts | P2 | L (1–2w) | Playing & Emulators | Phase 3 |
| `V12-22` | Optional Dedicated Handheld Launcher Mode (`CATEGORY_HOME`) | P2 | L (1–2w) | Playing & Emulators | Phase 3 |
| `V12-23` | Multi-Cloud Target List (`N` Clouds Beyond Primary + Mirror) | P1 | XL (2–3w) | Cloud & Sync | Phase 3 |
| `V12-24` | SMB Kerberos / SPNEGO & Required SMB3 Encryption Option | P2 | L (1–2w) | Cloud & Sync | Phase 3 |
| `V12-25` | Library Lists Conflict Screen & Syncthing Memory-Card Scheduler | P1 | L (1w) | Cloud & Sync | Phase 3 |
| `V12-26` | Optional Profile PIN Sync & Multi-Cloud `DeviceSyncService` Hardening | P2 | M (2–4d) | Cloud & Sync | Phase 3 |
| `V12-27` | Couch Co-op / Local Wi-Fi Netplay Pre-Flight & ROM Hash Check | P2 | L (1–2w) | Cloud & Sync | Phase 3 |
| `V12-28` | Eliminate Startup Full-Table Scans & 100k-Game Query Bottlenecks | P0 | L (1w) | Library Health & Scale | Phase 2 |
| `V12-29` | Health Accessibility Status Line & Internet Archive Provider Terms Clarity | P1 | S (1d) | Library Health & Scale | Phase 2 |
| `V12-30` | Streaming `SourceDiff`, `TrashService` Lock Fix & `SaveSyncService` Index Recovery | P1 | M (2–4d) | Library Health & Scale | Phase 2 |
| `V12-31` | Fix `HandheldLabScreen` Focus Trap, `StatGrid` Focus, Raw Switches & Touch Targets | P0 | M (2–4d) | UI/UX & Accessibility | Phase 2 |
| `V12-32` | 400dp Landscape & 200% Font-Scale Sweep, `LocalWindowInfo` & `SecondScreen` Text Scaling | P0 | L (1w) | UI/UX & Accessibility | Phase 2 |
| `V12-33` | Fix `SingleLineTags` RTL Overflow, Missing `contentDescription`s & Optional RTL Locales | P1 | M (3–4d) | UI/UX & Accessibility | Phase 2 |
| `V12-34` | Interactive `ContinueWidget`, Second-Screen Quick Launch & Onboarding Restore/RomM | P1 | M (3–4d) | UI/UX & Accessibility | Phase 3 |
| `V12-35` | Fix `baseline-prof.txt`, Tune Startup/Scroll & Record Hardware Baseline Profile | P0 | M (2–4d) | Performance & Profiling | Phase 4 |
| `V12-36` | 100k-Game Cover-Grid & 200%-Font Benchmark Published in `docs/PROFILING.md` | P1 | M (2–4d) | Performance & Profiling | Phase 4 |
| `V12-37` | Unit Tests for Destructive Services & All Untested `7.0`–`11.3` Services/ViewModels | P0 | L (1–2w) | Testing & Verification | Phase 4 |
| `V12-38` | Enable Room `exportSchema = true` & Full `1→N` Migration Test Suite | P0 | M (2–4d) | Testing & Verification | Phase 2 |
| `V12-39` | `MainActivity` Compose E2E Suite & `test_release_policy.py` Multi-Digit Tests | P0 | L (1w) | Testing & Verification | Phase 4 |
| `V12-40` | Real Handheld Soak, Two-Device Sync & Real NAS/Samba/OpenSSH/Windows Matrix | P0 | L (1–2w) | Testing & Verification | Phase 4 |
| `V12-41` | Codebase, Resource & `lint-baseline.xml` Cleanup (860 → <100 Issues) | P0 | M (3–4d) | Build, Cleanup & Docs | Phase 1 |
| `V12-42` | Explicit `okhttp3` Dep, Kotlin Plugin Alignment & Safe Legacy `dogmatix` Cleanup | P1 | M (2–4d) | Build, Cleanup & Docs | Phase 1 |
| `V12-43` | Complete Documentation Overhaul (`TECHNICAL.md`, `FRONTENDS.md`, `README*`, `ROADMAP.md`) | P0 | M (2–4d) | Build, Cleanup & Docs | Phase 4 |
| `V12-44` | `v12.0.0` Release Engineering (`versionCode > 115`, Screenshots, Notes, CI & Tag) | P0 | M (2–4d) | Build, Cleanup & Docs | Phase 4 |

**Effort summary:** 44 items total — **20 P0**, **14 P1**, **10 P2** | Roughly **28–38 engineering weeks** total (or **~14–18 weeks** for P0+P1 core release scope, reducible with parallel streams). All 44 items (including every P2) are mandatory scope for 12.0.0; the P0/P1/P2 labels show priority, not deferral.

---

## 5. Roadmap items by theme

### Theme 1: Security, Privacy & Data Safety

#### V12-01 Android Backup Exclusions, Keystore Secret Vault & PIN Upgrade
- **Theme:** Security, Privacy & Data Safety
- **Priority:** P0
- **Size:** L (1–2 weeks)
- **Evidence:** `app/src/main/AndroidManifest.xml:96-99`, `app/src/main/res/xml/backup_rules.xml:4-6`, `app/src/main/res/xml/data_extraction_rules.xml:5-12`, `data/local/SettingsDataStore.kt:21-57`, `data/local/CloudSettings.kt:34,122`, `data/local/CloudMirrorSettings.kt:18,28-30,38`, `data/local/RommDeviceSettings.kt:27-29`, `util/Profiles.kt:71-73,85`.
- **Today:** `allowBackup="true"` only excludes `dav_device.preferences_pb` and `new_handheld.preferences_pb`. Android cloud backup and device-to-device transfer therefore capture `user_settings.preferences_pb` (TorBox, Real-Debrid, RomM, RA, ScreenScraper, TGDB, SGDB, IGDB keys, `dav_password`, `romm_device_token`, `profile_pin_hash`), `dav_mirror.preferences_pb` (`mirror_password` + SFTP private keys/passphrases), `dogmatix_db` (which exceeds Android Auto Backup's 25 MB limit on 100k+ libraries), `files/source_track.json`, and `shared_prefs`. Furthermore, all DataStores persist secrets in plaintext, and legacy profile PINs (`"dogmatix-profile:$pin"`) are never upgraded to PBKDF2 (`120_000` rounds).
- **Work:**
  1. Split all secret keys out of `user_settings` into a dedicated `secrets.preferences_pb` store (`SettingsDataStore` migration on first read).
  2. Wrap stored secret values (API tokens, passwords, SFTP keys/passphrases, `dav_passphrase`) with an `AndroidKeyStore` AES-GCM master key (with graceful fallback error notice if keystore hardware binding resets after reinstall; accepted trade-off: the user re-enters keys or restores an exported `.dgxb` backup).
  3. Update `backup_rules.xml` and `data_extraction_rules.xml` to exclude `datastore/secrets.preferences_pb`, `datastore/dav_device.preferences_pb`, `datastore/dav_mirror.preferences_pb`, `datastore/new_handheld.preferences_pb`, `datastore/new_device_flow.preferences_pb`, `databases/dogmatix_db*`, `files/torrents/`, `files/source_track.json`, `files/source_scan_results.json`, and `shared_prefs/`.
  4. In `util/Profiles.kt` + `ProfileService.kt`, transparently re-hash legacy `"dogmatix-profile:$pin"` hashes to `pbkdf2$120000$...` upon successful verification.
  5. Update `SECURITY.md` and the Backup UI hint to reflect the new secret boundary.
- **Done when:** `backup_rules.xml` and `data_extraction_rules.xml` exclude all secret stores and DB files; unit/instrumented tests verify secret migration out of `user_settings`, Keystore round-trip encryption, and legacy PIN auto-upgrade on login.
- **Depends on / risks:** Existing users upgrading from `11.3.0` must migrate plaintext secrets seamlessly without losing RomM/Debrid/Cloud credentials.

#### V12-02 Host-Bound TLS Pinning & WebDAV Redirect Hardening
- **Theme:** Security, Privacy & Data Safety
- **Priority:** P0
- **Size:** S (1 day)
- **Evidence:** `data/service/TlsTrust.kt:36-60, 89-93`, `data/service/WebDavClient.kt:273-279, 322-332`.
- **Today:** `TlsTrust.apply()` creates an `HttpsURLConnection.hostnameVerifier` that does not re-check `host.equals(pinnedHost, ignoreCase = true)` (unlike `liveHostnameVerifier`), and `TlsTrust.configure()` writes `pinnedHost`, `pinnedFingerprint`, and `pinnedFactory` as three separate `@Volatile` vars. `WebDavClient.sameServer()` omits port checks when upgrading `http → https`, and `clientFor()` skips host matching in its `HostnameVerifier`.
- **Work:**
  1. Replace the three `@Volatile` fields in `TlsTrust` with a single immutable `@Volatile private var state: PinState?` data class (`host`, `fingerprint`, `factory`).
  2. Require `host.equals(pinned.host, ignoreCase = true)` in `TlsTrust.apply()`'s `HostnameVerifier` (matching `liveHostnameVerifier`) and pass an explicit `expectedHost` to `WebDavClient.clientFor(host, fingerprint)`.
  3. In `WebDavClient.sameServer(from, to)`, allow `http → https` port `80 → 443` (or explicit matching non-default port) and drop/refuse redirects to arbitrary ports when carrying Basic `Authorization`.
- **Done when:** Unit tests with a local TLS/HTTP redirect fixture verify pinned certs are rejected for non-pinned hosts, `configure()` swaps atomically, and cross-port HTTP→HTTPS redirects are blocked.
- **Depends on / risks:** Low risk; verify self-signed RomM/WebDAV reverse proxies on non-443 ports still connect cleanly when configured directly.

#### V12-03 Safe HTTP Redirect Default, `ServerUrlGuard`, Mirror Redaction & Wi-Fi Lockout Fix
- **Theme:** Security, Privacy & Data Safety
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `data/service/JsonHttp.kt:38, 78-100`, `data/service/RommClient.kt:96..470`, `data/service/DownloadHttpClient.kt:40-55`, `data/service/FrontendCoversService.kt:348`, `data/service/DiagnosticsService.kt:55-93`, `data/service/WifiReceiveService.kt:80-83, 132-133, 159`, `util/WifiReceive.kt:57`.
- **Today:** `JsonHttp.request()` defaults `followRedirects = true` despite its doc comment; `JsonHttp.download()` and `DownloadHttpClient` follow redirects blindly across ~30 authenticated callers (`RommClient`, `SaveSyncService`, `TorBoxClient`, `RealDebridClient`, `ContinuePlayingService`, `CloudSavesService`, `RommCoverService`). `FrontendCoversService.kt:348` uses `url.startsWith(rommBase)` instead of `ServerUrlGuard.isOnServer`. `DiagnosticsService.secrets()` never redacts `CloudMirrorSettings` (second cloud server/user/password). `WifiReceiveService` uses non-atomic `++wrongPins`, an unguarded `start()`, unbounded socket coroutines, and accepts `?pin=` in query strings.
- **Work:**
  1. Change `JsonHttp.request()` default to `followRedirects: Boolean = false`, add an `accept: (String) -> Boolean = { true }` + manual redirect check (`instanceFollowRedirects = false`) to `JsonHttp.download()` and `DownloadHttpClient`, and enforce `ServerUrlGuard.isOnServer` for RomM callers.
  2. Fix `FrontendCoversService.kt:348` to `ServerUrlGuard.isOnServer(rommBase, url)`.
  3. Inject `CloudMirrorSettings` into `DiagnosticsService.secrets()` and add mirror server, host, user, and password to the redaction list.
  4. In `WifiReceiveService`: switch `wrongPins` to `AtomicInteger`, add exponential/cooldown backoff + `startMutex`, cap concurrent client sockets (e.g. `Semaphore(4)`), and remove `?pin=` query-param auth in favor of `X-Pin` header (or short-lived POST body/cookie).
- **Done when:** Unit tests verify cross-host redirects drop `Authorization` headers, `https://romm.lan.evil.com` gets no `rommHeaders`, `DiagnosticsService` strips second-cloud secrets, and `WifiReceiveService` handles concurrent wrong PINs without bypassing `MAX_WRONG_PINS = 5`.
- **Depends on / risks:** Test TorBox/Real-Debrid CDN redirects (which redirect from API/download domain to CDN without wanting Bearer tokens forwarded).

#### V12-04 Archive, ZIP-Bomb & Patcher Bounds Hardening
- **Theme:** Security, Privacy & Data Safety
- **Priority:** P0
- **Size:** S (1 day)
- **Evidence:** `data/service/DatService.kt:97-100`, `data/service/RetroAchievementsService.kt:149-155`, `data/service/ArchiveExtractorService.kt:199`, `util/RomPatcher.kt:104, 112, 149-180`, `util/DatParser.kt:147-148`.
- **Today:** `DatService.importBytes` and `RetroAchievementsService.singleZipEntry` call unbounded `zip.readBytes()`, risking OOM on crafted zip bombs. `RomPatcher` casts `varint()` `Long`s to `Int` without overflow/`< 0` checks and indexes `rom`/`out` without bounds guards. `DatParser.unescape` calls `Character.toChars(it)` on invalid XML numeric entities. `ArchiveExtractorService.extractToCache` relies solely on `ArchivePlan` without a defense-in-depth `canonicalPath` prefix assertion.
- **Work:**
  1. Replace `zip.readBytes()` in `DatService` and `RetroAchievementsService` with `BoundedStreams.read(zip, MAX_BYTES)` (reusing existing `BoundedStreams`).
  2. In `RomPatcher`, validate `varint()` overflow (`shift` limit / non-negative `Long`), check `size in 0..MAX_SIZE` and `metadataSize in 0..end - p`, and bounds-check `outPos`, `sourceRel`, `targetRel`, and `length` (`PatchException` on failure).
  3. Guard `DatParser.unescape` with `Character.isValidCodePoint(it)`.
  4. Add `require(destFile.canonicalPath.startsWith(extractDir.canonicalPath + File.separator))` in `ArchiveExtractorService.extractToCache`.
- **Done when:** New unit tests pass crafted zip-bomb streams, overflow BPS/UPS varints, invalid `&#xFFFFFF;` DAT entities, and path-traversal edge cases cleanly without OOM or unchecked exceptions.
- **Depends on / risks:** Ensure `MAX_DAT_UNCOMPRESSED_BYTES` accommodates the largest legitimate Redump XML DATs (e.g., PS2/PSP XMLs).

---

### Theme 2: Core Bug Fixes & Reliability

#### V12-05 Fix `ConsoleFormatter.consoleKey()`, `RommPlatformMapper` & `RetroAchievements` NES Header
- **Theme:** Core Bug Fixes & Reliability
- **Priority:** P0
- **Size:** S (1 day)
- **Evidence:** `util/ConsoleFormatter.kt:34-54, 69-74`, `util/ConsoleFolderAliases.kt:16-35`, `util/RommPlatformMapper.kt:27`, `util/RetroAchievements.kt:69`, `app/src/main/assets/romsets.json`.
- **Today:** `ConsoleFormatter.consoleKey()` only returns `id` early if `id` is in `shortNames` (19 entries) or `ConsoleFolderAliases` (18 entries); otherwise `id.substringAfter("_", id)` mangles bare IDs like `pc_engine` → `engine`, `neo_geo` → `geo`, `mega_drive` → `drive`, `game_gear` → `gear`, `virtual_boy` → `boy`, `pokemon_mini` → `mini`, `wonderswan_color` → `color` — even though `romsets.json` uses bare `consoleKey` values such as `pc_engine`, `virtual_boy`, `pokemon_mini`, `game_gear` and `wonderswan_color` (its `id` fields are manufacturer-prefixed; it uses `neo_geo_pocket` and `genesis`, not `neo_geo`/`mega_drive`). `RommPlatformMapper.kt:27` has the same `substringAfter('_')` bug. Separately, `RetroAchievements.normalizeRom` (`Rule.NES`) calls `rom.copyOfRange(16, rom.size)` without checking `rom.size >= 16`.
- **Work:**
  1. Expand `ConsoleFormatter.shortNames` and `ConsoleFolderAliases.aliases` to cover all standard bare console keys (`pc_engine`, `neo_geo`, `mega_drive`, `game_gear`, `virtual_boy`, `pokemon_mini`, `neo_geo_pocket`, `super_famicom`, `turbografx_16`, `wonderswan`, `wonderswan_color`, `atari_2600`, `atari_7800`, `sega_saturn`, `coleco_vision`, `pc_fx`, `master_system`, `super_grafx`, etc.) AND only strip a known manufacturer prefix (`nintendo_`, `sega_`, `sony_`, `microsoft_`, `atari_`, `nec_`, `snk_`, `bandai_`, `arcade_`, `commodore_`, `panasonic_`, `philips_`, `magnavox_`, `mattel_`, `coleco_`, `gce_`, `watara_`, `apple_`, `sinclair_`, `amstrad_`, `msx_`) instead of blind `substringAfter("_")`.
  2. Delegate `RommPlatformMapper.suggest()` key extraction to `ConsoleFormatter.consoleKey(consoleId)`.
  3. Guard `RetroAchievements.kt:69` with `rom.size > 16` (or `>= 16` matching `LYNX`/`A7800`).
- **Done when:** Unit tests verify `consoleKey("pc_engine") == "pc_engine"`, `consoleKey("neo_geo") == "neo_geo"`, `consoleKey("nintendo_snes")` / `consoleKey("super_nintendo_entertainment_system")`, `RommPlatformMapper` suggestions for `romsets.json` consoles, and `< 16`-byte NES header safety.
- **Depends on / risks:** Check existing `ConsoleFormatterTest` / `ConsoleFolderAliasesTest` expectations for `sega_genesis`, `sony_playstation`, etc.

#### V12-06 Fix `DownloadHistoryEntity` Composite PK & Restore `sourceUrl` Provenance
- **Theme:** Core Bug Fixes & Reliability
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `data/local/entity/DownloadHistoryEntity.kt:17, 45-55`, `data/local/dao/DownloadHistoryDao.kt`, `data/repository/DownloadableFileRepository.kt:79-91`, `data/service/DownloadService.kt:332, 341`, `data/service/SourceTrackService.kt:110-112`.
- **Today:** `DownloadHistoryEntity` uses `@PrimaryKey val fileName: String` instead of `(consoleId, fileName)`, so identically named ROMs on two consoles (`Tetris.zip`, `Disc 1.chd`) overwrite each other. `DownloadHistoryEntity.toEntity()` also omits `sourceUrl = sourceUrl`, resetting provenance on restored retries, and `DownloadableFileRepository.searchFilesWithTags()` omits `sourceUrl`, `searchKey`, `searchWords`, `isRomm` (forcing default recomputation and extra DB queries in `SourceTrackService`).
- **Work:**
  1. Migrate `download_history` (`DogmatixDatabase` migration) to `@Entity(tableName = "download_history", primaryKeys = ["consoleId", "fileName"])` with an index on `startedAt`.
  2. Update `DownloadHistoryDao`, `DownloadRepository`, `DownloadService` (`downloadEntities`, `retryOwners`, `sourceChoiceSessions`), and `DownloadProgressTracker` to key active/history items by `(consoleId, fileName)` instead of `fileName` alone.
  3. Pass `sourceUrl = sourceUrl` in `DownloadHistoryEntity.toEntity()`, and project `sourceUrl`, `searchKey`, `searchWords`, `isRomm` in `LibraryQueryBuilder.COLUMNS` + `DownloadableFileRepository.searchFilesWithTags()`.
- **Done when:** Migration test preserves existing rows on `(consoleId, fileName)` PK upgrade; downloading `Tetris.zip` for both `gb` and `nes` keeps two distinct queue/history rows and preserves `sourceUrl` across process restart.
- **Depends on / risks:** Careful migration of existing `download_history` rows (deduping or preserving `consoleId`); verify `DownloadItemModel` callers that key LazyColumn items use `"$consoleId|$fileName"`.

#### V12-07 Foreground Wakelock Renewal, Android 15+ Handoff & Debrid/Torrent Lifecycle Fixes
- **Theme:** Core Bug Fixes & Reliability
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `data/service/DownloadForegroundService.kt:65-67, 118-123`, `data/service/TorrentDownloadService.kt:45-48`, `data/service/TorBoxClient.kt:54-56`, `data/service/RealDebridClient.kt:64`, `data/service/DownloadServiceTransfers.kt:175, 224`, `data/service/DownloadService.kt:837, 863, 900`.
- **Today:** `DownloadForegroundService` acquires a `PARTIAL_WAKE_LOCK` without a timeout (`WakelockTimeout` lint) and stops itself on Android 15+ `onTimeout()` without notifying the user or scheduling a `WorkManager`/`JobScheduler` continuation. `TorrentDownloadService.downloadMutexes` grows forever; `TorBoxClient`/`RealDebridClient`/`DownloadServiceTransfers` catch `CancellationException` inside `runCatching`; `autoRetries` is cleared outside `startLock`.
- **Work:**
  1. Replace untimed `wakeLock.acquire()` with bounded `acquire(WAKELOCK_SLICE_MS)` (e.g., 15 minutes) renewed cleanly by a coroutine while active downloads run, eliminating the `WakelockTimeout` lint issue.
  2. On `onTimeout()`, pause/requeue remaining active downloads into a clean `STOPPED` or `WAIT_FOR_RETRY` state, post an informative notification, and schedule a `JobInfo` resume when constraints match (respecting Android 15 `dataSync` 6-hour limit).
  3. Evict unused `Mutex` entries from `TorrentDownloadService.downloadMutexes` after `finishDownload`/`cancelDownload` when no waiters remain; rethrow `CancellationException` in all `runCatching` blocks inside `TorBoxClient`, `RealDebridClient`, and `DownloadServiceTransfers`; move `autoRetries.remove(...)` inside `synchronized(startLock)` and clear `extractedFilesMap` entries cleanly.
- **Done when:** `WakelockTimeout` lint disappears; unit tests verify cancellation propagates immediately in debrid polling and `downloadMutexes` size returns to 0 after completion/cancellation.
- **Depends on / risks:** Test on Android 15+ emulator for `onTimeout()` behavior.

#### V12-08 Fix `SourceScanResults` Concurrency, Repo Transactions & Safe Prefs Parsing
- **Theme:** Core Bug Fixes & Reliability
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `data/local/SourceScanResults.kt:46-59`, `data/local/SettingsDataStore.kt:150-167`, `data/state/PendingListImport.kt:15`, `data/repository/CollectionsRepository.kt:24-44`, `data/repository/WishlistRepository.kt:115`, `data/local/AppSettings.kt:35-41`.
- **Today:** `SourceScanResults` reads disk synchronously inside singleton initialization (`MutableStateFlow(load())`) and calls `save(_results.value)` outside atomic lock/state order, risking main-thread I/O and out-of-order disk writes during parallel scans. `SettingsDataStore` destructures `split(":", limit = 2)` without a size check (`IndexOutOfBoundsException` on malformed string). `PendingListImport.consume()` is non-atomic. `CollectionsRepository` and `WishlistRepository.add` use non-transactional check-then-act queries. `AppSettings.init` re-reads `dataStore.data.first()` while holding `profileLock`.
- **Work:**
  1. Load `SourceScanResults` asynchronously on `Dispatchers.IO` and serialize `save(...)` through a `Mutex` or single-thread actor so disk writes always match the latest state.
  2. Guard `SettingsDataStore.consoleDownloadDirectories` and `rommPlatformMap` with `split(":", limit = 2).takeIf { it.size == 2 }`.
  3. Convert `PendingListImport` to `MutableStateFlow` + `getAndUpdate { null }` (matching `PendingLibraryFilters`).
  4. Wrap `CollectionsRepository.create`/`toggle` and `WishlistRepository.add` in `@Transaction` (plus unique index/constraint on `(consoleId, fileName)` / `collections.name` where appropriate).
  5. Use the emitted `Preferences` directly in `AppSettings.init` instead of calling `dataStore.data.first()` inside `collect`.
- **Done when:** Concurrency unit tests verify parallel `SourceScanResults.record()` calls persist the final merged map and malformed `SettingsDataStore` entries never crash.
- **Depends on / risks:** Check if duplicate collection names are intentionally allowed by tests before adding a unique constraint.

#### V12-09 Fix `MANUALS_CAP` Overlapping Rows & Standardize 12 Destructive Confirmations
- **Theme:** Core Bug Fixes & Reliability
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `ui/screens/settings/SettingsCardsInterface.kt:302-322`, `SettingsKit.kt:476`, `SettingsScreen.kt:409-417`, `SaveSyncScreen.kt:167-177,295-303`, `SettingsCardsDownloads.kt:372`, `RommPairingUi.kt:153-159`, `RommScreen.kt:205-214`, `CloudMirrorSection.kt:150-155`, `CloudBackupScreen.kt:501-506`, `DatScreen.kt:216`, `ProfilesScreen.kt:146`, `CollectionsScreen.kt:247`, `WishlistScreen.kt:298`.
- **Today:** `SettingsRow(key = SettingKeys.MANUALS_CAP)` renders two `SettingRow`s inside a single `Box(propagateMinConstraints = true)`, causing "Remove all manuals" to overlap directly on top of "Manuals cap" whenever manuals exist on disk. Additionally, 12 destructive or credential-clearing actions across Settings, Cloud, Save Sync, and Tools execute immediately on tap / D-pad A with no confirmation dialog (violating Valkyr's own "preview and confirm" rule).
- **Work:**
  1. Add `SettingKeys.MANUALS_REMOVE_ALL` to `SettingsLayout.advanced[SettingsGroup.LIBRARY]` and split the second `SettingRow` out of `MANUALS_CAP` into its own `SettingsRow(key = SettingKeys.MANUALS_REMOVE_ALL)` (and fix its `NavChevron()` to a danger `ActionPill` / dialog trigger).
  2. Wire `ConfirmDialog` (focus starting on Cancel, B closes) to all 12 instant destructive actions: `removeEmulatorFolder`, `applyHeldDeletions`, `ManualSettingsViewModel.removeAll`, `clearRetroArchArtwork`, `unpairDevice`, `forgetTrust`, `clearMirror`, `syncNow(allowMassRemoval = true)`, `DatScreen.remove`, `ProfilesScreen.delete`, `CollectionsScreen.deleteView`, and `WishlistScreen.remove`.
- **Done when:** Compose UI tests assert `MANUALS_CAP` and `MANUALS_REMOVE_ALL` occupy separate non-overlapping cells, and tapping/pressing A on each of the 12 destructive rows opens a confirmation dialog before mutating state.
- **Depends on / risks:** Add confirmation string resources in all 7 languages.

---

### Theme 3: Finding, Browsing & Discovery

#### V12-10 Stored `series` Column & Cross-Title Series Search
- **Theme:** Finding, Browsing & Discovery
- **Priority:** P1
- **Size:** M (3–4 days)
- **Evidence:** `util/SeriesKey.kt:12`, `util/SeriesGroups.kt`, `ui/screens/home/HomeViewModel.kt:641`, `data/local/entity/GameMetadataEntity.kt`, `data/local/queries/LibraryQueryBuilder.kt`, `docs/plans/7.9.md`, `docs/ROADMAP.md:188-189`.
- **Today:** `Group by series` computes `SeriesKey.of(name)` on the fly over the current fetched page only. Series split across page boundaries fail to fold, and searching `"mario"` or `"zelda"` misses franchise entries whose titles do not contain that literal word (e.g., *Yoshi's Island*, *Link's Awakening*).
- **Work:**
  1. Add a nullable/indexed `seriesKey` / `seriesName` column to `downloadable_files` (or `game_metadata` + FTS token emission) via Room migration, populated during scraping/backfill from `SeriesKey` + known franchise aliases + RomM/IGDB collection metadata when available.
  2. Move `Group by series` SQL folding or full-result grouping cleanly so multi-page libraries group accurately without loading 100k rows into memory.
  3. Extend `SearchIndex` / `LibraryQueryBuilder` so queries matching a series name surface entries belonging to that series even when the title differs.
- **Done when:** Searching a franchise name returns cross-title series games from Room, `Group by series` respects full-library series counts across pagination, and unit/migration tests pass.
- **Depends on / risks:** Migration backfill cost on 100k rows must run incrementally on background IO (`V12-28`).

#### V12-11 Extended Power Search Facets & Cross-Console Smart Collections
- **Theme:** Finding, Browsing & Discovery
- **Priority:** P2
- **Size:** M (3–4 days)
- **Evidence:** `util/QueryOperators.kt`, `ui/screens/home/HomeViewModel.kt:751-756`, `data/service/SmartCollectionsService.kt`, `docs/ROADMAP.md` (Power search in 10.0).
- **Today:** Power search supports `console:`, `c:`, `tag:`, `is:fav`. Users cannot filter inline with `series:`, `ra:` (`beaten`, `mastered`, `any`), `played:` (`never`, `recent`), `rating:>=4`, `has:manual`/`has:cheats`/`has:save`, or `source:`, and Smart Collections do not combine saved Power Search queries as dynamic rules.
- **Work:**
  1. Extend `util/QueryOperators.kt` and autocomplete hint chips with `series:`, `ra:`, `played:`, `rating:`, `has:`, and `status:` operators (retaining safe literal-colon fallback).
  2. Allow saving any Power Search filter expression as a Smart Collection rule in `SmartCollectionsService` / `CollectionsScreen`.
- **Done when:** Unit tests cover parsing, hint generation, and fallback for all new operators, plus Smart Collection evaluation on mixed console libraries.
- **Depends on / risks:** `series:` facet depends on `V12-10` for full-library accuracy.

#### V12-12 Arcade Covers for MAME & FBNeo Across All Cover Providers
- **Theme:** Finding, Browsing & Discovery
- **Priority:** P1
- **Size:** M (3–4 days)
- **Evidence:** `util/LibretroThumbnails.kt`, `util/ScreenScraper.kt`, `util/TheGamesDb.kt`, `util/Igdb.kt`, `util/ConsoleFolderAliases.kt:33-35`, `docs/ROADMAP.md:167-171, 399`.
- **Today:** 8.5.0 added MAME and FBNeo consoles, aliases, BIOS checks, and intact zip handling, but all four cover providers (`LibretroThumbnails`, `ScreenScraper`, `TheGamesDb`, `Igdb`) have 0 arcade/MAME/FBNeo system IDs, leaving arcade tiles blank unless provided by RomM.
- **Work:**
  1. Map `mame` and `fbneo` (plus aliases `arcade`, `neogeo`, `cps1`, `cps2`, `cps3`) to verified system IDs/slugs in `LibretroThumbnails` (`MAME`, `FBNeo - Arcade Games`), `ScreenScraper` (system ID `75`), `TheGamesDb` (platform `23`), and `Igdb` (platform `52`).
  2. Add short-name / MAME ROM-set title normalization (`pacman` -> *Pac-Man*, `mslug` -> *Metal Slug*) using a compact bundled or DAT-derived name table so arcade zip filenames resolve cleanly.
- **Done when:** Unit tests verify arcade system mappings across all 4 providers and cover lookup succeeds for sample MAME/FBNeo short names.
- **Depends on / risks:** Provider system IDs and Libretro folder naming must be verified against live provider API responses in Phase 4 (`V12-40`).

#### V12-13 Non-RomM Screenshots & Title Screens (`game_art` Table) + Full Art Attribution
- **Theme:** Finding, Browsing & Discovery
- **Priority:** P1
- **Size:** L (1–2 weeks)
- **Evidence:** `data/local/entity/CoverEntity.kt`, `data/service/FrontendCoversService.kt:365-385`, `ui/screens/game/`, `docs/plans/7.7.md`, `docs/plans/9.2.md:50`, `docs/ROADMAP.md:145-147`.
- **Today:** `FrontendCoversService` already resolves `TITLESCREENS` and `SCREENSHOTS` for launcher exports, and the game page displays the cover provider (`CoverEntity`), yet in-app Game Page screenshots only come from RomM or local save-state `.png`s. Libraries without RomM lack in-app screenshots and title screens, and secondary art slots lack provider attribution.
- **Work:**
  1. Add `game_art` Room table (`GameArtEntity` + `GameArtDao` with migration) storing `(consoleId, fileName, kind [COVER|SCREENSHOT|TITLE], url, source, fetchedAt, isMiss)` with monthly miss TTL matching `CoverRepository`.
  2. Wire `CoverRepository` / `GameArtService` to fetch and cache screenshots and title screens from the configured `CoverArtwork` provider chain (respecting rate caps, login errors, and attribution).
  3. Render a "Game media" strip (Screenshots + Title screen, distinct from local save-state gallery) on `GamePage` with D-pad fullscreen viewer and explicit source label on every piece of art.
- **Done when:** Room migration test passes, unit tests verify provider-chain fallback + miss caching + attribution labels, and `GamePage` displays non-RomM screenshots/title screens with provider text.
- **Depends on / risks:** Respect ScreenScraper / TGDB / IGDB rate limits and existing `CoverApiGate` protections.

---

### Theme 4: Downloads, Catalogue & Sources

#### V12-14 Catalogue Mirrors (`romsets.json` v3), Provider Terms Gate & More Homebrew Hub Systems
- **Theme:** Downloads, Catalogue & Sources
- **Priority:** P1
- **Size:** M (3–4 days)
- **Evidence:** `app/src/main/assets/romsets.json`, `data/service/RomsetCatalog.kt`, `data/service/HomebrewHub.kt`, `docs/plans/7.8.md:46-148`, `docs/ROADMAP.md:164-166`.
- **Today:** `romsets.json` (schema v2) lists single URLs for Libretro, ScummVM, and Game Boy Homebrew Hub without fallback `mirrors`, and Homebrew Hub currently covers only Game Boy systems while `GamePage` lacks a consistent provider-attribution banner for every catalogue game.
- **Work:**
  1. Bump `romsets.json` to schema v3 supporting optional `"mirrors": [...]` and `"termsUrl"` / `"licenseSummary"` per catalogue entry, with backward-compatible v2 parsing.
  2. Update `RomsetCatalog` / `SourceScanService` to try configured mirrors automatically on host/HTTP failure and record which mirror succeeded in `SourceScanResults`.
  3. Expand `HomebrewHub.kt` to additional supported systems (GBC, GBA, NES, SNES, Mega Drive where Homebrew Hub API exposes them) and show the catalogue provider badge/terms link on every catalogue game page.
- **Done when:** Unit tests validate v2/v3 `romsets.json` parsing, mirror failover during scan, additional Homebrew Hub platforms, and catalogue provider attribution on `GamePage`.
- **Depends on / risks:** Verify Homebrew Hub's live API endpoints and license metadata before enabling new platforms.

#### V12-15 Opt-In Freeware MAME Catalogue with Pre-Download Terms Gate
- **Theme:** Downloads, Catalogue & Sources
- **Priority:** P2
- **Size:** M (3–4 days)
- **Evidence:** `docs/ROADMAP.md:155-171, 399`, `docs/plans/7.8.md:120-145`, `app/src/main/assets/romsets.json`.
- **Today:** Explicitly listed as "Still not built" in `docs/ROADMAP.md`: MAME's official free-to-download non-commercial ROMs (`mamedev.org/roms/`) are not offered in *Sources → More romsets* because Valkyr lacked a pre-download non-commercial terms confirmation gate.
- **Work:**
  1. Add a reusable pre-download terms acceptance gate (`TermsGateDialog` / `CatalogueTermsStore`) keyed by catalogue provider ID so non-commercial catalogues explain their terms before any download starts.
  2. Curate the verified MAME freeware ROMs list (strictly from MAME's own free-for-noncommercial-use list, never third-party ROM sites) under `romsets.json` schema v3 mapped to `arcade_mame`.
- **Done when:** Tapping Download on a MAME freeware entry shows the non-commercial terms dialog once before queueing; cancelling leaves the queue untouched; unit tests verify the curated list and gate.
- **Depends on / risks:** Approved in 12.0.0 scope (2026-12-29): only MAME's official freeware list (`mamedev.org/roms/`, non-commercial terms) behind the pre-download terms gate; never third-party ROM sites; exact URL/checksum manifest verified during implementation.

#### V12-16 RomM & Homebrew Hub Listing Validator + Configurable Scan Budget
- **Theme:** Downloads, Catalogue & Sources
- **Priority:** P1
- **Size:** M (2–4 days)
- **Evidence:** `data/service/RommScrapingService.kt`, `data/service/HomebrewHub.kt`, `data/service/SourceScanService.kt`, `docs/plans/7.6.md:31-142`, `docs/ROADMAP.md:121-122`.
- **Today:** `docs/ROADMAP.md` flags "a validator for RomM and Homebrew Hub listings" as still open from 7.6. Huge or malformed listings can consume unbounded memory/time during background scans, and `AutoScanJobService` checks battery-not-low on start without a per-run byte/time scan budget that pauses gracefully mid-scan.
- **Work:**
  1. Add `ListingValidator` (`util/`) validating RomM and Homebrew Hub API payloads (max item count, required filename/extension checks, URL sanity, corrupt/truncated JSON diagnostics surfaced in scan report).
  2. Add a configurable background `ScanBudget` (max duration / max HTTP bytes per background wake + mid-scan battery/thermal check) so massive multi-source scans resume cleanly from the next pending source rather than draining battery.
- **Done when:** Unit tests verify malformed/oversized RomM/Homebrew Hub payloads produce clear scan-report warnings without crashing and `ScanBudget` yields cleanly when budget or battery threshold trips.
- **Depends on / risks:** Ensure foreground manual "Rescan now" can override or warn clearly about budget caps.

#### V12-17 Completed Download `Open` Action & Gamepad Row Action Menu
- **Theme:** Downloads, Catalogue & Sources
- **Priority:** P1
- **Size:** S (1–2 days)
- **Evidence:** `ui/screens/download/DownloadItem.kt:308-390`, `ui/screens/download/DownloadScreen.kt:154`.
- **Today:** On a `COMPLETED` download row, pressing A or tapping the row invokes `actions.retry()` ("Download again") instead of `actions.open(context)` ("Open"), and per-row buttons (`Move up`, `Move down`, `Wait for`, `Start now`, `Retry RomM upload`, `Open`, `Delete`) sit inside a `combinedClickable` row unreachable via D-pad.
- **Work:**
  1. Switch `COMPLETED` `primaryAction` to `actions.open(context)` (falling back to navigating to `GamePage`).
  2. Add a gamepad-accessible row action sheet (triggered by `X` or menu action, mirroring `UpNextScreen.kt:398`) exposing `Open`, `Download again`, `Switch source`, `Move up/down`, `Start now`, `Retry RomM upload`, and `Delete`.
- **Done when:** Compose UI tests confirm D-pad A opens completed downloads and `X` opens the full row action dialog with all actions reachable via D-pad.
- **Depends on / risks:** Update gamepad legend on `DownloadScreen` to reflect `X` / `A` actions.

---

### Theme 5: Playing, Emulators & Frontends

#### V12-18 Expanded Emulator Save Shapes (M64Plus FZ, Flycast, Redream, Switch, Per-Core RA)
- **Theme:** Playing, Emulators & Frontends
- **Priority:** P1
- **Size:** L (1 week)
- **Evidence:** `util/EmulatorSaveFolders.kt:84-103`, `data/service/SaveSyncService.kt`, `docs/plans/7.3.md:46-95`, `docs/ROADMAP.md:69-72`.
- **Today:** `EmulatorSaveFolders` covers DraStic, melonDS, mGBA, Pizza Boy GBA/GBC, `.emu` series, DuckStation, PPSSPP, AetherSX2/NetherSX2, and Dolphin. Missing from 7.3's plan: **M64Plus FZ** (N64 SRAM/EEPROM/Flash/Mempak), **Flycast** (Dreamcast VMU `.bin`), **Redream** (`vmu*.bin`), **Switch family** (Eden/Sudachi/Yuzu/Kenjinx title-ID NAND save folders), and **per-core RetroArch** save sub-routing.
- **Work:**
  1. Define save layout descriptors and path/title-ID mappers in `EmulatorSaveFolders.kt` for M64Plus FZ, Flycast, Redream, Switch title-ID save bundles, and RetroArch per-core folder mapping.
  2. Extend `Find emulator folders` auto-discovery and `SafSaveStore` bundle packing (`SavePack`) for multi-file Switch/VMU folders with the same SHA-256 safety copy and 30-day backup guarantees.
- **Done when:** Unit tests cover save matching, bundle packing/unpacking, and conflict detection for all 5 new emulator families; 7-language labels added.
- **Depends on / risks:** Real-device path verification against actual emulator builds (`V12-40`), especially Android `Android/data` SAF restrictions on Android 11+.

#### V12-19 Emulator Screenshot Folders & Previewed Trim Cap
- **Theme:** Playing, Emulators & Frontends
- **Priority:** P2
- **Size:** M (2–4 days)
- **Evidence:** `data/service/StatePreviewService.kt:25-56`, `ui/screens/game/ScreenshotGallery.kt`, `docs/ROADMAP.md:332-333, 358`.
- **Today:** `StatePreviewService` only reads save-state sidecar `.png` files in `saveSyncStatesDir`. Emulator-native screenshot directories (RetroArch `screenshots/`, PPSSPP `SCREENSHOT/`, DuckStation/Dolphin `ScreenShots/`) are ignored, and there is no storage-size cap option that trims old screenshots with a preview.
- **Work:**
  1. Add an optional per-emulator / RetroArch `screenshots` SAF folder setting and match screenshots to games by ROM filename prefix.
  2. Merge them into `GamePage`'s gallery alongside state previews (clearly tagged as state vs screenshot) and add a *Trim screenshots by size/count* preview dialog moving removed shots or deleting only confirmed user screenshots.
- **Done when:** Unit tests verify filename matching, size-cap planning, and previewed deletion while leaving save states untouched.
- **Depends on / risks:** Ensure user-taken screenshots cannot be confused with `.state.auto.png` resume thumbs.

#### V12-20 `.m3u` Creation from Setup, Launch Recipe Report & `NewHandheld` Auto-Greening
- **Theme:** Playing, Emulators & Frontends
- **Priority:** P1
- **Size:** M (2–4 days)
- **Evidence:** `util/EmulatorSetupPlan.kt`, `data/service/GameLaunchService.kt`, `data/service/NewHandheldService.kt`, `docs/plans/7.4.md:45-118`, `docs/release-notes/v9.7.0.md`, `docs/ROADMAP.md:82-83`.
- **Today:** Three linked gaps from 7.4 and 9.7: (1) Emulator Setup lists a missing `.m3u` step without an inline "Create `.m3u` now" button; (2) the "It started and stopped again" launch report names emulator/core/version (`10.0.0`), not the exact launch recipe/extra flags used (`v10.0.0.md:20`); (3) `NewHandheld` checklist does not automatically turn console steps green from `EmulatorSetupPlan` / `GameReadinessService`.
- **Work:**
  1. Wire `LibraryToolsService.createPlaylist()` directly into the `.m3u` step of `EmulatorSetupScreen` (previewing the disc list first).
  2. Record the chosen launch recipe label (`retroarch_core`, `saf_uri`, `component_intent`, `esde_command`, etc.) in `GameLaunchService` and display it in the short-session failure card (redacted of paths).
  3. Feed `EmulatorSetupPlan` / `GameReadinessService` status into `NewHandheldScreen` so configured consoles automatically mark green.
- **Done when:** Unit tests verify `.m3u` step transition, launch recipe propagation, and `NewHandheld` state updates without manual overrides.
- **Depends on / risks:** Keep `NewHandheld` manual override ability intact when users use unlisted emulators.

#### V12-21 Archive-Direct / Streaming Launch Support & Expanded Launcher Layouts
- **Theme:** Playing, Emulators & Frontends
- **Priority:** P2
- **Size:** L (1–2 weeks)
- **Evidence:** `data/service/GameLaunchService.kt:226`, `util/EmulatorCatalog.kt`, `util/FrontendCovers.kt`, `util/TransferLayouts.kt`, `FRONTENDS.md`, `docs/ROADMAP.md:337-340`.
- **Today:** `GameLaunchService` returns `LaunchOutcome.NEEDS_EXTRACT` whenever a downloaded game is still `.zip`/`.7z`, even though RetroArch and several standalone emulators natively read `.zip`/`.7z` single-ROM archives directly. Separately, `docs/ROADMAP.md` calls for more launcher cover layouts and SD-card transfer folder templates (e.g., EmulationStation-DE variants, LaunchBox, Beacon, MinUI, CrossMix, SpruceOS).
- **Work:**
  1. Mark archive-capable emulators/cores in `EmulatorCatalog` (e.g., RetroArch cartridge cores, PPSSPP `.zip`, MAME/FBNeo `.zip`/`.7z`), verify the archive contains a compatible single ROM/set without unpacking, and pass its `content://` URI directly to the emulator (behind an opt-in switch).
  2. Add documented cover/transfer presets for LaunchBox, Beacon, MinUI, CrossMix, and SpruceOS to `FrontendCovers.kt` and `TransferLayouts.kt`, and update `FRONTENDS.md`.
- **Done when:** Unit tests cover archive-launch eligibility (refusing multi-file disc zips or non-supporting emulators) and all new launcher path mappings.
- **Depends on / risks:** Verify SAF `content://` URI read behavior with RetroArch/standalone emulators on real Android 13–15 devices (`V12-40`).

#### V12-22 Optional Dedicated Handheld Launcher Mode (`CATEGORY_HOME`)
- **Theme:** Playing, Emulators & Frontends
- **Priority:** P2
- **Size:** L (1–2 weeks)
- **Evidence:** `app/src/main/AndroidManifest.xml:107-115`, `ui/screens/home/`, `docs/ROADMAP.md:335` ("Bigger than 10.x: Valkyr as an optional launcher for single-purpose handhelds").
- **Today:** Valkyr supports `LEANBACK_LAUNCHER` and external frontends (ES-DE, iiSU, Daijishō), but cannot act as the Android Home screen itself on dedicated emulation handhelds (Retroid, Odin, Anbernic).
- **Work:**
  1. Add a disabled-by-default `<activity-alias>` in `AndroidManifest.xml` declaring `android.intent.category.HOME` + `DEFAULT`, toggled via `PackageManager.setComponentEnabledSetting` in *Settings → Look & controls*.
  2. When active as Home, suppress back-exits on the root screen, show a compact top status strip (Wi-Fi, battery %, clock, quick Android Settings shortcut), and add a "Pinned Android apps" shelf option so non-emulator utility apps remain reachable.
- **Done when:** Toggling Launcher Mode enables/disables the `HOME` alias cleanly, Back never exits the shell while in launcher mode, and status/app-drawer widgets work with D-pad only.
- **Depends on / risks:** Confirmed (2026-12-29): opt-in `<activity-alias>` inside Valkyr. Must never lock the user out of Android Settings or normal launcher switching; test thoroughly on the AYN Odin 3 and AYN Thor (`V12-40`).

---

### Theme 6: Cloud, Multi-Device Sync & Co-op

#### V12-23 Multi-Cloud Target List (`N` Clouds Beyond Primary + Mirror)
- **Theme:** Cloud, Multi-Device Sync & Co-op
- **Priority:** P1
- **Size:** XL (2–3 weeks)
- **Evidence:** `data/service/CloudConnection.kt`, `data/service/CloudMirrorService.kt`, `data/local/CloudSettings.kt`, `data/local/CloudMirrorSettings.kt`, `ui/screens/cloud/CloudMirrorSection.kt`, `docs/plans/7.5.md`, `docs/ROADMAP.md:97-98, 399`.
- **Today:** Cloud config is split between `CloudSettings` (1st target) and `CloudMirrorSettings` (2nd target), capping users at 2 clouds and duplicating connection/credential plumbing.
- **Work:**
  1. Introduce `CloudTargetsStore` managing an ordered list of `N` named `CloudTarget`s (`id`, `label`, `serverUrl`, `authType`, `role [BACKUPS | SYNC | BOTH]`, `enabled`, `trustFingerprint`), keeping all secrets in the Keystore-protected secret store (`V12-01`) and preserving automatic migration from existing primary + mirror configs.
  2. Refactor `CloudBackupService`, `DeviceSyncService`, `SharedWishlistService`, and `CloudStatusService` to iterate over `targets` with per-target sync base cursors (`syncBase_<targetId>`).
  3. Update `CloudScreen` / `CloudBackupScreen` to add, reorder, test, and delete targets (with `ConfirmDialog`) uniformly.
- **Done when:** Migration preserves existing 1st + 2nd clouds identically; unit tests with 3 in-memory `FakeDavStore`s verify backup fan-out, per-target sync cursors, and partial-failure isolation.
- **Depends on / risks:** Builds directly on `V12-01` secret store; touches backup/sync state formats, so test `11.3.0 -> 12.0.0` upgrade carefully.

#### V12-24 SMB Kerberos / SPNEGO & Required SMB3 Encryption Option
- **Theme:** Cloud, Multi-Device Sync & Co-op
- **Priority:** P2
- **Size:** L (1–2 weeks)
- **Evidence:** `data/service/SmbFs.kt:50-66`, `docs/release-notes/v10.5.0.md:15`, `docs/release-notes/v11.0.0.md:15`, `docs/ROADMAP.md:399`.
- **Today:** `SmbFs` only registers `NtlmAuthenticator.Factory()`, does not support Kerberos/SPNEGO, DFS referrals, or enforcing SMB 3.x transport encryption (`withEncryptData(true)`).
- **Work:**
  1. Add a per-target "Require SMB3 encryption" toggle in SMB cloud settings wired to `SmbConfig.builder().withEncryptData(true).withSigningRequired(true)`.
  2. Evaluate `smbj` GSS/SPNEGO + Android Kerberos/realm ticket feasibility (or document exact Android API/library constraints if JVM JGSS isn't viable on Android without heavy native deps), and enable DFS resolution where supported by `smbj`.
- **Done when:** SMB3 encrypted-only test server passes read/write/rename tests and Kerberos support (or clear scoped fallback) is verified in CI + `V12-40`.
- **Scope (2026-12-29):** Both the required SMB3 encryption toggle and the Kerberos/SPNEGO effort are in 12.0.0. If Android makes Kerberos/SPNEGO infeasible, ship the SMB3-encrypted NTLM/guest path in 12.0.0 and state the exact platform constraint honestly in the release notes.
- **Depends on / risks:** Android lacks desktop JDK `javax.security.auth.kerberos` / `krb5.conf` out of the box; verify `smbj` SPNEGO compatibility on Android ART early in Phase 3 before committing binary weight.

#### V12-25 Library Lists Conflict Screen & Syncthing Memory-Card Scheduler
- **Theme:** Cloud, Multi-Device Sync & Co-op
- **Priority:** P1
- **Size:** L (1 week)
- **Evidence:** `data/service/DeviceSyncService.kt`, `data/service/SyncthingFolderService.kt`, `data/service/SaveSyncScheduler.kt`, `ui/screens/cloud/`, `docs/plans/7.3.md`, `docs/plans/8.0.md:34-116`, `docs/ROADMAP.md:71, 216-217`.
- **Today:** Progress/ratings/notes have a three-way conflict UI (`Settings → Cloud → Sync conflicts`), whereas favourites, wishlist, and collections merge as a union with only a generic "held back" threshold prompt. Meanwhile, Syncthing folder mode (`SyncthingFolderService`) lacks memory-card bundle mirroring and its own periodic background schedule.
- **Work:**
  1. Track per-item removals/additions on favourites, wishlist, and collections against the common base and surface a unified `SyncConflictsScreen` card allowing *Keep on this device*, *Keep from cloud*, or *Merge both* per item/batch.
  2. Extend `SyncthingFolderService` to mirror DuckStation/NetherSX2/Dolphin memory-card folders safely (with SHA-256 pre-backup) and add a configurable `SyncthingSyncJobService` schedule independent of RomM save sync.
- **Done when:** Unit tests verify 3-way list conflict detection & resolution without silent data loss, and Syncthing folder-mode tests cover memory-card sync + rollback.
- **Depends on / risks:** Coordinates with `V12-23` multi-target cursors.

#### V12-26 Optional Profile PIN Sync & Multi-Cloud `DeviceSyncService` Hardening
- **Theme:** Cloud, Multi-Device Sync & Co-op
- **Priority:** P2
- **Size:** M (2–4 days)
- **Evidence:** `data/service/ProfileService.kt:69`, `data/service/DeviceSyncService.kt:238`, `util/ProfileSync.kt`, `docs/ROADMAP.md:399`.
- **Today:** `ProfileService` & `DeviceSyncService` explicitly leave the parent/child restriction PIN out of synced profile documents (`"The PIN and the active profile never travel."`), forcing parents setting up a second handheld to re-enter and maintain the child-profile PIN manually.
- **Work:**
  1. Add an opt-in switch *Sync profile PIN hash* (off by default, requires PBKDF2-HMAC-SHA256 `V12-01` hash and encrypted/authenticated cloud transport or backup passphrase).
  2. Propagate only the salted PBKDF2 hash (never plaintext) with newest-timestamp conflict resolution and explicit UI warning on the child handheld.
- **Done when:** Unit tests verify legacy SHA-256 PINs are refused for sync until upgraded to PBKDF2, and syncing updates the PIN on a secondary device without exposing plaintext.
- **Depends on / risks:** Depends on `V12-01` (PBKDF2 PIN upgrade).

#### V12-27 Couch Co-op / Local Wi-Fi Netplay Pre-Flight & ROM Hash Check
- **Theme:** Cloud, Multi-Device Sync & Co-op
- **Priority:** P2
- **Size:** L (1–2 weeks)
- **Evidence:** `docs/ROADMAP.md:328-335` ("Couch co-op without accounts: two handhelds on one Wi-Fi, same core and a hash check before the session... No relay, no account").
- **Today:** Zero netplay/co-op support exists in `data/service/` or `util/`. Players wanting local Wi-Fi multiplayer in RetroArch have to manually compare ROM hashes, core versions, and local IP addresses.
- **Work:**
  1. Build a lightweight `NetplayPreflightService` using NSD (`NsdManager` mDNS on LAN, opt-in only while the Co-op screen is open, using the existing `Fingerprints` service) to broadcast/compare `(consoleId, gameTitle, SHA-1/CRC32, emulator/RetroArch core)` with a peer Valkyr handheld on the same Wi-Fi — no accounts, no relay, no ROM file transfer.
  2. Show a clear green/red readiness check (IP, port, matching ROM dump, matching RetroArch core) and launch RetroArch with netplay host/client parameters or copy the LAN address cleanly.
- **Done when:** Unit tests verify mDNS payload serialization, hash/core mismatch detection, and local-network-only constraints; device check on two handhelds in `V12-40`.
- **Depends on / risks:** Verify RetroArch Android intent extras for netplay host/client on real RetroArch builds (`V12-40`); keep zero background listening when the Co-op dialog is closed.

---

### Theme 7: Library Health & Scale (100k+ Games)

#### V12-28 Eliminate Startup Full-Table Scans & 100k-Game Query Bottlenecks
- **Theme:** Library Health & Scale (100k+ Games)
- **Priority:** P0
- **Size:** L (1 week)
- **Evidence:** `DogmatixApplication.kt:199`, `data/local/entity/DownloadableFileEntity.kt:26`, `data/local/dao/DownloadableFileDao.kt:57-73, 144, 155, 232-245`, `data/local/queries/LibraryQueryBuilder.kt:157-194`, `data/repository/WishlistRepository.kt:138-177`.
- **Today:** On every startup, `backfillSearchKeys()` (`WHERE searchKey = ''`) and `backfillSearchWordsPage()` (`WHERE searchWords = '' AND searchKey <> ''`) run unindexed full-table scans on `downloadable_files` (and rows whose normalized key is legitimately `""` re-scan on every launch!). `countMatching`/`filesMatching` use leading-wildcard `LIKE '%...%'`; `planIdentityRows` lacks a `(consoleId, id)` index; `LibraryQueryBuilder` uses `LIMIT/OFFSET`; `WishlistRepository` executes N+1 queries (calling `countMatching` twice per item in `checkAndNotify()` and `tagsOf()` per file in `autoDownload()`).
- **Work:**
  1. Add Room indices (`DogmatixDatabase` migration): `searchKey`, `(searchWords, searchKey)`, `(consoleId, id)` on `downloadable_files`; `source` on `game_metadata`.
  2. Persist a DataStore/DB flag or sentinel so startup backfill skips immediately when schema migration/backfill already completed (and never loops on empty normalized names).
  3. Route `WishlistRepository` matching through FTS4 / batch `tagsOfFiles(...)`, deduplicate `matches(it)` inside `checkAndNotify()`, and debounce `indexedSources()` invalidation in `CollectionsScreen`.
  4. Replace deep `OFFSET` paging in `LibraryQueryBuilder` with keyset cursor paging (`(sortCol, id) > (?, ?)`) when scrolling past page 1.
- **Done when:** Unit/benchmark tests on a synthetic 100k-row SQLite DB show startup backfill = 0 queries after initial completion, search < 150 ms, and `EXPLAIN QUERY PLAN` confirms index/FTS usage with zero full-table scans on hot paths.
- **Depends on / risks:** Test `LibraryQueryBuilder` keyset cursor sorting across all sort modes (`NAME_ASC`, `NAME_DESC`, `SIZE_ASC`, `SIZE_DESC`, `NEWEST`).

#### V12-29 Health Accessibility Status Line & Internet Archive Provider Terms Clarity
- **Theme:** Library Health & Scale (100k+ Games)
- **Priority:** P1
- **Size:** S (1 day)
- **Evidence:** `data/service/HealthService.kt`, `ui/screens/tools/HealthScreen.kt`, `data/service/ManualService.kt`, `docs/plans/9.0.md:4-7`, `docs/plans/9.2.md:46-54`.
- **Today:** Two small items explicitly recorded as missed in `9.0` and `9.2` plan headers: `HealthService` omits an accessibility readiness line (TalkBack, text scale, reduced motion, colour-blind palette status), and Internet Archive manual/source attribution does not distinguish IA's hosting terms from provider-origin terms.
- **Work:**
  1. Add an Accessibility status section/line to `HealthService` & `HealthScreen` summarizing active TalkBack/a11y services, font scale, bold focus ring, colour-blind palette, and reduced motion (clickable to *Settings → Look & controls*).
  2. Display clear Internet Archive attribution & hosting-terms distinction in `ManualsSection` and `SourceHealth` views.
- **Done when:** `HealthService` unit test asserts accessibility state reporting, and 7-language strings pass parity.
- **Depends on / risks:** Read-only check; never tracks or logs user accessibility settings externally.

#### V12-30 Streaming `SourceDiff`, `TrashService` Lock Fix & `SaveSyncService` Index Recovery
- **Theme:** Library Health & Scale (100k+ Games)
- **Priority:** P1
- **Size:** M (2–4 days)
- **Evidence:** `data/local/dao/DownloadableFileDao.kt:205-222`, `data/service/TrashService.kt:38, 88-89, 120-137`, `data/service/SaveSyncService.kt:303, 975-994, 1098`.
- **Today:** `DownloadableFileDao.replaceSource` loads all rows and tags of an entire source into Kotlin memory at once (heavy on 50k–100k ROM sets). `TrashService.restore()` calls `makeRoomForPrevious()` before acquiring `gate.lock`. `SaveSyncService.loadRecords()` silently drops corrupt JSON to `emptyMap()` without warning/recovery backup, and `localSafetyCopies()` fails above 5,000 files while `allSafetyCopies()` silently truncates at 20,001.
- **Work:**
  1. Paginate `rowsOfSource` / `tagRowsOfSource` in `SourceDiff` (e.g., 2,000-row chunks ordered by `fileName`) to bound heap on 100k-row scrapes.
  2. Move `TrashService.makeRoomForPrevious()` inside `gate.lock.withLock` (re-entrant-safe decomposition so `restore()` holds the lock continuously).
  3. On `SaveSyncService.loadRecords()` parse error, rename the corrupt file to `.corrupt.bak`, surface a non-fatal sync warning (instead of silent amnesia), and unify safety-copy enumeration limits cleanly.
- **Done when:** Unit tests cover chunked `SourceDiff` equivalence, continuous `TrashService` locking, and corrupt sync-record recovery.
- **Depends on / risks:** Avoid deadlocks by keeping inner helper methods lock-free (`moveLocked`).

---

### Theme 8: UI/UX, Gamepad, TV & Accessibility

#### V12-31 Fix `HandheldLabScreen` Focus Trap, `StatGrid` Focus, Raw Switches & Touch Targets
- **Theme:** UI/UX, Gamepad, TV & Accessibility
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `ui/screens/tools/HandheldLabScreen.kt:142-151, 405-417, 448-478`, `ui/screens/sources/SourcesTrackerScreen.kt:71, 114-122`, `ui/screens/game/CheatsSection.kt:131,146`, `ui/screens/tools/RecoveryScreen.kt:295`, `PerfCheckScreen.kt:182,191`, `ReportProblemScreen.kt:169`, `ui/screens/sources/components/ConsoleCard.kt:318-322, 438-439`.
- **Today:** `ControllerTest` in `HandheldLabScreen` attaches `PadView` which steals focus and consumes every key except `KEYCODE_BACK`, trapping D-pad users from reaching "Measure drift" and "Done". `SpeakerRow` adds an empty focus stop. `SourcesTrackerScreen` attaches `firstFocus` to `StatGrid` without `focusable = true`, so initial focus fails silently. Four screens render raw Material3 `Switch` without `ThemedSwitch`/focus rings. `ConsoleCard` uses 36dp/40dp icon buttons (< 48dp accessibility minimum).
- **Work:**
  1. Refactor `HandheldLabScreen` `ControllerTest` so "Measure drift" and "Done" remain reachable (e.g., toggle "Test pad inputs" capture mode with `SELECT`/`BACK` or route long-press `START`/`B` cleanly while allowing focus exit to the action bar).
  2. Remove empty `onClick = {}` on `SpeakerRow`; pass `focusable = true` to `SourcesTrackerScreen` `StatGrid`.
  3. Replace raw `Switch` usages in `CheatsSection`, `RecoveryScreen`, `PerfCheckScreen`, and `ReportProblemScreen` with `ThemedSwitch` + `focusRing`.
  4. Increase `ConsoleCard` `ActionButton` minimum touch size to `48.dp`.
- **Done when:** Compose UI tests verify D-pad traversal reaches "Measure drift" & "Done" in `ControllerTest`, `SourcesTrackerScreen` focuses `firstFocus` on launch, and all switches show `focusRing`.
- **Depends on / risks:** Test `PadView` key capture on real controller hardware in `V12-40`.

#### V12-32 400dp Landscape & 200% Font-Scale Sweep, `LocalWindowInfo` & `SecondScreen` Text Scaling
- **Theme:** UI/UX, Gamepad, TV & Accessibility
- **Priority:** P0
- **Size:** L (1 week)
- **Evidence:** `HandheldLabScreen.kt:452,471,507`, `ui/components/Kit.kt:299,336`, `ui/components/CoverCard.kt:129-179`, `ui/screens/onboarding/OnboardingScreen.kt:200-264`, `ui/screens/game/GamePage.kt:600-635`, `GameHeader.kt:108`, `ui/secondscreen/SecondScreen.kt:290`, `ui/shortcut/CreateShortcutActivity.kt:118`, `Shelves.kt:358`, `ContactScreen.kt:98`, `ConsoleCard.kt:112`, `SettingsKit.kt:132`, `TvLayout.kt:42-67`, `docs/plans/7.2.md:18-45`.
- **Today:** Nine places read `LocalConfiguration.current.screenWidthDp/HeightDp` (`ConfigurationScreenWidthHeight` lint). `SecondScreen` and `CreateShortcutActivity` ignore `AppSettings.textSizePercent`. At 400dp landscape or 200% font scale: `ControllerTest` overflows vertically/horizontally (`TriggerBar` fixed `18.dp`); `StatTile` and `PrimaryButton` clip `maxLines = 1`; `CoverCard` squeezes metadata chips in a non-wrapping `Row`; `OnboardingScreen` buttons don't wrap into `FlowRow`; `GamePage` leaves minimal scroll space above `GameActionBar`.
- **Work:**
  1. Migrate all 9 `LocalConfiguration.screenWidthDp/HeightDp` checks to `LocalWindowInfo.current.containerSize` / `BoxWithConstraints`.
  2. Apply `TextSize.factor(textSize)` to `LocalDensity` in `SecondScreen.kt` and `CreateShortcutActivity.kt` (matching `MainActivity.kt:332`).
  3. Make `ControllerTest` scrollable (`verticalScroll`) with responsive `TriggerBar` height (`minHeight = 18.dp`), convert `OnboardingScreen` button rows to `FlowRow`, allow `PrimaryButton` / `StatTile` safe ellipsis/wrapping, make `CoverCard` metadata wrap cleanly, and compact `GameHeader` `coverHeight` when height ≤ 480dp.
  4. Complete the 400dp-landscape + 200%-font sweep across all 15 screen groups (`docs/plans/7.2.md #1`) and empty-state audit (`7.2.md #2`).
- **Done when:** `ConfigurationScreenWidthHeight` lint = 0, Compose layout tests pass at `400x640dp` / `640x400dp` with `fontScale = 2.0f` without clipping or overlapping text.
- **Depends on / risks:** Visual verification on a real 4:3 / 16:9 handheld screen (`V12-40`).

#### V12-33 Fix `SingleLineTags` RTL Overflow, Missing `contentDescription`s & Optional RTL Locales
- **Theme:** UI/UX, Gamepad, TV & Accessibility
- **Priority:** P1
- **Size:** M (3–4 days)
- **Evidence:** `ui/components/TagChip.kt:169-213`, `ui/components/Stepper.kt:75-86`, `ui/screens/settings/SettingsParts.kt:402-411`, `ui/screens/home/HomeParts.kt:703`, `ui/components/Kit.kt:156`, `HandheldLabScreen.kt:232,241,364`, `ManualReaderDialog.kt:89,185`, `HealthScreen.kt:435`, `SecondScreen.kt:618`, `SecondScreenHub.kt:191`, `docs/ROADMAP.md:327`.
- **Today:** `SingleLineTags` places chips via `placeRelative()` (RTL-aware) but positions the `"+N"` overflow chip using raw LTR `moreX` coordinates, overlapping chips in RTL. `Stepper` buttons, `AccentSwatch`, and `FilterRail` filter icon lack `contentDescription`/semantics. Ten+ hardcoded `Color(0x...)` literals bypass `DogmatixTokens` / `MaterialTheme.colorScheme`. RTL languages (e.g. Arabic/Hebrew) are deferred until full RTL layout + reviewers exist.
- **Work:**
  1. Fix `SingleLineTags` to mirror `moreX` when `layoutDirection == LayoutDirection.Rtl`.
  2. Add localized `contentDescription` / `semantics(role = Role.Button)` to `Stepper`, `AccentSwatch`, `FilterRail`, and `ContinueWidget` / `DogmatixWidget` elements (`V12-34`).
  3. Extract hardcoded warning amber/scrim colors into `DogmatixTokens` (warning color, scrim alpha) so high-contrast / AMOLED / colour-blind palettes theme consistently.
  4. Audit all custom `Layout`s for `LayoutDirection.Rtl` readiness so RTL locales can be added cleanly once native reviewers volunteer.
- **Done when:** RTL Compose test confirms `SingleLineTags` `+N` never overlaps chips; TalkBack / semantics tests pass on `Stepper`, `AccentSwatch`, and `FilterRail`.
- **Depends on / risks:** Adding actual RTL translation XMLs remains gated on native reviewers (`docs/ROADMAP.md:327`).

#### V12-34 Interactive `ContinueWidget`, Second-Screen Quick Launch & Onboarding Restore/RomM
- **Theme:** UI/UX, Gamepad, TV & Accessibility
- **Priority:** P1
- **Size:** M (3–4 days)
- **Evidence:** `widget/ContinueWidget.kt`, `widget/WidgetUpdater.kt`, `ui/secondscreen/SecondScreenHub.kt`, `ui/screens/onboarding/OnboardingScreen.kt`.
- **Today:** Tapping a game in `ContinueWidget` opens a filtered library link instead of launching/opening the game directly; `SecondScreenHub` `ContinueCard` is a read-only peek; `OnboardingScreen` covers ROM folder + Sources JSON + ES-DE, but doesn't offer a one-tap *Restore backup* or *Pair RomM* entry point.
- **Work:**
  1. Add direct game launch (`GameShortcutActivity` or `GamePage` deep link) to `ContinueWidget` rows and interactive Pause/Resume quick actions to `WidgetUpdater` (also fixing `widget_dogmatix.xml` `SmallSp`/`UseCompoundDrawables`/`ContentDescription` lint).
  2. Add a quick-launch/open action on `SecondScreenHub` `ContinueCard`.
  3. Add an optional *Restore backup / Connect RomM* shortcut card inside `OnboardingScreen` (complementing `NewDeviceFlow` and `NewHandheld`).
- **Done when:** Widget tests verify deep-link/launch intents and 0 lint warnings on `widget_*.xml`; onboarding tests verify restore shortcut visibility & skip behavior.
- **Depends on / risks:** Respect profile locks when launching directly from home-screen widgets.

---

### Theme 9: Performance & Profiling

#### V12-35 Fix `baseline-prof.txt`, Tune Startup/Scroll & Record Hardware Baseline Profile
- **Theme:** Performance & Profiling
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `app/src/main/baseline-prof.txt:90`, `data/model/TagCategory.kt:21`, `util/TagClassifier.kt:10`, `tools/benchmark/macrobenchmark/`, `docs/PROFILING.md`.
- **Today:** `baseline-prof.txt:90` points to non-existent `com/tufein/valkyr/util/TagCategorizer` (`TagCategorizer` lives in `data/model/TagCategory.kt:21`), omits `util/TagClassifier`, and the entire file is hand-guessed rather than recorded on physical hardware (`tools/benchmark/` has never been built or run).
- **Work:**
  1. Fix `baseline-prof.txt:90` (`util/TagClassifier` + keep `data/model/TagCategorizer` covered) and add missing startup/scroll ViewModel/Compose rules.
  2. Verify `tools/benchmark/` compiles cleanly against AGP `9.1.0` / Kotlin `2.3.20` and extend `BaselineProfileGenerator.kt` to cover `Home`, `Search`, `GamePage`, `Downloads`, and `Settings`.
  3. Record a real baseline profile on a physical handheld (Android 13+) using `<profileable android:shell="true" />`, merge generated rules into `app/src/main/baseline-prof.txt`, and verify `StartupBenchmark` + `ScrollBenchmark` improvement.
- **Done when:** Every class in `baseline-prof.txt` resolves to a real class in `app/src/main`, `tools/benchmark` runs green on hardware, and startup/scroll trace deltas are recorded.
- **Depends on / risks:** Requires physical Android 13+ handheld connected via `adb` (`V12-40`).

#### V12-36 100k-Game Cover-Grid & 200%-Font Benchmark Published in `docs/PROFILING.md`
- **Theme:** Performance & Profiling
- **Priority:** P1
- **Size:** M (2–4 days)
- **Evidence:** `util/PerfCheck.kt`, `data/service/PerfCheckService.kt`, `docs/PROFILING.md`, `docs/plans/7.6.md:124-125`, `docs/plans/9.0.md:4-7`, `docs/ROADMAP.md:122-123`.
- **Today:** `docs/ROADMAP.md` & `docs/plans/7.6.md` leave the real 100k-game cover-grid `SCROLL_GRID` measurement open, and `docs/plans/9.0.md` notes the 200% large-text cover-grid frame-time check missed 9.0.0.
- **Work:**
  1. Add a real cover-grid scroll mode (with Coil image decodes and 200% text scaling) to `PerfCheckService` / `ScrollBenchmark` alongside the synthetic row scroll.
  2. Run the benchmark on a physical mid-range handheld with a 100,000-entry synthetic library and publish exact cold/warm query, cover decode, and p50/p90/p99 frame times into `docs/PROFILING.md`.
- **Done when:** `docs/PROFILING.md` documents measured 100k-game and 200%-font numbers from a real device, meeting Fast/Fine budgets (`< 150 ms` search, `< 15%` janky frames).
- **Depends on / risks:** Depends on `V12-28` (index fixes) and `V12-35` (physical device benchmark harness).

---

### Theme 10: Testing & Real-Device Verification

#### V12-37 Unit Tests for Destructive Services & All Untested `7.0`–`11.3` Services/ViewModels
- **Theme:** Testing & Verification
- **Priority:** P0
- **Size:** L (1–2 weeks)
- **Evidence:** `app/src/test/`, `docs/plans/7.2.md:63-80`, and coverage matrix in [ROADMAP-12.0-AUDIT.md §3](ROADMAP-12.0-AUDIT.md#3-test-coverage-matrix-appsrcmain-vs-test--androidtest) (353/802 `src/main` files have 0 direct test refs).
- **Today:** While pure `util/` classes have 280 test files, critical services and ViewModels have **0** direct tests: `TrashService`, `RecoveryHubService`, `ActionUndoService` (explicitly demanded in `docs/plans/7.2.md #3`), `SftpFs` & `SmbFs` (live-only via `Assume.assumeTrue`), `PlayReminderService`, `FingerprintService`, `CloudMirrorService`, `UpdateInstaller`, `DownloadForegroundService`, `SourcesTrackerViewModel`, `TorrentTrackersViewModel`, and `HandheldLabScreen`.
- **Work:**
  1. Add unit/Robolectric or fake-SAF unit tests for `TrashService`, `RecoveryHubService`, and `ActionUndoService` covering rollback, corrupt journal refusal, empty-trash cleanup, and recovery restore.
  2. Add unit tests with local mock/in-memory servers (or mock `ChannelSftp`/`DiskShare` adapters) so `SftpFs` and `SmbFs` error mapping, key auth, and atomic temp-rename run in CI without `Assume.assumeTrue`.
  3. Add ViewModel/service tests for `PlayReminderService`, `FingerprintService`, `CloudMirrorService`, `UpdateInstaller.preflight()`, `SourcesTrackerViewModel`, `TorrentTrackersViewModel`, and `HomeViewModel` Power Search wiring.
- **Done when:** All destructive services (`TrashService`, `RecoveryHubService`, `ActionUndoService`) and every `7.0`–`11.3` service/VM has automated CI test coverage passing `./gradlew testDebugUnitTest`.
- **Depends on / risks:** Keep `SftpLiveTest` / `SmbLiveTest` / `RommSaveSyncLiveTest` as optional live integration tests alongside CI-safe unit tests.

#### V12-38 Enable Room `exportSchema = true` & Full `1→N` Migration Test Suite
- **Theme:** Testing & Verification
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `data/local/DogmatixDatabase.kt:37`, `app/build.gradle.kts`, `app/src/androidTest/`, `SECURITY.md:33`.
- **Today:** `exportSchema = false` prevents machine-checked Room schema diffs (`SECURITY.md:33` notes this gap). Migrations `1→2` through `12→13` have **0** tests, and `16→17` / `17→18` lack dedicated instrumented row-preservation tests.
- **Work:**
  1. Set `exportSchema = true` in `DogmatixDatabase.kt`, configure KSP `room.schemaLocation` in `app/build.gradle.kts` (`app/schemas/`), and commit generated schema JSONs for v18 + v19+.
  2. Add `androidx.room:room-testing` (`androidTestImplementation`) and write `DatabaseMigrationAllRegressionTest` using `MigrationTestHelper` exercising `1→2` through `18→19+` with sample rows (verifying `download_history` composite PK migration `V12-06` and `series` column `V12-10`).
- **Done when:** `app/schemas/` is tracked, `MigrationTestHelper` validates every step `1→latest` in CI `connectedDebugAndroidTest`, and `SECURITY.md` is updated.
- **Depends on / risks:** Reconstructing schema 1–17 JSONs accurately (or exporting v18 baseline first and testing `18→19+` with `MigrationTestHelper` + raw SQLite `1→18` step test).

#### V12-39 `MainActivity` Compose E2E Suite & `test_release_policy.py` Multi-Digit Tests
- **Theme:** Testing & Verification
- **Priority:** P0
- **Size:** L (1 week)
- **Evidence:** `app/src/androidTest/`, `tools/test_release_policy.py`, `app/src/debug/AndroidManifest.xml`.
- **Today:** All 16 Compose UI tests in `androidTest` test isolated composables with `createComposeRule()`. Zero tests launch `MainActivity` or walk end-to-end through Onboarding → Library → Search → GamePage → Downloads → Tools → Settings. Additionally, `tools/test_release_policy.py` only tests up to `v3.2.0`, lacking explicit cases for 2-digit majors (`v10+`, `v11.3.0 -> v12.0.0`).
- **Work:**
  1. Add `MainActivityE2ETest` using `createAndroidComposeRule<MainActivity>()` + `TestStorageProvider` covering: onboarding skip/complete, browsing & Power Search filtering, opening `GamePage`, queueing a mock HTTP download, opening `HandheldLab`, and navigating Settings/Tools with D-pad `KeyEvent`s.
  2. Add unit tests to `tools/test_release_policy.py` covering `v9.7.0 -> v10.0.0`, `v11.3.0 -> v12.0.0` (accepted), `v11.3.0 -> v13.0.0` (rejected), and `versionCode` regression checks.
- **Done when:** `MainActivityE2ETest` runs green on API 35 emulator in CI and `test_release_policy.py` passes all 12+ tests.
- **Depends on / risks:** Keep UI synchronization deterministic with Compose idling resources (`IdlingResource` / `waitUntil`).

#### V12-40 Real Handheld Soak, Two-Device Sync & Real NAS/Samba/OpenSSH/Windows Matrix
- **Theme:** Testing & Verification
- **Priority:** P0
- **Size:** L (1–2 weeks)
- **Evidence:** `docs/ROADMAP.md:36-47, 250-322`, `docs/release-notes/v10.0.0.md`–`v11.3.0.md`, `docs/plans/7.2.md`–`9.2.md`.
- **Today:** Releases `10.0.0` through `11.3.0` shipped on CI alone without the project's required "two real devices (phone + handheld), landscape, D-pad, and multi-day soak" check, leaving real OpenSSH, Windows SMB, Samba/Synology NAS, two-handheld Device Sync, RetroArch/emulator live launches, ScreenScraper login, and TalkBack walkthroughs unverified on hardware.
- **Work:**
  1. Execute a structured hardware & server test matrix (`docs/ROADMAP-12.0-CHECKLIST.md` or appendix) across:
     - **Devices:** **AYN Odin 3** and **AYN Thor** (both physical handhelds; landscape + D-pad; exercise AYN Thor's dual-screen/second-screen hub and the Odin 3's controls), plus an Android phone/TV emulator where needed for portrait/touch, 200% font-scale and TV-mode checks.
     - **Cloud servers:** Real OpenSSH (`rsa`, `ecdsa`, `ed25519` w/ & w/o passphrase), real Samba/Synology NAS & Windows SMB share (NTLM, guest, SMB3 encryption), real WebDAV (Nextcloud), real S3 (MinIO/R2), and 2-device multi-cloud sync soak.
     - **Emulators & Providers:** Live RomM 5 save sync, RetroArch `.cht` + `.lpl` + state gallery + test launch, DuckStation/PPSSPP/Dolphin/M64Plus FZ/Switch saves, ScreenScraper live login & Internet Archive manual download.
  2. Fix any device/driver/OEM SAF bugs discovered during the soak before tagging `v12.0.0`.
- **Done when:** Every matrix row is signed off with device model, Android version, and observed pass/fail notes prior to `v12.0.0` tag.
- **Depends on / risks:** Requires the AYN Odin 3, AYN Thor and the NAS/LAN test servers; cannot be automated on GitHub CI.

---

### Theme 11: Build, Cleanup, Release & Documentation

#### V12-41 Codebase, Resource & `lint-baseline.xml` Cleanup (860 → <100 Issues)
- **Theme:** Build, Cleanup, Release & Documentation
- **Priority:** P0
- **Size:** M (3–4 days)
- **Evidence:** `app/lint-baseline.xml` (9,460 lines, 860 issues), `di/DataStoreModule.kt:12-22`, `data/local/dao/DownloadableFileDao.kt:95,125`, `data/local/VersionPreferenceSettings.kt:40-41`, `util/{CollectionExport,DatParser,FrontendMetadata,ListImport,SetChecker,WebDavXml}.kt`, `res/values-{fr,pt}/strings_v6_health.xml:115`, `res/values-{fr,pt}/strings_v7_space.xml:62`, `res/values/strings_v75_source.xml:4,5`, `app/src/test/.../ExampleUnitTest.kt`, `app/src/androidTest/.../ExampleInstrumentedTest.kt`, `app/build.gradle.kts:157`.
- **Today:** `lint-baseline.xml` holds 860 issues, including 9 already-resolved stale entries (`NewApi` x2, `Untranslatable` x2, `VectorPath` x2, `UnusedResources` x3, plus `brand_illustration` `VectorRaster` & `DownloadForegroundService` `MissingPermission`), 9 raw `U+FEFF` UTF-8 BOMs in Kotlin literals, 4 `ImpliedQuantity` issues in `fr`/`pt`, 81 unused resources, 2 real typos, `UseKtx` x20, `AutoboxingStateCreation` x3, `ModifierParameter` x7, `ObsoleteSdkInt` (`mipmap-anydpi-v26`), `StartActivityAndCollapseDeprecated` (`QueueTileService.kt:98`), `ReportShortcutUsage` (`AppShortcutService.kt:62`), `tv_banner.xml` `VectorRaster`, dead `DataStoreModule` (`"settings_preferences"`), unused `DownloadableFileDao.insertFilesWithTags` & `seenIn`, unused `VersionPreferenceSettings.Keys`, boilerplate `ExampleUnitTest`/`ExampleInstrumentedTest`, and unused `espresso-core` dependency.
- **Work:**
  1. Delete dead code & boilerplate (`DataStoreModule.kt`, `insertFilesWithTags`, `seenIn`, `VersionPreferenceSettings.Keys`, `ExampleUnitTest.kt`, `ExampleInstrumentedTest.kt`, `espresso-core`).
  2. Replace raw `U+FEFF` characters with `\uFEFF` in all 6 `util/` files (and 7 test files).
  3. Fix `ImpliedQuantity` in `values-fr` / `values-pt`, fix `"ok"→"OK"` in `strings_v75_source.xml` (all 7 locales), delete the 81 unused resources (`colors.xml` template, `ic_rating.xml`, dead strings), remove `-v26` from `mipmap-anydpi-v26`, convert `tv_banner.xml` to raster/smaller vector, fix `UseKtx`, `AutoboxingStateCreation`, `ModifierParameter`, `QueueTileService` PendingIntent, and `AppShortcutService.reportShortcutUsed()`.
  4. Regenerate `app/lint-baseline.xml` cleanly (target: `< 100` intentional/suppressed items, `0` stale items) and enable strict `MissingTranslation` / `ExtraTranslation` parity checks if desirable alongside `StringResourceParityTest`.
- **Done when:** `./gradlew lintDebug` passes with regenerated `<100`-issue baseline, `StringResourceParityTest` passes, and zero dead modules remain.
- **Depends on / risks:** Deleting unused strings must touch all 7 `values*` folders in lockstep (`StringResourceParityTest`).

#### V12-42 Explicit `okhttp3` Dep, Kotlin Plugin Alignment & Safe Legacy `dogmatix` Cleanup
- **Theme:** Build, Cleanup, Release & Documentation
- **Priority:** P1
- **Size:** M (2–4 days)
- **Evidence:** `gradle/libs.versions.toml`, `app/build.gradle.kts`, `settings.gradle.kts:12,29`, `.github/workflows/test.yml:1-2`, `DogmatixDatabase.kt`, `DogmatixApplication.kt`, `ui/theme/Theme.kt`, `widget/WidgetUpdater.kt`.
- **Today:** `okhttp3` is imported directly across 7+ `src/main` files via Coil's transitive dependency without being declared in `libs.versions.toml` (`docs/plans/7.5.md:39`). `settings.gradle.kts:12` pins `kotlin("jvm") version "2.2.0"` while `libs.versions.toml:5` uses `2.3.20`. `settings.gradle.kts:29` still calls `rootProject.name = "dogmatix"`, and internal Kotlin classes (`DogmatixTheme`, `DogmatixTokens`, `LocalDogmatixTokens`) carry the pre-4.0 name alongside compatibility identifiers (`DogmatixApplication`, `DogmatixDatabase`, `"dogmatix_db"`, `DogmatixWidget`, `dogmatix://`, `.dogmatix-trash`, `.dgmtx`, `DGXB1`, `<!-- dogmatix-release: ... -->`).
- **Work:**
  1. Declare `okhttp` explicitly in `gradle/libs.versions.toml` and `app/build.gradle.kts`; update `settings.gradle.kts:12` to `2.3.20` and `rootProject.name = "valkyr"`.
  2. Rename internal Kotlin-only theme/UI identifiers (`DogmatixTheme` → `ValkyrTheme`, `DogmatixTokens` → `ValkyrTokens`, `widget_dogmatix.xml` → `widget_downloads.xml`) where zero external contract breaks.
  3. **Explicitly preserve with compatibility comments** all external/upgrade-critical identifiers (`applicationId = "com.tufein.valkyr"`, `DogmatixApplication` / `DogmatixWidget` manifest class names or `<activity-alias>`/`receiver` compatibility, `"dogmatix_db"` Room DB file, `dogmatix://` intent filter next to `valkyr://`, `.dgmtx` extension, `.dogmatix-trash`, `DGXB1` backup magic, `<!-- dogmatix-release: -->` CI marker) so existing user installs, shortcuts, backups, and CI release history never break.
  4. Review and bump outdated dependencies flagged by `GradleDependency` / `NewerVersionAvailable` (`gradle/libs.versions.toml`) and fix `.github/workflows/test.yml:1-2` comment.
- **Done when:** Build, R8 release minify, unit tests, and `tools/release_policy.py` pass cleanly with explicit `okhttp` and zero broken launcher icons/shortcuts/DB opens on upgrade from `11.3.0`.
- **Depends on / risks:** Changing manifest `MainActivity`/`DogmatixWidget` class names without aliases would break pinned home-screen widgets/shortcuts — keep manifest component names or wrap safely!

#### V12-43 Complete Documentation Overhaul (`TECHNICAL.md`, `FRONTENDS.md`, `README*`, `ROADMAP.md`)
- **Theme:** Build, Cleanup, Release & Documentation
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `TECHNICAL.md`, `FRONTENDS.md`, `README.md`, `README.nl.md`, `README.de.md`, `README.fr.md`, `README.es.md`, `docs/ROADMAP.md`, `docs/release-notes/`, `SECURITY.md`, `CONTRIBUTING.md`.
- **Today:** Major factual drift across docs (details in [ROADMAP-12.0-AUDIT.md §5.2](ROADMAP-12.0-AUDIT.md#52-documentation-drift-found-against-1130)): broken anchors (`TECHNICAL.md:129`, `FRONTENDS.md:12`, `README.{de,fr,es}.md:182`), outdated top-tabs/Settings menu paths in `TECHNICAL.md`, false `"no OkHttp"` claim, wrong counts (`5` presets vs `12`, `2,200` tests vs `2,501`, `4,222` strings vs `4,632`), `README*.md` cloud section omitting S3/SFTP/SMB, `README.de.md:97` `"Spieseiten"`, `docs/ROADMAP.md:379` omitting `11.1–11.3`, and missing `v6.1.0–v6.3.0` notes files/index note.
- **Work:**
  1. Rewrite drifted sections of `TECHNICAL.md` (SideRail navigation, current screen/tool paths, all 4 view modes & filters, `12 + Material You` accents, `OkHttp` + `JSch` + `smbj` + `profileinstaller`, `valkyr://` primary deep link + `new`/`collection` params, Room v19+, exact test counts, fix line 55 anchor).
  2. Fix `FRONTENDS.md:12` anchor (`TECHNICAL.md#deep-links`) and add `valkyr://` + new `12.0` launcher layouts (`V12-21`).
  3. Update all 5 `README*.md` files for `12.0.0` (including S3/SFTP/SMB cloud summary, fixing `README.de.md` `"Spieseiten"` and `#mitwirkende`/`#crédits`/`#créditos` anchors).
  4. Bring `docs/ROADMAP.md` up to date (`4,632+` strings, `10.1–11.3` shipped ledger, `12.0` summary) and leave the historical `v6.1.0`–`v6.3.0` notes as they are (no backfill; decision 2026-12-29).
- **Done when:** A markdown link/anchor checker passes 0 broken internal links across all root and `docs/` markdown files, and `ReleaseDocsTest` passes.
- **Depends on / risks:** Run after `V12-38` (`exportSchema = true`) and `V12-42` (`okhttp3` declaration) so docs match final code.

#### V12-44 `v12.0.0` Release Engineering (`versionCode > 115`, Screenshots, Notes, CI & Tag)
- **Theme:** Build, Cleanup, Release & Documentation
- **Priority:** P0
- **Size:** M (2–4 days)
- **Evidence:** `app/build.gradle.kts:26-27`, `tools/release_policy.py`, `.github/workflows/release.yml`, `docs/screenshots/`, `docs/release-notes/`.
- **Today:** Repo is at `v11.3.0` / `versionCode 115`; screenshots in `docs/screenshots/` predate many 10.x–12.0 views; `v12.0.0` release notes and version bump are deferred until `12.0.0` implementation finishes.
- **Work:**
  1. Refresh `docs/screenshots/` (`home.png`, `home-landscape.png`, `game.png`, `downloads.png`, `more.png`, `cloud-hub.png`, plus optional `handheld-lab.png` / `launcher.png`) from a clean 12.0.0 build with placeholder titles.
  2. Bump `app/build.gradle.kts` to `versionName = "12.0.0"` and `versionCode = 116` (or higher if pre-releases/internal builds incremented it).
  3. Author `docs/release-notes/v12.0.0.md`, update all 5 `README*.md` release headers, verify `python3 tools/release_policy.py v12.0.0 116 ...`, pass full CI (`testDebugUnitTest`, `lintDebug`, `assembleRelease`, `connectedDebugAndroidTest`), complete the two-device soak (`V12-40`), and tag `v12.0.0`.
- **Done when:** `.github/workflows/release.yml` publishes `v12.0.0` with signed `Valkyr-release.apk`, `Valkyr-debug.apk`, `SHA256SUMS.txt`, and `<!-- dogmatix-release: {"versionCode":116,"versionName":"12.0.0"} -->`.
- **Depends on / risks:** Final gate after Phases 1–4.

---

## 6. Phases and milestones

| Phase | Included Items | Est. Effort | Milestone / Exit Criteria |
| --- | --- | --- | --- |
| **Phase 1: Foundation, Security, Core Fixes & Cleanup** | `V12-01`–`V12-09`, `V12-41`, `V12-42` | ~4–6 weeks | Secrets encrypted & excluded from Android backup; TLS/redirect/ZIP-bomb hardened; `ConsoleFormatter`, `DownloadHistoryEntity` PK, `MANUALS_CAP`, 12 confirmations, wakelock, and concurrency bugs fixed; `lint-baseline.xml` pruned (<100); `okhttp` declared explicitly. |
| **Phase 2: 100k Scale, Schema Safety & Accessibility** | `V12-16`, `V12-17`, `V12-20`, `V12-28`–`V12-32`, `V12-33`, `V12-38` | ~4–5 weeks | Zero startup full-table scans; missing SQL indices added; Room `exportSchema = true` + `1→N` migrations tested; `HandheldLabScreen` focus trap fixed; 400dp landscape & 200% font-scale sweep green; `.m3u` setup + `Open` completed download + Health accessibility live. |
| **Phase 3: Flagship Features ("Release of the Year")** | `V12-10`–`V12-15`, `V12-18`, `V12-19`, `V12-21`–`V12-27`, `V12-34` | ~10–14 weeks | Stored `series` search, arcade covers & opt-in MAME freeware catalogue, non-RomM screenshots/title screens (`game_art`), catalogue mirrors, N-cloud targets, list conflict UI, expanded emulator saves & screenshot folders, archive-direct launch, optional Launcher mode, optional PIN sync, and LAN co-op pre-flight. |
| **Phase 4: Testing, Profiling, Docs & Two-Device Release Soak** | `V12-35`–`V12-37`, `V12-39`, `V12-40`, `V12-43`, `V12-44` | ~4–6 weeks | `baseline-prof.txt` recorded on real handheld; 100k benchmark published in `docs/PROFILING.md`; destructive & `7.0`–`11.3` unit tests + `MainActivity` E2E green; all docs synchronized; multi-day real handheld + NAS/Samba/OpenSSH soak passed; `v12.0.0` tagged and published. |

**All 44 items — including all 10 P2 items — are mandatory in 12.0.0; nothing moves to 12.1.0.**

### Definition of Done for Valkyr 12.0.0
1. Every roadmap item (`V12-01`–`V12-44`: all P0, P1 and P2) is complete and verified — nothing deferred to 12.1.0.
2. All 7 UI languages have 0 missing/extra keys and 0 `ImpliedQuantity` errors (`StringResourceParityTest` green).
3. `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease connectedDebugAndroidTest` and `python3 -m unittest discover -s tools -p 'test_release_policy.py'` pass cleanly in CI.
4. `tools/benchmark` has run on physical hardware and 100k-game performance numbers are documented in `docs/PROFILING.md`.
5. Two real devices (phone + handheld, landscape + D-pad, plus real OpenSSH/SMB/WebDAV/S3/RomM servers) have completed a multi-day soak (`V12-40`) before tagging `v12.0.0`.

---

## 7. Cleanup and technical debt

### Done in this run (2026-12-29)
- [x] `README.md:109`: Fixed typo `"wwhole"` → `"whole"`.
- [x] `README.md:63`: Removed stray blank line splitting the *Find games* bullet list.
- [x] `docs/ROADMAP.md`: Linked `ROADMAP-12.0.md` and `ROADMAP-12.0-AUDIT.md` at top of file.
- [x] Workspace tracking (`PROJECTS.md` & worktree ADR `0002`, subject to filesystem sandbox permissions): Updated Valkyr status from stale `6.3.0` to `11.3.0` → `12.0.0`.

### Still planned in 12.0.0 (from audit)
- [ ] **Dead DI / DAO / Settings code (`V12-41`):** Remove unused `di/DataStoreModule.kt` (`"settings_preferences"` trap), `DownloadableFileDao.insertFilesWithTags` (`lines 95-102`), `DownloadableFileDao.seenIn` (`line 125`), and `VersionPreferenceSettings.Keys` (`lines 40-41`).
- [ ] **Boilerplate tests & unused dep (`V12-41`):** Remove `ExampleUnitTest.kt`, `ExampleInstrumentedTest.kt`, and unused `libs.androidx.espresso.core` (`app/build.gradle.kts:157`).
- [ ] **Mid-file UTF-8 BOMs (`V12-41`):** Replace literal `U+FEFF` characters with `\uFEFF` in `CollectionExport.kt:18`, `DatParser.kt:21`, `FrontendMetadata.kt:248,353,555`, `ListImport.kt:15`, `SetChecker.kt:21`, `WebDavXml.kt:146`, plus 7 test files.
- [ ] **Resources & translations (`V12-41`):** Fix 4 `ImpliedQuantity` issues in `values-fr` / `values-pt` (`strings_v6_health.xml:115`, `strings_v7_space.xml:62`); fix `"ok"` typo in `strings_v75_source.xml:4,5`; delete 81 unused resources; remove obsolete `res/mipmap-anydpi-v26/`; simplify `tv_banner.xml`.
- [ ] **Lint baseline refresh (`V12-41`):** Fix `UseKtx` (20), `AutoboxingStateCreation` (3), `ModifierParameter` (7), `LocalContext*` (12), `ConfigurationScreenWidthHeight` (9), `widget_dogmatix.xml` (`SmallSp`/`ContentDescription`/`UseCompoundDrawables`), `QueueTileService.kt:98` (`startActivityAndCollapse`), `AppShortcutService.kt:62` (`reportShortcutUsed`), and regenerate `app/lint-baseline.xml` (removing the 9 already-stale entries).
- [ ] **Baseline profile (`V12-35`):** Fix `app/src/main/baseline-prof.txt:90` (`util/TagCategorizer` → `util/TagClassifier`).
- [ ] **Gradle & explicit deps (`V12-42`):** Declare `okhttp3` explicitly in `libs.versions.toml` / `app/build.gradle.kts`; align `settings.gradle.kts:12` Kotlin plugin (`2.2.0` → `2.3.20`) and `rootProject.name = "valkyr"`.
- [ ] **Legacy `dogmatix` symbol hygiene (`V12-42`):** Rename internal Kotlin theme/widget layout symbols (`DogmatixTheme`, `DogmatixTokens`, `widget_dogmatix.xml`) while explicitly retaining `com.tufein.valkyr`, `"dogmatix_db"`, `dogmatix://`, `.dgmtx`, `.dogmatix-trash`, `DGXB1`, `<!-- dogmatix-release: -->`, and manifest component compatibility.
- [ ] **Documentation sync (`V12-43`):** Fix all broken anchors and factual drift in `TECHNICAL.md`, `FRONTENDS.md`, `README.{de,fr,es,nl}.md`, `docs/ROADMAP.md`, and `.github/workflows/test.yml`.

---

## 8. Release checklist for 12.0.0

- [ ] **Scope & Freeze:** All Phase 1–3 items merged to `master` (all 44 items including every P2; no deferral to 12.1.0); no half-finished features or single-language strings.
- [ ] **Version bump:** `app/build.gradle.kts` updated to `versionName = "12.0.0"` and `versionCode = 116` (or `> 115`, strictly monotonically increasing).
- [ ] **Release policy verified:**
  - `python3 -m unittest discover -s tools -p 'test_release_policy.py'` passes (including new `v11.3.0 -> v12.0.0` test cases).
  - `python3 tools/release_policy.py v12.0.0 <versionCode> releases.json` outputs `Release policy accepted`.
- [ ] **CI & Checks:**
  - `./gradlew --no-daemon testDebugUnitTest` passes (all unit tests, `ReleaseDocsTest`, `StringResourceParityTest`).
  - `./gradlew --no-daemon lintDebug` passes cleanly with updated `app/lint-baseline.xml`.
  - `./gradlew --no-daemon connectedDebugAndroidTest` passes on API 35 emulator (including `1→latest` Room migrations and `MainActivityE2ETest`).
  - `./gradlew --no-daemon assembleDebug assembleRelease` succeeds with R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) and expected signing cert fingerprints (`.github/release-cert-sha256.txt`, `.github/debug-cert-sha256.txt`).
- [ ] **Hardware & Server Verification (`V12-40`, `V12-35`, `V12-36`):**
  - `tools/benchmark` run on physical Android 13+ handheld; updated `app/src/main/baseline-prof.txt` and `docs/PROFILING.md` committed.
  - Multi-day two-device soak (phone + handheld, landscape + D-pad, TalkBack, 400dp/200% font, destructive preview+Trash paths) signed off.
  - Live NAS/Samba/Windows/OpenSSH/WebDAV/S3/RomM matrix signed off.
- [ ] **Docs & Assets:**
  - `docs/screenshots/` refreshed (`home.png`, `home-landscape.png`, `game.png`, `downloads.png`, `more.png`, `cloud-hub.png`).
  - `README.md`, `README.nl.md`, `README.de.md`, `README.fr.md`, `README.es.md` updated to `12.0.0` (`build 116+`).
  - `TECHNICAL.md`, `FRONTENDS.md`, `SECURITY.md`, `docs/ROADMAP.md` updated.
  - `docs/release-notes/v12.0.0.md` written (naming tested devices (AYN Odin 3, AYN Thor) and servers honestly; no deferred items since all 44 ship in 12.0.0; historical notes `v6.1.0`–`v6.3.0` stay untouched).
- [ ] **Publish:** Push `master` / tag `v12.0.0`, confirm `.github/workflows/release.yml` attaches `Valkyr-release.apk`, `Valkyr-debug.apk`, `SHA256SUMS.txt`, and `<!-- dogmatix-release: {"versionCode":116,"versionName":"12.0.0"} -->`, and verify in-app updater upgrade from `11.3.0` → `12.0.0` on a real device.

---

## 9. Decisions locked and remaining open questions

### Decisions locked (2026-12-29)
- **Scope:** All 44 items (`V12-01`–`V12-44`, including all 10 P2 items) are mandatory in 12.0.0; nothing moves to 12.1.0.
- **Devices for verification (`V12-40`):** **AYN Odin 3** and **AYN Thor** (physical handhelds; landscape + D-pad; AYN Thor dual-screen/second-screen hub), plus an Android phone/TV emulator where needed.
- **Launcher mode (`V12-22`):** `CATEGORY_HOME` ships in 12.0.0 as an opt-in `<activity-alias>` inside Valkyr (never forced; always reversible).
- **Releases and release notes:** Existing releases `v1.0.0`–`v11.3.0` and the historical notes stay as they are; `v6.1.0`–`v6.3.0` are not backfilled.
- **Keystore reset trade-off (`V12-01`):** Accepted — if the Android Keystore key is lost by an OS transfer, the user re-enters keys or restores an exported `.dgxb` backup.
- **MAME catalogue (`V12-15`):** In 12.0.0 scope; only MAME's official freeware list (`mamedev.org/roms/`) behind the non-commercial terms gate, never third-party ROM sites.
- **SMB (`V12-24`):** Required SMB3-encryption option and Kerberos/SPNEGO effort both in 12.0.0; if Android makes Kerberos infeasible, ship encrypted NTLM/guest and record the constraint honestly.

### Remaining open questions
1. **NAS / server matrix (`V12-40`):** Which real OpenSSH/Samba/Windows/WebDAV/S3/RomM servers are available for the pre-tag soak? (The devices are fixed: AYN Odin 3 and AYN Thor.)
2. **Repo housekeeping:** Should untracked `.mailmap` be committed in a separate housekeeping commit, and can old remote branches (`release/2.8-roadmap`, `release/3.0-roadmap`) be pruned?
3. **Additional phone/TV target:** Is a third Android phone or Android TV device available, or is the portrait/touch and TV-mode check done on an emulator this time?
