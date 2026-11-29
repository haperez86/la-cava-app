#!/usr/bin/env bash
# Builds the release package on the developer PC (LCV-HU-44, D69). Never run it on the server.
# Usage: deploy/build-release.sh [deploy/apps/lacava.conf]
# Output: deploy/out/<app>-<version>.tar.gz with <app>-<version>/{app.jar, dist/, VERSION, remote-install.sh}
# The version is the short commit (+ "-dirty" if the tree has changes), or the VERSION variable. The jar is the same for every profile: prod is activated by lacava.service.
# Run the tests first (./mvnw verify, npm test): this script skips them on purpose.
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "$DEPLOY_DIR/lib.sh"

load_app_conf "${1:-$DEPLOY_DIR/apps/lacava.conf}"
PROJECT_ROOT="${PROJECT_ROOT:-$(cd "$DEPLOY_DIR/.." && pwd)}"
OUT_DIR="${OUT_DIR:-$DEPLOY_DIR/out}"
VERSION="${VERSION:-$(git -C "$PROJECT_ROOT" rev-parse --short HEAD)$(git -C "$PROJECT_ROOT" diff --quiet HEAD -- 2>/dev/null || echo -dirty)}"
if [[ ! "$VERSION" =~ ^[A-Za-z0-9._+-]+$ ]]; then
  echo "Error: versión inválida: '$VERSION'." >&2
  exit 1
fi

echo "==> Backend ($VERSION)"
(cd "$PROJECT_ROOT/backend" && ./mvnw -q -DskipTests package)

echo "==> Frontend"
(cd "$PROJECT_ROOT/frontend" && npm ci && npm run build)

jar="$(find "$PROJECT_ROOT/backend/target" -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1)"
dist="$PROJECT_ROOT/frontend/dist/frontend/browser"
if [[ -z "$jar" || ! -f "$dist/index.html" ]]; then
  echo "Error: no se encontró el jar en backend/target o el build en frontend/dist/frontend/browser." >&2
  exit 1
fi

name="$APP_NAME-$VERSION"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT
mkdir -p "$stage/$name"
cp "$jar" "$stage/$name/app.jar"
cp -R "$dist" "$stage/$name/dist"
printf '%s\n' "$VERSION" > "$stage/$name/VERSION"
cp "$DEPLOY_DIR/remote-install.sh" "$stage/$name/remote-install.sh"

mkdir -p "$OUT_DIR"
tar -czf "$OUT_DIR/$name.tar.gz" -C "$stage" "$name"
echo "Paquete listo: $OUT_DIR/$name.tar.gz"
