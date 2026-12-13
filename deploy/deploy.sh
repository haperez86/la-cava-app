#!/usr/bin/env bash
# Deploys a release package built by build-release.sh (LCV-HU-44, D69). Runs on the developer PC.
# Usage: deploy/deploy.sh deploy/apps/lacava.conf deploy/out/lacava-<version>.tar.gz
# It uploads the package with scp and runs the pinned installer (/opt/deploy/remote-install-<app>) with sudo on the server, which keeps the previous version,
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
# Pinned installer (root:root, not editable by the deploy user). Install it once from deploy/remote-install.sh
# (see docs/08-despliegue.md, section 2.4). sudoers only allows: /opt/deploy/remote-install-lacava lacava 8081 *
INSTALLER="${DEPLOY_INSTALLER:-/opt/deploy/remote-install-$APP_NAME}"

echo "==> Subiendo $file a $DEPLOY_HOST"
remote_dir="$(ssh -p "$SSH_PORT" "$DEPLOY_HOST" "mktemp -d")"
# Must be exactly one absolute line: it is later used in rm -rf on the server.
if [[ -z "$remote_dir" || "$remote_dir" != /* || "$remote_dir" == "/" || "$remote_dir" =~ [[:cntrl:]] ]]; then
  echo "Error: el directorio temporal remoto no es válido." >&2
  exit 1
fi
cleanup_remote() { ssh -p "$SSH_PORT" "$DEPLOY_HOST" "rm -rf '$remote_dir'" >/dev/null 2>&1 || true; }
trap cleanup_remote EXIT
scp -P "$SSH_PORT" "$PACKAGE" "$DEPLOY_HOST:$remote_dir/$file"

echo "==> Instalando en el servidor"
# -t only with a terminal (manual use from a PC); CI has none and ssh -t would warn. The installer's sudo is NOPASSWD.
# DEPLOY_FORCE_TTY=1 forces it (used by the tests, which have no real tty).
tty_flag=()
if [[ -t 0 || "${DEPLOY_FORCE_TTY:-}" == "1" ]]; then tty_flag=(-t); fi
ssh ${tty_flag[@]+"${tty_flag[@]}"} -p "$SSH_PORT" "$DEPLOY_HOST" "sudo '$INSTALLER' '$APP_NAME' '$PORT' '$remote_dir/$file'"
echo "==> Despliegue de $file terminado"
