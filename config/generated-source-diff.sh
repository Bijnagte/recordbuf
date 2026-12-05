#!/usr/bin/env bash
# Snapshot and compare the recordbuf-generated Java sources, so a codegen refactor can prove its
# output is byte-identical (or differs only in recorded shapes).
#
#   config/generated-source-diff.sh generate                     # regenerate fixtures + petstore output
#   config/generated-source-diff.sh snapshot <dir>               # copy the generated .java trees into <dir>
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
  sed -n '2,10p' "$0" >&2
  exit 2
}

generate() {
  (cd "$root" && ./gradlew -q clean :recordbuf-generator:installDist \
    :recordbuf-fixtures:generateProto :recordbuf-fixtures:generateTestProto)
  (cd "$root/samples/petstore" && ./gradlew -q clean generateProto generateTestProto)
}

snapshot() {
  local out="$1"
  rm -rf "$out"
  mkdir -p "$out"
  out="$(cd "$out" && pwd -P)"
  local r
  for r in "${roots[@]}"; do
    if [[ -d "$root/$r" ]]; then
      mkdir -p "$out/$r"
      rsync -a --include='*/' --include='*.java' --exclude='*' --prune-empty-dirs "$root/$r/" "$out/$r/"
    fi
  done
  echo "snapshot: $(find "$out" -name '*.java' | wc -l | tr -d ' ') files in $out"
}

compare() {
  local base="$1" cur="$2" sed_script="${3:-}"
  if [[ -z "$sed_script" ]]; then
    diff -r -u "$base" "$cur"
    return
  fi
  local tmp
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' RETURN
  cp -R "$base" "$tmp/base"
  cp -R "$cur" "$tmp/cur"
  find "$tmp" -name '*.java' -exec sed -E -i '' -f "$sed_script" {} +
  diff -r -u "$tmp/base" "$tmp/cur"
}

case "${1:-}" in
  generate) generate ;;
  snapshot) [[ $# -eq 2 ]] || usage; snapshot "$2" ;;
  compare) [[ $# -ge 3 ]] || usage; compare "$2" "$3" "${4:-}" ;;
  *) usage ;;
esac
