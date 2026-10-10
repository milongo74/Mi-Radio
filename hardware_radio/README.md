# Panel radio ESP32 → Home Assistant → Google Home Mini

Panel físico de control de la radio: 3 pulsadores + pantalla OLED.
El "cerebro" es Home Assistant (única fuente de verdad: `input_select.radio_station`).
El ESP32 es un terminal tonto: avisa de pulsaciones y muestra las dos líneas
de texto que HA le empuja. El audio siempre sale por el Google Home Mini.

## Arquitectura (Opción B)

```
[Pulsadores+Pantalla ESP32] ──WiFi──▶ [Home Assistant] ──Cast──▶ [Google Home Mini]
        (terminal tonto)           (decide y reproduce)            (suena el audio)
```

- **ESP32**: 3 botones (previo/siguiente/play-pausa) llaman a servicios de HA.
  No tiene lista de emisoras ni lógica: es un mando.
- **HA**: un único `input_select.radio_station` donde está la verdad.
  Al cambiar, reproduce en el Mini y actualiza dos entidades `text`
  (`radio_station_name`, `radio_state`) que el ESP pinta en el OLED.
- **Home Mini**: el único que emite sonido.

## Guía rápida

1. **Hardware**: consulta `BOM.md` (compras) y `wiring.md` (conexiones).
2. **Home Assistant**:
   - Crea/pega los helpers de `homeassistant.yaml`:
     - `input_select.radio_station` con tus emisoras (desde `../app/src/main/.../DefaultStations.kt` o radio-browser).
     - `text.radio_station_name` y `text.radio_state` (textos para el OLED).
   - Averigua la entidad de tu Nest Mini: Ajustes → Dispositivos → Reproductores.
     Sustitúyela en `homeassistant.yaml` y en el YAML del ESP32
     (`media_player.home_mini`).
   - Añade las 2 automatizaciones del fichero.
3. **ESPHome**:
   - `cp secrets.yaml.example secrets.yaml` y rellena (`wifi_ssid`, `wifi_password`,
     `api_encryption_key` → `esphome wizard` te la genera, `ota_password`).
   - Flashea: `esphome run esp32_radio.yaml` (con el ESP conectado por USB).
   - Conecta el dispositivo a HA: Ajustes → Dispositivos → Añadir → ESPHome →
     nombre `radio_panel` + clave API.
4. **Botones**: previo (GPIO32), siguiente (GPIO33), play/pausa (GPIO34).
   Están configurados con debounce 20 ms y pull-up interno (activo bajo).

## Reglas del diseño

- Sin `select` en el ESP: los pulsadores solo disparan `select_previous/select_next`.
- `media_content_type` por stream (HLS → `application/vnd.apple.mpegurl`).
- Si el Home Mini rechaza un HLS concreto, probar `audio/mpeg` o re-encolar
  (`mode: queued`).
- Pantalla en ASCII (MVP): los títulos de la tabla NO llevan acentos.

## Señal WiFi

El puesto da ~-40 dBm en 2,4 GHz (medido con el móvil en esa banda; el ESP32 solo
usa 2,4 GHz). Señal excelente: antena integrada suficiente. El YAML incluye el
sensor `Panel Radio RSSI` para vigilarlo desde HA; si bajara de -75 dBm estable,
revisa repetidores o mover el router.