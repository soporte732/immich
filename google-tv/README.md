# Immich Google TV

Aplicación nativa de **Google TV / Android TV** (Kotlin + Jetpack Compose for TV + Media3/ExoPlayer) diseñada para conectarse a tu servidor de Immich (incluyendo instalaciones en Proxmox LXC por red local).

## Funcionalidades actuales (Fase 1)
- **Multi-cuenta:** Agrega múltiples cuentas de Immich (mismo servidor o servidores distintos) mediante **Email + Contraseña** o **API Key**, con almacenamiento cifrado y selector de perfiles al inicio.
- **Solo visualización de fotos y videos:** Pestañas de *Todo*, *Fotos*, *Videos* y *Álbumes*, 100% navegable con control remoto (D-Pad).
- **Reproductor Media3 con Loop indefinido:** Botón dedicado `Loop ∞` en el reproductor (`Player.REPEAT_MODE_ONE`) para repetir el video indefinidamente, más opción global `Loop: ON/OFF` en el menú lateral.

## Cómo compilar el APK

### Opción A: En tu PC (Android Studio / Gradle)
1. Instala **Android Studio** (incluye JDK 17+ y Android SDK 35).
2. Abre la carpeta `immich-google-tv/` en Android Studio.
3. Compila con `Build > Build Bundle(s) / APK(s) > Build APK(s)` o desde terminal:
   ```bash
   ./gradlew assembleDebug
   ```
4. El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

### Opción B: Sin instalar Android Studio (GitHub Actions)
1. Sube la carpeta `immich-google-tv/` a un repositorio en GitHub.
2. El workflow `.github/workflows/build-apk.yml` compila automáticamente el APK en la nube y lo publica como artefacto descargable (`immich-google-tv-debug`).

## Instalar en tu Google TV
Con depuración ADB activada en tu Google TV:
```bash
adb connect <IP_DE_TU_GOOGLE_TV>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
