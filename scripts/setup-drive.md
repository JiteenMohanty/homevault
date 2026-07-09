# Drive Setup

The backend only recognizes a drive as the cloud storage volume if it passes two checks:
a matching **volume label** and a matching **marker file UUID**. This prevents the app
from ever writing to the wrong drive (e.g. a random USB stick or the system disk).

## 1. Set the volume label

The drive must be labeled `CLOUDHDD` (matches `storage.volume-label` in `application.yml`).

In PowerShell (run as Administrator), replace `X:` with your HDD's drive letter:

```powershell
Set-Volume -DriveLetter X -NewFileSystemLabel "CLOUDHDD"
```

Or via File Explorer: right-click the drive → Rename → `CLOUDHDD`.

## 2. Create the data folder

Create a `CloudData` folder at the root of the drive (matches `storage.data-folder`):

```powershell
New-Item -ItemType Directory -Path "X:\CloudData"
```

This is where all files are stored. The app will never touch anything outside this folder.

## 3. Generate a marker UUID

Generate a UUID:

```powershell
[guid]::NewGuid()
```

Copy the output (e.g. `3fa85f64-5717-4562-b3fc-2c963f66afa6`).

## 4. Write the marker file

Create a file named `.cloudstorage-id` at the **root** of the drive (not inside `CloudData`)
containing exactly that UUID, no trailing newline required:

```powershell
Set-Content -Path "X:\.cloudstorage-id" -Value "3fa85f64-5717-4562-b3fc-2c963f66afa6" -NoNewline
```

## 5. Update application.yml

Set `storage.marker-uuid` in `backend/src/main/resources/application.yml` to the same UUID:

```yaml
storage:
  volume-label: CLOUDHDD
  marker-uuid: 3fa85f64-5717-4562-b3fc-2c963f66afa6
  data-folder: CloudData
```

## Verifying

Start the backend and check:

```
GET http://localhost:8080/api/status
```

You should see `"storage": "ONLINE"` with your free/total space. If it says `OFFLINE`,
double-check the volume label, marker file location/contents, and that the UUID in
`application.yml` matches exactly (case-insensitive).
