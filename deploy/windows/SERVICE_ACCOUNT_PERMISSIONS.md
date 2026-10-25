# hrms-backend Windows service account

VAPT remediation (`VAPT_READINESS_REPORT.md` RVAPT-H3): `install-hrms-backend-service.ps1` no
longer silently accepts NSSM's default of **LocalSystem**. This document describes the account
to create and exactly what to grant it - nothing more.

## 1. Create the account

A dedicated local account (or, in a domain environment, a dedicated domain service account) used
for nothing else:

```powershell
$password = Read-Host -AsSecureString 'New password for svc_hrms_backend'
New-LocalUser -Name 'svc_hrms_backend' -Password $password -PasswordNeverExpires -AccountNeverExpires `
    -Description 'Runs the JCI HRMS backend Windows service only - see deploy/windows/SERVICE_ACCOUNT_PERMISSIONS.md'
```

Do **not** add it to `Administrators`, `Power Users`, or any other privileged group. Leave it in
the default `Users` group only.

## 2. Grant the "Log on as a service" right

NSSM needs this right explicitly granted (it is not implied by any group membership above):

- `secpol.msc` → Local Policies → User Rights Assignment → "Log on as a service" → add
  `svc_hrms_backend`.
- Or via `ntrights`/`Carbon`/`NTSecurityDescriptor` PowerShell tooling if you provision this
  through a script instead.

## 3. Grant exactly these filesystem/network permissions

| Resource | Access | Why |
|---|---|---|
| Repo root's `backend\` directory (read-only) | Read & Execute | Needs to read the built jar and `pom.xml` discovery the install script already did at install time - it does not need to write here. |
| Repo root's `logs\` directory (created by the install script) | Modify (read/write/create files) | `AppStdout`/`AppStderr`/log rotation (`AppRotateFiles`) write here continuously. |
| `HRMS_STORAGE_LOCAL_DIR` (default `./uploads` under the backend working directory - `application.yml`) | Modify | Document uploads (`DocumentUploadService`/`LocalStorageServiceImpl`) are written here. |
| The env file passed as `-EnvFile` | Read-only | NSSM reads it once at process start (`AppEnvironmentExtra`) - the service account does not need write access to it, and nothing else on the box should be able to read it either (it holds the DB password). |
| Outbound TCP 5432 | Allow | PostgreSQL (`SPRING_DATASOURCE_URL`). |
| Outbound TCP 587 | Allow | SMTP (`HRMS_SMTP_HOST`/port, STARTTLS). |
| Outbound TCP 443 | Allow | Any outbound HTTPS lookups (e.g. pincode/IFSC lookup proxies cached via Caffeine - `application.yml`). |
| Inbound TCP on `server.port` (default 8080, or 443 if `SERVER_SSL_ENABLED=true`) | Allow, from the reverse proxy/ALB only | The app's own listening port. |

Everything else on the host should be **denied** to this account by default (standard Windows
ACL inheritance already does this - the table above only lists what must be explicitly granted on
top of that default).

## 4. Apply it

Either pass `-ServiceAccount '.\svc_hrms_backend' -ServiceAccountPassword <SecureString>` to
`install-hrms-backend-service.ps1` at install time, or set it after the fact on an existing
service:

```powershell
nssm set JciHrmsBackend ObjectName .\svc_hrms_backend <password>
Restart-Service JciHrmsBackend
```

## 5. Verify

```powershell
Get-WmiObject Win32_Service -Filter "Name='JciHrmsBackend'" | Select-Object Name, StartName
```

`StartName` must show `.\svc_hrms_backend` (or the domain account), never
`LocalSystem`/`NT AUTHORITY\SYSTEM`.
