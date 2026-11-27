#!/usr/bin/env bash
set -euo pipefail

# Descarga el último release (immich-fork-deploy.tar.gz) desde tu repo de GitHub
# y lo despliega en tu CT de Proxmox con snapshot automático.
#
# Uso en el host Proxmox:
#   bash deploy-from-github.sh <CTID> <usuario/repo> [GITHUB_TOKEN]

CTID="${1:-}"
REPO="${2:-}"
TOKEN="${3:-${GITHUB_TOKEN:-}}"

if [[ -z "$CTID" || -z "$REPO" ]]; then
  echo "Uso: $0 <CTID> <usuario/repo> [GITHUB_TOKEN_SI_ES_PRIVADO]"
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

AUTH_HEADER=()
if [[ -n "$TOKEN" ]]; then
  AUTH_HEADER=(-H "Authorization: Bearer $TOKEN")
fi

echo "==> Consultando último release de https://github.com/$REPO ..."
RELEASE_JSON="$(curl -fsSL "${AUTH_HEADER[@]}" -H "Accept: application/vnd.github+json" \
  "https://api.github.com/repos/$REPO/releases/latest")"

ASSET_URL="$(printf '%s' "$RELEASE_JSON" | python3 -c '
import json, sys
data = json.load(sys.stdin)
for a in data.get("assets", []):
    if a.get("name") == "immich-fork-deploy.tar.gz":
        print(a.get("url", ""))
        break
')"

if [[ -z "$ASSET_URL" ]]; then
  echo "ERROR: No se encontró 'immich-fork-deploy.tar.gz' en el último release de $REPO."
  echo "Revisa que el workflow 'Build & Test Immich Fork (Proxmox LXC Bundle)' haya terminado en verde:"
  echo "  https://github.com/$REPO/actions"
  exit 1
fi

BUNDLE_PATH="$TMP_DIR/immich-fork-deploy.tar.gz"
echo "==> Descargando paquete de despliegue..."
curl -fsSL "${AUTH_HEADER[@]}" -H "Accept: application/octet-stream" -o "$BUNDLE_PATH" "$ASSET_URL"

bash "$SCRIPT_DIR/deploy-proxmox-lxc.sh" "$CTID" "$BUNDLE_PATH"
