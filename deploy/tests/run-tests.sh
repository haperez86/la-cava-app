#!/usr/bin/env bash
# Tests for the deploy files (LCV-HU-44 CA1-CA7, D69), adapted from Proto's deploy/tests/run-tests.sh.
# Nothing touches a real server: systemctl, curl, ssh, scp, mvnw and npm are fakes placed first in PATH.
# Run: bash deploy/tests/run-tests.sh
set -uo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SCRATCH="$(mktemp -d)"
trap 'rm -rf "$SCRATCH"' EXIT
FAKES="$SCRATCH/bin"
mkdir -p "$FAKES"

passed=0
failed=0
current=""

begin() { current="$1"; }
ok() { passed=$((passed + 1)); echo "  ok   $current: $1"; }
fail() { failed=$((failed + 1)); echo "  FAIL $current: $1"; }
check() { local description="$1"; shift; if "$@" >/dev/null 2>&1; then ok "$description"; else fail "$description"; fi; }
contains() { grep -qF -- "$2" "$1"; }
not_contains() { ! grep -qF -- "$2" "$1"; }
fake() { printf '#!/usr/bin/env bash\n%s\n' "$2" > "$FAKES/$1"; chmod +x "$FAKES/$1"; }

begin "syntax"
for script in "$DEPLOY_DIR"/*.sh "$DEPLOY_DIR"/tests/*.sh; do
  check "bash -n $(basename "$script")" bash -n "$script"
done

begin "line endings"
for file in "$DEPLOY_DIR"/*.sh "$DEPLOY_DIR"/tests/*.sh "$DEPLOY_DIR"/systemd/* "$DEPLOY_DIR"/nginx/* \
  "$DEPLOY_DIR"/env/* "$DEPLOY_DIR"/apps/*; do
  check "LF only in $(basename "$file")" bash -c "! grep -q \$'\r' '$file'"
done

begin "CA1 app conf"
conf="$DEPLOY_DIR/apps/lacava.conf"
check "app lacava" grep -qx "APP_NAME=lacava" "$conf"
check "port 8081" grep -qx "PORT=8081" "$conf"
check "domain" grep -qx "DOMAIN=lacava.innovaql.com" "$conf"

begin "render"
out="$SCRATCH/render"
check "render.sh exits 0" bash "$DEPLOY_DIR/render.sh" "$conf" "$out"
service="$out/lacava.service"; site="$out/lacava.nginx.conf"; env_file="$out/lacava.env.example"
check "renders the three files" test -f "$service" -a -f "$site" -a -f "$env_file"
for file in "$service" "$site" "$env_file"; do
  check "no placeholders left in $(basename "$file")" bash -c "! grep -qE '\\$\\{(APP_NAME|PORT|DOMAIN|DB_NAME)\\}' '$file'"
done

begin "CA3 systemd"
check "unprivileged user" contains "$service" "User=lacava"
check "group" contains "$service" "Group=lacava"
check "never root" not_contains "$service" "User=root"
check "EnvironmentFile" contains "$service" "EnvironmentFile=/etc/lacava/lacava.env"
check "prod profile" contains "$service" "-Dspring.profiles.active=prod"
check "runs the installed jar" contains "$service" "-jar /opt/lacava/app.jar"
check "port 8081" contains "$service" "Environment=PORT=8081"
check "restarts on failure" contains "$service" "Restart=on-failure"
check "only the EnvironmentFile reads settings (no .env next to the jar)" bash -c "! grep -v '^#' '$service' | grep -v EnvironmentFile | grep -qE '\\.env'"

begin "temporary HTTP nginx site"
httpsite="$out/lacava.http.nginx.conf"
check "renders the HTTP site" test -f "$httpsite"
check "HTTP site has the domain" contains "$httpsite" "server_name lacava.innovaql.com;"
check "HTTP site listens on 80" contains "$httpsite" "listen 80;"
check "HTTP site has no 443" bash -c "! grep -q 443 '$httpsite'"
check "HTTP site has no ssl_certificate" bash -c "! grep -q ssl_certificate '$httpsite'"
check "HTTP site serves acme-challenge" contains "$httpsite" "location /.well-known/acme-challenge/ {"
check "HTTP site uses the webroot" contains "$httpsite" "root /var/www/html;"
check "HTTP site server_tokens off" contains "$httpsite" "server_tokens off;"
check "no placeholders left in the HTTP site" bash -c "! grep -qE '\$\{(APP_NAME|PORT|DOMAIN|DB_NAME)\}' '$httpsite'"

begin "CA4 nginx"
check "domain" contains "$site" "server_name lacava.innovaql.com;"
check "http to https" contains "$site" 'return 301 https://lacava.innovaql.com$request_uri;'
check "certificate" contains "$site" "/etc/letsencrypt/live/lacava.innovaql.com/fullchain.pem"
check "serves the Angular build" contains "$site" "root /opt/lacava/dist;"
check "fallback to index.html" contains "$site" 'try_files $uri $uri/ /index.html;'
check "api proxy to 127.0.0.1:8081" contains "$site" "proxy_pass http://127.0.0.1:8081;"
check "login location exact" contains "$site" "location = /api/v1/auth/login {"
check "login rate limit" contains "$site" "limit_req zone=login burst=5 nodelay;"
check "no add_header inside locations" bash -c "awk '/location /{inside=1} inside && /add_header/{found=1} /^    }/{inside=0} END{exit found}' '$site'"
sse="$SCRATCH/sse-block.txt"
awk '/location \^~ \/api\/v1\/notifications\/stream \{/{f=1} f{print} f&&/^    }/{exit}' "$site" > "$sse"
check "SSE location exists" test -s "$sse"
check "SSE proxies to the backend" contains "$sse" "proxy_pass http://127.0.0.1:8081;"
check "SSE HTTP/1.1" contains "$sse" "proxy_http_version 1.1;"
check "SSE empty Connection header" contains "$sse" "proxy_set_header Connection '';"
check "SSE proxy_buffering off" contains "$sse" "proxy_buffering off;"
check "SSE proxy_cache off" contains "$sse" "proxy_cache off;"
check "SSE read timeout >= 1 h" bash -c "grep -qE 'proxy_read_timeout (3600s|[0-9]{5,}s|[2-9]h|1h);' '$sse'"
check "SSE path matches the backend controller" grep -rqF '/stream' "$DEPLOY_DIR/../backend/src/main/java/co/lacava/gestion/notifications"
rate="$DEPLOY_DIR/nginx/rate-limit.conf"
check "rate limit 5/min per IP and site" contains "$rate" 'limit_req_zone $binary_remote_addr$server_name zone=login:10m rate=5r/m;'
check "rejections answer 429" contains "$rate" "limit_req_status 429;"
check "server_tokens off" contains "$rate" "server_tokens off;"

begin "CA5 env example"
check "DB_URL with the database" contains "$env_file" "DB_URL=jdbc:postgresql://127.0.0.1:5432/lacava"
check "PORT 8081" grep -qx "PORT=8081" "$env_file"
check "menu seed on" grep -qx "MENU_SEED_ENABLED=true" "$env_file"
check "DB_USER present" grep -qx "DB_USER=lacava" "$env_file"
for key in DB_PASSWORD JWT_SECRET QR_SECRET ADMIN_USERNAME ADMIN_FULL_NAME ADMIN_PASSWORD \
  BUSINESS_NAME BUSINESS_TAGLINE BUSINESS_NIT BUSINESS_ADDRESS BUSINESS_PHONE; do
  check "$key present and empty" grep -qx "$key=" "$env_file"
done

begin "render fails without a required parameter"
printf 'APP_NAME=x\nPORT=1\nDOMAIN=d\n' > "$SCRATCH/broken.conf"
check "missing DB_NAME fails" bash -c "! bash '$DEPLOY_DIR/render.sh' '$SCRATCH/broken.conf' '$SCRATCH/broken' 2>'$SCRATCH/broken.err'"
check "names the missing variable" contains "$SCRATCH/broken.err" "falta DB_NAME"

# --- CA7 remote-install.sh ------------------------------------------------------------------------------------
make_package() { # make_package <dir> <app> <version>
  local stage="$SCRATCH/stage-$3"
  mkdir -p "$stage/$2-$3/dist"
  echo "jar $3" > "$stage/$2-$3/app.jar"
  echo "<html>$3</html>" > "$stage/$2-$3/dist/index.html"
  echo "$3" > "$stage/$2-$3/VERSION"
  cp "$DEPLOY_DIR/remote-install.sh" "$stage/$2-$3/"
  tar -czf "$1/$2-$3.tar.gz" -C "$stage" "$2-$3"
}
fake systemctl 'echo "systemctl $*" >> "$SCRATCH_LOG"; v=$(cat "$APP_ROOT/lacava/VERSION"); if grep -qx "$v" "$BROKEN_VERSIONS" 2>/dev/null; then echo down > "$RUNNING"; else echo "$v" > "$RUNNING"; fi'
fake curl 'echo "curl $*" >> "$SCRATCH_LOG"; v=$(cat "$RUNNING" 2>/dev/null); [ -n "$v" ] && [ "$v" != down ] || exit 7; printf "{\"status\":\"UP\",\"db\":\"UP\"}"'
fake journalctl 'exit 0'
export ENV_ROOT="$SCRATCH/etc" APP_ROOT="$SCRATCH/opt" SCRATCH_LOG="$SCRATCH/systemctl.log" RUNNING="$SCRATCH/running" BROKEN_VERSIONS="$SCRATCH/broken" HEALTH_TIMEOUT=2 HEALTH_INTERVAL=1
mkdir -p "$APP_ROOT"; : > "$BROKEN_VERSIONS"; : > "$SCRATCH_LOG"


begin "CA7 environment file"
make_package "$SCRATCH" lacava v0-noenv
check "missing env file exits with error" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/remote-install.sh' lacava 8081 '$SCRATCH/lacava-v0-noenv.tar.gz' >'$SCRATCH/noenv.out' 2>&1"
check "names the missing file" contains "$SCRATCH/noenv.out" "no existe $ENV_ROOT/lacava/lacava.env"
check "nothing installed and no restart" bash -c "! test -e '$APP_ROOT/lacava/app.jar' && ! grep -q restart '$SCRATCH_LOG'"
mkdir -p "$ENV_ROOT/lacava"; : > "$ENV_ROOT/lacava/lacava.env"; chmod 644 "$ENV_ROOT/lacava/lacava.env"
check "install with a 644 env file still succeeds" env PATH="$FAKES:$PATH" bash "$DEPLOY_DIR/remote-install.sh" lacava 8081 "$SCRATCH/lacava-v0-noenv.tar.gz"
check "warns about permissions" bash -c "env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/remote-install.sh' lacava 8081 '$SCRATCH/lacava-v0-noenv.tar.gz' 2>&1 | grep -q 'deben ser 600 o 640'"
chmod 640 "$ENV_ROOT/lacava/lacava.env"
begin "CA7 install and upgrade"
make_package "$SCRATCH" lacava v1; make_package "$SCRATCH" lacava v2
check "first install succeeds" env PATH="$FAKES:$PATH" bash "$DEPLOY_DIR/remote-install.sh" lacava 8081 "$SCRATCH/lacava-v1.tar.gz"
check "jar installed" contains "$APP_ROOT/lacava/app.jar" "jar v1"
check "restarts lacava" contains "$SCRATCH_LOG" "systemctl restart lacava"
check "checks the health endpoint on 8081" contains "$SCRATCH_LOG" "http://127.0.0.1:8081/api/v1/health"
check "upgrade succeeds" env PATH="$FAKES:$PATH" bash "$DEPLOY_DIR/remote-install.sh" lacava 8081 "$SCRATCH/lacava-v2.tar.gz"
check "previous version kept" contains "$APP_ROOT/lacava/previous/app.jar" "jar v1"

begin "CA7 failed health rolls back"
make_package "$SCRATCH" lacava v3-broken; echo "v3-broken" > "$BROKEN_VERSIONS"
check "failed deploy exits with error" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/remote-install.sh' lacava 8081 '$SCRATCH/lacava-v3-broken.tar.gz' >'$SCRATCH/rb.out' 2>&1"
check "previous jar restored" contains "$APP_ROOT/lacava/app.jar" "jar v2"
check "reports the rollback" contains "$SCRATCH/rb.out" "Se restauró la versión v2"

# --- CA2 build-release.sh and deploy.sh ----------------------------------------------------------------------
begin "CA2 build-release.sh"
project="$SCRATCH/project"
mkdir -p "$project/backend" "$project/frontend"
cat > "$project/backend/mvnw" <<'MVNW'
#!/usr/bin/env bash
echo "mvnw $*" >> "$BUILD_LOG"
mkdir -p target && echo jar > target/gestion-0.0.1-SNAPSHOT.jar && echo orig > target/gestion-0.0.1-SNAPSHOT.jar.original
MVNW
chmod +x "$project/backend/mvnw"
fake npm 'echo "npm $*" >> "$BUILD_LOG"; if [ "$1" = run ]; then mkdir -p dist/frontend/browser && echo "<html>app</html>" > dist/frontend/browser/index.html; fi'
export BUILD_LOG="$SCRATCH/build.log"; : > "$BUILD_LOG"
(cd "$project" && git init -q && git -c user.email=t@t -c user.name=t commit -q --allow-empty -m init)
short="$(git -C "$project" rev-parse --short HEAD)"
check "build-release.sh exits 0" env PATH="$FAKES:$PATH" PROJECT_ROOT="$project" OUT_DIR="$SCRATCH/out" bash "$DEPLOY_DIR/build-release.sh" "$conf"
check "maven packages without tests" contains "$BUILD_LOG" "mvnw -q -DskipTests package"
check "npm ci then build" bash -c "grep -n 'npm ' '$BUILD_LOG' | tr '\n' ' ' | grep -q 'npm ci.*npm run build'"
check "package named with the short commit" test -f "$SCRATCH/out/lacava-$short.tar.gz"
listing="$SCRATCH/listing.txt"; tar -tzf "$SCRATCH/out/lacava-$short.tar.gz" > "$listing" 2>/dev/null
for entry in "lacava-$short/app.jar" "lacava-$short/dist/index.html" "lacava-$short/VERSION" "lacava-$short/remote-install.sh"; do
  check "package has $entry" grep -qx "$entry" "$listing"
done
check "VERSION is the short commit" bash -c "tar -xzOf '$SCRATCH/out/lacava-$short.tar.gz' 'lacava-$short/VERSION' | grep -qx '$short'"

begin "deploy.sh uploads and installs, never builds"
fake ssh 'echo "ssh $*" >> "$DEPLOY_LOG"; case "$*" in *mktemp*) echo /tmp/tmp.fakeRemote;; esac'
fake scp 'echo "scp $*" >> "$DEPLOY_LOG"'
export DEPLOY_LOG="$SCRATCH/deploy.log"; : > "$DEPLOY_LOG"
check "deploy.sh exits 0 (fake ssh/scp)" env PATH="$FAKES:$PATH" bash "$DEPLOY_DIR/deploy.sh" "$conf" "$SCRATCH/lacava-v1.tar.gz"
check "runs the pinned installer with app and port" contains "$DEPLOY_LOG" "sudo '/opt/deploy/remote-install-lacava' 'lacava' '8081'"
check "no sudo bash of a script from /tmp" bash -c "! grep -qE 'sudo bash|/tmp/deploy-' '$DEPLOY_DIR/deploy.sh'"
check "remote dir comes from mktemp -d" contains "$DEPLOY_LOG" "mktemp -d"
begin "LCV-HU-49 CA4 ssh -t only with a terminal"
: > "$DEPLOY_LOG"
env PATH="$FAKES:$PATH" DEPLOY_FORCE_TTY=1 bash "$DEPLOY_DIR/deploy.sh" "$conf" "$SCRATCH/lacava-v1.tar.gz" >/dev/null 2>&1 < /dev/null
check "with a terminal the install uses ssh -t" bash -c "grep -qE '^ssh -t ' <(grep 'sudo ' '$DEPLOY_LOG')"
: > "$DEPLOY_LOG"
env -u DEPLOY_FORCE_TTY PATH="$FAKES:$PATH" bash "$DEPLOY_DIR/deploy.sh" "$conf" "$SCRATCH/lacava-v1.tar.gz" >/dev/null 2>&1 < /dev/null
check "without a terminal the install runs" contains "$DEPLOY_LOG" "sudo '/opt/deploy/remote-install-lacava'"
check "without a terminal there is no -t" bash -c "! grep 'ssh ' '$DEPLOY_LOG' | grep -qE ' -t '"

begin "deploy.sh uploads and installs, never builds"
check "no maven or npm in deploy.sh" bash -c "! grep -qE 'mvnw|npm ' '$DEPLOY_DIR/deploy.sh'"
check "no Proto leftovers in the deploy files" bash -c "! grep -rilE 'protosport|proto_inventario|/opt/proto|proto.conf' '$DEPLOY_DIR/apps' '$DEPLOY_DIR/env' '$DEPLOY_DIR/systemd' '$DEPLOY_DIR/nginx/site.conf.template' '$DEPLOY_DIR/render.sh' '$DEPLOY_DIR/build-release.sh' '$DEPLOY_DIR/remote-install.sh' '$DEPLOY_DIR/deploy.sh'"

check "cleanup of the remote dir is trapped" bash -c "grep -q 'trap cleanup_remote EXIT' '$DEPLOY_DIR/deploy.sh'"
: > "$DEPLOY_LOG"
fake ssh 'echo "ssh $*" >> "$DEPLOY_LOG"; case "$*" in *mktemp*) printf "/tmp/a
/tmp/b
";; esac'
check "invalid remote dir (two lines) is rejected" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/deploy.sh' '$conf' '$SCRATCH/lacava-v1.tar.gz'"
check "nothing uploaded after an invalid remote dir" bash -c "! grep -q '^scp' '$DEPLOY_LOG'"
fake ssh 'echo "ssh $*" >> "$DEPLOY_LOG"; case "$*" in *mktemp*) echo relative/dir;; esac'
check "relative remote dir is rejected" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/deploy.sh' '$conf' '$SCRATCH/lacava-v1.tar.gz'"
fake ssh 'echo "ssh $*" >> "$DEPLOY_LOG"; case "$*" in *mktemp*) echo /tmp/tmp.fakeRemote;; esac'
fake scp 'exit 1'
: > "$DEPLOY_LOG"
check "failed scp makes deploy.sh fail" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/deploy.sh' '$conf' '$SCRATCH/lacava-v1.tar.gz'"
check "remote dir is removed even if scp fails" contains "$DEPLOY_LOG" "rm -rf '/tmp/tmp.fakeRemote'"

begin "angular.json keeps inlineCritical disabled in configurations.production (CSP script-src 'self')"
check "production configuration has optimization.styles.inlineCritical false" node -e "
const c=require(process.argv[1]);const p=c.projects.frontend.architect.build.configurations.production;
process.exit(p.optimization&&p.optimization.styles&&p.optimization.styles.inlineCritical===false?0:1)" "$DEPLOY_DIR/../frontend/angular.json"

begin "remote-install.sh hardening"
make_package "$SCRATCH" lacava vh1
check "other app is rejected" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/remote-install.sh' otra 8081 '$SCRATCH/lacava-vh1.tar.gz'"
check "other port is rejected" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/remote-install.sh' lacava 8080 '$SCRATCH/lacava-vh1.tar.gz'"
ln -sf "$SCRATCH/lacava-vh1.tar.gz" "$SCRATCH/lacava-link.tar.gz" 2>/dev/null || true
if [[ -L "$SCRATCH/lacava-link.tar.gz" ]]; then can_symlink=1; else can_symlink=0; echo "  skip symlink checks: this shell cannot create symlinks (Windows without privileges)"; fi
(( can_symlink == 0 )) || check "symlink package is rejected" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/remote-install.sh' lacava 8081 '$SCRATCH/lacava-link.tar.gz'"
me="$(id -un)"
check "package under mktemp owned by the sudo caller is accepted" env PATH="$FAKES:$PATH" SUDO_USER="$me" bash "$DEPLOY_DIR/remote-install.sh" lacava 8081 "$SCRATCH/lacava-vh1.tar.gz"
check "package outside home and mktemp is rejected" bash -c "! env PATH='$FAKES:$PATH' SUDO_USER='$me' PKG_TMP_ROOT=/nonexistent bash '$DEPLOY_DIR/remote-install.sh' lacava 8081 '$SCRATCH/lacava-vh1.tar.gz'"
check "package owned by someone else is rejected" bash -c "! env PATH='$FAKES:$PATH' SUDO_USER=nobody-such-user bash '$DEPLOY_DIR/remote-install.sh' lacava 8081 '$SCRATCH/lacava-vh1.tar.gz'"
if (( can_symlink == 1 )); then
  mkdir -p "$SCRATCH/stage-sym/lacava-sym/dist"; echo jar > "$SCRATCH/stage-sym/lacava-sym/app.jar"; echo "<html></html>" > "$SCRATCH/stage-sym/lacava-sym/dist/index.html"
  ln -s "$DEPLOY_DIR/remote-install.sh" "$SCRATCH/stage-sym/lacava-sym/VERSION"
  tar -czf "$SCRATCH/lacava-sym.tar.gz" -C "$SCRATCH/stage-sym" lacava-sym
  check "package with a symlink inside is rejected" bash -c "! env PATH='$FAKES:$PATH' bash '$DEPLOY_DIR/remote-install.sh' lacava 8081 '$SCRATCH/lacava-sym.tar.gz' >'$SCRATCH/sym.out' 2>&1"
  check "names the symlink problem" contains "$SCRATCH/sym.out" "enlaces simbólicos"
fi

echo
echo "Resultado: $passed ok, $failed fallidas"
(( failed == 0 ))
