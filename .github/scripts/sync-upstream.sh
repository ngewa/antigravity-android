#!/usr/bin/env bash
#
# sync-upstream.sh - keep this fork in step with the upstream repo without ever
# rewriting history or losing the local patch branch.
#
#   main            = upstream/main + fork-only files (this script, workflows)
#   PATCH_BRANCH    = main + local patches (merged forward, never rebased)
#
# Both steps use plain `git merge`: no force pushes, and a conflict aborts the
# merge, leaves every branch untouched and opens an issue instead.
#
# Env (all optional):
#   UPSTREAM_URL   default https://github.com/Yhoanes/antigravity-android.git
#   BASE_BRANCH    default main
#   PATCH_BRANCH   default feat/termux-runtime-bridge
#   NO_PUSH=1      do everything locally, push nothing (tests / dry run)
#   NO_GH=1        never call the gh CLI (tests)
# Writes main_changed / patch_changed / version to $GITHUB_OUTPUT when set.

set -euo pipefail

UPSTREAM_URL="${UPSTREAM_URL:-https://github.com/Yhoanes/antigravity-android.git}"
BASE_BRANCH="${BASE_BRANCH:-main}"
PATCH_BRANCH="${PATCH_BRANCH:-feat/termux-runtime-bridge}"
NO_PUSH="${NO_PUSH:-0}"
NO_GH="${NO_GH:-0}"

log() { printf '[sync] %s\n' "$*"; }
out() { [ -n "${GITHUB_OUTPUT:-}" ] && printf '%s=%s\n' "$1" "$2" >> "$GITHUB_OUTPUT" || true; }

git config user.name  "${GIT_AUTHOR_NAME:-fork-sync[bot]}"
git config user.email "${GIT_AUTHOR_EMAIL:-fork-sync@users.noreply.github.com}"

push() {
    if [ "$NO_PUSH" = "1" ]; then log "NO_PUSH: skip push of $*"; else git push origin "$@"; fi
}

open_issue() {
    local title="$1" body="$2"
    log "PROBLEM: $title"
    printf '%s\n' "$body"
    [ "$NO_GH" = "1" ] && return 0
    if gh issue list --state open --search "in:title \"$title\"" --json number --jq '.[0].number' 2>/dev/null | grep -q .; then
        log "an open issue with this title already exists, not creating another"
        return 0
    fi
    gh issue create --title "$title" --body "$body" >/dev/null || log "could not create issue (continuing)"
}

merge_or_report() {   # $1 = ref to merge, $2 = branch label for the report
    local ref="$1" label="$2"
    if git merge --no-edit "$ref"; then
        return 0
    fi
    local files
    files="$(git diff --name-only --diff-filter=U | sed 's/^/- /')"
    git merge --abort || true
    local show_ref="$ref"
    [ "$ref" = "$BASE_BRANCH" ] && show_ref="origin/$BASE_BRANCH"
    open_issue "Sync conflict: merging ${ref} into ${label}" "Automatic sync could not merge \`${ref}\` into \`${label}\`.

The merge was aborted and \`${label}\` was left exactly as it was.

Conflicting files:
${files}

Resolve locally:
\`\`\`
git remote add upstream ${UPSTREAM_URL} 2>/dev/null; git fetch --all
git checkout -B ${label} origin/${label}
git merge ${show_ref}
# fix the conflicts, then
git commit && git push origin ${label}
\`\`\`
(or ask Claude to resolve it). The next scheduled run continues from there."
    return 1
}

# ---- fetch ---------------------------------------------------------------
git remote get-url upstream >/dev/null 2>&1 || git remote add upstream "$UPSTREAM_URL"
git fetch --quiet origin "$BASE_BRANCH" "$PATCH_BRANCH"
git fetch --quiet upstream "$BASE_BRANCH"

# ---- 1. base branch ------------------------------------------------------
git checkout -q -B "$BASE_BRANCH" "origin/$BASE_BRANCH"
main_changed=false
if git merge-base --is-ancestor "upstream/$BASE_BRANCH" HEAD; then
    log "$BASE_BRANCH already contains upstream/$BASE_BRANCH"
else
    log "merging upstream/$BASE_BRANCH into $BASE_BRANCH"
    merge_or_report "upstream/$BASE_BRANCH" "$BASE_BRANCH" || { out main_changed false; out patch_changed false; exit 1; }
    push "$BASE_BRANCH"
    main_changed=true
fi
out main_changed "$main_changed"

# ---- 2. patch branch -----------------------------------------------------
git checkout -q -B "$PATCH_BRANCH" "origin/$PATCH_BRANCH"
patch_changed=false
if git merge-base --is-ancestor "$BASE_BRANCH" HEAD; then
    log "$PATCH_BRANCH already contains $BASE_BRANCH"
else
    log "merging $BASE_BRANCH into $PATCH_BRANCH"
    merge_or_report "$BASE_BRANCH" "$PATCH_BRANCH" || { out patch_changed false; exit 1; }
    push "$PATCH_BRANCH"
    patch_changed=true
fi
out patch_changed "$patch_changed"

version="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml 2>/dev/null | head -1)"
out version "${version:-unknown}"
log "done: main_changed=$main_changed patch_changed=$patch_changed version=${version:-unknown}"
