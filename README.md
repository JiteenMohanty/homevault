# Personal Cloud Storage Service

A self-hosted cloud storage service for a 1TB HDD plugged into a Windows PC. A Spring Boot
app runs at PC startup, detects the HDD, and serves a React web UI for browsing, uploading,
and downloading files from a phone or any device on the network.

**Stack:** Java 17 / Spring Boot 3 / Maven backend, React (Vite) frontend, no database
(filesystem is the source of truth), Windows-hosted.

## Status

**Part 1 complete: project skeleton + drive detection.**

- [x] Part 1 — Project skeleton + drive detection
- [ ] Part 2 — SafePathResolver + directory listing
- [ ] Part 3 — Download (streaming + Range) and zip
- [ ] Part 4 — Upload (chunked + resumable), mkdir, delete, rename
- [ ] Part 5 — Auth (single user, JWT)
- [ ] Part 6 — React frontend
- [ ] Part 7 — Windows service + packaging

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
| GET | `/api/status` | `{"storage": "ONLINE"\|"OFFLINE", "rootLabel", "freeSpaceBytes", "totalSpaceBytes"}`. Always `200`. |
| GET | `/actuator/health` | Spring Boot health check. |

More endpoints are added in later parts (see status checklist above).

## Testing

```powershell
cd backend
mvn test
```

`DriveLocator` is tested against JUnit temp directories via a fake `RootDirectoryProvider`
and `VolumeLabelResolver` (no real drive needed). `StatusController` is tested with MockMvc
for both the online and offline branches.

## Security design

Not yet applicable — file APIs and `SafePathResolver` land in Part 2. This section will be
expanded with the full threat model once path handling exists.
