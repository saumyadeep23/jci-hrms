# Combined CL+RH outstation toggle crash — 4 November 2026

Cause: CombinedLeavePeriodForm constructs its preview payload during rendering. Enabling outstation intent leaves departure and return empty initially; the shared outstationPayload helper called new Date('').toISOString(), raising RangeError and unmounting the page.

Fix: safely serialize incomplete/invalid instants as null while editing. Preview/submission remain disabled until valid dates, return-after-departure, address and contact are supplied. Display chronological date errors inline. Associate outstation field labels with unique input IDs for accessibility.

Validation: 11 targeted tests passed across the shared serializer, full-period combined form and RH/classic forms. The regression test enables the checkbox, fills dates partially, checks reversed dates, completes the payload, clears a date, and toggles the option off without losing the page. TypeScript, lint and frontend production build passed. No backend or database change is required.

Release output: frontend/dist-outstation-fix-release. Previous frontend: backups/outstation-render-fix-20261104/dist.
