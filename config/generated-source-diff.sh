#!/usr/bin/env bash
# Snapshot and compare the recordbuf-generated Java sources, so a codegen refactor can prove its
# output is byte-identical (or differs only in recorded shapes).
#
#   config/generated-source-diff.sh generate                     # regenerate fixtures + petstore output
#   config/generated-source-diff.sh snapshot <dir>               # copy the generated .java, .graphqls, .schema.json into <dir>
#   config/generated-source-diff.sh compare <baseline> <dir> [normalize.sed]
#
# compare exits 0 when the trees match. With a sed script, both sides are normalized by it first, so
# recorded diff shapes are folded away and any remaining diff is unexplained.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"

roots=(
  "fixtures/build/generated/sources/proto/main/recordbuf"
  "fixtures/build/generated/sources/proto/test/recordbuf"
  "samples/petstore/build/generated/sources/proto/main/recordbuf"
  "samples/petstore/build/generated/sources/proto/test/recordbuf"
)

usage() {
  sed -n '2,11p' "$0" >&2
  exit 2
}

generate() {
  (cd "$root" && ./gradlew -q clean :recordbuf-generator:installDist \
    :recordbuf-fixtures:generateProto :recordbuf-fixtures:generateTestProto)
  (cd "$root/samples/petstore" && ./gradlew -q clean generateProto generateTestProto)
}

# Remove a directory this script owns, refusing a path that could be the repo, the filesystem root
# or empty (a bad argument must never wipe more than the snapshot).
safe_rm() {
  local target="$1"
  if [[ -z "$target" || "$target" == "/" || "$target" == "$root" || "$target" == "$root/" ]]; then
    echo "refusing to remove '$target'" >&2
    return 1
  fi
  rm -rf "$target"
}

# sed -i differs between GNU (no suffix argument) and BSD (an empty suffix argument).
if sed --version >/dev/null 2>&1; then
  sed_in_place=(sed -i)
else
  sed_in_place=(sed -i '')
fi

snapshot() {
  local out="$1"
  safe_rm "$out"
  mkdir -p "$out"
  out="$(cd "$out" && pwd -P)"
  local r
  for r in "${roots[@]}"; do
    if [[ ! -d "$root/$r" ]]; then
      echo "snapshot: missing $r (run '$0 generate' first)" >&2
      return 1
    fi
    mkdir -p "$out/$r"
    rsync -a --include='*/' --include='*.java' --include='*.graphqls' --include='*.schema.json' \
      --exclude='*' --prune-empty-dirs "$root/$r/" "$out/$r/"
  done
  local java graphqls schemas
  java="$(find "$out" -name '*.java' | wc -l | tr -d ' ')"
  graphqls="$(find "$out" -name '*.graphqls' | wc -l | tr -d ' ')"
  schemas="$(find "$out" -name '*.schema.json' | wc -l | tr -d ' ')"
  if [[ "$java" -eq 0 ]]; then
    echo "snapshot: no .java files found under the generated roots" >&2
    return 1
  fi
  echo "snapshot: $java .java, $graphqls .graphqls and $schemas .schema.json files in $out"
}

compare() {
  local base="$1" cur="$2" sed_script="${3:-}"
  if [[ -z "$sed_script" ]]; then
    diff -r -u "$base" "$cur"
    return
  fi
  local tmp rc=0
  tmp="$(mktemp -d)"
  cp -R "$base" "$tmp/base"
  cp -R "$cur" "$tmp/cur"
  find "$tmp" -name '*.java' -exec "${sed_in_place[@]}" -E -f "$sed_script" {} + || rc=$?
  if [[ "$rc" -eq 0 ]]; then
    diff -r -u "$tmp/base" "$tmp/cur" || rc=$?
  fi
  rm -rf "$tmp"
  return "$rc"
}

case "${1:-}" in
  generate) generate ;;
  snapshot) [[ $# -eq 2 ]] || usage; snapshot "$2" ;;
  compare) [[ $# -ge 3 ]] || usage; compare "$2" "$3" "${4:-}" ;;
  *) usage ;;
esac
