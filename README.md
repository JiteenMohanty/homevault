# Personal Cloud Storage Service

A self-hosted cloud storage service for a 1TB HDD plugged into a Windows PC. A Spring Boot
app runs at PC startup, detects the HDD, and serves a React web UI for browsing, uploading,
and downloading files from a phone or any device on the network.

**Stack:** Java 17 / Spring Boot 3 / Maven backend, React (Vite) frontend, no database
(filesystem is the source of truth), Windows-hosted.

## Status

**Part 3 complete: download (streaming + Range) and zip.**

- [x] Part 1 — Project skeleton + drive detection
- [x] Part 1.5 — Network state detection
- [x] Part 2 — SafePathResolver + directory listing
- [x] Part 3 — Download (streaming + Range) and zip
- [ ] Part 4 — Upload (chunked + resumable), mkdir, delete, rename
- [ ] Part 5 — Auth (single user, JWT)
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
mvn spring-boot:run
```

Starts on `http://localhost:8080`. Without a drive plugged in and configured (see
[scripts/setup-drive.md](scripts/setup-drive.md)), `/api/status` reports `OFFLINE` and the
app runs fine otherwise — it never crashes from a missing drive.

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
`StorageOfflineException`→503 `{"status":"STORAGE_OFFLINE"}`, `NotFoundException`→404.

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

## Configuration

`backend/src/main/resources/application.yml`:

```yaml
storage:
  volume-label: CLOUDHDD
  marker-uuid: <uuid — see scripts/setup-drive.md>
  data-folder: CloudData
```

## API

| Method | Path | Description |
|---|---|---|
| GET | `/api/status` | `{"storage": "ONLINE"\|"OFFLINE", "network": "ONLINE"\|"OFFLINE", "hostAddresses": [...], "rootLabel", "freeSpaceBytes", "totalSpaceBytes"}`. Always `200`. Storage fields are `null` when storage is offline; network fields are always populated. |
| GET | `/api/files?path=<relative>` | JSON array of `{name, isDirectory, sizeBytes, lastModified}`, folders first then case-insensitive by name. Empty/absent `path` lists the root. Hides the drive marker file and hidden/system files. `403` on any path outside the storage root, `503` if storage is offline, `404` if the resolved path isn't a directory. |
| GET | `/api/download?path=<relative>` | Streams the file. Supports `Range` (`206` + `Content-Range`, or `416` if unsatisfiable). `404` if not a regular file, `503` if offline, `403` outside the root. |
| GET | `/api/zip?path=<relative>` | Streams the folder as a zip built on the fly (no temp file). `404` if not a directory, `503` if offline, `403` outside the root. |
| GET | `/actuator/health` | Spring Boot health check. |

More endpoints are added in later parts (see status checklist above).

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

## Security design

**Threat model:** this app exposes a filesystem over HTTP to the open LAN (and later, via
JWT auth, to the internet). The primary risk is path traversal — a request that reads,
writes, or deletes something outside the designated storage folder. Every endpoint that
touches the filesystem from user input must go through `SafePathResolver`; see
[Path safety](#path-safety) above for the algorithm and the ArchUnit test that keeps it that
way as new endpoints (upload, delete, rename) are added in later parts. Download and zip
(Part 3) already go through it, and never buffer file contents in memory (see
[Downloads and zip](#downloads-and-zip) above).

## Roadmap notes

**Part 8 — Expiring share links** (after Part 7; depends on Part 3's streaming downloads and
Part 5's auth): authenticated `POST /api/share` issues a signed, read-only HMAC token
(path + expiry + random ID, no server-side session needed to validate); `GET /share/{token}`
is a public page serving the file/folder through the same Range-enabled download pipeline,
with paths still going through `SafePathResolver`; tokens can never authorize writes;
`DELETE /api/share/{tokenId}` revokes via a denylist persisted alongside the app; HMAC secret
is separate from the JWT secret.
