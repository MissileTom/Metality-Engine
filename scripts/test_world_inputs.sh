#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
mkdir -p "${TMPDIR:?}/codex-scratch/metality-unbound"
dir=$(mktemp -d "${TMPDIR:?}/codex-scratch/metality-unbound/check.XXXXXXXX")
trap 'rm -f "$dir"/*.csv "$dir"/*.class "$dir"/result; rmdir "$dir"' EXIT
javac -d "$dir" CheckWorldInputs.java
cd "$dir"
printf 'x,y,z,block,light\n-1,0,0,Block{minecraft:air},5\n0,0,0,Block{minecraft:stone},0\n' >a.csv
check() { java CheckWorldInputs -1 0 0 0 0 0 a.csv "$1" >result 2>&1; }
reject() {
    if check b.csv; then echo "unexpected pass for $1"; exit 1; fi
    grep -Fq "$1" result || { cat result; exit 1; }
}
check a.csv
sed 's/},5/},13/' a.csv >b.csv
reject 'light=1'
sed 's/stone/dirt/' a.csv >b.csv
reject 'block=1'
sed '$d' a.csv >b.csv
reject 'missing'
sed 's/},5/},16/' a.csv >b.csv
reject 'invalid light'
sed 's/^0,/-1,/' a.csv >b.csv
reject 'expected 0,0,0'
cp a.csv b.csv
tail -1 a.csv >>b.csv
reject 'extra'
echo '7 world input checks passed'
