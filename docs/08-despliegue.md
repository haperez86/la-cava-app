# 08 · Guía de despliegue — La Cava

Cómo se publica La Cava en el VPS de Hostinger (épica 11, decisiones D67, D68 y D69). Esta guía **solo agrega lo propio de La Cava**: el servidor ya tiene su instalación base hecha para Proto Inventario (`../proto-inventario-app/docs/06-despliegue.md` y `deploy/server-setup.md`).

Los comandos con `<...>` se reemplazan a mano. Esta guía nunca contiene valores reales de secretos ni contraseñas: donde aparece `<...>` va el valor que generas tú.

## 1. Resumen

| Dato | Valor |
|---|---|
| Qué se despliega | Backend Spring Boot (jar) + frontend Angular compilado (`dist/`) |
| Dónde | VPS Hostinger con Ubuntu 26.04, compartido con Proto Inventario (puerto 8080) |
| Puerto del backend | **8081**, solo en `127.0.0.1` (Nginx es el único que llega a él) |
| Dominio | `lacava.innovaql.com` |
| Servicio | `lacava.service` (systemd), usuario de sistema `lacava` |
| Base de datos | PostgreSQL local: rol `lacava`, base `lacava` |
| Docker | No se usa |

```
Internet ──443──▶ Nginx ──┬── /                     → /opt/lacava/dist   (build de Angular)
          (80 → 301)      ├── /api/v1/notifications/stream → 127.0.0.1:8081 (SSE, sin buffer)
                          └── /api/...              → 127.0.0.1:8081     (lacava.service)
                                                         │
                                                         └── PostgreSQL (localhost) · base lacava
```

Archivos del repositorio que intervienen (carpeta `deploy/`):

| Archivo | Dónde corre | Para qué |
|---|---|---|
| `apps/lacava.conf` | PC | Parámetros: `APP_NAME`, `PORT`, `DOMAIN`, `DB_NAME`, `DEPLOY_HOST`, `SSH_PORT` |
| `render.sh` | PC | Genera `lacava.service`, `lacava.nginx.conf`, `lacava.http.nginx.conf` (sitio HTTP temporal) y `lacava.env.example` en `deploy/out/lacava/` |
| `build-release.sh` | PC | Compila jar y frontend y arma `deploy/out/lacava-<versión>.tar.gz` |
| `deploy.sh` | PC | Sube el paquete por `scp` a un `mktemp -d` remoto y ejecuta por `ssh` el instalador fijado con `sudo` |
| `remote-install.sh` | Servidor (copiado una vez a `/opt/deploy/remote-install-lacava`, sección 2.4) | Instala, reinicia, comprueba el health y revierte si falla |
| `nginx/rate-limit.conf` | Servidor | Límite de intentos de login y `server_tokens off` (compartido) |
| `tests/run-tests.sh` | PC | Pruebas locales de los scripts (con `ssh`, `systemctl` y `curl` simulados) |

> **Nunca se compila en el servidor.** Con varias apps corriendo, Maven y Angular pueden agotar la RAM.

## 2. Prerrequisitos y pendientes de seguridad

### 2.1. Pendientes del VPS (resolver antes de instalar)

Quedaron registrados al desplegar Proto y afectan a todo el servidor:

1. **Rotar la contraseña de `root`**: quedó expuesta. Se cambia entrando por la consola web de Hostinger (el SSH de `root` está deshabilitado).
2. **Regenerar la clave SSH** del PC: la passphrase de la anterior se perdió. **Ya se regeneró** (`lacava_nueva`, 2026-12-13). **Falta retirar la llave antigua** (comentario `lacava-deploy`, termina en `...CCaIo2XyjwCyflfFionMy`) de `/home/deploy/.ssh/authorized_keys`, como `root` desde la consola de Hostinger: edita el archivo y borra solo esa línea, conservando la llave nueva y, si ya la agregaste, la de CI (sección 6.6).
3. **Re-emitir el certificado de Proto antes de febrero de 2027** (`sudo certbot renew --dry-run` indica si la renovación automática funciona).

### 2.2. Ya hecho para Proto (no se repite)

Paquetes (Java 21, PostgreSQL, Nginx, certbot), usuario `deploy` con sudo, SSH solo con llave, UFW (22, 80 y 443), fail2ban, swap, ajuste de PostgreSQL, `certbot.timer` y el respaldo diario `pg-backup.timer`.

### 2.3. Lo que necesitas en el PC

- Repositorio en la rama a publicar, con las pruebas en verde.
- Java 21, Node 20+ y Git Bash (los scripts son `bash`).
- Acceso SSH como `deploy` al VPS (por llave). Su `sudo` es `NOPASSWD` solo para el instalador fijado (sección 2.4), así que `deploy.sh` no pide contraseña.
- Acceso a la consola web de Hostinger como `root`, solo si hace falta.

### 2.4. `sudo` restringido del usuario `deploy`

En Proto, `deploy` tiene un sudo restringido (`/etc/sudoers.d/deploy`) que solo permite un instalador fijado (`root:root`, no editable por `deploy`). El instalador de Proto (`/opt/deploy/remote-install`) comprueba la versión en el health, y el de La Cava solo exige `"status":"UP"`, por eso La Cava tiene **su propio instalador fijado**, sin ampliar permisos ni usar `NOPASSWD: ALL`. La regla del instalador es `NOPASSWD`, pero **solo** para ese comando fijo; el resto de las reglas de `deploy` no lo son. Se prepara una sola vez, como `root` desde la consola web de Hostinger (el `sudo` de `deploy` es restringido y no permite estos pasos). Antes, desde el PC, sube el instalador a un directorio temporal:

```bash
# En el PC
d=$(ssh deploy@<servidor> mktemp -d); echo "$d"
scp deploy/remote-install.sh deploy@<servidor>:"$d"/remote-install-lacava
```

```bash
# En la consola de root del servidor (<d> es el directorio impreso arriba)
install -d -o root -g root -m 755 /opt/deploy        # si ya existe por Proto, verifica: stat -c '%U:%G %a' /opt/deploy -> root:root 755
install -o root -g root -m 755 <d>/remote-install-lacava /opt/deploy/remote-install-lacava
visudo -f /etc/sudoers.d/deploy-lacava
```

`/opt/deploy` debe ser `root:root` con modo 755 y `deploy` no debe poder escribir en él ni en el instalador; si `deploy` pudiera reemplazarlo, el sudo restringido no protegería nada.

Contenido de `/etc/sudoers.d/deploy-lacava` (formas fijas, sin comodines salvo el nombre del paquete; ajusta las rutas si `which systemctl journalctl` indica otras):

```
deploy ALL=(root) NOPASSWD: /opt/deploy/remote-install-lacava lacava 8081 *
deploy ALL=(root) /usr/bin/systemctl restart lacava, /usr/bin/systemctl start lacava, /usr/bin/systemctl stop lacava, /usr/bin/systemctl is-active lacava, /usr/bin/systemctl status lacava --no-pager
deploy ALL=(root) /usr/bin/journalctl -u lacava -n 200 --no-pager
```

El instalador valida por sí mismo que la app sea `lacava`, el puerto `8081`, que el paquete sea un archivo regular (no un enlace simbólico) del usuario que llama a `sudo` bajo su home o en un `mktemp`, y que no contenga enlaces simbólicos. `daemon-reload` y `enable` no están en `deploy`: se hacen como `root` en el paso 3.6.

`deploy.sh` crea un directorio remoto con `mktemp -d`, sube el paquete ahí y ejecuta `sudo /opt/deploy/remote-install-lacava lacava 8081 <dir>/<paquete>`; al terminar (también si falla la subida) borra el directorio. El `remote-install.sh` que viaja dentro del paquete ya no se ejecuta en el servidor. **Si cambia `deploy/remote-install.sh`, hay que reinstalar el instalador fijado** (el `scp` y el `install` de arriba). Otra ruta del instalador se puede indicar con `DEPLOY_INSTALLER`.

## 3. Preparación única en el servidor para La Cava

Se hace una sola vez. El DNS (3.1) y la generación de archivos (3.2) se hacen en el PC; todo lo demás (useradd, `/etc`, `psql`, `certbot`, Nginx, systemd y la instalación del instalador fijado y su sudoers de 2.4) se hace **como `root` desde la consola web de Hostinger**, igual que en Proto. Los comandos de esos pasos llevan `sudo` por claridad: como `root` se ejecutan igual (o sin `sudo`). El usuario `deploy`, con su sudo restringido, solo sirve para desplegar y operar (secciones 4, 6 y 8).

### 3.1. DNS

1. En el panel del dominio `innovaql.com`, crea un registro **A** `lacava` que apunte a la IP del VPS.
2. Espera a que propague y comprueba desde el PC: `nslookup lacava.innovaql.com`. Debe devolver la IP del VPS. Sin esto, certbot falla en el paso 3.7.

### 3.2. Generar los archivos de la app (en el PC, desde la raíz del repositorio)

```bash
bash deploy/render.sh deploy/apps/lacava.conf          # deja deploy/out/lacava/
d=$(ssh deploy@lacava.innovaql.com mktemp -d); echo "$d"
scp deploy/out/lacava/* deploy/nginx/rate-limit.conf deploy@lacava.innovaql.com:"$d"/
```

Quedan en ese directorio temporal del servidor (`<d>`): `lacava.service`, `lacava.nginx.conf`, `lacava.http.nginx.conf`, `lacava.env.example` y `rate-limit.conf`. Los pasos siguientes los instalan desde `<d>` como `root`; al terminar bórralo (`rm -rf <d>`). Antes de ejecutar estos `scp`, confirma que `lacava.innovaql.com` ya resuelve (3.1); si aún no, usa `deploy@<ip-del-vps>`.

### 3.3. Usuario de sistema y carpetas (en el servidor)

```bash
sudo useradd --system --no-create-home --shell /usr/sbin/nologin lacava
sudo install -d -o root -g lacava -m 755 /opt/lacava
sudo install -d -o root -g lacava -m 750 /etc/lacava
```

### 3.4. Rol y base de PostgreSQL

La base y el rol se llaman **`lacava`** (decisión del dueño, D69; así lo fijan `deploy/apps/lacava.conf` y `DB_URL=jdbc:postgresql://127.0.0.1:5432/lacava`). Si la tabla de `server-setup.md` de Proto difiere, vale lo de esta guía.

1. Genera la contraseña de la base y guárdala en tu gestor de contraseñas: `openssl rand -base64 24`.
2. Crea el rol y la base:

```bash
sudo -u postgres psql <<'EOF'
CREATE ROLE lacava LOGIN PASSWORD '<DB_PASSWORD>';
CREATE DATABASE lacava OWNER lacava;
REVOKE CONNECT ON DATABASE lacava FROM PUBLIC;
EOF
```

Flyway crea las tablas en el primer arranque. El rol `lacava` solo se conecta a su base. El respaldo diario existente de Proto ya incluye `lacava`, porque respalda todas las bases (ver sección 7).

### 3.5. Variables de entorno: `/etc/lacava/lacava.env`

El archivo parte de `deploy/env/lacava.env.example` (ya renderizado como `<d>/lacava.env.example`, ver 3.2). Debe quedar con dueño `root:lacava` y permisos **640**; no se deja ningún `.env` junto al jar.

```bash
sudo install -o root -g lacava -m 640 <d>/lacava.env.example /etc/lacava/lacava.env
sudo nano /etc/lacava/lacava.env
```

Genera los secretos (cada uno distinto, de **al menos 32 bytes**):

```bash
openssl rand -base64 48     # una vez para JWT_SECRET
openssl rand -base64 48     # otra vez para QR_SECRET
```

| Variable | Obligatoria | Qué poner |
|---|---|---|
| `DB_URL` | sí | `jdbc:postgresql://127.0.0.1:5432/lacava` (ya viene así) |
| `DB_USER` | sí | `lacava` (ya viene así) |
| `DB_PASSWORD` | sí | La contraseña del rol, del paso 3.4 |
| `JWT_SECRET` | sí | Secreto generado con `openssl` |
| `QR_SECRET` | sí | Otro secreto generado con `openssl`. Rotarlo invalida los comprobantes de mesa activos (`TablePassService`, vigencia de 4 h); los QR impresos de las mesas siguen sirviendo hasta que se regeneren |
| `PORT` | sí | `8081` (ya viene así) |
| `ADMIN_USERNAME`, `ADMIN_FULL_NAME`, `ADMIN_PASSWORD` | solo el primer arranque | Datos del Administrador inicial (ver sección 5). **Se borran del archivo después del primer arranque** |
| `MENU_SEED_ENABLED` | no (`true`) | `false` desactiva la carga única de la carta |
| `BUSINESS_NAME`, `BUSINESS_TAGLINE`, `BUSINESS_NIT`, `BUSINESS_ADDRESS`, `BUSINESS_PHONE` | **sí, las cinco y no vacías** | Encabezado de la factura en tirilla |

Reglas que conviene recordar:

- Si falta o queda vacía una variable obligatoria (incluidas las cinco `BUSINESS_*`), la app **no arranca** y `journalctl -u lacava` nombra la variable.
- `BUSINESS_*` no tiene valores por defecto en producción para que la tirilla nunca salga con datos de la demo.
- Verifica los permisos: `sudo ls -l /etc/lacava/lacava.env` debe mostrar `-rw-r----- root lacava`.

### 3.6. Servicio systemd

```bash
sudo install -m 644 <d>/lacava.service /etc/systemd/system/lacava.service
sudo systemctl daemon-reload
sudo systemctl enable lacava       # (como root) arranca en el primer deploy.sh, no ahora
```

La unidad activa el perfil `prod` (`-Dspring.profiles.active=prod`), fija `PORT=8081`, usa heap de 512 MB y lee `/etc/lacava/lacava.env` con `EnvironmentFile`. No lo inicies todavía: aún no existe el jar.

### 3.7. Certificado y sitio Nginx

No se tocan los sitios ni los certificados de `protosport.innovaql.com` / `protosport.tech`: certbot se usa con `certonly --webroot`, sin `--nginx`, para que no edite ningún archivo de Nginx.

1. Instala la configuración compartida y el sitio HTTP temporal (solo puerto 80, responde `lacava ok` y sirve `/.well-known/acme-challenge/` desde `/var/www/html`). `rate-limit.conf` es **el mismo archivo que usa Proto** (el contenido es idéntico) y define la zona `login` y `server_tokens off` para todo el servidor. Si ya está en `/etc/nginx/conf.d/rate-limit.conf` por Proto, no lo reinstales:

```bash
ls /etc/nginx/conf.d/rate-limit.conf || sudo install -m 644 <d>/rate-limit.conf /etc/nginx/conf.d/rate-limit.conf
sudo mkdir -p /var/www/html
sudo install -m 644 <d>/lacava.http.nginx.conf /etc/nginx/sites-available/lacava.conf
sudo ln -sf /etc/nginx/sites-available/lacava.conf /etc/nginx/sites-enabled/lacava.conf
sudo nginx -t && sudo systemctl reload nginx
```

2. Comprueba que el dominio responde por HTTP (el DNS del paso 3.1 ya debe resolver):

```bash
curl -I http://lacava.innovaql.com
```

3. Emite el certificado:

```bash
sudo certbot certonly --webroot -w /var/www/html -d lacava.innovaql.com -m <tu-correo> --agree-tos --no-eff-email
```

4. Reemplaza el sitio temporal por el HTTPS completo y valida:

```bash
sudo install -m 644 <d>/lacava.nginx.conf /etc/nginx/sites-available/lacava.conf
sudo ln -sf /etc/nginx/sites-available/lacava.conf /etc/nginx/sites-enabled/lacava.conf
sudo nginx -t && sudo systemctl reload nginx
```

`nginx -t` debe terminar en `syntax is ok` y `test is successful`. Si reclama la zona `login`, falta `rate-limit.conf`.

El sitio ya trae: redirección 80 → 443, HSTS, CSP, límite de 5 intentos de login por minuto por IP, y para el tiempo real (`/api/v1/notifications/stream`) `proxy_buffering off`, `proxy_cache off`, `gzip off` y `proxy_read_timeout 3600s`.

## 4. Primer despliegue

Desde el PC, en la raíz del repositorio y con las pruebas en verde (`./mvnw verify` en `backend/`, `npm test` en `frontend/` y `bash deploy/tests/run-tests.sh`).

1. Arma el paquete:

```bash
bash deploy/build-release.sh deploy/apps/lacava.conf
```

   Compila el backend (`-DskipTests`), hace `npm ci && npm run build` y deja `deploy/out/lacava-<versión>.tar.gz`. La versión es el commit corto (con `-dirty` si hay cambios sin commit). El paquete trae `app.jar`, `dist/`, `VERSION` y `remote-install.sh`. El jar es el mismo para todos los perfiles: `lacava.service` activa `prod`.

2. Despliega (no pide contraseña: el `sudo` del instalador fijado es `NOPASSWD`):

```bash
bash deploy/deploy.sh deploy/apps/lacava.conf deploy/out/lacava-<versión>.tar.gz
```

`deploy.sh` sube el paquete a un directorio temporal remoto (`mktemp -d`) y ejecuta el instalador fijado `/opt/deploy/remote-install-lacava` (copia de `remote-install.sh`), que:

1. **Verifica el entorno:** aborta si no existe `/etc/lacava/lacava.env`, y avisa si sus permisos no son 600 o 640.
2. **Guarda la versión anterior** (si la hay) en `/opt/lacava/previous/`.
3. **Instala** `app.jar`, `dist/` y `VERSION` en `/opt/lacava/` y aplica permisos `root:lacava`.
4. **Reinicia** `lacava.service`.
5. **Espera hasta 90 s** a que `http://127.0.0.1:8081/api/v1/health` responda 200 con `"status":"UP"`. El health de La Cava no trae versión; solo se exige `UP`.
6. **Si no responde**, restaura `previous/`, reinicia y termina con error. En el primer despliegue no hay versión anterior: el script avisa y hay que revisar `journalctl -u lacava`.

## 5. Primer arranque

### 5.1. Qué crea la aplicación sola

Con la base vacía y el perfil `prod`, al arrancar:

1. **Flyway** crea todas las tablas.
2. **Administrador inicial** (D67): si no hay usuarios, lo crea con `ADMIN_USERNAME`, `ADMIN_FULL_NAME` y `ADMIN_PASSWORD`. Si esas variables faltan y la base está vacía, solo registra una advertencia y la app queda sin ningún usuario (no aborta).
3. **Carta** (D68): si no hay ningún producto, crea la categoría Combos y los **8 combos** de `seed/carta.json`, en una sola transacción. **Sin existencias**: no crea lotes, usuarios, cuentas, pedidos ni facturas.

Si ya hay productos, no toca la carta. Si el archivo `seed/carta.json` falta o es inválido, **el arranque falla** (ver sección 8).

### 5.2. Pasos del dueño

1. Entra a `https://lacava.innovaql.com` con el Administrador inicial.
2. **Cambia la contraseña.** (La app no obliga a hacerlo: no existe el cambio forzado, así que es un paso manual.)
3. **Borra `ADMIN_PASSWORD`** (y las demás `ADMIN_*`) de `/etc/lacava/lacava.env`, como `root` desde la consola de Hostinger (`deploy` no puede editar ese archivo):

```bash
sudo nano /etc/lacava/lacava.env
sudo systemctl restart lacava
```

4. Crea los usuarios del equipo (Cajero, Mesero, Preparación) en el módulo de usuarios.
5. **Carga las existencias:** los combos nacen sin stock. En Inventario usa **Registrar entrada** para cada producto (cantidad y fecha de vencimiento del lote).
6. Revisa la carta (nombres, precios y descripciones) y ajusta lo que haga falta.
7. **Revisa la tirilla:** abre una cuenta de prueba, cóbrala e imprime la factura de 80 mm. Comprueba que el encabezado muestre los `BUSINESS_*` correctos, no datos de ejemplo. Anula o descarta esa cuenta de prueba según corresponda.

## 6. Redeploy y rollback

### 6.1. Publicar una nueva versión

Con las pruebas en verde, desde el PC:

```bash
bash deploy/build-release.sh deploy/apps/lacava.conf
bash deploy/deploy.sh deploy/apps/lacava.conf deploy/out/lacava-<versión>.tar.gz
```

Si el cambio cambió variables de entorno, edita antes `/etc/lacava/lacava.env` en el servidor. Las migraciones Flyway corren al arrancar la versión nueva.

> La vuelta atrás **no deshace migraciones**. Mantén las migraciones compatibles con la versión anterior (agregar columnas con valor por defecto; no borrar ni renombrar en el mismo despliegue).

### 6.2. Rollback automático

Si la versión nueva no responde `UP` en 90 s, `remote-install.sh` restaura la versión de `/opt/lacava/previous/` y termina con error. El resultado se ve en la salida de `deploy.sh`.

### 6.3. Rollback manual

Como `root` desde la consola de Hostinger (`deploy` no puede copiar a `/opt/lacava`):

```bash
sudo cp /opt/lacava/previous/app.jar /opt/lacava/app.jar
sudo rm -rf /opt/lacava/dist && sudo cp -R /opt/lacava/previous/dist /opt/lacava/dist
sudo cp /opt/lacava/previous/VERSION /opt/lacava/VERSION
sudo systemctl restart lacava
```

O vuelve a desplegar con `deploy.sh` el `.tar.gz` de la versión anterior (queda en `deploy/out/` del PC si no lo borraste).

### 6.4. Cambio «insumos fuera del Menú y combos sin stock» (V17 y V18)

Este despliegue trae dos migraciones **aditivas** (D80 y D82). Ninguna borra ni modifica filas existentes:

| Migración | Qué hace | Datos que toca |
|---|---|---|
| `V17__product_sellable.sql` | Agrega `product.sellable boolean NOT NULL DEFAULT true` | Ninguno: todo producto existente queda vendible |
| `V18__product_tracks_stock.sql` | Agrega `product.tracks_stock boolean NOT NULL DEFAULT true` | Ninguno: todo producto existente sigue controlando existencias |

Al desplegar **no cambia nada visible**: todos los productos quedan vendibles y con control de stock, igual que hoy. Los pasos 4 y 5 los decide el dueño después.

**1. Verificaciones de solo lectura (opcional, como `root`, antes de desplegar).** No modifican nada:

```bash
sudo -u postgres psql -d lacava -c "SELECT c.name AS categoria, p.id, p.name, p.active FROM product p JOIN category c ON c.id = p.category_id ORDER BY c.name, p.name;"
sudo -u postgres psql -d lacava -c "SELECT count(*) AS productos, count(*) FILTER (WHERE price <= 0) AS precios_invalidos FROM product;"   # precios_invalidos debe ser 0
```

**2. Respaldo previo (obligatorio).** Como `root` en la consola de Hostinger (sección 7.3):

```bash
install -d -o postgres -g postgres -m 700 /var/backups/postgresql/lacava
sudo -u postgres pg_dump -Fc -Z 6 -d lacava -f /var/backups/postgresql/lacava/lacava-pre-v17-v18-$(date +%F_%H%M).dump
ls -l /var/backups/postgresql/lacava/ | tail -3     # el archivo debe existir y no estar vacío
```

**3. Despliegue** (sección 6.1): `build-release.sh` y `deploy.sh`. Las migraciones corren al arrancar. Verifica el health (sección 8.1).

**4. Insumos (D80).** En la app, en **Menú → Editar** de cada insumo (p. ej. uva isabelina), desmarca «Se vende en el Menú». Sigue en Inventario con sus cantidades, costos y movimientos. Las cervezas se dejan como están.

**5. Combos sin stock (D82), solo cuando el dueño lo decida.** No se hace por migración porque no se puede asumir que todo lo de la categoría `Combos` sea un combo comercial. Primero la vista previa (solo lectura); deben salir exactamente los 8 combos de la carta, con nombre y precio correctos:

```sql
SELECT p.id, p.name, p.price, c.name AS categoria, p.tracks_stock,
       (SELECT coalesce(sum(l.quantity_available), 0) FROM stock_lot l WHERE l.product_id = p.id) AS existencias
FROM product p JOIN category c ON c.id = p.category_id
WHERE p.name IN (
  'Copa de vino + Tabla mini de quesos y frutos secos',
  'Cerveza + Tapa española',
  'Bebida de temporada',
  'Sangría argentina + Mini choripán',
  'Cuba libre + Patacones con guacamole y pico de gallo',
  'Guaro tropical + Arepitas con chorizo en melao',
  'Vino caliente + Tabla mini de quesos y frutos secos',
  'Alternativa sin alcohol + Un bocado a tu elección')
ORDER BY p.name;
```

Si no salen los 8, o salen nombres cambiados, no se aplica a ciegas: se marcan solo los que correspondan. Se prefiere hacerlo desde la app (**Menú → Editar** y desmarcar «Controla existencias en Inventario»), un combo a la vez. Alternativa en SQL, **solo con los `id` confirmados en la vista previa** y después del respaldo del paso 2:

```sql
UPDATE product SET tracks_stock = false WHERE id IN (<ids confirmados>);
```

Esto no borra lotes ni movimientos: los que ya tenga cada combo se conservan sin uso, y el combo deja de aparecer en Inventario.

**6. Comprobación posterior.** Menú muestra solo lo vendible; un combo marcado se pide sin lotes; una cerveza con stock se vende y descuenta; una agotada sigue bloqueada; Pedidos rechaza un insumo («Este producto no se vende en el menú.»); Inventario sigue mostrando cervezas e insumos con sus cantidades.

**Reversa de este cambio.** El rollback automático de `remote-install.sh` restaura el jar anterior, pero **ese jar no conoce V17 ni V18** y Flyway se negará a arrancar («applied migration not resolved locally»). Por eso el respaldo del paso 2 es obligatorio: si la versión nueva falla después de migrar, se restaura el respaldo (sección 7.4) y se vuelve a desplegar el paquete anterior (sección 6.3). No se intenta deshacer V17 o V18 a mano.

### 6.5. Cambio «recetas y descuento de insumos» (V19, P6)

Este despliegue trae **una migración aditiva** (`V19__create_recipe_line.sql`: tabla nueva `recipe_line`, sin tocar tablas, columnas ni filas existentes) y el editor de receta en el formulario de producto del Menú. El formulario de Menú además deja de mostrar compras, temporada y lote inicial (solo presentación; Inventario no cambia).

**Qué cambia al desplegar:** nada visible para la operación. Ningún producto tiene receta, así que todos se venden como hoy, sin descontar ingredientes. El descuento solo ocurre en los productos a los que el dueño les guarde una receta.

**Compatibilidad.** El paquete trae backend y frontend juntos (`build-release.sh`), por lo que no hay orden que coordinar entre ambos. El frontend nuevo llama a `GET/PUT /products/{id}/recipe`, que existen solo en el backend nuevo; no se despliega uno sin el otro. La versión anterior de producción (con V17 y V18) **no conoce V19**.

**0. Precondición: versión que corre hoy en producción (solo lectura).** Este PR parte de `main` con el PR #18 ya integrado. Si producción todavía no tiene V17 y V18 (D80 y D82), este despliegue las aplicará **junto con V19** y además hay que seguir la sección 6.4 (respaldo, insumos fuera del Menú y combos sin stock). Se comprueba sin modificar nada, como `root`:

```bash
cat /opt/lacava/VERSION
sudo -u postgres psql -d lacava -c "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3;"
```

Si la última versión es 18, solo se aplica V19 (esta sección). Si es menor, el respaldo del paso 1 cubre todo (nómbralo `lacava-pre-v17-v19-…`) y la reversa restaura ese respaldo.

**1. Respaldo previo (obligatorio).** Como `root` en la consola de Hostinger (sección 7.3):

```bash
install -d -o postgres -g postgres -m 700 /var/backups/postgresql/lacava
sudo -u postgres pg_dump -Fc -Z 6 -d lacava -f /var/backups/postgresql/lacava/lacava-pre-v19-$(date +%F_%H%M).dump
ls -l /var/backups/postgresql/lacava/ | tail -3     # el archivo debe existir y no estar vacío
```

**2. Despliegue** (sección 6.1): `build-release.sh` y `deploy.sh`. La migración corre al arrancar.

**3. Health checks posteriores** (sección 8.1): `curl -s http://127.0.0.1:8081/api/v1/health` y el público responden `"status":"UP"`; en el servidor, `sudo -u postgres psql -d lacava -c "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3;"` muestra la versión 19 con `success = t`.

**4. Humo funcional (solo lectura o sin datos nuevos).** Menú → Editar de un producto sin control de existencias muestra la sección «Receta» con «Sin receta»; Menú → Nuevo producto ya no muestra compras, temporada ni lote inicial; Inventario → Nuevo producto sí los muestra; un pedido de un producto sin receta se crea igual que antes.

**5. Datos operativos que el dueño debe registrar en producción (no vienen en el código).** Los 14 insumos y la receta del Combo 5 que se crearon en la base **local** de demostración no se migran. En producción se registran desde la app, con el orden:

1. **Insumos** (Inventario → Nuevo producto): categoría propia para insumos, «Se vende en el Menú» desmarcado y «Controla existencias en Inventario» marcado. La «Unidad base» de cada uno la define el dueño (plantilla vacía en `docs/12-insumos-recetario.md`; unidad entera, D71) y no se cambia una vez que tiene lotes o recetas. El sistema exige un precio mayor que 0 también en insumos (D80): se usa un valor técnico (p. ej. 0,01 COP) y se deja constancia de que no es un precio real.
2. **Existencias** (Inventario → Movimientos → Registrar movimiento → Registrar entrada): con las cantidades y vencimientos reales. Sin existencias, un pedido con receta se rechaza con 422.
3. **Combo sin control propio (D82):** el combo al que se le cargará receta debe tener «Controla existencias en Inventario» desmarcado; si no, el sistema rechaza la receta (422). Es el paso 5 de la sección 6.4, que decide el dueño.
4. **Receta del combo** (Menú → Editar → Receta → Guardar receta): con cantidades revisadas y probadas por el dueño. Las cantidades del recetario son orientativas y no se cargan automáticamente.

**Reversa.** El rollback automático (sección 6.2) restaura el jar anterior, pero ese jar no conoce V19 y Flyway se negará a arrancar («applied migration not resolved locally»). Si la versión nueva falla después de migrar: se detiene el servicio, se restaura el respaldo del paso 1 (sección 7.4) y se vuelve a desplegar el paquete anterior (sección 6.3). Quitar una receta no requiere reversa de base: en el editor, guardar la lista vacía devuelve el producto a vender sin descontar. No se intenta deshacer V19 a mano.

### 6.6. Despliegue automático (GitHub Actions)

Al hacer merge a `main` (o lanzándolo a mano) el workflow `.github/workflows/deploy.yml` prueba el código y, si todo pasa y una persona aprueba, despliega con los mismos scripts de siempre (`build-release.sh` y `deploy.sh`). El paquete se compila en el runner de GitHub, nunca en el servidor (D84). El servidor no cambia: mismo usuario `deploy`, mismo instalador fijado y mismo `sudo` restringido.

**1. Llave SSH de CI** (en tu PC, sin passphrase porque la usa un runner; por eso se restringe en el servidor):

```bash
ssh-keygen -t ed25519 -f ~/.ssh/lacava_ci -N "" -C github-actions
```

**2. Autorizarla en el servidor.** Como `root` desde la consola de Hostinger, agrega **una línea** a `/home/deploy/.ssh/authorized_keys` con el prefijo `restrict` seguido de la llave pública (`cat ~/.ssh/lacava_ci.pub` en tu PC):

```
restrict ssh-ed25519 <contenido-de-lacava_ci.pub> github-actions
```

`restrict` desactiva pty, reenvío de puertos, de agente y de X11. Por eso `deploy.sh` solo usa `ssh -t` cuando hay terminal (uso manual desde el PC) y en CI no.

> **`sudo` sin contraseña, solo para el instalador.** La regla de `/etc/sudoers.d/deploy-lacava` (sección 2.4) es `NOPASSWD` únicamente para `/opt/deploy/remote-install-lacava lacava 8081 *` (verificado en el servidor con `sudo -l -U deploy`). Por eso la llave de CI con `restrict` (sin terminal) puede ejecutar el instalador sin que nadie escriba una contraseña, y no hace falta cambiar el sudo.

**3. `known_hosts`** (en tu PC; verifica que la huella coincida con la del servidor antes de guardarla):

```bash
ssh-keyscan -t ed25519 lacava.innovaql.com
```

**4. Environment `production`** en GitHub: *Settings → Environments → New environment → `production`*. Activa **Required reviewers** (tú) y crea dos secretos **del environment** (no del repositorio):

| Secreto | Contenido |
|---|---|
| `DEPLOY_SSH_KEY` | La llave **privada** `~/.ssh/lacava_ci` completa, con sus líneas de `BEGIN` y `END`. |
| `DEPLOY_KNOWN_HOSTS` | La salida de `ssh-keyscan -t ed25519 lacava.innovaql.com` del paso 3. |

Después de guardarlos, borra la copia local de la llave privada de CI o guárdala en tu gestor de contraseñas. Nunca la subas al repositorio.

**Estado (2026-12-13).** La llave de CI ya está en `authorized_keys` con `restrict` y se probó con `ssh -i ~/.ssh/lacava_ci deploy@lacava.innovaql.com "mktemp -d"`. El environment `production` existe con un *Required reviewer* (el dueño) y despliegue solo desde `main`; los secretos `DEPLOY_SSH_KEY` y `DEPLOY_KNOWN_HOSTS` están cargados. **Primera ejecución exitosa (2026-12-13):** run Deploy #2 (PR #22), aprobado en el environment; en el servidor `VERSION=ba8d80d`, `previous=7bd8f95`, health `UP` y `db` `UP`, sin errores en `journalctl`. El primer intento había fallado en «Backend tests» porque `backend/mvnw` no tenía permiso de ejecución en git (100644); se corrigió a 100755 (`git update-index --chmod=+x backend/mvnw`). Si un script nuevo se llama directo (`./script`) en el workflow, debe estar versionado con `+x`.

**Cómo se usa**

- **Automático:** merge a `main` → corre el job `test` → el job `deploy` queda esperando aprobación (*Review deployments*) → al aprobar, compila, sube e instala.
- **A mano:** *Actions → Deploy → Run workflow* (rama `main`). También requiere aprobación.
- **Resultado:** en la pestaña *Actions*, abre la ejecución; el log del paso «Deploy» es la misma salida de `deploy.sh`, incluido el rollback automático de la sección 6.2 si la versión nueva no responde `UP`. Confirma además con el health (sección 8).

**Rollback con el artifact.** Cada despliegue deja el paquete `lacava-<versión>.tar.gz` como artifact de la ejecución (se conserva 30 días). Para volver a una versión anterior: descarga el artifact de esa ejecución (*Actions → ejecución → Artifacts*), descomprímelo (GitHub entrega un `.zip` con el `.tar.gz` dentro) y despliégalo desde el PC con `bash deploy/deploy.sh deploy/apps/lacava.conf <ruta>/lacava-<versión>.tar.gz`. Recuerda que la vuelta atrás **no deshace migraciones** (sección 6.1).

## 7. Respaldo de la base

### 7.1. Respaldo diario (ya existe para Proto)

`pg-backup.timer` corre todos los días a las 03:30 y `backup.sh` hace un `pg_dump -Fc` de **cada base no plantilla** (menos `postgres`) en `/var/backups/postgresql/<base>/`, con rotación de 14 días. Como La Cava es una base más, `lacava` queda respaldada sin instalar nada. Comprueba:

```bash
systemctl list-timers pg-backup.timer
sudo systemctl start pg-backup.service
sudo ls -l /var/backups/postgresql/lacava/
```

Debe aparecer un archivo `lacava-<fecha>.dump`.

Si todavía no existe `pg-backup.timer` en el servidor, instálalo con los archivos de Proto (`../proto-inventario-app/deploy/backup.sh` y `deploy/systemd/pg-backup.{service,timer}`) siguiendo el paso A7 de su `server-setup.md`. La Cava no trae copia propia de esos archivos.

### 7.2. Copia fuera del VPS

Un respaldo que solo vive en el VPS se pierde con él. Al menos una vez por semana, desde el PC:

Desde la consola de `root` del servidor (el sudo de `deploy` no permite `tar`), genera el archivo y descárgalo con el método de tu panel, o bien desde el PC con una llave de `root` si la tienes autorizada:

```bash
# En la consola de root del servidor
tar -C /var/backups -czf /root/respaldo-vps-$(date +%F).tar.gz postgresql
```

Descarga ese archivo a tu PC (por ejemplo con `scp root@...` si tu acceso lo permite) y bórralo del servidor cuando ya esté copiado.

### 7.3. Respaldo manual de solo La Cava

Como `root` en la consola de Hostinger:

```bash
install -d -o postgres -g postgres -m 700 /var/backups/postgresql/lacava    # puede no existir si el respaldo diario aún no corrió
sudo -u postgres pg_dump -Fc -Z 6 -d lacava -f /var/backups/postgresql/lacava/lacava-manual-$(date +%F_%H%M).dump
```

### 7.4. Restauración

Como `root` en la consola de Hostinger:

1. Detén la app: `sudo systemctl stop lacava`.
2. Restaura el respaldo elegido:

```bash
sudo -u postgres pg_restore --clean --if-exists -d lacava /var/backups/postgresql/lacava/<archivo>.dump
```

3. Arranca de nuevo: `sudo systemctl start lacava` y comprueba el health (sección 8).

Prueba una restauración en una base de prueba (`CREATE DATABASE lacava_restore;`) al menos una vez por trimestre, y bórrala después.

## 8. Verificación y problemas comunes

### 8.1. Comandos de operación (en el servidor)

Con `deploy` solo funcionan las formas fijas del sudoers de 2.4; el resto, como `root` desde la consola de Hostinger.

| Tarea | Comando |
|---|---|
| Estado | `sudo systemctl status lacava --no-pager` |
| Logs en vivo | `journalctl -u lacava -f` (como `root`) |
| Últimas 200 líneas | `sudo journalctl -u lacava -n 200 --no-pager` |
| Reiniciar | `sudo systemctl restart lacava` |
| Versión instalada | `cat /opt/lacava/VERSION` |
| Health local | `curl -s http://127.0.0.1:8081/api/v1/health` |
| Health público | `curl -s https://lacava.innovaql.com/api/v1/health` |
| Puerto en escucha | `ss -lntp \| grep :8081` (solo `127.0.0.1`) |

El health debe responder `{"status":"UP",...}`.

### 8.2. Problemas comunes

Los comandos con `sudo` de esta tabla se ejecutan como `root` desde la consola de Hostinger (o con `deploy` solo si coinciden con una forma fija del sudoers de 2.4).

| Síntoma | Causa probable | Qué hacer |
|---|---|---|
| El servicio no arranca y el log dice `Could not resolve placeholder '...'` | Falta una variable obligatoria o está vacía (`DB_*`, `JWT_SECRET`, `QR_SECRET`, `BUSINESS_*`) | Completarla en `/etc/lacava/lacava.env`, `sudo systemctl restart lacava` |
| `deploy.sh` termina con "no existe /etc/lacava/lacava.env" | El archivo de entorno no se creó | Repetir el paso 3.5 |
| El arranque falla por `seed/carta.json` | El archivo falta o tiene un formato inválido y el perfil `prod` aborta (D68) | Corregir el archivo en el código, volver a empaquetar y desplegar. Mientras tanto, `MENU_SEED_ENABLED=false` permite arrancar sin carta |
| Error de conexión a la base | `DB_PASSWORD` distinta a la del rol, o base mal nombrada | Comprobar `DB_URL` (`lacava`) y la contraseña del rol; `sudo -u postgres psql -c '\l'` |
| Los avisos en tiempo real no llegan o se cortan | Nginx con buffer o timeout corto en el SSE | Comprobar que el sitio instalado trae `location ^~ /api/v1/notifications/stream` con `proxy_buffering off` y `proxy_read_timeout 3600s` (`sudo nginx -T \| grep -A12 notifications/stream`); recargar Nginx |
| 429 al iniciar sesión | Límite de 5 intentos por minuto por IP | Esperar un minuto |
| La página queda sin estilos o en blanco y la consola del navegador menciona la CSP | El sitio envía `script-src 'self'`: un script en línea del build se bloquearía (se evita con `inlineCritical: false` en `angular.json`) | Comprobar que `dist/index.html` no tenga `onload=` ni `<script>` en línea; revisar la consola |
| Tras desplegar, la app responde pero muestra la versión vieja | Caché del navegador | Recarga forzada (`Ctrl+F5`); `index.html` no se cachea |
| `nginx -t` falla con zona `login` desconocida | Falta `/etc/nginx/conf.d/rate-limit.conf` | Instalarlo (paso 3.7) |

### 8.3. Tiempo real (SSE) detrás de Nginx

El cliente pide un ticket de un solo uso (`POST /api/v1/notifications/stream-ticket`) y abre `GET /api/v1/notifications/stream?ticket=...`. El backend envía un `heartbeat` cada 25 s. Para probarlo, abre la app en dos dispositivos (mesero y preparación): al marcar un pedido como listo, el aviso debe llegar sin recargar. Si no llega, revisa primero el bloque de Nginx indicado arriba.

## 9. Lista de verificación final

**Servidor (una vez)**

- [ ] Pendientes de seguridad del VPS resueltos (sección 2.1).
- [ ] Instalador fijado `/opt/deploy/remote-install-lacava` y su sudoers instalados (sección 2.4).
- [ ] DNS de `lacava.innovaql.com` apunta a la IP del VPS.
- [ ] Usuario `lacava`, `/opt/lacava` y `/etc/lacava` creados.
- [ ] Rol `lacava` y base `lacava` creados.
- [ ] `/etc/lacava/lacava.env` en `root:lacava`, 640, con todas las variables llenas (secretos de al menos 32 bytes, `BUSINESS_*` no vacías).
- [ ] Certificado emitido y `nginx -t` correcto; sitio habilitado.
- [ ] `lacava.service` instalado y habilitado.

**Despliegue**

- [ ] Pruebas en verde antes de empaquetar.
- [ ] `build-release.sh` y `deploy.sh` terminan sin errores.
- [ ] `https://lacava.innovaql.com/api/v1/health` responde `"status":"UP"`.
- [ ] `ss -lntp | grep :8081` muestra solo `127.0.0.1`.

**Primer arranque**

- [ ] Inicio de sesión con el Administrador inicial y contraseña cambiada.
- [ ] `ADMIN_*` borradas de `/etc/lacava/lacava.env` y servicio reiniciado.
- [ ] Usuarios del equipo creados.
- [ ] Existencias cargadas con "Registrar entrada".
- [ ] Tirilla impresa con el encabezado correcto.
- [ ] Aviso en tiempo real probado entre dos dispositivos.

**Cambio «recetas» (V19, sección 6.5)**

- [ ] Versión actual de producción comprobada (`VERSION` y `flyway_schema_history`) y, si es anterior a V18, también seguida la sección 6.4.
- [ ] Respaldo `lacava-pre-v19-<fecha>.dump` creado y no vacío antes de desplegar.
- [ ] Tras desplegar: health `UP` y `flyway_schema_history` con la versión 19 en `success = t`.
- [ ] Menú → Editar muestra «Receta» (con «Sin receta» si el producto no la tiene); Menú → Nuevo producto sin compras, temporada ni lote inicial.
- [ ] Insumos creados con «Unidad base» definida, existencias cargadas y receta del combo guardada por el dueño (nada de esto lo hace el despliegue).

**Respaldo**

- [ ] `pg-backup.timer` activo y `lacava-<fecha>.dump` presente.
- [ ] Primera copia fuera del VPS realizada.
- [ ] Restauración probada en una base de prueba.

## 10. Lo que estos scripts no hacen

- No ejecutan nada contra el servidor por su cuenta: cada paso lo lanza una persona.
- No compilan en el servidor.
- No deshacen migraciones.
- No crean el usuario, la base, el certificado, el sitio Nginx ni el archivo de entorno: eso es la preparación única de la sección 3.
- No instalan fail2ban ni los respaldos: ya existen en el servidor por Proto (el filtro de fail2ban lee el `access.log` de Nginx, que es común a todos los sitios).

## Inconsistencias conocidas

Resueltas antes de instalar (D69): el `sudo` restringido (sección 2.4, instalador fijado propio), la CSP frente al build de Angular (`optimization.styles.inlineCritical: false` en `frontend/angular.json`, con prueba en `deploy/tests/run-tests.sh`) y la ruta temporal predecible (`mktemp -d`).

- **Dominio de Proto:** el backlog lo nombra `protosport.innovaql.com` y la documentación de Proto `protosport.tech`; esta guía no depende de ese dato.
