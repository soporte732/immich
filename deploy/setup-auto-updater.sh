#!/usr/bin/env bash
set -euo pipefail

# InstalaciÃ³n Ãºnica del botÃ³n de auto-actualizaciÃ³n dentro de un CT Proxmox con Immich (/opt/immich).
# Uso (dentro del CT como root):
#   curl -fsSL https://github.com/soporte732/immich/releases/latest/download/setup-auto-updater.sh | bash

REPO="${IMMICH_FORK_GITHUB_REPO:-soporte732/immich}"
UPDATER_URL="https://raw.githubusercontent.com/${REPO}/main/deploy/fork-updater.sh"

echo "==> [1/4] Instalando /opt/immich/fork-updater.sh..."
mkdir -p /opt/immich
curl -fsSL "$UPDATER_URL" -o /opt/immich/fork-updater.sh
chmod 755 /opt/immich/fork-updater.sh

echo "==> [2/4] Creando servicio systemd immich-fork-updater.service..."
cat >/etc/systemd/system/immich-fork-updater.service <<'EOF'
[Unit]
Description=Immich Custom Fork Auto-Updater
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
ExecStart=/opt/immich/fork-updater.sh
EOF

echo "==> [3/4] Configurando permiso sudo puntual para el usuario immich..."
if ! command -v sudo >/dev/null 2>&1; then
  apt-get update -qq && apt-get install -y -qq sudo
fi
cat >/etc/sudoers.d/immich-fork-updater <<'EOF'
immich ALL=(root) NOPASSWD: /bin/systemctl start --no-block immich-fork-updater.service
EOF
chmod 440 /etc/sudoers.d/immich-fork-updater
systemctl daemon-reload

echo "==> [4/4] Aplicando la Ãºltima versiÃ³n del fork ahora mismo..."
/opt/immich/fork-updater.sh

echo ""
echo "Listo! A partir de ahora puedes actualizar desde la Web de Immich -> Actualizaciones."
