#!/usr/bin/env bash
# Builds the Modrinth pack from any commit:  scripts/build-modrinth-pack.sh <commit> <output folder> [preset]
# With a preset, such as performance, the pack also holds that folder of packaging/modrinth/presets.
# Works in a temporary checkout, so your own files and uncommitted work are not touched or included.
set -euo pipefail
[[ $# == 2 || $# == 3 ]] || { echo "Usage: $0 <commit> <output folder> [preset]" >&2; exit 2; }
repo="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
commit="$(git -C "$repo" rev-parse --verify "$1^{commit}")"
preset="${3:-}"; label=""
[[ -z "$preset" ]] || label="$(tr '[:lower:]' '[:upper:]' <<<"${preset:0:1}")${preset:1}-"
mkdir -p "$2"; out="$(cd "$2" && pwd)"
java="${JAVA_HOME:-/opt/homebrew/opt/openjdk@25}/bin/java"
work="$(mktemp -d)"
trap 'cd "$repo"; git worktree remove --force "$work/src" 2>/dev/null || true; rm -rf "$work"' EXIT
git -C "$repo" worktree add --quiet --detach "$work/src" "$commit"
cd "$work/src"
[[ -f scripts/BuildModrinthPack.java ]] || { echo "Commit $commit does not contain the pack builder" >&2; exit 1; }
value() { sed -n "s/^$1=//p" gradle.properties; }
gradle --console=plain -q :mod:jar >"$work/build.log" 2>&1 || { tail -40 "$work/build.log" >&2; exit 1; }
version="$(value mod_version)"
name="Metality-Unbound-$label$version-${commit:0:7}.mrpack"
"$java" scripts/BuildModrinthPack.java "mod/build/libs/metality-mc$(value minecraft_version)-$version.jar" "$out/$name" ${preset:+"$preset"}
"$java" scripts/BuildModrinthPack.java --unpack "$out/$name" "$work/check" >"$work/check.log" || { tail -5 "$work/check.log" >&2; rm -f "$out/$name"*; exit 1; }
echo "checked: every download matches its pinned size and hashes"
echo "$out/$name"
