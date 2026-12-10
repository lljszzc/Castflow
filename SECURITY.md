# Security and privacy

Never post Apple passwords, cookies, media-user-token values, authorization headers, raw account responses, device backups or authenticated screenshots in issues or pull requests. Sign in only on Apple's official HTTPS pages. Credentials remain in WebView CookieManager; no JavaScript bridge or developer backend receives them. Application backup is disabled. This does not claim a custom Keystore credential vault or immunity from compromise on a rooted device.

Public source includes code and sanitized documentation only. Local captures and tools are ignored. Builds do not contain installed-account data. A fresh clone has no signed-in Apple session. Debug/performance signing keys are local and excluded; releases built on other machines use other keys.

Run `python tools/scan_secrets.py --staged` before committing. This is a guardrail, not proof against every possible secret. Review diffs and image contents manually. To report a security issue, use the repository's private vulnerability reporting feature if available rather than posting credentials publicly.

In-app updates only accept the official GitHub API, GitHub Release pages and GitHub asset redirect hosts over HTTPS. The client bounds the Release JSON and APK size, verifies package metadata, a higher version code, the release version name and the signing certificate, and hands the file to Android's package installer through a non-exported FileProvider. Release workflows decode signing material from GitHub Secrets into the runner temporary directory and must never print keystore or token values. The debug certificate is only acceptable here because the published 1.2.2 builds use the same certificate; changing it would intentionally break in-place upgrades.

Publisher subtitles are fetched only over public HTTPS URLs with bounded feed and
transcript sizes and validated redirects. On-device models are downloaded only from
the official Moonshine CDN over HTTPS after user consent, through the official
Moonshine Android downloader into the app's no-backup model directory. Temporary
subtitle audio remains in app cache and is removed after recognition. No transcript
or model request contains Apple cookies, bearer values or account payloads.
