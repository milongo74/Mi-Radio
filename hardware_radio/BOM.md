# Panel radio — Lista de materiales (BOM)

Panel "terminal tonto": pulsadores + pantalla que controlan Home Assistant.
El audio siempre suena en el Google Home Mini.

## Componentes imprescindibles

| # | Pieza | Referencia | Cantidad | Notas |
|---|-------|-----------|:--------:|-------|
| 1 | Placa ESP32 | ESP32 DevKit V1 (WROOM-32) | 1 | Antena integrada (señal 2,4 GHz ~-40 dBm: sobrado). No hace falta versión IPEX |
| 2 | Pulsadores momentáneos | Tact switch 12x12 mm | 3 | Prev / Next / Play-Pausa |
| 3 | Tapas de pulsador | Para tact switch 12 mm | 3 | Opcional pero cómodo |
| 4 | Pantalla OLED | SSD1306 128x64 (0,96") I2C | 1 | 4 pines: VCC, GND, SDA, SCL |
| 5 | Cables dupont | Hembra-hembra | ~8 | Una tira de 10 vale |
| 6 | Protoboard | Para prueba | 1 | Prototipo sin soldar |
| 7 | Placa de perforaciones (perfboard) | Montaje definitivo | 1 | Opcional la primera vez |
| 8 | Alimentación | Cargador USB 5V (+ cable microUSB/USB-C) | 1 | El DevKit alimenta el OLED (3,3 V) |
| 9 | Caja | Caja impresa 3D o de empotrar | 1 | Opcional (diseño por definir) |

## Hostilidades innecesarias (NO comprar)

- Resistencias → se usan los pull-up internos del ESP32 (`INPUT_PULLUP`).
- Fuente aparte para el OLED → se alimenta desde el DevKit (3V3).
- Bocina/led → no forman parte del plano MVP (el sonido sale del Home Mini).

## Cable USB

Tipo: **datos** (no solo carga), porque se usa una sola vez para flashear el firmware
(USBOTG/ESPhome flasheo). Vale cualquier cable de datos que tengas.

## Total estimado

~10-15 € (placa) + ~4 € (pulsadores) + ~5 € (OLED) + material menor. Sin antena extra.