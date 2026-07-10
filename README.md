# Personal Cloud Storage Service

A self-hosted cloud storage service for a 1TB HDD plugged into a Windows PC. A Spring Boot
app runs at PC startup, detects the HDD, and serves a React web UI for browsing, uploading,
and downloading files from a phone or any device on the network.

**Stack:** Java 17 / Spring Boot 3 / Maven backend, React (Vite) frontend, no database
(filesystem is the source of truth), Windows-hosted.

## Status

**Part 5 complete: auth (single user, JWT).**

- [x] Part 1 — Project skeleton + drive detection
- [x] Part 1.5 — Network state detection
- [x] Part 2 — SafePathResolver + directory listing
- [x] Part 3 — Download (streaming + Range) and zip
- [x] Part 4 — Upload (chunked + resumable), mkdir, delete, rename
- [x] Part 5 — Auth (single user, JWT)
- [ ] Part 6 — React frontend
- [ ] Part 7 — Windows service + packaging
- [ ] Part 8 — Expiring share links (read-only, HMAC-signed, depends on Parts 3 & 5)

## Project structure

```
personal-cloud-storage-service/
├── backend/          Spring Boot app (REST API + will serve built frontend as static files)
├── frontend/          React app (npm run build output copied into backend static resources)
├── scripts/           Setup docs, service install scripts (added in later parts)
└── README.md
```

## Running the backend

```powershell
cd backend
$env:AUTH_PASSWORD_HASH = '<see scripts/setup-auth.md>'
$env:JWT_SECRET = '<see scripts/setup-auth.md>'
mvn spring-boot:run
```

Starts on `http://localhost:8080`. Startup fails fast if `JWT_SECRET` is missing or under 32
bytes (see [Auth](#auth) below) - everything else degrades gracefully instead of crashing:
without a drive plugged in and configured (see [scripts/setup-drive.md](scripts/setup-drive.md)),
`/api/status` reports `OFFLINE`, and without `AUTH_PASSWORD_HASH` set, login just always fails.

## Running the frontend (dev mode)

```powershell
cd frontend
npm install
npm run dev
```

Starts on `http://localhost:5175` (see `vite.config.js`) with `/api` proxied to the backend
on port 8080.

## Drive detection

The storage root is never a static config path — it's detected at runtime. See
[scripts/setup-drive.md](scripts/setup-drive.md) for how to prepare a drive so the backend
recognizes it.

Detection logic (`DriveLocator`, polled every 10 seconds):

1. Scan all filesystem roots.
2. Find one whose volume label matches `storage.volume-label` (default `CLOUDHDD`).
3. Verify a marker file `.cloudstorage-id` at that drive's root contains the UUID configured
   in `storage.marker-uuid`.
4. Use the `storage.data-folder` (default `CloudData`) subfolder inside it as the storage
   root, creating it if missing.

If no drive matches, the app holds no root and all file APIs (added in later parts) will
respond `503` with `{"status":"STORAGE_OFFLINE"}`.

## Network detection

The HTTP server always starts regardless of network availability — network being down is a
reportable state, never a startup blocker. `NetworkMonitor` runs on the same 10-second poll
as `DriveLocator` (one scheduler, two checks):

1. Enumerate network interfaces.
2. An interface counts as usable if it's up, not loopback, not virtual, and has at least one
   non-link-local address — if any such interface exists, network is `ONLINE`.
3. Of those interfaces' addresses, only IPv4 site-local ones (private LAN ranges) are
   surfaced as `hostAddresses` — the addresses a phone on the same LAN can actually browse to.

## Path safety

`SafePathResolver` is the only class in the codebase allowed to turn a user-supplied path
string into a filesystem `Path` (enforced by an ArchUnit test — everything else must call
into it instead of touching `Paths.get`/`Path.of` on request data). Algorithm:

1. If no drive is currently detected, fail closed with `STORAGE_OFFLINE` before touching input.
2. Reject inputs containing a null byte.
3. Resolve the input against the storage root and `.normalize()` the result.
4. Reject anything that doesn't start with the root after normalization (catches `..`
   traversal, absolute paths like `C:\Windows`, and directory-relative paths like
   `/etc/passwd`, which Windows resolves relative to the current drive's root, not the app's
   storage root).
5. For inputs that resolve to an existing file or folder, additionally resolve the real
   (symlink-free) path and re-verify it against the root's real path, to defeat symlink escapes.

Any rejection throws `AccessDeniedException` → HTTP `403`. All exceptions are mapped
centrally by `ApiExceptionHandler` (`@RestControllerAdvice`): `AccessDeniedException`→403,
`StorageOfflineException`→503 `{"status":"STORAGE_OFFLINE"}`, `NotFoundException`→404,
`InvalidFilenameException`→400, `BadRequestException`→400, `ConflictException`→409,
`RangeNotSatisfiableException`→416.

`SafePathResolver.sanitizeFilename` handles the other half of the security spec's path rules:
untrusted filenames (upload target names, rename targets) are reduced to a bare basename via
the same "only `SafePathResolver` touches `Paths.get`" discipline - any embedded directory
components or `..` segments are silently stripped to just the last element, then the result
is rejected (`InvalidFilenameException` → 400) if it's empty, `.`/`..`, ends in a dot or
space, or is a Windows-reserved device name (`CON`, `COM1`, etc. - matched case-insensitively
and regardless of extension).

## Downloads and zip

`GET /api/download` and `GET /api/zip` stream directly to the response — nothing is buffered
in memory or written to a temp file first.

- **Download**: `StreamingResponseBody` reads the file through a positioned
  `SeekableByteChannel` in 8KB chunks. A `Range: bytes=start-end` header (also `start-` and
  `-suffixLength` forms) is hand-parsed by `RangeParser` rather than relying on Spring's
  `ResourceRegion` machinery, so the streaming stays fully manual per the security spec.
  Satisfiable ranges get `206` + `Content-Range`; no/invalid range header serves the whole
  file as `200`; a syntactically valid but out-of-bounds range gets `416` with
  `Content-Range: bytes */<size>`. `Content-Type` is probed via `Files.probeContentType`
  (falls back to `application/octet-stream`); `Content-Disposition` is built with Spring's
  `ContentDisposition` using UTF-8, which emits both a MIME-encoded-word fallback and an
  RFC 5987 `filename*=UTF-8''...` parameter for names with spaces or Unicode.
- **Zip**: `ZipOutputStream` wraps the response `OutputStream` directly. `Files.walkFileTree`
  walks the folder, pruning hidden/marker subtrees via the same `FileVisibility` check used by
  listing. Each file/directory entry is written in its own try/catch — an entry that errors
  (unreadable file, disappears mid-walk) is skipped with a one-line INFO log; the rest of the
  zip still completes. Any `IOException` from the underlying response stream itself (client
  disconnect, drive unplugged) is caught at the outer level and logged at INFO with just the
  message — never a raw stack trace.

## Upload protocol

Chunked and resumable, so a dropped connection on mobile data doesn't mean re-uploading a
multi-GB file from scratch:

1. `POST /api/upload/init` `{path, fileName, totalSizeBytes, chunkSizeBytes}` → creates an
   in-memory `UploadSession` (server-generated `uploadId`) and a private scratch folder at
   `.uploads-tmp/<uploadId>/` inside the storage root (same volume as the final destination,
   so the eventual move can be atomic). `fileName` goes through `sanitizeFilename`.
2. `PUT /api/upload/{uploadId}/chunk/{index}` — raw request body streamed straight to
   `.uploads-tmp/<uploadId>/chunk-<index>` (via `HttpServletRequest.getInputStream()`, never
   buffered as a byte array). Chunks can arrive in any order; each is keyed by index. PUTting
   the same index again overwrites it, so a failed chunk can just be retried.
3. `GET /api/upload/{uploadId}` → `{status, receivedChunks, totalChunks}` - poll this to
   resume after a network drop and PUT whatever indices are still missing.
4. `POST /api/upload/{uploadId}/complete?overwrite=false` → verifies every chunk 0..N-1 is
   present (400 if not), concatenates them in index order into an assembled temp file, then
   `Files.move(..., ATOMIC_MOVE)`s it onto the final target. `409` if the target already
   exists and `overwrite` isn't `true`. Cleans up the scratch folder and the in-memory session
   either way once the target check has passed.

Sessions live only in memory - they're coordination state for the client's *current* attempt,
not the record of truth (the chunk files on disk are). A network drop and resume within the
same server process works; a full server restart loses the session object, so the client
would start a fresh `/init`. Abandoned scratch folders (never completed, no live session)
are swept up by `UploadCleanupScheduler`, which runs hourly and deletes any `.uploads-tmp/*`
subfolder whose *disk* last-modified time is older than 24h - it scans the filesystem
directly rather than trusting in-memory session age, so it still cleans up an upload that was
abandoned right before a server restart.

## Folder management

`POST /api/mkdir` `{path}` creates a directory (with intermediate parents, like `mkdir -p`) -
`409` if something already exists there. `DELETE /api/files?path=&recursive=` removes a file
or folder; a non-empty folder requires `recursive=true` or it's `409`. `PUT /api/rename`
`{path, newName}` renames in place (`newName` goes through `sanitizeFilename`) - `409` if the
target name is already taken. Renaming or deleting the storage root itself (`path=""`) is
rejected with `400`, not silently turned into "move root into a new subfolder of itself".

## Auth

Single user, JWT-based, stateless. See [scripts/setup-auth.md](scripts/setup-auth.md) for the
full setup walkthrough (generating the password hash and JWT secret).

- `POST /api/auth/login` `{username, password}` → `{token}`, an HS256 JWT valid 24h.
- Every `/api/**` route except `/api/auth/login` and `/api/status` requires
  `Authorization: Bearer <token>`; everything else (the frontend app shell once Part 6 lands,
  `/actuator/health`) stays open, since you can't log in from a login page that itself
  requires being logged in. `JwtAuthFilter` validates the token and populates the security
  context; missing, malformed, tampered, or expired tokens are all left unauthenticated and
  turned into a uniform `401 {"status":"UNAUTHORIZED"}` by the same entry point that also
  backs failed `/api/auth/login` attempts - no distinction is made between "no token" and "bad
  token" in the response, so a client can't fingerprint *why* it failed.
- `LoginRateLimiter` locks a username out for 15 minutes after 5 failed attempts (including
  attempts with the *correct* password during the lockout window) - keyed by username, not
  client address, since this is a single-user app with exactly one account to protect.
- Stateless sessions, CSRF disabled (JWT bearer tokens, no cookies), no CORS configuration at
  all - the frontend is always same-origin (served directly by this backend in production; via
  the Vite dev-server proxy in development, which means the browser never makes a genuinely
  cross-origin request even locally).

## Configuration

`backend/src/main/resources/application.yml`:

```yaml
storage:
  volume-label: CLOUDHDD
  marker-uuid: <uuid — see scripts/setup-drive.md>
  data-folder: CloudData

security:
  username: admin
  password-hash: ${AUTH_PASSWORD_HASH:}
  jwt-secret: ${JWT_SECRET:}
```

## API

| Method | Path | Description |
|---|---|---|
| POST | `/api/auth/login` `{username, password}` | → `{token}` (HS256 JWT, 24h). `401` on bad credentials or lockout. No auth required. |
| GET | `/api/status` | `{"storage": "ONLINE"\|"OFFLINE", "network": "ONLINE"\|"OFFLINE", "hostAddresses": [...], "rootLabel", "freeSpaceBytes", "totalSpaceBytes"}`. Always `200`. Storage fields are `null` when storage is offline; network fields are always populated. |
| GET | `/api/files?path=<relative>` | JSON array of `{name, isDirectory, sizeBytes, lastModified}`, folders first then case-insensitive by name. Empty/absent `path` lists the root. Hides the drive marker file and hidden/system files. `403` on any path outside the storage root, `503` if storage is offline, `404` if the resolved path isn't a directory. |
| GET | `/api/download?path=<relative>` | Streams the file. Supports `Range` (`206` + `Content-Range`, or `416` if unsatisfiable). `404` if not a regular file, `503` if offline, `403` outside the root. |
| GET | `/api/zip?path=<relative>` | Streams the folder as a zip built on the fly (no temp file). `404` if not a directory, `503` if offline, `403` outside the root. |
| POST | `/api/mkdir` `{path}` | Creates a directory (with parents). `409` if already exists. |
| DELETE | `/api/files?path=&recursive=` | Deletes a file or folder. `409` on a non-empty folder without `recursive=true`; `400` on deleting the root. |
| PUT | `/api/rename` `{path, newName}` | Renames in place; `newName` sanitized. `409` if target exists; `400` on renaming the root. |
| POST | `/api/upload/init` `{path, fileName, totalSizeBytes, chunkSizeBytes}` | Starts a chunked upload → `{uploadId, status, receivedChunks, totalChunks}`. |
| PUT | `/api/upload/{uploadId}/chunk/{index}` | Raw bytes body, streamed to disk. Returns current status. `400` on an out-of-range index. |
| POST | `/api/upload/{uploadId}/complete?overwrite=` | Assembles chunks and atomically moves into place → `FileEntry`. `400` if chunks are missing; `409` if target exists without `overwrite=true`. |
| GET | `/api/upload/{uploadId}` | Status + received chunk indices, for resuming after a drop. `404` if unknown. |
| GET | `/actuator/health` | Spring Boot health check. |

All routes above except `/api/auth/login`, `/api/status`, and `/actuator/health` require
`Authorization: Bearer <token>` (see [Auth](#auth)) - a missing/bad/expired token gets `401`
before the route's own logic ever runs. More endpoints are added in later parts (see status
checklist above).

## Testing

```powershell
cd backend
mvn test
```

`DriveLocator` is tested against JUnit temp directories via a fake `RootDirectoryProvider`
and `VolumeLabelResolver` (no real drive needed). `NetworkMonitor` is tested via a fake
`NetworkInterfaceProvider` covering up/down, loopback, virtual, link-local-only, and
site-local-vs-public address scenarios. `StatusController` is tested with MockMvc across all
four storage × network combinations. `SafePathResolver` is tested directly against every
hostile input from the security spec (traversal, absolute paths, null bytes, symlink escape)
plus valid inputs; `FilesController` is tested with MockMvc for listing shape/sort/hidden-
filtering, offline→503, not-found→404, and traversal→403 (including a real URL-encoded
`%2f` traversal attempt sent through the full HTTP layer to confirm the servlet container's
own decoding doesn't create a bypass). An ArchUnit test enforces that only `SafePathResolver`
may call `Paths.get`/`Path.of`. `RangeParser` is tested directly against every range form
(start-end, open-ended, suffix, multiple ranges, malformed, inverted, out-of-bounds).
`DownloadController` is tested with MockMvc (including the two-phase
perform-then-`asyncDispatch` pattern `StreamingResponseBody` requires) for whole-file and
partial-range downloads with byte-exact body assertions, the real RFC 5987
`Content-Disposition` header for a filename with spaces and Unicode, `416` on an out-of-range
request, `404`/`503` error paths, and zip contents (nested folders, hidden/marker exclusion).
`sanitizeFilename` is tested against reserved names, trailing dot/space, `.`/`..`, and
embedded traversal (`"../../evil.txt"` → `"evil.txt"`). `UploadService` is tested directly
(no HTTP layer) for out-of-order chunk arrival assembling correctly, the resume flow (status
reflects exactly the chunks received so far), and the overwrite conflict/success paths;
`UploadController` adds an HTTP-level end-to-end test of the full init→chunk→chunk→complete
flow. `UploadCleanupScheduler` is tested by manipulating real file timestamps
(`Files.setLastModifiedTime`) to simulate a 24h-stale upload without waiting. `FilesController`
covers mkdir/delete/rename success paths, 409 conflicts, 400s for root deletion/rename, and
traversal rejection for all three. `JwtService` and `LoginRateLimiter` take an injectable
`Clock`, so token expiry and the 15-minute lockout window are tested by advancing a fake clock
rather than sleeping - `LoginRateLimiterTest` proves both the lock-after-5-failures and the
lock-expires-and-resets-after-15-minutes behavior deterministically.
`SecurityIntegrationTest` boots the full app (not a slice, and *without*
`addFilters=false`) to exercise the real filter chain end-to-end: no token, a malformed
token, a token signed with the wrong secret, and a genuinely expired token all `401`; a valid
token reaches the controller (proven by getting a `503` from the offline-mocked storage, not
a `401`); and the login endpoint itself is tested for correct/incorrect credentials. The four
pre-existing `@WebMvcTest` slices (`StatusController`/`FilesController`/`DownloadController`/
`UploadController`) now run with `@AutoConfigureMockMvc(addFilters = false)` since they test
their own endpoint's logic, not auth - `JwtAuthFilter` still has to be constructible in those
contexts (`@WebMvcTest` auto-detects `Filter` beans regardless of `addFilters`), so they
`@Import` its dependency chain explicitly.

## Security design

**Threat model:** this app exposes a filesystem over HTTP to the open LAN (and later, via
JWT auth, to the internet). The primary risk is path traversal — a request that reads,
writes, or deletes something outside the designated storage folder. Every endpoint that
touches the filesystem from user input goes through `SafePathResolver` (path resolution) or
`SafePathResolver.sanitizeFilename` (bare names for upload targets and renames); see
[Path safety](#path-safety) above for both algorithms and the ArchUnit test that enforces it.
As of Part 4, every file-touching endpoint (list, download, zip, upload, mkdir, delete,
rename) goes through one of the two. Download/zip/upload never buffer full file contents in
memory (see [Downloads and zip](#downloads-and-zip) and [Upload protocol](#upload-protocol)
above). Deleting or renaming the storage root itself is explicitly blocked (`400`), and the
chunked-upload endpoints never trust the `uploadId` path variable as a filesystem name
directly - every operation first looks it up in the in-memory session store, so an unknown or
guessed `uploadId` 404s before any path is touched.

As of Part 5, the second major risk is unauthorized access - see [Auth](#auth) above. Two
choices worth calling out: login failures never distinguish "wrong password" from "account
locked" in the response (both are a uniform `401`), so a client can't use the response to
figure out whether it's brute-forcing a real account; and the JWT secret is a hard startup
requirement (`SecurityProperties.jwtSecret` is `@NotBlank`, and even a present-but-too-short
secret fails via `Keys.hmacShaKeyFor`'s own validation) rather than a soft default, because a
broken or absent signing key silently protecting nothing is worse than the app refusing to
start.

## Roadmap notes

**Part 8 — Expiring share links** (after Part 7; depends on Part 3's streaming downloads and
Part 5's auth): authenticated `POST /api/share` issues a signed, read-only HMAC token
(path + expiry + random ID, no server-side session needed to validate); `GET /share/{token}`
is a public page serving the file/folder through the same Range-enabled download pipeline,
with paths still going through `SafePathResolver`; tokens can never authorize writes;
`DELETE /api/share/{tokenId}` revokes via a denylist persisted alongside the app; HMAC secret
is separate from the JWT secret.
