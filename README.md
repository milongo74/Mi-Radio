# Mi Radio & Podcasts (Android)

Aplicación Android unificada desarrollada en **Kotlin** y **Jetpack Compose** que integra en una sola app la reproducción de **emisoras de radio en directo** y la gestión/reproducción de **podcasts** (con descargas offline e historial), diseñada tanto para uso en el móvil como en pantallas y sistemas de coche.

---

## Características Principales

### 1. Navegación Unificada (Modo Coche y Móvil)
- **Selector superior segmentado (`[ 📻 Radio | 🎙️ Podcasts ]`)** siempre visible en la barra superior (`TopAppBar`) para cambiar con un toque entre ambos modos.
- **Barra inferior contextual**:
  - En **Radio**: `Mis emisoras` y `Buscar` (directorio Radio Browser API).
  - En **Podcasts**: `Favoritos` (suscripciones), `Explorar` (búsqueda vía iTunes Search API + categorías rápidas) y `Offline` (episodios descargados e historial de reproducción).
- **Mini-reproductor inteligente unificado**:
  - Muestra automáticamente los controles de la emisora activa o del episodio de podcast en reproducción (con hoja expandible para podcasts: barra de progreso, saltos -10s/+30s y selector de velocidad `0.8x`–`2.0x`).
- **Exclusión mutua de audio**: iniciar una emisora pausa automáticamente el podcast activo y viceversa.

### 2. Radio en Directo (Optimizada para Coche)
- **Auto-play al iniciar**: exclusivo para la radio (reproduce automáticamente la última emisora escuchada al abrir la app; los podcasts nunca hacen auto-play al arrancar).
- **Buffer anti-microcortes**: `DefaultLoadControl` ampliado (`15s` min / `40s` max) para soportar cambios de celda 4G/5G y zonas de baja cobertura.
- **Reconexión automática y protección anti-bucle EOF / `AudioTrack`**:
  - Monitorización de red (`ConnectivityManager.NetworkCallback`) con backoff progresivo (`2s` a `15s`).
  - Detección activa de cierres silenciosos de stream HTTP (`EOF` con `isLoading == false` tras haber alcanzado `STATE_READY`), oscilaciones rápidas `STATE_BUFFERING <-> STATE_READY` (≥3 en 4 s por desfase de `latencyUs` en `AudioTrack`) y bloqueos de buffering (>20 s), deteniendo `ExoPlayer` limpiamente y reconectando la emisora sin saturar `MediaRouter` ni el servicio de notificaciones.
- **Mandos del volante**: soporte de eventos `KEYCODE_MEDIA_NEXT`, `KEYCODE_MEDIA_PREVIOUS`, `KEYCODE_CHANNEL_UP/DOWN`, `KEYCODE_NAVIGATE_NEXT/PREVIOUS`, etc. (cambia de emisora cuando suena la radio o salta +30s/-10s cuando suena un podcast).

### 3. Podcasts
- **Búsqueda y suscripción**: búsqueda mediante la API pública de iTunes (`ItunesSearchApi`) y soporte para añadir feeds RSS/XML personalizados manualmente.
- **Analizador RSS propio (`RssFeedParser`)**: extracción de episodios, duraciones, fechas e imágenes con `XmlPullParser`.
- **Modo Offline e Historial**: descarga local de episodios MP3 para escuchar sin conexión y guardado automático de la posición de reproducción cada 5 segundos en Room (`PodcastDatabase`).

### 4. Google Cast en Radio y Podcasts
- Botón **Google Cast** (`GoogleCastButton`) disponible en la barra superior tanto en modo **Radio** como en **Podcasts**.
- **Arbitraje automático de sesión Cast**:
  - En modo **Radio**, `RadioService` utiliza `CastPlayer` (`androidx.media3:media3-cast`) para enviar el stream en directo al dispositivo Cast / Google Home Mini.
  - En modo **Podcasts**, `PlayerController` gestiona el envío del episodio y la sincronización de posición con `RemoteMediaClient` (`isPodcastCastActive`), evitando conflictos entre ambos reproductores sobre la misma sesión de `CastContext`.

### 5. Backup e Importación Unificados (JSON)
- Desde el menú superior (`⋮` → **Exportar backup** / **Importar backup**) se genera e importa un único archivo JSON (`StationBackup`, versión 2) que incluye:
  - Lista de emisoras de radio guardadas y favoritas (`stations`).
  - Podcasts suscritos/favoritos (`podcasts`).
  - Historial y progreso de reproducción de episodios (`episodeHistory`).
- Retrocompatible con backups anteriores (versión 1) que solo contenían emisoras de radio.

---

## Estructura del Proyecto

- `app/src/main/java/com/miradio/`
  - `MainActivity.kt` / `RadioApp.kt` / `CastOptionsProvider.kt`: punto de entrada, coordinación de audio y proveedor Google Cast.
  - `data/`: base de datos Room de emisoras (`AppDatabase`), API Radio Browser, `StreamResolver`, overrides de streams y `StationBackup` (exportación/importación JSON unificada).
  - `service/RadioService.kt`: `MediaSessionService` de radio con `ExoPlayer` + `CastPlayer`, reconexión automática y vigilancia de estabilidad de stream.
  - `ui/`: `RadioScreen.kt` (navegación principal y mini-reproductor unificado), `RadioViewModel.kt` y pantallas de emisoras.
  - `podcast/`: módulo completo de podcasts integrado (`data/local/PodcastDatabase`, `data/remote/ItunesSearchApi`, `data/remote/RssFeedParser`, `data/repository/PodcastRepository`, `player/PodcastPlaybackService`, `player/PlayerController`, `ui/PodcastViewModel` y pantallas Compose).
- `hardware_radio/`: configuración ESPHome y Home Assistant para el panel físico ESP32 con pantalla OLED.

---

## Compilación

Requisitos: JDK 17 (por ejemplo, el JBR incluido en Android Studio) y Android SDK (`compileSdk = 36`).

```powershell
# Compilar APK de release estándar (minSdk 31, targetSdk 34)
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleRelease

# Compilar APK de compatibilidad para coche (minSdk 24)
.\gradlew.bat assembleRelease -PcarCompatibilityTarget=34
```

El APK universal firmado se genera en:
`app/build/outputs/apk/release/app-universal-release.apk`
