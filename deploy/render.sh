#!/usr/bin/env bash
# Renders the per-app server files from the templates (LCV-HU-44, D69).
# Usage: deploy/render.sh deploy/apps/lacava.conf [out-dir]
# Output (default deploy/out/<app>/): <app>.service, <app>.nginx.conf, <app>.http.nginx.conf, <app>.env.example
# Only ${APP_NAME}, ${PORT}, ${DOMAIN} and ${DB_NAME} are replaced; Nginx variables ($uri, $host...) stay as they are.
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "$DEPLOY_DIR/lib.sh"

load_app_conf "${1:-}"
OUT_DIR="${2:-$DEPLOY_DIR/out/$APP_NAME}"
mkdir -p "$OUT_DIR"

render() {
  sed -e "s|\${APP_NAME}|${APP_NAME}|g" \
      -e "s|\${PORT}|${PORT}|g" \
      -e "s|\${DOMAIN}|${DOMAIN}|g" \
      -e "s|\${DB_NAME}|${DB_NAME}|g" \
      "$1" > "$2"
}

render "$DEPLOY_DIR/systemd/lacava.service.template" "$OUT_DIR/$APP_NAME.service"
render "$DEPLOY_DIR/nginx/site.conf.template" "$OUT_DIR/$APP_NAME.nginx.conf"
render "$DEPLOY_DIR/nginx/site-http.conf.template" "$OUT_DIR/$APP_NAME.http.nginx.conf"
render "$DEPLOY_DIR/env/lacava.env.example" "$OUT_DIR/$APP_NAME.env.example"

echo "Archivos generados en $OUT_DIR:"
ls -1 "$OUT_DIR"
