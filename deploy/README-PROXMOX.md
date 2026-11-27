# Despliegue del Fork de Immich v3.0.1 en Proxmox LXC (Community Scripts)

Este fork parte exactamente de `v3.0.1` y agrega **Múltiples Carpetas Secretas** sin romper compatibilidad con tu base de datos ni con las apps oficiales de Immich.

## Cambios clave en el fork
- **Base de datos (aditivo):** Migración `1783000000000-CreateSecretFoldersTables.ts` que crea `secret_folder` y `secret_folder_asset`. Al arrancar `immich-web.service`, Immich aplica la migración automáticamente.
- **Seguridad:** Todo asset movido a una carpeta secreta se marca con `visibility = 'locked'` (oculto de timeline, búsqueda y recuerdos) y requiere desbloqueo con el PIN independiente de esa carpeta (`POST /api/secret-folders/:id/unlock`).
- **Interfaz Web:** Nueva sección **Carpetas secretas** (`/secret-folders`) en el menú lateral izquierdo.

## Pasos recomendados para desplegar

1. **(Recomendado)** Clona tu CT de Immich en Proxmox para hacer una primera prueba sin riesgo.
2. **Compila el paquete** (en Linux/WSL o en el propio CT temporal):
   ```bash
   bash deploy/build-release-bundle.sh
   ```
   Esto genera `immich-fork-deploy.tar.gz`.
3. **Copia `immich-fork-deploy.tar.gz` y `deploy/deploy-proxmox-lxc.sh` al host Proxmox** (por ejemplo con `scp`).
4. **Ejecuta el despliegue seguro en el host Proxmox:**
   ```bash
   bash deploy-proxmox-lxc.sh <CTID> ./immich-fork-deploy.tar.gz
   ```
   El script crea un **snapshot automático** del CT antes de sustituir `/opt/immich/app/dist` y `/opt/immich/app/www`, reinicia `immich-web.service` y verifica `/api/server/ping`.
5. **Rollback instantáneo (si algo fallara):**
   ```bash
   pct rollback <CTID> <nombre-del-snapshot>
   ```
