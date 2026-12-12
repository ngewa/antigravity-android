# Keeping this fork in sync with upstream

Branches:

- `main` = upstream `Yhoanes/antigravity-android` `main` + this fork's changes
  (Termux bridge patch, `.github/`).
- `feat/termux-runtime-bridge` = kept as a copy of `main`; the sync workflow
  fast-forwards it. Safe to delete once you no longer need it.
- `feat/documents-provider` was merged into `main` with strategy `ours`: upstream's
  `AgyDocumentsProvider` (stricter blocklist) supersedes it; its commits stay in history.

The **Sync upstream** workflow (every 6 h, or Actions -> Sync upstream -> Run workflow)
merges upstream into `main` (patch included), fast-forwards the patch branch, then dispatches
**Build APK**, which publishes a release `v<CORE_VERSION>-termux`.
It only ever uses `git merge`: no rebase, no force push, nothing is lost. On a
conflict it aborts, changes nothing and opens an issue with the exact commands.

Getting an APK / release right now: Actions -> **Build APK** -> Run workflow
(keep `release` ticked). When it finishes, the APK is on the Releases page as
`v<CORE_VERSION>-termux` (also attached as a workflow artifact). Or run
**Sync upstream** with `force_release` ticked.

Manual sync:

```bash
git remote add upstream https://github.com/Yhoanes/antigravity-android.git
git fetch --all
git checkout main && git merge upstream/main && git push origin main
git checkout feat/termux-runtime-bridge && git merge main && git push origin feat/termux-runtime-bridge
```

The patch is written to avoid files upstream edits every release (see the header of
`web/src/core/termux-bridge.js`), so conflicts should be rare.
