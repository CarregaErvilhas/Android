#!/usr/bin/env bash
# Says whether an app's version still has to be released. Reads the tags of existing
# releases on stdin, one per line, and prints what android-release.yml needs:
#
#   gh release list ... | scripts/release-version.sh carro
#   gh release list ... | scripts/release-version.sh renovaveis
set -euo pipefail

app="${1:-}"
case "$app" in
  carro|renovaveis)
    ;;
  cabosolto)
    echo "::error::cabosolto is excluded from releases here until its trip service is ported and appVersion is above 0.9.0" >&2
    exit 1
    ;;
  *)
    echo "Usage: scripts/release-version.sh <carro|renovaveis>" >&2
    exit 1
    ;;
esac

file="$(dirname "$0")/../apps/$app/build.gradle.kts"
if [ ! -f "$file" ]; then
  echo "::error::missing $file" >&2
  exit 1
fi

version=$(sed -n 's/^val appVersion = "\(.*\)"$/\1/p' "$file")
if [ "$(printf '%s\n' "$version" | wc -l | tr -d ' ')" != "1" ] || [[ ! "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)$ ]]; then
  echo "::error::$app appVersion '$version' must be a single X.Y.Z value, with Y and Z up to 99" >&2
  exit 1
fi

newest=$(sed -nE "s/^${app}-v((0|[1-9][0-9]*)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?))$/\1/p" | sort -t. -k1,1n -k2,2n -k3,3n | tail -n 1)
publish=true
if [ "$version" = "$newest" ]; then
  echo "$app $version is already out" >&2
  publish=false
elif [ -n "$newest" ] && [ "$(printf '%s\n' "$version" "$newest" | sort -t. -k1,1n -k2,2n -k3,3n | tail -n 1)" = "$newest" ]; then
  # After a revert, say. Phones do not install a lower version over a newer one.
  echo "::warning::$app $version is older than $newest, which is already out: nothing to release" >&2
  publish=false
fi

echo "version=$version"
echo "publish=$publish"
