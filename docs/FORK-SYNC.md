# Keeping this fork in sync with upstream

Branches:

- `main` = upstream `Yhoanes/antigravity-android` `main` + fork-only files (`.github/`).
- `feat/termux-runtime-bridge` = `main` + the Termux bridge patch.

The **Sync upstream** workflow (every 6 h, or Actions -> Sync upstream -> Run workflow)
merges upstream into `main`, merges `main` into the patch branch, then dispatches
**Build APK**, which publishes a release `v<CORE_VERSION>-termux`.
It only ever uses `git merge`: no rebase, no force push, nothing is lost. On a
conflict it aborts, changes nothing and opens an issue with the exact commands.

Manual sync:

```bash
git remote add upstream https://github.com/Yhoanes/antigravity-android.git
git fetch --all
git checkout main && git merge upstream/main && git push origin main
git checkout feat/termux-runtime-bridge && git merge main && git push origin feat/termux-runtime-bridge
```

The patch is written to avoid files upstream edits every release (see the header of
`web/src/core/termux-bridge.js`), so conflicts should be rare.
