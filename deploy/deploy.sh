#!/usr/bin/env bash
# Deploys a release package built by build-release.sh (LCV-HU-44, D69). Runs on the developer PC.
# Usage: deploy/deploy.sh deploy/apps/lacava.conf deploy/out/lacava-<version>.tar.gz
# It uploads the package with scp and runs remote-install.sh on the server, which keeps the previous version,
# copies the jar and the dist, restarts the service, waits for /api/v1/health and rolls back if it fails.
# It NEVER builds on the server: with 4 apps running, Maven and Angular can exhaust the RAM.
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "$DEPLOY_DIR/lib.sh"

load_app_conf "${1:-}"
PACKAGE="${2:-}"
if [[ -z "${DEPLOY_HOST:-}" ]]; then
  echo "Error: falta DEPLOY_HOST (usuario@servidor) en la configuración de la app." >&2
  exit 1
fi
if [[ -z "$PACKAGE" || ! -f "$PACKAGE" ]]; then
  echo "Error: no existe el paquete '$PACKAGE'. Genéralo con deploy/build-release.sh." >&2
  exit 1
fi
file="$(basename "$PACKAGE")"
if [[ "$file" != "$APP_NAME-"*.tar.gz ]]; then
  echo "Error: el paquete '$file' no es de la app '$APP_NAME'." >&2
  exit 1
fi
SSH_PORT="${SSH_PORT:-22}"
remote_dir="/tmp/deploy-$APP_NAME"

echo "==> Subiendo $file a $DEPLOY_HOST"
ssh -p "$SSH_PORT" "$DEPLOY_HOST" "rm -rf '$remote_dir' && mkdir -p '$remote_dir'"
scp -P "$SSH_PORT" "$PACKAGE" "$DEPLOY_HOST:$remote_dir/$file"

echo "==> Instalando en el servidor"
# -t: sudo can ask for the password of the deploy user.
ssh -t -p "$SSH_PORT" "$DEPLOY_HOST" \
  "cd '$remote_dir' && tar -xzf '$file' --wildcards '*/remote-install.sh' --strip-components=1 \
   && sudo bash ./remote-install.sh '$APP_NAME' '$PORT' '$remote_dir/$file'; rc=\$?; rm -rf '$remote_dir'; exit \$rc"
echo "==> Despliegue de $file terminado"
