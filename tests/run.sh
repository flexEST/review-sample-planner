#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
run() { java ReviewSample.java "$@"; }
expect_error() {
  needle=$1; shift
  if run "$@" > "$tmp/err.out" 2> "$tmp/err.log"; then
    echo "Unexpected success: $*" >&2; exit 1
  else
    test "$?" = 2
  fi
  test ! -s "$tmp/err.out"
  grep -F "$needle" "$tmp/err.log" >/dev/null
}
run examples/cases.tsv examples/minima.tsv 5 release-42 > "$tmp/baseline"
test "$(wc -l < "$tmp/baseline")" -eq 6
cut -f1 "$tmp/baseline" > "$tmp/ids"
printf 'id\ncase-04\ncase-01\ncase-05\ncase-03\ncase-08\n' > "$tmp/expected"
cmp "$tmp/expected" "$tmp/ids"
awk -F '\t' '
  NR > 1 {
    if (seen[$1]++ || length($4) != 64 || $4 !~ /^[0-9a-f]+$/) exit 1
    counts[$2 ":" $3]++
  }
  END {
    if (counts["accessibility:minimum"] != 1 || counts["payments:minimum"] != 2 ||
        counts["ui:fill"] != 2) exit 1
  }' "$tmp/baseline"
# Reverse both input files after their headers.
for file in cases minima; do
  awk 'NR == 1 { print; next } { a[NR] = $0 } END { for (i = NR; i >= 2; i--) print a[i] }' \
      "examples/$file.tsv" > "$tmp/$file.tsv"
done
run "$tmp/cases.tsv" "$tmp/minima.tsv" 5 release-42 > "$tmp/reordered"
cmp "$tmp/baseline" "$tmp/reordered"
run examples/cases.tsv examples/minima.tsv 5 sprint-99 > "$tmp/changed"
cut -f1 "$tmp/changed" > "$tmp/changed.ids"
if cmp -s "$tmp/ids" "$tmp/changed.ids"; then echo "Seed did not change demo selection"; exit 1; fi
expect_error 'minima total 3 exceeds budget 2' examples/cases.tsv examples/minima.tsv 2 release-42
expect_error 'budget 9 exceeds 8 available records' examples/cases.tsv examples/minima.tsv 9 release-42
expect_error 'must be a nonnegative 32-bit integer' examples/cases.tsv examples/minima.tsv 2147483648 release-42
printf 'category\tminimum\npayments\t3\n' > "$tmp/impossible.tsv"
expect_error 'minimum for payments is 3, but only 2 records are available' \
  examples/cases.tsv "$tmp/impossible.tsv" 4 release-42
printf 'category\tminimum\nunknown\t1\n' > "$tmp/impossible.tsv"
expect_error 'minimum names an unknown category' examples/cases.tsv "$tmp/impossible.tsv" 4 release-42
printf 'category\tminimum\npayments\t1\npayments\t1\n' > "$tmp/impossible.tsv"
expect_error 'duplicate minimum for: payments' examples/cases.tsv "$tmp/impossible.tsv" 4 release-42
cp examples/cases.tsv "$tmp/duplicates.tsv"
printf 'case-01\tui\n' >> "$tmp/duplicates.tsv"
expect_error 'duplicate record ID: case-01' "$tmp/duplicates.tsv" examples/minima.tsv 5 release-42
printf 'id\tcategory\ncase-ABC\n' > "$tmp/malformed.tsv"
expect_error 'expected exactly two tab-separated fields' "$tmp/malformed.tsv" examples/minima.tsv 5 release-42
printf 'category\tminimum\n' > "$tmp/empty-minima.tsv"
run examples/cases.tsv "$tmp/empty-minima.tsv" 0 release-42 > "$tmp/empty"
test "$(wc -l < "$tmp/empty")" -eq 1
echo "PASS: demo selection, per-category minimums, rank validity, reorder invariance, seed comparison, invalid inputs, and zero budget"
