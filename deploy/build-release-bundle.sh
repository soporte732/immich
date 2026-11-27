#!/usr/bin/env bash
set -euo pipefail

# Compila server + web del fork de Immich v3.0.1 y genera un paquete listo para Proxmox LXC.
# Ejecutar desde la raíz de immich-fork/ en Linux, WSL o GitHub Actions (Node 24 + pnpm).

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_FILE="${1:-$ROOT_DIR/immich-fork-deploy.tar.gz}"
STAGE_DIR="$(mktemp -d)"

trap 'rm -rf "$STAGE_DIR"' EXIT

echo "==> [1/4] Instalando dependencias con pnpm..."
cd "$ROOT_DIR"
corepack enable || true
pnpm install --frozen-lockfile

echo "==> [2/4] Compilando @immich/sdk, @immich/plugin-sdk, server y web..."
pnpm --filter @immich/sdk build
pnpm --filter @immich/plugin-sdk build
pnpm --filter immich build
pnpm --filter @immich/web build

echo "==> [3/4] Empaquetando artefactos de despliegue..."
mkdir -p "$STAGE_DIR/dist" "$STAGE_DIR/www"
cp -r "$ROOT_DIR/server/dist/." "$STAGE_DIR/dist/"
cp -r "$ROOT_DIR/web/build/." "$STAGE_DIR/www/"

echo "==> [4/4] Creando $OUT_FILE..."
tar -czf "$OUT_FILE" -C "$STAGE_DIR" dist www
echo "Listo: $OUT_FILE"
