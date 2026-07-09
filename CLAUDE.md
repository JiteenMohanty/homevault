# Personal Cloud Storage Service — project instructions

A self-hosted cloud storage service. A 1TB HDD is plugged into a Windows PC. A Spring Boot
app runs at PC startup, detects the HDD, and serves a React web UI to browse, upload, and
download files from a phone.

These instructions override default behavior for this repo. Follow them exactly.

## Stack (do not deviate)

- Backend: Java 17, Spring Boot 3.x, Maven. Base package `com.hddcloud.backend`.
- Frontend: React (Vite), plain CSS or Tailwind, no heavy UI libraries.
- No database in Phase 1–3 — filesystem is the source of truth. Auth config lives in
  `application.yml` / env vars.
- Target OS: Windows (paths, service wrapper). Never hardcode `\` separators — use
  `java.nio.file.Path` everywhere.

## Project structure

Flat at the repo root (confirmed with user — the original spec's illustrative `hddcloud/`
wrapper folder is NOT used):

```
personal-cloud-storage-service/
├── backend/          Spring Boot app; serves REST API + built frontend as static files
├── frontend/         React app; `npm run build` output copied into backend static resources
├── scripts/          Setup docs, WinSW config, build scripts
└── README.md
```

## NON-NEGOTIABLE security requirements (apply to every part)

1. **Single path gatekeeper.** `SafePathResolver` (Part 2) is the ONLY class allowed to
   construct filesystem paths from user input. Every endpoint (list, download, upload,
   delete, rename, zip) must use it. Logic: resolve user input against storage root →
   `.normalize()` → verify `resolved.startsWith(root)` → else throw `AccessDeniedException`
   (mapped to HTTP 403). Reject null bytes. For existing files, call `toRealPath()` and
   re-verify against `root.toRealPath()` to defeat symlink escapes.
2. **No path construction anywhere else.** `Paths.get()` / `Path.of()` on user input must
   not appear outside `SafePathResolver`. Enforce with an ArchUnit test.
3. **Upload filename sanitization.** From any uploaded filename, keep only
   `Paths.get(name).getFileName().toString()`. Reject Windows reserved names (CON, PRN, AUX,
   NUL, COM1–9, LPT1–9), names with trailing dots/spaces, and empty names.
4. **Streaming only.** Never load full file contents into memory. Downloads use
   `StreamingResponseBody` with HTTP Range support. Uploads stream to disk.
5. **Storage root is a subfolder on the HDD** (e.g. `X:\CloudData`), never the drive root.

## Drive detection (implemented in Part 1)

- `DriveLocator` scans `FileSystems.getDefault().getRootDirectories()` (via an injectable
  `RootDirectoryProvider`), matches volume label (via injectable `VolumeLabelResolver`)
  against `storage.volume-label`, then verifies a marker file `.cloudstorage-id` at the
  drive root contains `storage.marker-uuid`. Returns the `storage.data-folder` folder inside
  it, creating it if missing.
- Polls every 10 seconds (`DriveScanScheduler`, hardcoded interval — not configurable, spec
  doesn't list it as a config key). Holds the current root in `StorageRootHolder`
  (`AtomicReference<Path>` + label), which `SafePathResolver` will read from Part 2 onward.
- Marker filename `.cloudstorage-id` is hardcoded (not configurable — only its UUID content
  is, per spec's listed config keys).
- When no drive is found: all file APIs (from Part 2 onward) return HTTP 503 with body
  `{"status":"STORAGE_OFFLINE"}`. The app must never crash from a missing/unplugged drive,
  including mid-download `IOException`s (catch, log at INFO, move on).
- `GET /api/status` → `{"storage":"ONLINE"|"OFFLINE","network":"ONLINE"|"OFFLINE","hostAddresses":[...],"rootLabel":...,"freeSpaceBytes":...,"totalSpaceBytes":...}`.
  Always 200 (this endpoint describes state, it doesn't 503). Storage fields null when
  storage offline; network fields always populated.

## Network detection (implemented in Part 1.5)

- The HTTP server always starts regardless of network availability — network down is a
  reportable state, never a startup blocker or a reason to exit/delay binding.
- `NetworkMonitor` (package `network`) determines state via an injectable
  `NetworkInterfaceProvider` wrapping `NetworkInterface.getNetworkInterfaces()`. An interface
  is usable if up, non-loopback, non-virtual, with ≥1 non-link-local address → network
  `ONLINE`. Of those interfaces' addresses, only IPv4 site-local ones are collected into
  `hostAddresses` (what a phone on the LAN can actually browse to).
- Re-checked on the SAME 10-second `@Scheduled` poll as `DriveLocator`, inside
  `DriveScanScheduler` (one scheduler, two private methods — `scanStorage()` /
  `scanNetwork()` — do not split into a second `@Scheduled` bean). State held in
  `NetworkStatusHolder` (`AtomicReference<NetworkStatus>`). Logs INFO only on found→lost /
  lost→found transitions, including addresses on network-up — never every poll.

## Workflow rules — read carefully

- Build this project in the PARTS defined below, strictly in order.
- At the end of each part: run all tests, give a short summary of what was built, list any
  manual steps the user must do, then **STOP** and say "Part N complete — commit and push to
  GitHub now" with a suggested commit message. Claude does not commit/push — the user does.
  Do NOT start the next part until the user says "continue" or "next part".
- If a part turns out to need something from a later part, note it as a TODO comment and
  move on — do not jump ahead.
- Write unit tests as you go, not at the end. Every part must compile and pass tests before
  it's declared complete.
- Keep the README updated in every part (setup steps, how to run, API docs).
- If anything in the spec is ambiguous, ask before implementing — don't guess silently.
  (Decided so far: flat folder layout, no `hddcloud/` wrapper — see above.)

## Parts

Order: Part 1 → Part 1.5 → Part 2 → 3 → 4 → 5 → 6 → 7 → 8.

- **Part 1 — Project skeleton + drive detection.** DONE. Maven Spring Boot skeleton (web,
  validation, actuator), Vite React placeholder, `DriveLocator` + polling + root holder,
  `GET /api/status`, `scripts/setup-drive.md`, config keys `storage.volume-label`,
  `storage.marker-uuid`, `storage.data-folder`.
- **Part 1.5 — Network state detection.** DONE. See "Network detection" section above.
- **Part 2 — SafePathResolver + directory listing.** DONE. `SafePathResolver`
  (`security` package) per security reqs above: resolve against root → `.normalize()` →
  `startsWith(root)` check → `toRealPath()` re-check against `root.toRealPath()` for existing
  files (symlink defeat) → null-byte check up front. Central `@RestControllerAdvice`
  (`ApiExceptionHandler`): `AccessDeniedException`→403, `StorageOfflineException`→503
  `{"status":"STORAGE_OFFLINE"}`, `NotFoundException`→404. `GET /api/files?path=` → JSON
  array (name, isDirectory, sizeBytes, lastModified ISO-8601), folders first then case-
  insensitive name, hide marker/hidden/system files. ArchUnit test
  (`architecture.PathConstructionArchTest`) enforcing only `SafePathResolver` calls
  `Paths.get`/`Path.of` — verified it actually fires by introducing a deliberate violation,
  confirming the failure, then removing it. Hostile-input tests (must all 403):
  `../../../Windows/System32`, `..%2f..%2fWindows`, `%2e%2e/%2e%2e/secret`,
  `folder/../../../etc`, `..\\..\\Users`, `file\0.txt`, `E:\\..\\C:\\Users`, `/etc/passwd`,
  `C:\\Windows`. Valid-input tests (must pass): `photos/trip`, `a/b/../c` (stays inside),
  empty string. Verified against a real running Tomcat (not just MockMvc) that
  `..%2f..%2fWindows` and `%2e%2e/%2e%2e/secret` arrive at `@RequestParam String` already
  URL-decoded to `../../Windows` / `../../secret` — `SafePathResolverTest` tests those decoded
  forms directly; `FilesControllerTest` additionally sends the raw encoded query string
  through `MockMvc.perform(get(URI.create(...)))` (the string-template `get(String)` overload
  does NOT decode `%2f` the way a real request does — don't use it for this kind of test).
- **Part 3 — Download (streaming + Range) and zip.** DONE. `GET /api/download?path=`:
  `StreamingResponseBody` reads via a positioned `SeekableByteChannel` in 8KB chunks (never
  Spring's `ResourceRegion`/`ResourceRegionHttpMessageConverter` shortcut - the security spec
  named `StreamingResponseBody` explicitly, so Range handling is hand-rolled in
  `RangeParser`/`ByteRange`: `bytes=start-end` / `start-` / `-suffixLength`, first range only
  if multiple given, malformed syntax ignored (serves whole file), out-of-bounds throws
  `RangeNotSatisfiableException` → 416 with `Content-Range: bytes */<size>` (added to
  `ApiExceptionHandler` alongside the Part 2 exceptions). `Content-Type` via
  `Files.probeContentType` (fallback `application/octet-stream`); `Content-Disposition` via
  Spring's `ContentDisposition.attachment().filename(name, UTF_8)` - verified empirically it
  emits both a `filename="=?UTF-8?Q?...?="` fallback and `filename*=UTF-8''...` RFC 5987 for
  non-ASCII names. `GET /api/zip?path=` streams via `ZipOutputStream` directly over the
  response `OutputStream` (no temp file), walked with `Files.walkFileTree` pruning hidden/
  marker subtrees via the shared `web.FileVisibility` helper (extracted from `FilesController`
  in this part so both reuse it); each entry write is individually try/caught so one bad file
  logs at INFO and the zip continues rather than aborting. `StreamingResponseBody` bodies run
  async under Spring MVC - MockMvc tests need the two-phase `perform()` →
  `andExpect(request().asyncStarted())` → `perform(asyncDispatch(result))` pattern to actually
  execute the stream and populate the response.
- **Part 4 — Upload (chunked + resumable), mkdir, delete, rename.** `POST /api/upload/init`
  → `{uploadId, receivedChunks:[]}`; `PUT /api/upload/{uploadId}/chunk/{index}` streams to
  `.uploads-tmp` on the HDD; `POST /api/upload/{uploadId}/complete` verifies + atomic same-
  volume move; `GET /api/upload/{uploadId}` status for resume. 409 on existing target unless
  `overwrite=true`. Scheduled cleanup of stale incomplete uploads >24h. `POST /api/mkdir`,
  `DELETE /api/files?path=` (recursive requires `recursive=true` flag), `PUT /api/rename`.
- **Part 5 — Auth (single user, JWT).** Username + bcrypt hash from env/`application.yml`
  (never plaintext in repo). `POST /api/auth/login` → HS256 JWT, 24h expiry, secret from env.
  All `/api/**` except `/api/auth/login` and `/api/status` require `Authorization: Bearer`.
  In-memory rate limiting: lock 15 min after 5 failed attempts. Stateless sessions, CORS
  same-origin, CSRF disabled (JWT, no cookies).
- **Part 6 — React frontend.** Login → File Browser. Breadcrumbs, folders-first listing with
  icons, human-readable sizes, refresh. Actions: download file/folder-as-zip, chunked upload
  with per-file progress + resume, new folder, rename, delete (confirm; extra confirmation
  for non-empty folders). Storage offline banner, poll `/api/status` every 10s. Image preview
  + video playback via range-enabled download URL. Mobile-first, dark theme. JWT in memory +
  `sessionStorage` fallback, auto-redirect to login on 401. Build script copies
  `frontend/dist/` into `backend/src/main/resources/static/`; SPA fallback for unknown
  non-API GET routes.
- **Part 7 — Windows service + packaging.** Fat JAR with bundled frontend. WinSW XML
  (service name HDDCloud, auto start, log rotation, dedicated low-privilege user — document
  creation + NTFS perms scoped to the HDD data folder only), install/uninstall `.bat`,
  `DEPLOYMENT.md`. Actuator health wired for the service wrapper. Final README polish:
  architecture diagram (ASCII), screenshots placeholder, security design section
  (SafePathResolver + threat model).
- **Part 8 — Expiring share links.** Registered, NOT YET BUILT. Runs after Part 7 (depends on
  Part 5 auth + Part 3 streaming downloads). Authenticated `POST /api/share` {path,
  expiresInHours, downloadOnly:true} → share URL with a signed HMAC token encoding
  path+expiry+random token ID, no server-side session needed to validate. `GET /share/{token}`
  is public: file share shows name/size + download button via the existing Range-enabled
  download pipeline; folder share is a read-only listing with per-file download.
  Invalid/expired token → clean error page, HTTP 410 for expired. Share access is read-only
  by construction — tokens must never authorize upload/delete/rename/mkdir, and paths from
  tokens still go through `SafePathResolver` like all other input. `DELETE
  /api/share/{tokenId}` (authenticated) revokes via a denylist of token IDs persisted to a
  JSON file in the app's working data folder + cached in memory. HMAC secret from env, kept
  separate from the JWT secret. Tests: expired/tampered/revoked token rejected, folder share
  can't escape root, share token rejected on any write endpoint.

## General quality bar

- Meaningful package structure (`config`, `storage`, `network`, `security`, `upload`, `web`),
  constructor injection, no field `@Autowired`.
- No TODO left without a comment explaining it. No dead code. No commented-out blocks.
- Log with SLF4J: INFO for lifecycle events (drive found/lost), WARN for rejected paths
  (include the offending input), never log file contents or tokens.

## Decisions made while implementing (not fully specified upstream)

- Spring Boot version pinned to `3.3.4` (spec just said "3.x").
- Poll interval (10s) and marker filename (`.cloudstorage-id`) are hardcoded constants, not
  `application.yml` keys — spec's config list only names `volume-label`, `marker-uuid`,
  `data-folder`.
- `DriveLocator` auto-creates the `data-folder` subfolder if the drive/marker check passes
  but the folder doesn't exist yet (rather than treating it as "not found").
- Frontend dev server pinned to port 5175 in `vite.config.js` / `.claude/launch.json`
  (5173/5174 already used by sibling projects on this machine).
- Part 1 frontend placeholder uses plain inline styles / plain CSS — the Tailwind-vs-plain-
  CSS choice for the real UI is still open, to be settled before Part 6.
- Network detection (Part 1.5) lives in its own `network` package rather than inside
  `storage` — distinct concern (interfaces vs. filesystem), even though both are polled from
  the single `DriveScanScheduler` in `storage` per the "one scheduler, two checks" directive.
- `AccessDeniedException` and `StorageOfflineException` (Part 2) are custom unchecked classes
  (not `java.nio.file.AccessDeniedException`, which is checked and awkward to throw from deep
  call chains) — no Spring Security dependency exists yet (added Part 5), so there's no
  built-in unchecked `AccessDeniedException` to reuse either.
- `GET /api/files` treats a resolved path that exists but isn't a directory the same as
  "doesn't exist" → 404 (spec didn't say what a file-not-folder listing request should do;
  404 was the simplest defensible default over introducing a new response shape).
  `sizeBytes` is `0` for directories (recursive size was out of scope for this part).
- `DriveLocator.MARKER_FILE_NAME` was widened from private to a public constant so the
  listing filter in `FilesController` can reuse it instead of duplicating the string literal.
- Range parsing is fully hand-rolled (`RangeParser`) rather than delegating to Spring's
  `HttpRange`/`ResourceRegion` support, since the security spec explicitly named
  `StreamingResponseBody` as the download mechanism and `ResourceRegion` is a different,
  higher-level Spring MVC feature that bypasses manual streaming entirely.
  `RangeNotSatisfiableException` (416) follows the same custom-exception-plus-central-handler
  pattern as the Part 2 exceptions rather than a one-off in the controller.
  "Skip files that error mid-zip" is implemented as one try/catch per zip entry with no
  attempt to distinguish "this file failed to read" from "the client disconnected" (both just
  log at INFO and move to the next entry) - a real disconnect mid-zip means every remaining
  entry logs once and fails fast on the write, which is bounded by folder size and was judged
  simpler and more honest than trying to detect broken-pipe specifically.
