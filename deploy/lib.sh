#!/usr/bin/env bash
# Shared helpers for the deploy scripts (LCV-HU-44, D69).

# Loads an app config file (deploy/apps/<app>.conf) and checks the required parameters.
load_app_conf() {
  local conf="$1"
  if [[ -z "$conf" || ! -f "$conf" ]]; then
    echo "Error: no existe el archivo de configuración de la app: '${conf}'." >&2
    return 1
  fi
  # shellcheck source=/dev/null
  source "$conf"
  local name
  for name in APP_NAME PORT DOMAIN DB_NAME; do
    if [[ -z "${!name:-}" ]]; then
      echo "Error: falta ${name} en ${conf}." >&2
      return 1
    fi
  done
  if [[ ! "$APP_NAME" =~ ^[a-z][a-z0-9_-]*$ ]]; then
    echo "Error: APP_NAME solo admite minúsculas, números, '-' y '_' (empieza con letra): '${APP_NAME}'." >&2
    return 1
  fi
  if [[ ! "$PORT" =~ ^[0-9]+$ ]]; then
    echo "Error: PORT debe ser un número: '${PORT}'." >&2
    return 1
  fi
}
