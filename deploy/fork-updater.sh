#!/usr/bin/env bash
set -euo pipefail

# Actualizador seguro del fork de Immich dentro de un CT Proxmox (/opt/immich).
# DiseÃƒÂ±ado para ejecutarse como root vÃƒÂ­a immich-fork-updater.service o manualmente.

REPO="${IMMICH_FORK_GITHUB_REPO:-soporte732/immich}"
TARGET_FILE="/tmp/immich-fork-update-target.env"
LOG_FILE="/tmp/immich-fork-update.log"
TMP_BUNDLE="/tmp/immich-fork-deploy-next.tar.gz"
BACKUP_DIR="/opt/immich/backup-prev"
VERSION_FILE="/opt/immich/app/.fork-version"

touch "$LOG_FILE"
chmod 644 "$LOG_FILE" || true
exec > >(tee "$LOG_FILE") 2>&1

echo "=== Immich Fork Updater ($(date '+%Y-%m-%d %H:%M:%S')) ==="

TARGET_TAG=""
BUNDLE_URL=""

if [[ -f "$TARGET_FILE" ]]; then
  # shellcheck disable=SC1090
  source "$TARGET_FILE" || true
  rm -f "$TARGET_FILE"
fi

if [[ -z "$BUNDLE_URL" ]]; then
  echo "Consultando ÃƒÂºltima versiÃƒÂ³n con bundle en GitHub ($REPO)..."
  PARSED="$(curl -fsSL -H 'Accept: application/vnd.github+json' "https://api.github.com/repos/${REPO}/releases?per_page=50" | node -e '
    const fs = require("fs");
    const releases = JSON.parse(fs.readFileSync(0, "utf8"));
    const candidates = releases
      .filter(r => !r.draft)
      .map(r => {
        const a = (r.assets || []).find(x => x.name === "immich-fork-deploy.tar.gz");
        return a ? { tag: r.tag_name, url: a.browser_download_url, ts: Date.parse(r.published_at || "") || 0 } : null;
      })
      .filter(Boolean)
      .sort((a, b) => b.ts - a.ts);
    if (candidates.length > 0) {
      console.log(candidates[0].tag + "|" + candidates[0].url);
      process.exit(0);
    }
    process.exit(1);
  ')"
  TARGET_TAG="${PARSED%%|*}"
  BUNDLE_URL="${PARSED#*|}"
fi

echo "VersiÃƒÂ³n destino: ${TARGET_TAG:-desconocida}"
echo "Descargando: $BUNDLE_URL"
rm -f "$TMP_BUNDLE"
curl -fL --retry 3 --connect-timeout 15 -o "$TMP_BUNDLE" "$BUNDLE_URL"

echo "Verificando integridad del archivo .tar.gz..."
tar -tzf "$TMP_BUNDLE" >/dev/null

echo "Deteniendo immich-web.service y respaldando dist/ y www/ actuales..."
systemctl stop immich-web.service
rm -rf "$BACKUP_DIR"
mkdir -p "$BACKUP_DIR"
[[ -d /opt/immich/app/dist ]] && cp -a /opt/immich/app/dist "$BACKUP_DIR/"
[[ -d /opt/immich/app/www ]] && cp -a /opt/immich/app/www "$BACKUP_DIR/"
[[ -f "$VERSION_FILE" ]] && cp -a "$VERSION_FILE" "$BACKUP_DIR/.fork-version"

echo "Extrayendo nueva versiÃƒÂ³n en /opt/immich/app..."
rm -rf /opt/immich/app/dist /opt/immich/app/www
mkdir -p /opt/immich/app/dist /opt/immich/app/www /build
tar -xzf "$TMP_BUNDLE" -C /opt/immich/app
rm -f "$TMP_BUNDLE"
chown -R immich:immich /opt/immich/app/dist /opt/immich/app/www
[[ -d /opt/immich/geodata ]] && ln -sfn /opt/immich/geodata /build/geodata
ln -sfn /opt/immich/app/www /build/www
if [[ -n "$TARGET_TAG" ]]; then
  echo "$TARGET_TAG" > "$VERSION_FILE"
  chown immich:immich "$VERSION_FILE"
fi

echo "Iniciando immich-web.service..."
systemctl start immich-web.service

echo "Esperando respuesta de http://127.0.0.1:2283/api/server/ping (hasta 90s)..."
OK=0
for i in $(seq 1 45); do
  sleep 2
  if curl -fsS http://127.0.0.1:2283/api/server/ping >/dev/null 2>&1; then
    OK=1
    break
  fi
  echo "  esperando... (${i}/45)"
done

if [[ "$OK" -eq 1 ]]; then
  echo "OK: Immich actualizado correctamente a ${TARGET_TAG:-nueva versiÃƒÂ³n}."
  exit 0
fi

echo "ERROR: Immich no respondiÃƒÂ³ tras 30s. Ejecutando rollback automÃƒÂ¡tico..."
systemctl stop immich-web.service || true
rm -rf /opt/immich/app/dist /opt/immich/app/www
[[ -d "$BACKUP_DIR/dist" ]] && cp -a "$BACKUP_DIR/dist" /opt/immich/app/
[[ -d "$BACKUP_DIR/www" ]] && cp -a "$BACKUP_DIR/www" /opt/immich/app/
[[ -f "$BACKUP_DIR/.fork-version" ]] && cp -a "$BACKUP_DIR/.fork-version" "$VERSION_FILE"
chown -R immich:immich /opt/immich/app/dist /opt/immich/app/www
ln -sfn /opt/immich/app/www /build/www
systemctl start immich-web.service
echo "Rollback completado. Revisa: journalctl -u immich-web.service -n 80 --no-pager"
exit 1
