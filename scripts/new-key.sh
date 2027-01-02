#!/usr/bin/env bash
# Makes the release signing key for one app, once, on your own computer, and uploads it to a
# per-app GitHub Actions environment. Needs openssl and gh (signed in as an admin of the repo).
# Run by one maintainer at a time when bootstrapping a new app's release environment.
#
#   scripts/new-key.sh carro
#   scripts/new-key.sh renovaveis
#
# Cabo Solto is refused on purpose: it must reuse the existing cabosolto.p12 from CaboSolto so
# phones can update without uninstalling.
#
# Keep the folder it leaves: phones only accept an update signed with the same key, and GitHub
# never gives a secret back.
set -euo pipefail
umask 077

app="${1:-}"
case "$app" in
  carro)
    cn="O Carro Eletrico"
    ;;
  renovaveis)
    cn="Renovaveis"
    ;;
  cabosolto)
    echo "Refusing to generate a new key for cabosolto: reuse the existing cabosolto.p12 from CaboSolto." >&2
    exit 1
    ;;
  *)
    echo "Usage: scripts/new-key.sh <carro|renovaveis> [output-folder]" >&2
    exit 1
    ;;
esac

repo=CarregaErvilhas/Android
environment="android-release-$app"
folder="${2:-$HOME/${app}-android-key}"

for tool in openssl gh; do
  command -v "$tool" > /dev/null || { echo "Install $tool first." >&2; exit 1; }
done
gh auth status > /dev/null || { echo "Run: gh auth login" >&2; exit 1; }
if [ -e "$folder" ]; then
  echo "$folder already exists. It may hold the app's key: I won't touch it." >&2
  exit 1
fi

# Only main may use the release environment.
gh api -X PUT "repos/$repo/environments/$environment" --input - > /dev/null <<'JSON'
{"deployment_branch_policy": {"protected_branches": false, "custom_branch_policies": true}}
JSON
# If GitHub can't say whether there is a key, set -e stops here: never replace one by mistake.
secrets=$(gh secret list -R "$repo" -e "$environment")
if grep -q '^ANDROID_KEYSTORE[[:space:]]' <<< "$secrets"; then
  echo "GitHub already has the key for $app in $environment. With another one, nobody could update: stopping here." >&2
  exit 1
fi
vars=$(gh variable list -R "$repo" -e "$environment")
if grep -q '^ANDROID_CERT_SHA256[[:space:]]' <<< "$vars"; then
  echo "GitHub already has ANDROID_CERT_SHA256 for $app in $environment. Stopping to avoid mismatched signing credentials." >&2
  exit 1
fi
policies="repos/$repo/environments/$environment/deployment-branch-policies"
existing=$(gh api --paginate "$policies" --jq '.branch_policies[] | "\(.type):\(.name)"')
unexpected=$(grep -vxF 'branch:main' <<< "$existing" || true)
if [ -n "$unexpected" ]; then
  echo "Environment $environment allows non-main refs ($unexpected). Remove them in GitHub settings before uploading signing secrets." >&2
  exit 1
fi
if ! grep -qxF 'branch:main' <<< "$existing"; then
  gh api -X POST "$policies" -f name=main -f type=branch > /dev/null
fi

mkdir "$folder"
work=$(mktemp -d)
cleanup() { rm -rf "$work"; }
trap cleanup EXIT
openssl rand -hex 24 | tr -d '\n' > "$folder/password.txt"
openssl req -x509 -newkey rsa:4096 -sha256 -days 18250 -nodes \
  -subj "/O=O Carro Eletrico/CN=$cn" -keyout "$work/key.pem" -out "$work/cert.pem" 2> /dev/null
# The older encryption is the one both macOS's openssl and Java understand. The password
# is random and long, so it doesn't weaken the file.
openssl pkcs12 -export -name "$app" -inkey "$work/key.pem" -in "$work/cert.pem" \
  -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1 \
  -passout "file:$folder/password.txt" -out "$folder/${app}.p12"
openssl x509 -in "$work/cert.pem" -outform DER | openssl dgst -sha256 | sed 's/.*= *//' | tr -d '\n' > "$folder/certificate-sha256.txt"

upload_failed() {
  cat >&2 <<RECOVERY

Upload stopped partway through. Do NOT generate a new key; finish uploading the files kept in $folder:
  openssl base64 -A -in "$folder/${app}.p12" | gh secret set ANDROID_KEYSTORE -R "$repo" -e "$environment"
  gh secret set ANDROID_KEYSTORE_PASSWORD -R "$repo" -e "$environment" < "$folder/password.txt"
  gh variable set ANDROID_CERT_SHA256 -R "$repo" -e "$environment" < "$folder/certificate-sha256.txt"
RECOVERY
}
trap upload_failed ERR

openssl base64 -A -in "$folder/${app}.p12" | gh secret set ANDROID_KEYSTORE -R "$repo" -e "$environment"
gh secret set ANDROID_KEYSTORE_PASSWORD -R "$repo" -e "$environment" < "$folder/password.txt"
gh variable set ANDROID_CERT_SHA256 -R "$repo" -e "$environment" < "$folder/certificate-sha256.txt"
trap - ERR

cat <<END

Done: GitHub can sign $app releases ($environment). Certificate SHA-256: $(cat "$folder/certificate-sha256.txt")

Now, before the first release:
  1. Save the files in $folder in your password manager, and a copy somewhere else.
  2. Check you can open them from there, then delete the folder.
Without this key there are no more updates: everyone would have to uninstall the app.
END
