#!/usr/bin/env bash
set -euo pipefail

# Despliegue seguro del fork de Immich en un CT de Proxmox instalado con Community Scripts (/opt/immich).
# Uso en el host Proxmox:
#   bash deploy-proxmox-lxc.sh <CTID> /ruta/a/immich-fork-deploy.tar.gz

CTID="${1:-}"
BUNDLE="${2:-}"

if [[ -z "$CTID" || -z "$BUNDLE" ]]; then
  echo "Uso: $0 <CTID> <ruta-al-immich-fork-deploy.tar.gz>"
  exit 1
fi

if [[ ! -f "$BUNDLE" ]]; then
  echo "Error: no existe el archivo $BUNDLE"
  exit 1
fi

SNAP_NAME="pre-secret-folders-$(date +%Y%m%d-%H%M%S)"

echo "==> [1/5] Creando snapshot de seguridad '$SNAP_NAME' del CT $CTID..."
pct snapshot "$CTID" "$SNAP_NAME" --description "Backup antes de desplegar fork Immich (multiples carpetas secretas)"

echo "==> [2/5] Copiando paquete al CT $CTID..."
pct push "$CTID" "$BUNDLE" /tmp/immich-fork-deploy.tar.gz

echo "==> [3/5] Deteniendo immich-web.service y respaldando archivos previos..."
pct exec "$CTID" -- bash -euo pipefail -c '
  systemctl stop immich-web.service
  BACKUP_DIR="/opt/immich/backup-prev-$(date +%Y%m%d-%H%M%S)"
  mkdir -p "$BACKUP_DIR"
  [[ -d /opt/immich/app/dist ]] && cp -a /opt/immich/app/dist "$BACKUP_DIR/"
  [[ -d /opt/immich/app/www ]] && cp -a /opt/immich/app/www "$BACKUP_DIR/"

  rm -rf /opt/immich/app/dist /opt/immich/app/www
  mkdir -p /opt/immich/app/dist /opt/immich/app/www /build
  tar -xzf /tmp/immich-fork-deploy.tar.gz -C /opt/immich/app
  rm -f /tmp/immich-fork-deploy.tar.gz
  chown -R immich:immich /opt/immich/app/dist /opt/immich/app/www
  [[ -d /opt/immich/geodata ]] && ln -sfn /opt/immich/geodata /build/geodata
  ln -sfn /opt/immich/app/www /build/www
'

echo "==> [4/5] Iniciando immich-web.service (ejecuta migraciones automáticamente)..."
pct exec "$CTID" -- systemctl start immich-web.service

echo "==> [5/5] Verificando salud de Immich..."
sleep 6
if pct exec "$CTID" -- curl -fsS http://127.0.0.1:2283/api/server/ping; then
  echo ""
  echo "Despliegue exitoso en CT $CTID."
  echo "Si necesitas revertir en cualquier momento: pct rollback $CTID $SNAP_NAME"
else
  echo ""
  echo "ERROR: Immich no respondió al ping. Revisa logs con:"
  echo "  pct exec $CTID -- journalctl -u immich-web.service -n 80 --no-pager"
  echo "Para revertir al instante:"
  echo "  pct rollback $CTID $SNAP_NAME"
  exit 1
fi
