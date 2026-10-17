# HRMS_PUBLIC_URL

`HRMS_PUBLIC_URL` is the canonical browser-facing origin for JCI HRMS. The backend uses it for all absolute links in authentication and onboarding email; React continues to call the same-origin `/api/...` paths.

Set it in the deployment environment file, for example `deploy/windows/hrms-backend.env`:

```text
# Local (matches Vite's zero-setup HTTP development server)
HRMS_PUBLIC_URL=http://localhost:5173
# Intranet
HRMS_PUBLIC_URL=https://<approved-intranet-host>
# Pre-production
HRMS_PUBLIC_URL=https://<preprod-host>
# Production
HRMS_PUBLIC_URL=https://<production-host>
```

The value is an origin only: no path, query, fragment, or embedded credentials. A trailing slash is accepted and normalized. Production profiles require HTTPS. Local development may omit it and uses `http://localhost:5173`; every non-local environment must provide it. If local Vite HTTPS is deliberately enabled, set the value to `https://localhost:5173` as well.

Do not put a backend IP, frontend IP, load-balancer address, or this setting in the business database. DNS, TLS certificates, and load-balancer routing are infrastructure prerequisites. SMTP credentials remain separate secrets. Restart or redeploy the backend after changing the setting.
