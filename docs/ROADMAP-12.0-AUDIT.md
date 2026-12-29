# Valkyr 12.0.0 — Full Codebase Audit Inventory

Companion appendix to [ROADMAP-12.0.md](ROADMAP-12.0.md). Every count, symbol, file path, and line reference below was verified against commit `b5212294` (`v11.3.0`, `versionCode 115`) on 2026-12-29.

---

## 1. Repository Footprint (`b5212294`)

| Area | Files | Lines / Items | Notes |
| --- | ---: | ---: | --- |
| `app/src/main/java/com/tufein/valkyr/` | 802 `.kt` | ~133,600 | `data/` (254), `di/` (6), `ui/` (241), `util/` (294), `widget/` (3), root (2) + `data/state/` (4) |
| `app/src/test/java/` | 312 `.kt` | 2,501 `@Test` | 308 test files + 4 support helpers (`CloudFakes.kt`, `InMemoryFs.kt`, `LibraryToolsTestSupport.kt`, `SaveSyncFakes.kt`) + 4 JSON fixtures in `app/src/test/resources/homebrewhub/` |
| `app/src/androidTest/` | 53 src | 201 `@Test` | 49 `.kt` test files + 4 `.java` helper providers/activities + manifest |
| `app/src/debug/` | 11 `.kt` | — | Hilt `@EntryPoint`s, recovery factory, grant receiver + manifest |
| `app/src/main/res/` | ~950+ | 4,632 translatable | `values/` (139 XMLs: 4,449 `<string>`, 197 `<plurals>`, 3 `<string-array>`); 6 locales (`de`, `es`, `fr`, `it`, `nl`, `pt` × 133 XMLs each) |
| `tools/` | 11+ | — | `release_policy.py`, `test_release_policy.py` (9 tests), standalone `tools/benchmark/` (`macrobenchmark`: 4 `.kt` files, 7 `@Test`) |
| `docs/` & Root Docs | 95+ | — | 5 `README*.md`, `TECHNICAL.md`, `FRONTENDS.md`, `CONTRIBUTING.md`, `COPYRIGHT.md`, `SECURITY.md`, `docs/PROFILING.md`, `docs/ROADMAP.md`, `docs/plans/` (11 files), `docs/release-notes/` (76 files), `docs/guides/package-recovery.md`, `docs/screenshots/` (6 PNGs) |
| **Total Kotlin (`app/src`)** | **1,174** | **167,190** | Exact `find app/src -name '*.kt'` + `wc -l` at `b5212294` |

---

## 2. Package-by-Package Audit Coverage & Clean Areas

### 2.1 `data/local/`, `data/model/`, `data/repository/`, `data/state/`, `di/`, `assets/`, `res/xml/`
- **Inspected:** All 64 files in `data/local/` (38 root settings/DB/migration files, 11 DAOs, 13 entities, 2 FTS/query builders), all 16 files in `data/model/`, all 10 files in `data/repository/`, all 4 files in `data/state/`, all 6 files in `di/`, all 3 files in `app/src/main/assets/`, and all 6 files in `app/src/main/res/xml/`.
- **Verified clean / solid:**
  - **Incremental Room migrations (`1→18`):** All 17 migrations (`MIGRATION_1_2`..`MIGRATION_14_15` in `DogmatixDatabase.kt:54-252`, `Migration15To16.kt`, `Migration16To17.kt`, `Migration17To18.kt`) are registered in `DatabaseModule.kt:38-40` with zero `.fallbackToDestructiveMigration()`. `Migration15To16.kt:64-67` guards interrupted runs via `columnsOf`.
  - **Library query builder (`LibraryQueryBuilder.kt`):** Plain dynamic SQL avoids `:x = 0 OR ...` planner traps; forces `CROSS JOIN` from `favourites` / `collection_items` (`lines 108-127`) and fetches tags only for the outer `LIMIT`/`OFFSET` page (`lines 148-159`); skips FTS prefix explosion below `MIN_FTS_WORD = 3` (`line 40`) and auto-repairs FTS corruption (`lines 57-61`, `DownloadableFileRepository.kt:198-230`).
  - **Chunked SQLite `IN` queries:** `DownloadableFileRepository.kt:106,115,127,158,246` chunks queries at `LOOKUP_CHUNK = 400`, staying well below SQLite's 999 bind-parameter limit.
  - **Transactional `SourceDiff`:** `DownloadableFileDao.replaceSource` (`DownloadableFileDao.kt:205-222`) updates diffs atomically so unchanged rows keep their IDs, FTS entries, and `firstSeenAt` timestamps.
  - **PIN hashing (`util/Profiles.kt:76-91`):** Uses `PBKDF2WithHmacSHA256` (`120_000` rounds, 16-byte `SecureRandom` salt) and constant-time `MessageDigest.isEqual` (aside from legacy un-upgraded hashes noted in `AUD-04`).
  - **Restore type-safety & preset atomicity:** `SettingsTypeMigration.kt:8-21` strips mismatched types before typed DataStore reads; `DownloadPresetStore.kt:58-72` updates preset keys atomically inside `dataStore.edit`.
  - **Failure redaction & Coil pipeline:** `DownloadHistoryEntity.kt:34-37` stores only safe failure categories/HTTP codes; `ImageModule.kt:35-69` shares one `ImageLoader` wired to `TlsTrust` and auth interceptors.
  - **Data models & state:** All 16 files in `data/model/` and `RescanStateHolder.kt` / `PendingLibraryFilters.kt` in `data/state/` are clean immutable types/atomic flows.

### 2.2 `data/service/` (162 `.kt` files) & `AndroidManifest.xml`
- **Inspected across 8 service categories:** Scraping/sources (10), Downloads/debrid/torrent/transfer (37), Cloud/WebDAV/S3/SFTP/SMB (15), RomM & save sync (16), Storage/trash/journal/archive (25), Frontends/launch/shortcuts/profile/play (33), RA/covers/manuals/metadata (18), Update/diagnostics/core HTTP (8).
- **Verified clean / solid:**
  - **XXE prevention:** `WebDavXml.kt:133-150` and `S3Xml.kt:37-47` disable `DOCTYPE` (`disallow-doctype-decl`), `external-general-entities`, `external-parameter-entities`, and `isExpandEntityReferences = false`.
  - **SFTP host-key pinning & key normalization:** `SftpFs.kt:55-68, 88-100` enforces `StrictHostKeyChecking = "yes"` with SHA-256 leaf pinning; background syncs (`learn = false`) never learn new keys; `SftpKey.kt` validates and normalizes keys without logging secrets.
  - **Redirect discipline in `RommRemoteInstallService` & `CoverApiGate`:** `RommRemoteInstallService.kt:108,118,132,195,246` and `CoverApiGate.kt:114` pass `followRedirects = false`; `CoverApiGate.kt:80` checks `CoverApis.sendsKeyTo(source, url)`; `RommClient.downloadServerFileTo` (`RommClient.kt:480-482`) enforces `ServerUrlGuard.isOnServer` on every redirect hop.
  - **Core archive extraction (`ArchiveExtractorService.kt`):** Enforces entry limits, rejects symlinks/hardlinks/anti-items/alt-streams (`lines 180-183`), checks NFC/case collisions (`ArchivePlan.kt:12-66`), and enforces byte budgets per chunk (`lines 213-224`) with SHA-256 readback on SAF commit.
  - **Save packs (`EmulatorSaveLayouts.kt:381-405`, `DolphinSaveBundles.kt:153-163`):** Enforce entry counts, byte caps, and strict relative paths.
  - **Recovery & journal durability:** `VerifiedDocumentCopy.kt`, `OperationHistoryService.kt` (fail-closed `AtomicFile`), `GameJournalService.kt` (magic-byte + bitmap dimension caps + optimistic concurrency), and `RetroArchPlaylistsService.kt` (trash backup before rewrite).
  - **Manifest hygiene (`AndroidManifest.xml:252-333`):** `DownloadForegroundService`, all 6 `JobService`s (`BIND_JOB_SERVICE`), `FileProvider`, and all `BroadcastReceiver`s are `exported="false"`; only `QueueTileService` is exported behind `BIND_QUICK_SETTINGS_TILE`. `UpdateInstaller.kt:187-190` uses an explicit component `Intent` for `PendingIntent.FLAG_MUTABLE`.

### 2.3 `ui/` (241 `.kt` files), `widget/` (3 `.kt` files), Root (`2` `.kt` files)
- **Inspected:** All 21 subpackages of `ui/`, `widget/`, `MainActivity.kt`, `DogmatixApplication.kt`. Zero completely dead/unreferenced UI files found.
- **Verified clean / solid:**
  - **100% `LocalReduceMotion` adherence:** Every `animate*AsState`, `AnimatedVisibility`, `AnimatedContent`, `Crossfade`, `rememberInfiniteTransition`, and `animateScrollToItem` across `ui/` and `widget/` respects `LocalReduceMotion` or `motionSpec()`.
  - **Draw-phase animations:** `FocusHighlight.kt:50-142`, `Charts.kt:44-252`, `AppShell.kt:152-160`, `DownloadItem.kt:618-643` animate in `drawWithContent` / `graphicsLayer` without recomposition churn.
  - **Responsive settings kit (`SettingsKit.kt:318-365, 495-575`):** `SettingRowPolicy` stacks wide trailing controls under text when `< 112.dp` remains; `cardSlice` mirrors RTL corners and gutters.
  - **Gamepad & TV primitives:** `PadFocusUi.kt:31-78`, `Gamepad.kt`, `QuickMenuOverlay.kt`, `TvLayout.kt`, `GamePage.kt:919-936` (`dpadScroll`), `GameHeader.kt:155-184`.

### 2.4 `util/` (294 `.kt` files) & `tools/`
- **Verified clean / solid:**
  - **Cryptography & privacy:** `BackupCrypto.kt:32-138` (AES-256-GCM + AAD + 600k PBKDF2-HMAC-SHA256, 32 MiB gunzip cap, cleared `PBEKeySpec`), `BackupJson.kt:57` (`CloudSettingKeys.isSecret` stripping + `SettingSchema` validation).
  - **Threading hygiene:** Zero `GlobalScope` and zero `Thread.sleep` across all 294 `util/` files.
  - **URL/TLS/Tracking utilities:** `ServerUrlGuard.kt`, `CertTrust.kt`, `SourceTracker.kt`, `TorrentTrackers.kt` (`MAX_TRACKERS = 8`, `MAX_LENGTH = 512`, no userinfo/fragments/controls).
  - **Release policy:** `tools/release_policy.py` cleanly allows `v11.3.0 -> v12.0.0` (`versionCode > 115`), verified by `python3 -m unittest discover -s tools -p 'test_release_policy.py'` (9 tests OK).

---

## 3. Test Coverage Matrix (`app/src/main` vs `test` + `androidTest`)

Direct symbol/reference scan across all 802 `src/main` `.kt` files (**449** referenced in tests, **353** with **0** direct references):

| `src/main` Package | Total Files | Referenced in `test/` | Referenced in `androidTest/` | Covered (either) | Zero Direct Test Refs |
| --- | ---: | ---: | ---: | ---: | ---: |
| `<root>` (`DogmatixApplication`, `MainActivity`) | 2 | 1 | 0 | 1 | **1** (`DogmatixApplication.kt`; `MainActivity` string only in mock data) |
| `data/local/` | 38 | 22 | 5 | 23 | **15** (`LibrarySettings`, `PlayReminderSettings`, `TorrentTrackerSettings`, `CloudMirrorSettings`, etc.) |
| `data/local/dao/` | 11 | 0 | 3 | 3 | **8** (`CollectionDao`, `ConsoleDao`, `CoverDao`, `DatDao`, `DownloadableFileDao`, `GameMetadataDao`, `GameOverrideDao`, `ManufacturerDao`) |
| `data/local/entity/` | 13 | 5 | 8 | 10 | **3** (`CoverEntity`, `DatEntities`, `GameMetadataEntity`) |
| `data/local/queries/` | 2 | 1 | 1 | 1 | **1** (`DownloadableFileFts.kt`) |
| `data/model/` | 16 | 11 | 8 | 11 | **5** |
| `data/repository/` | 10 | 1 | 5 | 5 | **5** (`ConsoleRepository`, `DownloadRepository`, `DownloadRepositoryImpl`, `FavouritesRepository`, `WishlistRepository`) |
| `data/service/` | 162 | 45 | 45 | 67 | **95** (incl. `TrashService`, `RecoveryHubService`, `ActionUndoService`, `PlayReminderService`, `FingerprintService`, `CloudMirrorService`, `UpdateInstaller`, `DownloadForegroundService`, live-only `SftpFs`/`SmbFs`) |
| `data/state/` | 4 | 1 | 0 | 1 | **3** |
| `di/` | 6 | 0 | 1 | 1 | **5** |
| `ui/common/` | 4 | 2 | 1 | 2 | **2** |
| `ui/components/` | 18 | 2 | 0 | 2 | **16** |
| `ui/navigation/` | 2 | 1 | 1 | 1 | **1** |
| `ui/screens/*` (all 15 screen groups) | 196 | 17 | 20 | 26 | **170** (zero UI/VM tests for `contact`, `manuals`, `next`, `offline`, `onboarding`, `search`, `share`, `sources`, almost all `settings`, `cloud`, `game`, `home`, `tools`) |
| `ui/secondscreen/`, `shortcut/`, `theme/` | 14 | 6 | 1 | 6 | **8** |
| `util/` | 294 | 280 | 86 | 281 | **13** (`ApkAssets`, `ArchiveExtractionUtils`, `CrashLog`, `ErrorHandler`, `FrameSampler`, `HttpHeadersUtils`, `PersistedDownloadFailure`, `RommJson`, `SafUris`, `ScrapingConstants`, `StringUtils`, `ToastUtil`, `TorrentConstants`) |
| `widget/` | 3 | 2 | 1 | 2 | **1** (`WidgetLook`) |
| **Total** | **802** | **398** | **188** | **449** | **353** |

**Additional test-suite findings:**
- **4 `Assume.assumeTrue` live-only unit test files** (`RommSaveSyncLiveTest`, `RedumpDatSpeedTest`, `SftpLiveTest`, `SmbLiveTest`) are skipped in CI (`SftpFs` and `SmbFs` have zero CI execution).
- **Zero `MainActivity` E2E tests** in `app/src/androidTest/` (all 16 Compose UI tests use `createComposeRule()` on isolated composables).
- **Migration coverage gap:** `MIGRATION_1_2` through `MIGRATION_12_13` have **0** tests; `16→17` and `17→18` have SQL-string unit tests only and no dedicated instrumented data-preservation tests.
- **Retained boilerplate / unused test dep:** `ExampleUnitTest.kt`, `ExampleInstrumentedTest.kt`, and unused `libs.androidx.espresso.core` in `app/build.gradle.kts:157`.

---

## 4. `app/lint-baseline.xml` Triage (9,460 Lines, 860 Issues Across 32 IDs)

| Lint ID | Baseline Count | 11.3.0 Status | Action in 12.0 |
| --- | ---: | --- | --- |
| `MissingQuantity` | 508 | Active (missing `one`/`few`/`many` forms in plural strings) | Audit high-visibility plurals; trim false positives (`V12-41`) |
| `PluralsCandidate` | 105 | Active (strings with `%d` / counts not using `<plurals>`) | Convert genuine count strings to `<plurals>` (`V12-41`) |
| `UnusedResources` | 84 | **3 stale** (`ic_more_vert`, `font_certs` dev/prod arrays); **81 active** (template `colors.xml`, `ic_rating.xml`, ~70 legacy strings) | Delete 81 dead resources, refresh baseline (`V12-41`) |
| `Typos` | 37 | 35 Base64 false positives (`font_certs.xml`); 2 active (`strings_v75_source.xml:4,5` `"ok"` → `"OK"`) | Fix `strings_v75_source.xml`, suppress `font_certs.xml` (`V12-41`) |
| `UseKtx` | 20 | Active (`Uri.parse` → `.toUri()`, etc.) | Replace with AndroidX KTX extensions (`V12-41`) |
| `GradleDependency` + `NewerVersionAvailable` + `AndroidGradlePluginVersion` | 21 (11+8+2) | Active version lag in `libs.versions.toml` / wrapper | Review & bump stable deps (`V12-42`) |
| `LocalContextGetResourceValueCall` + `LocalContextResourcesRead` | 12 (10+2) | Active in `SearchAllScreen.kt`, `FileExplorerScreen.kt`, `SmartStorageSection.kt`, `BestGamesScreen.kt`, `HealthScreen.kt`, etc. | Migrate to `stringResource()` / VM (`V12-32`, `V12-41`) |
| `ConfigurationScreenWidthHeight` | 9 | Active (`Shelves.kt:358`, `ContactScreen.kt:98`, `GameHeader.kt:108`, `ConsoleCard.kt:112`, `SettingsKit.kt:132`, `TvLayout.kt:42-43,66-67`) | Migrate to `LocalWindowInfo.current.containerSize` / `BoxWithConstraints` (`V12-32`) |
| `ByteOrderMark` | 9 | **Active** raw `U+FEFF` in `CollectionExport.kt:18`, `DatParser.kt:21`, `FrontendMetadata.kt:248,353,555`, `ListImport.kt:15`, `SetChecker.kt:21`, `WebDavXml.kt:146` | Replace with `\uFEFF` (`V12-41`) |
| `UnusedAttribute` | 7 | Active (`localeConfig`, `targetCellWidth`, `targetCellHeight`, etc.) | Keep/suppress cleanly (`V12-41`) |
| `ContentDescription` + `SmallSp` + `UseCompoundDrawables` | 15 (7+2+6) | **Active** in `res/layout/widget_dogmatix.xml` & `widget_preview.xml` (`9sp`, missing `contentDescription`, icon+text `LinearLayout`) | Fix widget layouts & a11y (`V12-34`, `V12-41`) |
| `ModifierParameter` + `ModifierFactoryExtensionFunction` | 7 (6+1) | Active (`ManualsSection.kt:49`, `TagChip.kt:42`, etc.) | Reorder `modifier: Modifier = Modifier` first optional param (`V12-41`) |
| `ImpliedQuantity` | 4 | **Active** in `values-fr` & `values-pt` (`strings_v6_health.xml:115`, `strings_v7_space.xml:62` omit `%1$d` in `one`) | Add `%1$d` to `one` forms in FR/PT (`V12-41`) |
| `CustomX509TrustManager` | 4 | Active (`TlsTrust.kt:75,127,147`; `WebDavClient.kt:364` shifted from `:311`) | Harden hostname binding (`V12-02`) |
| `AutoboxingStateCreation` + `FrequentlyChangingValue` | 4 (3+1) | Active (`HomeParts.kt:332`, `WishlistScreen.kt:317`, `MyProgressSection.kt:68`) | Switch to `mutableIntStateOf` (`V12-41`) |
| `NewApi` | 2 | **STALE (2/2)** — `readNBytes` already replaced with `BoundedStreams.read` in `FileExplorerScreen.kt` & `LibraryToolsService.kt` | Regenerate `lint-baseline.xml` (`V12-41`) |
| `Untranslatable` | 2 | **STALE (2/2)** — `credits_plus_name` already deleted from `values-it` / `values-pt` | Regenerate `lint-baseline.xml` (`V12-41`) |
| `VectorPath` + `VectorRaster` | 4 (2+2) | `VectorPath` (`brand_illustration.xml`) **STALE (2/2)**; `VectorRaster` (`tv_banner.xml` 320×180dp) active | Regenerate baseline; convert oversized raster (`V12-41`) |
| `WakelockTimeout` | 1 | **Active** (`DownloadForegroundService.kt:66` untimed `acquire()`) | Add bounded timeout + renewal (`V12-07`) |
| `MissingPermission` | 1 | **Resolved / shifted** (`DownloadForegroundService.kt:93` checks `areNotificationsEnabled()` + catches `SecurityException`) | Regenerate baseline (`V12-41`) |
| `StartActivityAndCollapseDeprecated`, `AppBundleLocaleChanges`, `ObsoleteSdkInt`, `ReportShortcutUsage` | 4 (1+1+1+1) | Active (`QueueTileService.kt:98`, `SearchAllScreen.kt`, `mipmap-anydpi-v26`, `AppShortcutService.kt`) | Fix API-34 PendingIntent, `-v26`, `reportShortcutUsed` (`V12-33`, `V12-41`) |

---

## 5. Resources, Translations & Documentation Drift

### 5.1 String & Plural Parity (`app/src/main/res/`)
| Locale | XML Files | `<string>` (translatable) | `<string>` (`translatable="false"`) | `<plurals>` | `<string-array>` | Missing / Extra Keys | Specifier Mismatches |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `values` (default EN) | 139 | 4,434 | 15 | 197 | 3 (1 translatable) | — | — |
| `values-nl`, `de`, `fr`, `es`, `it`, `pt` (each) | 133 | 4,434 | 0 | 197 | 1 | **0 / 0** | **0** |

*Note:* Total translatable resources = `4,434 + 197 + 1 = 4,632` (matches `StringResourceParityTest.kt`). Two `ImpliedQuantity` issues exist in `values-fr` & `values-pt` (`strings_v6_health.xml:115`, `strings_v7_space.xml:62`).

### 5.2 Documentation Drift Found Against `11.3.0`
- **`TECHNICAL.md`:**
  - Broken anchor `[Save sync with RomM](#save-sync-with-romm-110-beta)` (`line 129`; heading is `#save-sync-with-romm`).
  - Landscape navigation described as top numbered tabs (`line 80`) instead of `SideRail` (`AppShell.kt:113-138`) with **Games · Downloads · Sources · More** (`NavRoutes.kt:16-24`).
  - Tool/screen paths listed under `Settings → ...` (`lines 13, 16, 30, 37, 45, 120, 123, 124, 129, 130, 239`) instead of **Tools**, **More**, and **Cloud**.
  - Filter list (`line 91`) omits Genre, Decade, New, Completed, Group versions, Group by series, and 4 view modes.
  - Claims `"no OkHttp"` (`line 152`, mirrored in `JsonHttp.kt:16`), whereas `okhttp3` is directly used in `WebDavClient.kt`, `ImageModule.kt`, `ScreenScraperImageAuth.kt`, `RomsetCatalog.kt`, `HomebrewHub.kt`, `FileParsingUtils.kt`.
  - Accent count (`line 136`) says `5 presets` instead of `12 + Material You` (`ThemeMode.kt:24-38`).
  - Unit-test count (`line 215`) says `over 2,200` instead of `2,501`.
  - Deep-link section (`lines 225-234`) omits `valkyr://` primary scheme and `new`/`collection` params (`DeepLinkParser.kt:25-29, 53-54`).
  - Project tree (`lines 186-198`) and tech stack (`lines 203-211`) omit half of `ui/screens/*`, `secondscreen/`, `shortcut/`, `widget/`, `androidTest/`, `debug/`, `JSch`, `smbj`, `profileinstaller`, and `7-Zip-JBinding` version.
- **`FRONTENDS.md`:**
  - Broken anchor `[deep links](README.md#deep-links)` (`line 12`; section is in `TECHNICAL.md#deep-links`).
  - Shows `dogmatix://` only (`lines 11, 17, 344`) without mentioning `valkyr://`.
- **`README*.md`:**
  - `README.md:109`: `"wwhole"` typo (fixed in this run); `README.md:63`: stray blank line splitting *Find games* (fixed in this run).
  - `README.md:110` (and translations): section `Your own cloud (WebDAV)` omits S3, SFTP, and SMB (shipped in 8.2.0, 10.4.0–11.0.0).
  - `README.de.md:97`: `"Spieseiten"` typo (should be `"Spielseiten"`).
  - `README.de.md:182`, `README.fr.md:182`, `README.es.md:182`: broken `#credits` anchor (headings are `#mitwirkende`, `#crédits`, `#créditos`).
- **`docs/ROADMAP.md`:**
  - Line 56 cites `4,222` translatable resources (actual: `4,632`).
  - Line 379 heading `## 10.1–10.5` lists up to `11.0.0` and omits `11.1.0`, `11.2.0`, `11.3.0`.
- **`docs/release-notes/`:** `v6.1.0.md`, `v6.2.0.md`, `v6.3.0.md` are missing as standalone files (tags exist in git history; notes were consolidated). Decision (2026-12-29): leave the historical releases and notes as they are; no backfill.
- **`.github/workflows/test.yml:1-2`:** Comment says `other than master`, while `push.branches: ['**']` includes `master`.
