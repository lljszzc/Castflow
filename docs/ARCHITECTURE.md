# Architecture

- MainActivity.kt / CastflowViewModel.kt / CastflowGraph.kt: activity intents and MediaController live in the composition; navigation, page loading, search debounce, pagination and download polling state live in the ViewModel. A process-wide dependency graph shares the API, cache, downloads and progress stores with playback.
- Api.kt: catalog, editorial, account requests, immutable per-query pagination and runtime public authorization discovery. Storefront comes from the signed-in account when available; Bearer refresh is serialized after concurrent 401 responses.
- PlaybackService.kt: MediaSessionService / ExoPlayer, audio focus, queue persistence, timer and progress checkpoints. Playing an episode builds a show-aware queue so system previous/next controls have real targets. SessionActivity opens the player via dev.podcast.OPEN_PLAYER.
- ProgressStore.kt: local progress/resume, pending checkpoint replay and serialized account synchronization. Downloads.kt: Android DownloadManager and local metadata, including failed-task re-enqueue.
- PageDiskCache.kt: display-only JSON, atomic writes, account-digest filenames, language-specific page keys, 24-page bound and seven-day expiry. No credentials or audio URLs in snapshots. The OS may evict the cache.
- BottomDock.kt / FullPlayer.kt / PlayerTransition.kt: native glass navigation/mini-player and player gestures. One interruptible expand-progress Animatable drives mini-player geometry, measured cover endpoints, container deformation, depth scaling and non-symmetric content choreography. Drag release inherits progress velocity, and predictive back shares the same spring path. Corner radii come from WindowInsets.
- Materials.kt: capability-tiered glass and scroll-edge tokens, Haze rendering, progressive blur, scrim fallback and AGSL highlight. GlassInteraction.kt, GlassMenu.kt, SoftOptions.kt, MoreMenuButton.kt, MotionTokens.kt: shared feedback and surfaces.
- AppUpdater.kt / UpdateUi.kt: direct GitHub Releases API checks, SemVer comparison, optional 48-hour startup checks, streaming cache download with cancellation/retry, APK metadata/signature validation, FileProvider installation and StateFlow-driven UI.
- ThemeSettings.kt / CastflowTheme.kt: local system/light/dark preference and fixed light, dark-gray, and OLED-black tokens. Appearance does not use dynamic Material You colors.
- LibraryPreferences.kt: stable local categories/pins. UiStrings.kt / LocalizedComponents.kt: presentation-only resource adaptation; known server-provided category headings have English mappings.

Preferences, cookies, downloads and cache belong to the installed app sandbox. They are not part of a build or release artifact. The project uses no developer-controlled backend.

Glass capability selection is centralized in Materials.kt. API 29–30 render a high-opacity multi-stop scrim, API 31–32 use Haze with system RenderEffect blur, and API 33+ adds progressive blur and AGSL edge light. Updates come directly from GitHub Releases; the APK remains a signed code-hosting release asset rather than a developer-hosted or mirrored download.
