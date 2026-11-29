#!/usr/bin/env bash
# Installs a release on the server (LCV-HU-44, D69). Called by deploy.sh through ssh + sudo; travels in the package.
# Usage: sudo bash remote-install.sh <app> <port> <package.tar.gz>
# Layout: /opt/<app>/{app.jar, dist/, VERSION} and /opt/<app>/previous/ with the version that was running.
# If the new version does not answer /api/v1/health with status UP within HEALTH_TIMEOUT seconds, the previous
# version is restored and restarted, and the script exits with an error.
set -euo pipefail

APP="${1:?Uso: remote-install.sh <app> <puerto> <paquete.tar.gz>}"
PORT="${2:?Falta el puerto}"
PACKAGE="${3:?Falta el paquete}"
APP_DIR="${APP_ROOT:-/opt}/$APP"
HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-90}"
HEALTH_INTERVAL="${HEALTH_INTERVAL:-3}"
HEALTH_URL="http://127.0.0.1:$PORT/api/v1/health"

log() { echo "[$APP] $*"; }

# This script is installed as a pinned installer (root:root) and sudoers allows it only for lacava/8081: refuse anything else.
if [[ "$APP" != "lacava" || "$PORT" != "8081" ]]; then
  log "Error: este instalador solo acepta la app 'lacava' y el puerto 8081."
  exit 1
fi

# The package must be a regular file (not a symlink) that the sudo caller owns and that lives under the caller's home
# or in a mktemp directory (/tmp/tmp.*). Without sudo (tests, root console) only the regular-file check applies.
validate_package() {
  local pkg="$1" real dir owner home
  if [[ -L "$pkg" || ! -f "$pkg" ]]; then
    log "Error: el paquete debe ser un archivo regular (no un enlace simbólico): $pkg"
    return 1
  fi
  dir="$(cd "$(dirname "$pkg")" && pwd -P)" || return 1
  real="$dir/$(basename "$pkg")"
  if [[ -n "${SUDO_USER:-}" && "$SUDO_USER" != root ]]; then
    owner="$(stat -c '%U' "$real" 2>/dev/null || echo desconocido)"
    home="$(getent passwd "$SUDO_USER" 2>/dev/null | cut -d: -f6 || true)"
    if [[ "$owner" != "$SUDO_USER" ]]; then
      log "Error: el paquete debe pertenecer a $SUDO_USER (es de $owner)."
      return 1
    fi
    case "$real" in
      "${home:-/nonexistent}"/*|"${PKG_TMP_ROOT:-/tmp}"/tmp.*/*) ;;
      *) log "Error: el paquete debe estar bajo el home de $SUDO_USER o en un directorio mktemp: $real"; return 1 ;;
    esac
  fi
}
validate_package "$PACKAGE" || exit 1

# A failed restart (bad .env, unit error) must not abort the script under set -e: the health check then fails
# and the rollback runs.
restart_service() {
  if ! systemctl restart "$APP"; then
    log "Error: systemctl restart $APP falló."
  fi
}

# Reads a VERSION file; "desconocida" when it is missing.
read_version() {
  if [[ -f "$1" ]]; then tr -d '[:space:]' < "$1"; else echo desconocida; fi
}

# Waits until /api/v1/health answers 200 with "status":"UP" (La Cava health has no version field; the restart is synchronous, so the old process is gone).
wait_healthy() {
  local version="$1" waited=0 body
  while (( waited < HEALTH_TIMEOUT )); do
    if body="$(curl -fsS --max-time 5 "$HEALTH_URL" 2>/dev/null)" && [[ "$body" =~ \"status\"[[:space:]]*:[[:space:]]*\"UP\" ]]; then
      return 0
    fi
    sleep "$HEALTH_INTERVAL"
    waited=$(( waited + HEALTH_INTERVAL ))
  done
  return 1
}

# Copies jar, dist and VERSION from $1 into the app directory (dist is swapped as a whole).
install_from() {
  local src="$1"
  cp "$src/app.jar" "$APP_DIR/app.jar.new"
  mv -f "$APP_DIR/app.jar.new" "$APP_DIR/app.jar"
  rm -rf "$APP_DIR/dist.new"
  cp -R "$src/dist" "$APP_DIR/dist.new"
  rm -rf "$APP_DIR/dist.old"
  if [[ -d "$APP_DIR/dist" ]]; then mv "$APP_DIR/dist" "$APP_DIR/dist.old"; fi
  mv "$APP_DIR/dist.new" "$APP_DIR/dist"
  rm -rf "$APP_DIR/dist.old"
  cp "$src/VERSION" "$APP_DIR/VERSION"
}

fix_permissions() {
  if [[ "$(id -u)" == "0" ]]; then
    chown -R "root:$APP" "$APP_DIR"
    chmod 755 "$APP_DIR"
    find "$APP_DIR/dist" -type d -exec chmod 755 {} +
    find "$APP_DIR/dist" -type f -exec chmod 644 {} +
    chmod 640 "$APP_DIR/app.jar"
  fi
}

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
tar --no-same-owner --no-same-permissions -xzf "$PACKAGE" -C "$work"
if [[ -n "$(find "$work" -type l -print -quit)" ]]; then
  log "Error: el paquete contiene enlaces simbólicos (app.jar, VERSION, dist o cualquier otro)."
  exit 1
fi
release="$(find "$work" -mindepth 1 -maxdepth 1 -type d | head -n 1)"
if [[ -z "$release" || ! -f "$release/app.jar" || ! -f "$release/dist/index.html" || ! -f "$release/VERSION" ]]; then
  log "Error: el paquete no trae app.jar, dist/index.html y VERSION."
  exit 1
fi
new_version="$(read_version "$release/VERSION")"
mkdir -p "$APP_DIR"
# The unit reads its settings from /etc/<app>/<app>.env: without it the service cannot start, so stop before touching anything.
ENV_FILE="${ENV_ROOT:-/etc}/$APP/$APP.env"
if [[ ! -f "$ENV_FILE" ]]; then
  log "Error: no existe $ENV_FILE. Créalo desde env/lacava.env.example (root:$APP, chmod 640) antes de instalar."
  exit 1
fi
env_mode="$(stat -c '%a' "$ENV_FILE" 2>/dev/null || echo desconocido)"
if [[ "$env_mode" != "600" && "$env_mode" != "640" ]]; then
  log "Aviso: $ENV_FILE tiene permisos $env_mode; deben ser 600 o 640 (contiene secretos)."
fi

if [[ -f "$APP_DIR/app.jar" ]]; then
  old_version="$(read_version "$APP_DIR/VERSION")"
  log "Guardando la versión anterior ($old_version) en $APP_DIR/previous"
  rm -rf "$APP_DIR/previous"
  mkdir -p "$APP_DIR/previous"
  cp "$APP_DIR/app.jar" "$APP_DIR/previous/app.jar"
  cp -R "$APP_DIR/dist" "$APP_DIR/previous/dist"
  printf '%s\n' "$old_version" > "$APP_DIR/previous/VERSION"
fi

log "Instalando la versión $new_version"
install_from "$release"
fix_permissions
restart_service

if wait_healthy "$new_version"; then
  log "OK: la versión $new_version responde en $HEALTH_URL"
  exit 0
fi

log "Error: la versión $new_version no respondió en ${HEALTH_TIMEOUT}s."
journalctl -u "$APP" -n 50 --no-pager 2>/dev/null || true
if [[ ! -f "$APP_DIR/previous/app.jar" ]]; then
  log "No hay versión anterior para volver. Revisa: journalctl -u $APP"
  exit 1
fi
previous_version="$(read_version "$APP_DIR/previous/VERSION")"
log "Volviendo a la versión anterior ($previous_version)"
install_from "$APP_DIR/previous"
fix_permissions
restart_service
if wait_healthy "$previous_version"; then
  log "Se restauró la versión $previous_version. El despliegue de $new_version falló."
else
  log "Error: la versión anterior ($previous_version) tampoco responde. Revisa: journalctl -u $APP"
fi
exit 1
