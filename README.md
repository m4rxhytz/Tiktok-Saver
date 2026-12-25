# Tiktok Saver (Clip Saver) v3.2.0

Aplicación Android autónoma en **Kotlin + Jetpack Compose (Material 3)** sin anuncios, con motor **`yt-dlp` + `FFmpeg` integrado**, soporte para **videos, audios y carruseles de fotos**, **editor interactivo de video para fotos con música**, **actualización automática en 1 clic desde la app**, y backend opcional en FastAPI/Docker.

## Descarga directa (APK)

Descarga la última versión firmada desde [**Releases**](https://github.com/m4rxhytz/Tiktok-Saver/releases/latest):

| Archivo | Arquitectura | Recomendación |
| --- | --- | --- |
| `Tiktok-Saver-v3.2.0-arm64-v8a.apk` | `arm64-v8a` | **Recomendado** para la mayoría de móviles Android modernos |
| `Tiktok-Saver-v3.2.0-armeabi-v7a.apk` | `armeabi-v7a` | Dispositivos Android antiguos de 32 bits |
| `Tiktok-Saver-v3.2.0-universal.apk` | Universal | Incluye todas las arquitecturas |

Instalar por USB con `adb`:
```powershell
adb install -r "Tiktok-Saver-v3.2.0-arm64-v8a.apk"
```

## Novedades v3.2.0
- **Actualización automática en 1 clic dentro de la app (`AppUpdater` + `UpdateInstallReceiver`):**
  - Comprueba automáticamente GitHub Releases (`m4rxhytz/Tiktok-Saver`) al abrir la app y muestra un banner en Inicio y un aviso en el menú lateral cuando hay una nueva versión.
  - Selecciona automáticamente el APK correcto para tu arquitectura (`arm64-v8a` / `armeabi-v7a` / `universal`).
  - Descarga con barra de progreso, validación estricta de dominios HTTPS (también en redirecciones) y límite de tamaño.
  - Instala con `PackageInstaller.Session` (con respaldo `FileProvider` y opción **"Guardar en Descargas"** para dispositivos restrictivos como Honor/MagicOS o MIUI).
  - Gestiona el permiso **"Instalar apps desconocidas"** y reanuda la instalación automáticamente al volver a la app.

## Novedades v3.1.0
- **Editor interactivo de video para carruseles y fotos (`CarouselEditorDialog`):**
  - Abre el editor desde cualquier carrusel analizado (**Editar video**) o desde álbumes de fotos guardados en el **Historial** (**Video**).
  - Controla cuándo aparece cada foto (`inicio → fin`), duración individual (`0.5s` a `20s`), orden, línea de tiempo segmentada con vista previa en vivo (`ExoPlayer`), transiciones **Corte directo** / **Fundido** (`xfade` con FFmpeg), relación **`9:16` / `1:1` / `16:9`**, y música original o personalizada con *fade-out*.

## Características v3.0.0
- **Carruseles de fotos completos:** extracción pública (`/photo/` de TikTok e imágenes directas), descarga paralela, reintento de fallidas, visor fullscreen con zoom y registro en Historial.
- **Multimedia avanzada:** recorte de clips (`Inicio` / `Fin`), selector de idioma de subtítulos (`.srt` separado o incrustado) y plantillas de nombre.
- **Cola persistente e Historial pro:** cola recuperable en disco, miniaturas cacheadas offline, filtros por tipo y plataforma, y selección múltiple.
- **Seguridad y privacidad:** cifrado de API Key con **Android Keystore (`AES/GCM/NoPadding`)**, bloqueo opcional con huella/PIN (`BiometricPrompt`), soporte de `cookies.txt` privado, `allowBackup="false"` y HTTPS obligatorio.
- **Backend opcional y UI modular:** FastAPI/Docker con protección SSRF y `MainScreen` modularizado con Compose Material 3.

## Ejecutar tests y recompilar

```powershell
# Backend Python
python -m py_compile backend\server.py
python -m unittest backend\test_server.py -v

# Android
cd android-app
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleRelease --no-daemon
```

## Contribuidores
- **[@m4rxhytz](https://github.com/m4rxhytz)** — Creador y mantenedor
- **Antigravity / Gemini (Google DeepMind)** ([@gemini-code-assist](https://github.com/gemini-code-assist)) — Co-autor y asistente de desarrollo
