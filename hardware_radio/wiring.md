# Conexionado — Panel radio ESP32

Vista superior: el DevKit con la antena IPEX hacia un lado.

```
        ESP32 DevKit V1 (WROOM-32)
  ┌───────────────────────────────┐
  │ USB                           │
  │                               │
  │ 3V3 ──► OLED VCC              │
  │ GND ──► OLED GND              │
  │ GND ──► Botones (común)       │
  │                               │
  │ 21 (SDA) ──► OLED SDA         │
  │ 22 (SCL) ──► OLED SCL         │
  │                               │
  │ 32 ──► Pulsador PREV          │
  │ 33 ──► Pulsador NEXT          │
  │ 34 ──► Pulsador PLAY/PAUSA    │
  └───────────────────────────────┘
```

## Tabla de pines

| Función | Pin ESP32 | Va a |
|---------|:---------:|------|
| I2C SDA | GPIO 21 | OLED SDA |
| I2C SCL | GPIO 22 | OLED SCL |
| 3,3 V   | 3V3       | OLED VCC |
| GND     | GND       | OLED GND |
| Botón PREV | GPIO 32 | Al pulsar: GND |
| Botón NEXT | GPIO 33 | Al pulsar: GND |
| Botón PLAY/PAUSA | GPIO 34 | Al pulsar: GND |
| GND común botones | GND | Patas externas de los 3 botones |

## Notas

- Los botones se conectan **entre el GPIO y GND**: el ESP32 activa su resistencia
  interna de pull-up. Al pulsar, la entrada pasa a LOW (activo bajo).
  No hace falta resistencia externa.
- **GPIO 34 es solo entrada** (sin pull-up) → para pulsadores irá perfecto.
- El OLED SSD1306 es I2C a **0x3C** por defecto (configurado así en el YAML).
- Tensión: no cablear el OLED a 5V desde este DevKit; usa 3V3 directamente.

## Cableado del puesto de mando (empotrado)

1. Sujeta los 3 pulsadores a la placa perforada.
2. Cablea el común de las 3 patas externas a un único hilo GND.
3. Los 3 GPIO a las patas internas de cada botón.
4. OLED a 4 hilos (SDA, SCL, VCC, GND).
5. Conecta antena IPEX (si la hay) a la placa.

## Alimentación

- USB del DevKit a un cargador de móvil 5V: suficiente.
- Si se quiere empotrar con alimentación por cable, se puede soldar a los pines 5V/GND
  de la placa desde una fuente 5V estabilizada.