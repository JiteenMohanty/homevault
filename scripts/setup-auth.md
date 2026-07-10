# Auth Setup

The backend needs three things configured before login works: a username, a bcrypt password
hash, and a JWT signing secret. None of these should ever be committed as real values.

## 1. Generate a bcrypt password hash

Pick a password, then generate its bcrypt hash using the backend's own bundled utility (no
extra tooling needed - it reuses the `spring-security-crypto` dependency already on the
classpath):

```powershell
cd backend
mvn compile exec:java "-Dexec.mainClass=com.hddcloud.backend.security.PasswordHashCli" "-Dexec.args=your-password-here"
```

This prints a hash like `$2a$10$...`. Copy it - you won't need the plaintext password again
except to log in.

## 2. Generate a JWT signing secret

The secret must be at least 32 random bytes (HS256 requirement) - the app fails to start with
a clear error if it's missing or too short, by design. Generate one with PowerShell:

```powershell
[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))
```

## 3. Set environment variables

Set these before starting the app (however you normally set env vars for this service - a
`.env`-style mechanism, your shell profile, or the Windows service config in Part 7):

```powershell
$env:AUTH_PASSWORD_HASH = '<hash from step 1>'
$env:JWT_SECRET = '<secret from step 2>'
```

`security.username` defaults to `admin` in `application.yml` - override it there directly if
you want a different username (it isn't sensitive the way the hash/secret are).

## Verifying

```powershell
curl -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d '{"username":"admin","password":"your-password-here"}'
```

should return `{"token":"..."}`. That token is a bearer token, valid 24h:

```powershell
curl http://localhost:8080/api/files -H "Authorization: Bearer <token>"
```

Wrong credentials return `401`. Five wrong attempts for the same username lock it out for 15
minutes (even a correct password won't get through until the lock expires) - this applies
per username, not per client, since it's a single-user app.
