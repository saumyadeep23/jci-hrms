# Leave approval UI prototype

A standalone local demo using fictional data. It has no API, authentication, or storage integration.

From `frontend`:

- Start: `npx vite --config vite.leave-demo.config.ts`
- Open: `http://localhost:5182/leave-approval-demo.html`
- Build: `npx vite build --config vite.leave-demo.config.ts`
- Tests: `npx vitest run src/components/leave/prototype/LeaveApprovalDrawer.test.tsx`

Choose a scenario and role on the launcher before opening the drawer. Close it to choose another scenario. Reset demo restores the current scenario. The Loading scenario resolves automatically; Retrieval error supports retry. The failure checkbox preserves remarks after a simulated submission error.

The separate build outputs to `dist-leave-demo`. The ordinary application routes and build entry remain unchanged. Sample document preview uses a bundled fictional SVG; unsupported formats show a fallback.

## UAT publication (3 November 2026)

Published to `frontend/dist/leave-review-demo` using `npx vite build --config vite.leave-demo.config.ts --base=/leave-review-demo/`.

UAT URL: `https://10.0.11.100/leave-review-demo/leave-approval-demo.html`
Local verification: `http://127.0.0.1:8090/leave-review-demo/leave-approval-demo.html`

The UAT service worker navigation fallback now excludes `/leave-review-demo/`; the same exclusion is in `vite.config.ts`. Existing browsers may need to refresh the main portal once to activate the updated service worker before opening the demo. The prior deployed worker is backed up under `backups/leave-demo-uat/`.

This is a separate UI-only demo, not the live approval queue. A normal application rebuild replaces `dist`; republish the demo folder after such a build if it should remain available.
