# Additional Wi-Fi HRMS address — 4 November 2026

Enabled https://192.168.31.188 alongside https://10.0.11.100. Added an explicit Caddy HTTPS binding with the existing internal CA and shared HRMS routes. Added a Windows inbound TCP 443 rule restricted to local address 192.168.31.188, remote subnet 192.168.31.0/24 and Private profile. Added the exact HTTPS origin to HRMS_CORS_ALLOWED_ORIGINS in the UAT environment file and backend service environment; restarted the backend to apply it.

Verified browser HTTPS login and /api/ping on the Wi-Fi address, successful sign-in CORS preflight for the new origin, backend health UP, and the original office HTTPS API still responding. No real login was submitted. Devices must have network reachability and trust the existing HRMS internal CA. Address stability depends on the Wi-Fi DHCP assignment.

Backups: E:/jci-hrms-caddy/Caddyfile.before-wifi-20261104 and E:/UAT Configuration/hrms-backend.env.before-wifi-20261104. The canonical HRMS_PUBLIC_URL remains the office origin for generated email links.
