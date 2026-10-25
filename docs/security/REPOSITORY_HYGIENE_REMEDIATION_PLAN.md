# Repository hygiene remediation plan

VAPT remediation (`VAPT_READINESS_REPORT.md` RVAPT-C2 / RVAPT-L8 / RVAPT-L9). This is a **plan**,
not an action log - nothing in this document has been executed. Per the VAPT remediation task's
own explicit scope, this pass did **not** delete any file, rewrite git history, or print the
contents of any of the items below. It only added forward-looking `.gitignore` rules (see
`.gitignore`'s VAPT remediation comment) so new files of these kinds stop getting committed by
accident; the already-tracked items listed here are untouched and still exist exactly as before.

## What is tracked today and why it matters

| Path | What it is | Why it matters |
|---|---|---|
| `backups/jcihrms_pre_v144_20260928.dump` | PostgreSQL custom-format dump (2.8MB) | Content (schema-only vs. real data rows) was not verified in the VAPT readiness audit - `pg_restore` was unavailable in that session. |
| `backups/jcihrms_pre_v147_20260930.dump` | Same, 2.8MB | Same. |
| `jcihrms_clean_baseline_2026-09-20.backup` | Same, 1.8MB, repo root | Same. |
| `tmp/pdfs/jolly-1.png,jolly-2.png,singh-1.png,singh-2.png,official-1.png,official-2.png` | Images | Filenames read like real surnames rather than generic placeholders. |
| `tmp/ltc-video-review/frame-01.jpg,frame-02.jpg` | Video-review frames | May contain document/face imagery from an LTC claim review. |
| `tmp/video-review-tools/imageio_ffmpeg/...` (incl. a compiled `ffmpeg-win-x86_64-v7.1.exe` and `.pyc` files) | Third-party binary + bytecode | Not PII, but a binary/bytecode-in-source-control hygiene and supply-chain issue in its own right. |
| `outputs/leave-baseline-takeon-upload.csv` | CSV | Name implies a real bulk-upload artifact. |
| `output/pdf/ta-da-claim-bill-official-layout-sample.pdf`, `ta-da-claim-bill-sample.pdf` | Sample claim-bill PDFs | Claim bills typically carry name/ID/bank details. |
| `JCI_HRMS_CPF_Trust_Handover_Policy_Engine_UAT.docx`, `JCI_HRMS_EPF_CPF_Handover_Policy_Engine_UAT.docx`, `P7 Business Requirement Confirmation Post Master and e Service Book - simplified questions.docx` | UAT/handover documents at repo root | Belong in a document system, not a code repo; the generator scripts (`build_epf_cpf_handover.py`, `create_*_uat.py`) should be confirmed to use synthetic data only. |

## Step 1 - content review (do this before step 2; no destructive action)

For each item above, in an isolated environment, confirm whether it contains real personal data
or only synthetic/placeholder content:

- Dumps: `pg_restore -l <file>` lists the table of contents (table/row-count metadata) without
  loading any row data - start there before ever restoring one into a throwaway database for a
  closer look.
- Images/video frames: open them directly; confirm whether any show a real document, face, or
  signature versus a synthetic/stock sample.
- CSV/PDF: open and check whether the names/IDs/bank details are real or placeholder.
- `.docx` files: open and check whether any employee data referenced is real or illustrative.

## Step 2 - decide and execute, with sign-off

If **any** item is confirmed to contain real personal data:

1. Treat it as a data-exposure event under JCI's own incident process before doing anything else
   - this is a decision for whoever owns that process, not something to action unilaterally from
     this plan.
2. Rotate any credential that might appear inside a dump (even though dumps hold data, not
   secrets, by convention in this schema - confirm that assumption during the content review
   rather than skipping it).
3. Purge the confirmed-sensitive files from git history (`git filter-repo` is the current
   recommended tool; BFG Repo-Cleaner is the older alternative) - this rewrites history and
   **must** be done as a deliberate, scheduled, authorized operation with the whole team informed
   beforehand (every existing clone/fork becomes out of sync with the rewritten history).
4. Force-push the rewritten history and have every collaborator re-clone (not just `git pull`).
5. `git rm --cached` the paths covered by the new `.gitignore` rules so they stop being tracked
   going forward, as part of the same coordinated change (the `.gitignore` entries alone do not do
   this - see its own comment).

If content review finds everything here is synthetic/placeholder data, items 1-2 and the
incident-process step do not apply - only steps 3-5 (history cleanup, for repo hygiene and size
reasons) are still worth scheduling, at lower urgency.

## What this plan deliberately does not do

- It does not guess at the content of any of the files above - "the task that reads this plan"
  must perform Step 1 before anything else.
- It does not rewrite git history itself. History rewriting changes every collaborator's clone and
  invalidates any open PR/branch based on the old history - that is a team-coordinated action, not
  one a single remediation pass should take unilaterally.
- It does not delete any file from the working tree. Nothing here was removed.
