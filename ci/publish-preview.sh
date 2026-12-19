#!/usr/bin/env bash
# Called only after the release gate has verified every required workflow.
set -euo pipefail
tag=$1
assets=$2
notes=$3
title=$4
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+-dev\.[0-9]+$ ]]
test "$GITHUB_REF" = refs/heads/main
test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
test "$(gh api "repos/$GITHUB_REPOSITORY/branches/main" --jq .commit.sha)" = "$GITHUB_SHA"
git archive --prefix="${GITHUB_REPOSITORY#*/}-$tag/" --format=zip -o "$assets/source-$tag.zip" HEAD
(
  cd "$assets"
  rm -f SHA256SUMS.txt
  sha256sum -- * > SHA256SUMS.txt
  sha256sum --strict -c SHA256SUMS.txt
)
git -c user.name=github-actions[bot] -c user.email=41898282+github-actions[bot]@users.noreply.github.com tag -a "$tag" -m "$title" "$GITHUB_SHA"
git push origin "refs/tags/$tag"
gh release create "$tag" "$assets"/* --verify-tag --draft --prerelease --latest=false --title "$title" --notes-file "$notes"
verify=$(mktemp -d)
trap 'rm -rf "$verify"' EXIT
gh release download "$tag" --dir "$verify"
diff -qr "$assets" "$verify"
(cd "$verify" && sha256sum --strict -c SHA256SUMS.txt)
test "$(gh api "repos/$GITHUB_REPOSITORY/branches/main" --jq .commit.sha)" = "$GITHUB_SHA"
gh release edit "$tag" --draft=false --prerelease --latest=false
