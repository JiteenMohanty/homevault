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
- **Part 4 — Upload (chunked + resumable), mkdir, delete, rename.** DONE. `upload` package:
  `UploadSession` (in-memory only, `ConcurrentHashMap`-backed `UploadSessionStore` - no DB per
  spec; chunk files on disk are the durable record, the session is just coordination state for
  the *current* client attempt), `UploadService` (business logic), `UploadCleanupScheduler`
  (hourly, disk-timestamp-based so it survives restarts - see decisions below). `POST
  /api/upload/init` `{path, fileName, totalSizeBytes, chunkSizeBytes}` → sanitizes fileName via
  `SafePathResolver.sanitizeFilename` (new method, see below), creates
  `.uploads-tmp/<uploadId>/` inside the storage root (same volume as the eventual target, so
  the final move can be `ATOMIC_MOVE`). `PUT /api/upload/{uploadId}/chunk/{index}` streams the
  raw request body via `HttpServletRequest.getInputStream()` directly to
  `.uploads-tmp/<uploadId>/chunk-<index>` (never buffered as a byte array) - chunks can arrive
  in any order, each keyed by index, re-PUT overwrites. `POST
  /api/upload/{uploadId}/complete?overwrite=` verifies all chunks 0..N-1 present (else 400),
  concatenates them in order into an assembled temp file, `Files.move(...,
  StandardCopyOption.ATOMIC_MOVE)`s onto the target (409 if target exists and
  `overwrite!=true`), deletes the scratch folder, removes the session. `GET
  /api/upload/{uploadId}` → status/receivedChunks/totalChunks for resume, 404 if unknown -
  every upload endpoint looks up `uploadId` in the session store FIRST, before touching any
  path, so an unknown/forged uploadId never reaches the filesystem as a folder name. `POST
  /api/mkdir` (creates parents, 409 if target exists), `DELETE /api/files?path=&recursive=`
  (409 on non-empty folder without `recursive=true`, best-effort `storage.FileTreeDeleter` for
  the actual recursive delete), `PUT /api/rename` `{path, newName}` (newName sanitized via
  `sanitizeFilename`, 409 if target exists). Deleting/renaming the root itself (`path=""`) is
  explicitly rejected with 400 rather than silently doing something structurally wrong (see
  decisions below).
  - `SafePathResolver.sanitizeFilename(String)` (new): extracts just the basename via
    `Path.of(name).getFileName()` (inside `SafePathResolver`, so it stays ArchUnit-compliant -
    this was the resolution to a real tension between security req #1 "only SafePathResolver
    touches Paths.get" and security req #3 "sanitize via Paths.get(name).getFileName()"),
    silently stripping any embedded traversal/directory components, then rejects
    (`InvalidFilenameException` → 400) empty/blank, `.`/`..` (needed - a "sanitized" filename
    of ".." would let a later `dir.resolve(name)` escape `dir`, even though it passed the
    basename extraction), trailing dot/space, and Windows reserved device names
    (case-insensitive, matched on the part before the first dot so `CON.txt` is caught too).
- **Part 5 — Auth (single user, JWT).** DONE. `security` package: `SecurityProperties`
  (`username`, `password-hash` from `${AUTH_PASSWORD_HASH:}`, `jwt-secret` from
  `${JWT_SECRET:}`; `username`/`jwtSecret` are `@NotBlank` so a missing/empty secret fails
  startup fast via config validation - clearer than letting it fail deep inside
  `Keys.hmacShaKeyFor`, though that would also catch a too-short-but-present secret).
  `JwtService` (HS256, 24h expiry, `io.jsonwebtoken`/jjwt 0.12.x, takes an injectable `Clock`
  so expiry is testable without sleeping - `.clock(() -> Date.from(clock.instant()))` on the
  parser builder makes validation use the SAME clock as generation). `LoginRateLimiter`
  (in-memory `ConcurrentHashMap`, per-username lockout: 5 failures → 15 min lock, including
  correct-password attempts during the lock; keyed by username not IP since it's a single-
  user app; also takes an injectable `Clock`). `AuthService` (checks username + bcrypt match,
  tolerates an unconfigured/malformed `password-hash` by catching
  `IllegalArgumentException` → graceful reject rather than 500). `AuthenticationFailedException`
  (401, reused for bad-username/bad-password/locked-account uniformly - deliberately no
  distinction in the response, so a client can't fingerprint *why* a login failed).
  `JwtAuthFilter extends OncePerRequestFilter`: reads `Authorization: Bearer`, validates,
  sets `SecurityContextHolder`'s authentication on success; on any `JwtException` (malformed/
  tampered/expired) just leaves the request unauthenticated rather than throwing - `Security
  Config`'s rules + entry point turn that into a uniform 401 for protected paths.
  `SecurityConfig` (`@EnableWebSecurity` implicit via `spring-boot-starter-security`):
  stateless sessions, CSRF disabled, `/api/auth/login` + `/api/status` permitAll, `/api/**`
  authenticated, everything else (frontend shell, actuator) permitAll,
  `addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)`,
  `authenticationEntryPoint` writes the same `{"status":"UNAUTHORIZED"}` body used by the
  login-failure exception handler. **No CORS configuration at all** - not permissive, not
  restrictive, just absent - because the frontend is always same-origin (served by this
  backend in prod; via the Vite dev-server proxy in dev, so the browser never makes a
  cross-origin call even locally). `BackendApplication` excludes
  `UserDetailsServiceAutoConfiguration` since nothing uses Spring Security's default user-
  store machinery (pure custom JWT filter) - without this it logs a confusing "generated
  security password" line every startup. `AuthController`: `POST /api/auth/login`. Bcrypt
  hash generation: `security.PasswordHashCli` (plain `main()`, not a Spring bean) run via the
  new `exec-maven-plugin` (`mvn compile exec:java -Dexec.mainClass=...
  -Dexec.args="<password>"`) - reuses `spring-security-crypto` already on the classpath rather
  than adding a new dependency or an external tool.
  **Retrofitting existing tests**: adding `spring-boot-starter-security` means `@WebMvcTest`
  slices now need the security bean graph to be constructible even when not testing auth,
  because `JwtAuthFilter` implements `Filter` and `@WebMvcTest` auto-detects `Filter` beans
  regardless of `@AutoConfigureMockMvc(addFilters = false)` (that setting stops the filter
  from being *applied*, not from needing to *exist*). Fix applied to all four pre-Part-5
  `@WebMvcTest` classes: add `@AutoConfigureMockMvc(addFilters = false)` (they test their own
  controller's logic, not auth) plus `@Import({JwtAuthFilter.class, JwtService.class,
  ClockConfig.class})` + `@EnableConfigurationProperties(SecurityProperties.class)` so the
  filter's dependency chain resolves. Also added `src/test/resources/application.yml` with a
  fixed 32+-byte test secret and a real (CLI-generated, not hand-typed) bcrypt hash for
  `test-password`, since `security.jwt-secret` being `@NotBlank` means EVERY Spring context in
  the test suite needs a valid value or the context fails to load - this affects `@SpringBootTest`
  contexts too, not just slices. New `security.SecurityIntegrationTest` (`@SpringBootTest` +
  real `@AutoConfigureMockMvc`, no `addFilters=false`) exercises the actual filter chain for
  the spec's required no-token/bad-token/expired-token/happy-path matrix against `/api/files`
  (mocked storage-offline, so a `503` - not `401` - proves the request reached the
  controller), plus the login endpoint itself.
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
- Upload session tracking is a plain in-memory `ConcurrentHashMap` (`UploadSessionStore`), not
  a database or a JSON sidecar file — consistent with "no database" and with the existing
  `StorageRootHolder`/`NetworkStatusHolder` pattern of ephemeral coordination state backed by
  the filesystem as the real source of truth. Consequence: resume works across a network drop
  within the same server process, not across a server restart (the chunk *files* survive a
  restart, but the session object doesn't — a client would just re-`/init`).
  `UploadCleanupScheduler` compensates for this at the edges by reading disk timestamps
  directly rather than session-creation time, so orphaned scratch folders from a previous
  process still get swept up after 24h even with no session left to reference them.
- `.uploads-tmp` is hidden from `/api/files` listings and zip exports (via `FileVisibility`,
  which now also depends on `upload.UploadSession` for the folder-name constant — consistent
  with the existing `web`→`storage`/`security` dependency direction, not circular) but is
  **not** specially blocked from direct operations like `DELETE /api/files?path=.uploads-tmp`.
  `SafePathResolver` only enforces "stays inside the root," not "stays outside reserved
  subfolders" — going further would need endpoint-specific denylisting the spec didn't ask
  for. Low risk for a single-user personal app; noted here in case it matters later.
- `BadRequestException` (400) and `ConflictException` (409) are generic/reusable rather than
  one exception class per validation rule (rename-root, delete-root, chunk-index-out-of-range,
  missing-chunks-at-complete for the former; mkdir-exists, delete-nonempty, rename-target-
  exists, upload-complete-target-exists for the latter) — same custom-exception-plus-central-
  handler shape as the Part 2/3 exceptions, just consolidated since the response body doesn't
  need to distinguish *which* 400 or *which* 409 (the endpoint and message already do).
- `FileEntry` gained a static `of(Path)` factory (used by listing, mkdir, rename, and upload
  complete) to stop duplicating the "stat a path into a FileEntry" logic that was previously
  private to `FilesController`.
- mkdir uses `Files.createDirectories` (parents included) rather than single-level
  `createDirectory`, since a "New Folder" UI action shouldn't fail just because an intermediate
  segment doesn't exist yet — purely additive, no overwrite/delete risk.
- jjwt (`io.jsonwebtoken`) 0.12.6 chosen for JWT handling over Spring's own OAuth2 resource-
  server JWT support — this app has one hardcoded HS256 secret and one user, not a real OAuth2
  issuer/JWKS setup, so jjwt's direct `Jwts.builder()/Jwts.parser()` API is a much closer match
  to what's actually needed than pulling in the OAuth2 resource server machinery.
- `LoginRateLimiter` locks out a *username*, not a client IP/address. Reasoning: single-user
  app, so there's exactly one account worth protecting either way, and IP-keying is trivially
  bypassed by rotating source addresses while also risking locking out the legitimate user from
  behind a shared/NAT'd IP. Tradeoff noted, not hidden: an attacker who knows the username
  `admin` (the default) can repeatedly lock out the real user for 15 minutes at a time - judged
  acceptable for a personal LAN app where the bigger win is simplicity ("simple in-memory
  counter" is the literal spec wording).
- `JwtService` and `LoginRateLimiter` both take an injected `java.time.Clock`
  (`config.ClockConfig` supplies `Clock.systemUTC()` in production) specifically so token
  expiry and the 15-minute lockout window could be tested by advancing a fake clock instead of
  sleeping in tests or (worse) not testing the time-based behavior at all.
- Login failure responses are uniform across every failure mode (bad username, bad password,
  active lockout) — deliberately not leaking *why* a login failed, since e.g. a distinct
  "account locked" response would confirm to an attacker that they're bombarding a real,
  actively-targeted account.
