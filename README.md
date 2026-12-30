# Dashboard++ for ESP32

[![PlatformIO](https://img.shields.io/badge/PlatformIO-Core-orange.svg)](https://platformio.org/)
[![Framework](https://img.shields.io/badge/Framework-Arduino-blue.svg)](https://www.arduino.cc/)
[![MCU](https://img.shields.io/badge/MCU-ESP32--WROOM--32-green.svg)](https://www.espressif.com/en/products/socs/esp32)
[![Display](https://img.shields.io/badge/Display-ILI9488--TFT--480x320-red.svg)](https://github.com/lovyan03/LovyanGFX)
[![License](https://img.shields.io/badge/License-MIT-brightgreen.svg)]()

**Dashboard++** is an ultra-high-performance, production-grade automotive digital instrument cluster and telemetry solution designed for motorcycles, cars, and custom electric/combustion vehicles powered by the **ESP32 WROOM-32** dual-core microcontroller.

Featuring a 4.0-inch ILI9488 TFT display (480×320 resolution) driven over a 60 MHz SPI bus using **LovyanGFX** with PROGMEM-mapped VLW fonts, Dashboard++ blends real-time multi-sensor fusion algorithms, sprite-based anti-aliased digit rendering, dirty-rendering optimizations, hysteresis-based dynamic CPU frequency scaling, persistent NVS configuration management, and a **Bluetooth LE link** to the companion Android app, which carries the whole settings page, 1 Hz telemetry pushes, NVS backup/restore, the weather printed on the panel (fetched by the phone and handed over), and firmware updates. A build from this tree has **no Wi-Fi stack of any kind** — see *How to read this manual*.

---

## How to read this manual

Two generations are described in these pages, and they are not the same product:

- **A current-build unit** — anything built from this tree, i.e. **V2.0.0** and the Changelog
  entries it collects on top of V1.5.1, the current build being **2.1.8** — is **BLE-only, with no
  Wi-Fi stack at all**. `src/web.cpp` (the SoftAP and station join, every REST handler, the Web Portal,
  the LAN install route **and the weather-fetch task**), `src/webui.html` and
  `scripts/gzip_webui.py` were **deleted on 2026-11-02**, and there is no build flag that
  compiles any of it back: a unit flashed from here has no SoftAP, no IP, no
  `http://192.168.4.1`, no HTTP API, no page on the panel, and no weather it fetched by
  itself. Its one network door is Bluetooth LE (GATT service `d9a1f000-6c1e-4b8a-9f2d-3e7c1a5b9d40`,
  `src/bt.cpp` + `src/bt_proto.h` + `src/bt_rpc.cpp`). Firmware can be flashed over USB serial
  or updated over BLE from the Android app.
- **A unit still running 1.4.x or older** keeps all of that: Wi-Fi, the portal, the REST
  API, `POST /api/ota`, and no Bluetooth at all (the GATT server landed after those releases).
  The Android app cannot reach such a unit at all — it speaks GATT and nothing else — so those
  units are configured and flashed from their own portal or over the wire.

So whenever a sentence says "in the Web UI…", "post to `/api/…`", "open `192.168.4.1`" or
"the unit fetches…", read it as **on a Wi-Fi firmware (≤ 1.4.x)**. On a current-build unit,
the same settings live in the Android app's dashboard-settings slot over Bluetooth, and the
rest of that sentence does not apply. Chapters and sections that describe a whole
Wi-Fi-only subsystem carry the qualifier in their heading. The deleted sources are in git
history (`git show 7104bf96^:src/web.cpp`, `…:src/webui.html`) if a Wi-Fi-era unit ever has
to be understood in detail.

## Technical Table of Contents
1. [Executive Overview](#executive-overview)
2. [System Architecture & Task Allocation](#system-architecture--task-allocation)
3. [Hardware Component Specifications](#hardware-component-specifications)
4. [Hardware Pinout Matrix](#hardware-pinout-matrix)
5. [Software Architecture & Mathematical Models](#software-architecture--mathematical-models)
   - [Dual-Source Speed Fusion & Odometer Engine](#1-dual-source-speed-fusion--odometer-engine)
   - [Anti-Aliased GFX Engine & 7-Segment Fonts](#2-anti-aliased-gfx-engine--7-segment-fonts)
   - [Marine Resistive Fuel Sender: Divider, Ohm-Domain Table & Filtering](#3-marine-resistive-fuel-sender-divider-ohm-domain-table--filtering)
   - [Steinhart-Hart Coolant Temperature Math](#4-steinhart-hart-coolant-temperature-math)
   - [Fuel Economy & Performance Drag Timer](#5-fuel-economy--performance-drag-timer)
   - [Power Management & Dynamic CPU Scaling](#6-power-management--dynamic-cpu-scaling)
6. [The BLE Link: GATT, Framing and RPC Methods](#the-ble-link-gatt-framing-and-rpc-methods)
   - [Noise Bench](#noise-bench)
   - [Historical: the Web Portal and REST API (units running ≤ 1.4.x)](#historical-the-web-portal-and-rest-api-units-running--14x)
7. [NVS Configuration Parameter Reference](#nvs-configuration-parameter-reference)
8. [Android Companion App](#android-companion-app)
   - [The shell: one bar, one pager, one list](#the-shell-one-bar-one-pager-one-list)
   - [The garage: a card is a vehicle and the unit that belongs to it](#the-garage-a-card-is-a-vehicle-and-the-unit-that-belongs-to-it)
   - [Identity: which dashboard belongs to which card](#identity-which-dashboard-belongs-to-which-card)
   - [Connection: one page, one ladder, and a reason line](#connection-one-page-one-ladder-and-a-reason-line)
   - [Pairing a phone to a unit: what you actually do](#pairing-a-phone-to-a-unit-what-you-actually-do)
- [Telemetry: the unit pushes, the app stopped asking](#telemetry-the-unit-pushes-the-app-stopped-asking)
   - [Dashboard settings: the generated schema, drawn natively](#dashboard-settings-the-generated-schema-drawn-natively)
   - [Trip log: one file per drive, tagged with the card](#trip-log-one-file-per-drive-tagged-with-the-card)
    - [Always On: the link and the recorder outlive the app](#always-on-the-link-and-the-recorder-outlive-the-app)
   - [Photos: pick, crop, one JPEG per vehicle](#photos-pick-crop-one-jpeg-per-vehicle)
   - [The garage: one JSON file the owner can open](#the-garage-one-json-file-the-owner-can-open)
   - [Storage: the folder the owner can open](#storage-the-folder-the-owner-can-open)
   - [Sharing a drive](#sharing-a-drive)
   - [Building and testing the app](#building-and-testing-the-app)
9. [Codebase Architecture & File Map](#codebase-architecture--file-map)
10. [Build, Installation & Flashing Guide](#build-installation--flashing-guide)
11. [Simulation & Demo Mode](#simulation--demo-mode)
12. [License & Credits](#license--credits)

---

## Executive Overview

Dashboard++ replaces legacy analog or basic digital gauges with an automotive-grade telemetry console. Key capabilities include:

- **Dual Speed Fusion (Hall Effect + GNSS):** Dynamically fuses microsecond-level hardware interrupt pulses with NMEA GPS speed vectors, adjusting confidence based on satellite lock quality ($N_{\text{sat}}$) and cross-checking delta errors.
- **Sprite-Based Anti-Aliased Speed Rendering:** The main speed readout is pre-rendered to an off-screen LGFX_Sprite using a 120px VLW 7-segment digital font, then pushed to the display in a single DMA transfer — reducing SPI bus contention and eliminating per-digit draw calls.
- **PROGMEM VLW Font System:** All fonts (Conthrax SemiBold and DS-DIGIT variants) are compiled into flash as PROGMEM byte arrays (generated from the `.vlw` sources in `Fonts/` by `scripts/vlw_to_header.py`; `data/Fonts/` is kept byte-identical for the LittleFS image), loaded at build time via `loadVLWFont()` — zero DRAM per glyph, no runtime filesystem lookups.
- **Dirty-Rendering Frame Pipeline:** Element state tracking ensures only mutated visual regions are drawn to the SPI bus, with dedicated per-element refresh rate throttles for speed, satellite count, timer, battery, fuel economy, and average speed. Since V2.1.5 this is **per character**: each readout repaints only the glyphs that changed, inside erase boxes sized from the font's own ink records, so a rolling digit no longer clears and redraws the row around it (see §2).
- **Configurable 7-Segment Digital Fonts:** 120px (sprite) and 28px (direct) seven-segment fonts with background "ghost digit" rendering (888 backdrop effect) and fully user-configurable integer and decimal digit boundaries for all telemetry counters.
- **Full Sensor Suite Integration:** Precise fuel level monitoring (20-point piecewise linear calibration table + EMA filtering), engine coolant thermistor telemetry (Steinhart-Hart equation), battery voltage divider monitoring, trip fuel economy tracking, **trip average speed**, and a **session max speed (Vmax)** readout display.
- **FreeRTOS Dual-Core Multitasking:** Strict core isolation — the continuous ~1.1KB/s GNSS UART stream is quarantined in its own Core 0 task (bulk ring-buffer read, bounded per tick, sitting below the BLE stack), while the vehicle sensor suite and UI rendering run on Core 1, so a GPS stream backlog can never stall the dashboard or freeze any real-time value.
- **Bluetooth LE link to the companion app (all builds from this tree):** one GATT service with three characteristics — telemetry (notify, the same 1 Hz snapshot JSON), RPC (write, the JSON request/response methods that replaced every REST endpoint, including NVS backup as a `config.get` chunk stream and restore as `config.set`), and OTA (write-nr, the firmware image path; install events use `BT_F_OTA` on the RPC characteristic — see *The BLE Link*). Pairing is LE Secure Connections with a 6-digit passkey shown full-screen on the panel; every characteristic demands an encrypted, bonded link, and a factory reset clears the bonds. The panel's weather widget is fed by the phone (the unit has no radio to fetch it with), as is the clock (`time.set` at link-up and every six hours).
- **Hysteresis-Based Dynamic CPU Scaling:** Three-state frequency governor (240/160/80 MHz) with hysteresis deadbands prevents oscillation, and thermal throttling automatically caps frequency at configurable warning/critical temperature thresholds.

---

## System Architecture & Task Allocation

The system leverages the ESP32's Xtensa dual-core processor via FreeRTOS tasks to guarantee deterministic sensor sampling without visual stuttering or UI delays.

```
┌─────────────────────────────────────────────────────────────────────────────────┐
│                             ESP32 WROOM-32 DUAL-CORE                            │
├────────────────────────────────────────┼────────────────────────────────────────┤
│    CORE 0  (GNSS Stream & BLE Link)    │  CORE 1  (Vehicle Sensors & Display)   │
├────────────────────────────────────────┼────────────────────────────────────────┤
│┌──────────────────────────────────────┐│┌──────────────────────────────────────┐│
││ Task: GpsTaskCore0 (Prio 2, 4KB)     │││ Task: SensorTaskCore1 (Prio 2, 4KB)  ││
││                                      │││                                      ││
││• UART2 @ 115200 bulk ring drain      │││• Hall Sensor GPIO33 ISR              ││
││  (readBytes() batch, 1024 B cap)     │││• ADC: Fuel 32, Temp 36, Bat 35       ││
││• TinyGPS++ NMEA + UBX NAV-PVT        │││• Fuel Economy & Accel Timer          ││
││• Speed Fusion & Odometer calc        │││• Trip Average Speed                  ││
││• GNSS epoch -> settimeofday          │││• Safe sync via g_stateMutex          ││
││• Safe sync via g_stateMutex          │││                                      ││
││                                      │││                                      ││
││──────────────────────────────────────│││──────────────────────────────────────││
││ Task: BtTaskCore0 (Prio 1, 8KB)      │││ Main Loop (Priority 1)               ││
││                                      │││                                      ││
││• BLE GATT server (DPP-#### adv)      │││• Dirty-Rendering Frame Pipeline      ││
││• LE SC pairing, passkey on panel     │││• LovyanGFX SPI Driver (60 MHz)       ││
││• Frame reassembly / fragmenting      │││• Sprite-Based Speed (120px VLW)      ││
││• RPC methods, OTA image path         │││• Hysteresis CPU 80/160/240 MHz       ││
││• 1 Hz telemetry pump (TELEM)         │││• Auto-Brightness Backlight PWM       ││
││ • OTA frames ride the OTA char.      │││• Ignition Deep Sleep State Mach.     ││
││• 3 s hold, then restart              │││• Telemetry Logging to 4KB Ring       ││
││                                      │││                                      ││
││──────────────────────────────────────│││──────────────────────────────────────││
││ Task: NoiseBench (Prio 1, 4KB)       │││ CPUProbe0 (Core 0) + CPUProbe1       ││
││ Task: CPUProbe0 (Prio 1, 2 KB)       │││ (Prio 1, 2 KB each): idle + freq     ││
││→ perf and the frequency governor     │││ sampling behind the perf method      ││
│└──────────────────────────────────────┘│└──────────────────────────────────────┘│
└─────────────────────────────────────────────────────────────────────────────────┘
```

> [!NOTE]
> The GNSS task sits on Core 0 **below** the BLE stack on purpose: the module streams
> ~1.1KB/s continuously and the drain is I/O-gated at the byte arrival rate, so it can never
> out-run the stream. GPS is 1Hz-tolerant data, so if the radio preempts the drain, only GPS
> values lag — the vehicle sensors and the screen are never touched. `btTask` is the one task
> that can be given work in bulk (a config save, an image write), and it runs at priority 1 so
> the two sensor tasks outrank it.

> [!NOTE]
> **There is no weather fetch task.** The unit has no radio, so the panel's weather widget is
> fed from the phone: the app sends `weather.set` as an RPC request/response (`BT_F_REQ` / `BT_F_RESP`)
> with temperature, humidity, wind, sunrise/sunset as epoch seconds (converted
> to `HH:MM` through `TZ_OFFSET_HOURS` + `TZ_DST_RULE`), the city label and a `valid` flag, and
> the result lands in `g_weatherData`. Nothing on the unit asks for it, retries it or caches an
> HTTP response — before the first valid push the widget draws `Weather Offline (waiting for phone...)`;
> after a valid push it shows the received values, and the app sends `valid=false` when that feed
> becomes stale. The same applies to the clock: the app pushes `time.set` at link-up and every six
> hours, and a GNSS fix sets it too.

> [!NOTE]
> Every FreeRTOS task is started through `startTask()` in `src/main.cpp`, which checks the
> `xTaskCreatePinnedToCore()` return value, retries once on half the requested stack (a reduced
> stack usually fits and beats a missing subsystem) and, if that fails too, records the task in a
> `failedTasksMask` and logs it with the free heap. A task that cannot start is therefore named in
> the boot log instead of silently missing — the failure that used to show up only as a frozen
> heartbeat, a dead link or dead sensors.

---

## Hardware Component Specifications

| Component | Part / Model | Protocol / Signal | Specifications |
| :--- | :--- | :--- | :--- |
| **Microcontroller** | ESP32-WROOM-32 | Xtensa 32-bit LX6 | Dual-core 240 MHz, 520 KB SRAM, 4 MB SPI Flash, RTC IO |
| **Display Panel** | ILI9488 TFT LCD (4.0") | SPI3 (16-bit RGB565) — SCLK GPIO18, MOSI GPIO23, CS GPIO5, DC GPIO27, RST GPIO14 (no MISO) | 480×320 pixels, 60 MHz SPI bus speed (clamped to 1–80 MHz), hardware CS/DC/RST |
| **Display Backlight** | LED Backlight (`BL_DISPLAY`, GPIO12) | LEDC PWM — pin-based `ledcAttach(BL_DISPLAY, BL_PWM_HZ, 8)` | hardware PWM at `BL_PWM_HZ` (default **12 kHz** — above the audible range — configurable 1–40 kHz), 8-bit resolution (256 brightness levels), logarithmic fading; the LEDC channel is assigned by the arduino-esp32 3.x wrapper |
| **GNSS Module** | BZGNSS P25 Pro (u-blox M10) | UART2 (RX=GPIO16, TX=GPIO17) | 115200 baud (configurable), UBX NAV-PVT / NMEA 0183 stream (module is preconfigured — the firmware is receive-only), 10 Hz update rate, multi-constellation (GPS/GLONASS/BDS/Galileo), UTC epoch time synchronization |
| **Wheel Speed Sensor** | Hall Effect Interrupt | GPIO33 (Input Pullup) | Any-edge ISR stamps the edges; interval/filter logic runs on the sensor task, microsecond timing |
| **Fuel Level Sensor** | Marine Resistive Sender (capacitive touch removed in v1.3.6) | GPIO32 (ADC1_CH4) | Voltage divider behind an excitation resistor, ohm-domain calibration table (up to 20 points), oversampling + EMA smoothing, open/short detection |
| **Engine Temp Sensor** | NTC Thermistor (10k/100k) | GPIO36 (ADC1_CH0) | Analog 0–3.3V, Steinhart-Hart equation, voltage divider balance |
| **Battery Voltage** | Voltage Divider (5.7:1) | GPIO35 (ADC1_CH7) | Analog 0–3.3V, range 0–18.8V DC, sampled every 500 ms |
| **Power / Ignition** | Ignition Key Sense Line | GPIO4 | High=Ignition ON, Low=Power Lost → Animated Deep Sleep |

---

## Hardware Pinout Matrix

> For the board side of the same information — which connector/plug each signal lives on,
> with the connector pin numbers and the small-part roles — see
> [`hardware/PINOUT.md`](hardware/PINOUT.md).

| ESP32 Pin | Function Name | Peripheral Type | Signal Direction | Hardware Configuration & Notes |
| :---: | :--- | :--- | :---: | :--- |
| **GPIO0** | BOOT | Factory Reset | Input (Pullup) | `pinMode(0, INPUT_PULLUP)`; **hold BOOT 4 s, release, hold 4 s again** within the first 30 s after boot to wipe the config — the reliable path. The release in the middle is required because GPIO0 is shared with the serial adapter's DTR line through the auto-reset transistor: a PC that holds DTR asserted keeps GPIO0 low forever, and the old single 8 s hold wiped the config on every boot with nobody touching the board. The serial fallback (send `RESET` within the first 2 s of boot) is matched against a rolling 32-character window, so boot-log echo can no longer fill the capture and hide the command (issue #39) |
| **GPIO1** | Console TX | Debug Console | Output | `Serial.setPins(1, 3)` pins the console explicitly (arduino-esp32 3.x moved the UART1 default to GPIO26/27) |
| **GPIO3** | Console RX | Debug Console | Input | Same `Serial.setPins(1, 3)` call |
| **GPIO4** | `POWER_SENSE_PIN` | Power Sense | Input (No Pull) | Ignition sense line; triggers EXT0 RTC wake up from deep sleep |
| **GPIO5** | `CS_DISPLAY` | SPI Chip Select | Output | Hardware SPI CS for ILI9488 Display |
| **GPIO12** | `BL_DISPLAY` | Backlight PWM | Output | Pin-based `ledcAttach(BL_DISPLAY, BL_PWM_HZ, 8)` — frequency is the `BL_PWM_HZ` knob (default 12 kHz, above hearing), 8-bit resolution |
| **GPIO14** | `SPI_RST` | Display Reset | Output | Active-Low hardware reset line for ILI9488 |
| **GPIO16** | `GNSS_UART2_RX_PIN` | GPS Serial RX (UART2) | Input | Connected to the GNSS module TX pin. Receive-only: the firmware never transmits to the module |
| **GPIO17** | `GNSS_UART2_TX_PIN` | GPS Serial TX (UART2) | Output | Connected to the GNSS module RX pin; configured but idle - no UBX command is ever sent |
| **GPIO18** | `cfg.pin_sclk` | SPI Clock | Output | Hardcoded in `gfx.cpp` (SPI3_HOST), 60 MHz default |
| **GPIO19** | `HIGH_BEAM_SENSE_PIN` | High-beam input | Input (Pulldown) | J15-4 (`D19`): 12 V high-beam feed through the external opto conditioner, active-high; internal pull-down keeps an unwired line LOW |
| **GPIO21** | `TURN_SIGNAL_RIGHT_PIN` | Right indicator input | Input (Pulldown) | J15-2 (`SDA`, also on J8-1): 12 V right indicator lamp feed through the external opto conditioner, active-high (pulsed by the car's flasher) |
| **GPIO22** | `HEADLIGHT_SENSE_PIN` | Headlight input | Input (Pulldown) | J15-3 (`SCL`, also on J8-2): 12 V headlights / low-beam feed through the external opto conditioner, active-high |
| **GPIO23** | `cfg.pin_mosi` | SPI Master Out | Output | Hardcoded in `gfx.cpp`, LCD data/command stream |
| **GPIO25** | `TRIP_RESET_PIN` | Trip Reset Button | Input (Pullup) | Momentary push button to GND; hold `TRIP_RESET_HOLD_MS` to zero the trip stats (issue #17). Internal ~45 kΩ pull-up, no external parts |
| **GPIO26** | `TURN_SIGNAL_LEFT_PIN` | Left indicator input | Input (Pulldown) | J15-1 (`D26`): 12 V left indicator lamp feed through the external opto conditioner, active-high (pulsed by the car's flasher) |
| **GPIO27** | `SPI_DC` | Data / Command | Output | High = Data, Low = Command for ILI9488 controller |
| **GPIO32** | `FUEL_TOUCH_PIN` | Fuel sender input | Input | Dedicated ADC1 Channel 4 pin: 3V3 → `FUEL_EXC_RES_OHM` → GPIO32 → sender → tank ground (capacitive touch removed in v1.3.6) |
| **GPIO33** | `HALL_SENSOR_PIN` | Hall Interrupt | Input (Pullup) | Any-edge (`CHANGE`) hardware interrupt: the ISR timestamps both transitions, the filter chain validates them on the sensor task |
| **GPIO34** | `LIGHT_SENSOR_PIN` | Ambient Light | Input (No Pull) | LDR ambient light sensor for auto-brightness (calibrated via `/api/ambient/cal-dark` / `cal-bright`) |
| **GPIO35** | `BATTERY_SENSE_PIN` | Battery ADC | Input (No Pull) | Connected to 5.7:1 precision resistor divider node |
| **GPIO36** | `TEMP_SENSE_PIN` | Engine Temp ADC | Input (No Pull) | Connected to NTC thermistor / balance resistor divider node |

> [!IMPORTANT]
> GPIO32 is dedicated to the fuel ADC input to avoid pin-sharing conflicts with the GPIO33 Hall interrupt hardware line.

> [!NOTE]
> This matrix matches the code (`src/dashboard.h` pin defines and the hardcoded display SPI pins in `src/gfx.cpp`), which is the source of truth. The GNSS serial pair moved from GPIO25/26 to **GPIO16/17** during the pin-swap test and stayed there, which is what freed **GPIO25** for the trip-reset button. **GPIO26**, **GPIO21/22** (former compass I²C) and **GPIO19** now carry the four vehicle light inputs on the J15 spare pads (see *Vehicle Light Inputs* below); GPIO15 (J15-5) stays spare as a strapping pin. Strapping pins (`GPIO0`, `GPIO2`, `GPIO5` = `CS_DISPLAY`, MTDI/`GPIO12`, MTDO/`GPIO15`) are deliberately not used for buttons — a button to GND can hold them the wrong way during reset and block boot. The display SPI bus has no MISO line (`cfg.pin_miso = -1`).

### Vehicle Light Inputs (Turn Indicator & Headlight Icons)

Two dashboard screen elements are driven by the real vehicle lighting circuits through an **external 12 V → 3.3 V conditioning module** on the `J15` spare pads (no carrier PCB change):

| J15 pad | GPIO | Define | Signal |
|---|---|---|---|
| `D26` (1) | GPIO26 | `TURN_SIGNAL_LEFT_PIN` | Left indicator lamp feed — **pulsed** +12 V at the car's flasher rhythm (~1.5 Hz) |
| `SDA` (2) | GPIO21 | `TURN_SIGNAL_RIGHT_PIN` | Right indicator lamp feed — pulsed +12 V |
| `SCL` (3) | GPIO22 | `HEADLIGHT_SENSE_PIN` | Headlights / low-beam feed — steady +12 V |
| `D19` (4) | GPIO19 | `HIGH_BEAM_SENSE_PIN` | High-beam feed — steady +12 V |
| `D15` (5) | GPIO15 | — | Unused (strapping pin) |
| `GND` (6) | GND | — | Common ground for the conditioner |

- **Conditioning circuit:** four identical channels mirror the carrier's IGN input (`OK1`): the vehicle feed passes a 1 kΩ series resistor into an optocoupler LED (EL357N-B or PC817/EL817; TVS + reverse-polarity protection across the input). On the 3.3 V side the collector (pin 4) goes to the 3.3 V rail, the emitter (pin 3) goes to the J15 pad with a 10 kΩ pull-down + 100 nF to GND — non-inverting and active-high. The firmware enables the ESP32 internal pull-down as well, so an unwired line reads LOW.
- **3.3 V reference:** `J15` carries no supply pin; tap `V3V3` (DevKit `3V3` pin, `J10b` pos 16, or the `C13` pad) — or fit a small 3.3 V LDO fed from `V5` (`J13-4` / `J8-3` / `JP1-1`). Current draw is ~1 mA per channel.
- **Shared nets:** `GPIO21/22` also reach `J8` pins 1/2 in the GNSS footprint — leave those pads unconnected or confirm the GNSS wiring leaves SDA/SCL high-impedance before using them for light inputs.
- **Never connect raw 12 V to a GPIO.** Tap the left/right indicator lamp +12 V **downstream of the flasher**, the low-beam feed and the high-beam feed, and verify each with a multimeter before connecting (LED retrofit lamps and CAN-bus cars may not present a simple 12 V feed).
- **Icon logic:** both icons are drawn in a 38×38 px box (half the 76 px speed-digit height), each enclosed in a circle (ring). When lit, the interior (space between the glyph and the ring, arrow bodies, half-moon lamp body) is filled in a darker shade of the icon's colour and the ring, arrow outlines, lamp outline and beam rays stay bright (green for the indicator and low beam, blue for high beam). When unlit, the interior turns to `ghost_color` — the same grey as the ghost digits, regardless of `SHOW_GHOST_DIGITS` — with the outlines in a darker shade of that grey, so the icon badges stay visible on screen when the lamps are off. The turn-indicator icon (double arrow) lights while either indicator feed is active and flashes at the car's own rhythm — no software flasher, just a 30 ms debounce. The headlight icon uses a half-moon lamp with downward-angled rays on low beam and level rays on high beam; high beam takes priority over low beam. By default the two icons stack in a column immediately left of the speed digits (indicator at x 104..141, y 156..193; headlight below at y 198..235 on the default 480×320 layout). Both elements have a Visible toggle and XY position offsets (`SHOW_ELEMENT_INDICATOR` / `OFFSET_INDICATOR_X/Y`, default `-117 / 15`; `SHOW_ELEMENT_HEADLIGHT` / `OFFSET_HEADLIGHT_X/Y`, default `-117 / 57`) editable from the app's **UI Layout** settings. Like the clock, speed digits, badge and weather card, the offset names the icon's own centre relative to the screen centre (`BIG_CENTER_X/Y`), so `0 / 0` centres an icon on the display while each icon keeps its own independent offset.

---

## Software Architecture & Mathematical Models

### 1. Dual-Source Speed Fusion & Odometer Engine

Dashboard++ features a dual-source speed calculation engine that combines low-latency wheel rotation timing with absolute satellite GPS telemetry.

#### Hall Sensor Calculation & 5-Layer Defense Pipeline
Speed is derived from microsecond timing between consecutive interrupt pulses on GPIO33, protected by an end-to-end 5-layer defense pipeline that eliminates spark ignition EMI glitches, prevents baseline collapse during deceleration, and bounds rate-of-change to physical limits:

1. **Layer 1: Measured Pulse-Width Qualification (Glitch Filter):** Real wheel magnets hold GPIO33 LOW for hundreds of microseconds (one revolution at 200 km/h is still 29.7 ms long). High-frequency ignition coil ringing collapses back to HIGH within <10 µs. The GPIO ISR used to prove the width by busy-waiting `HALL_PULSE_MIN_US` and re-sampling `REG_READ(GPIO_IN1_REG)` **inside** the interrupt, which masked interrupts on that core for up to 1 ms per glitch (~86 bytes of GNSS RX at 115200 baud). Now the interrupt is `CHANGE` (both edges), the ISR only stamps the transition time into a 64-slot ring, and the qualification is *measured*: `rise − fall ≥ HALL_PULSE_MIN_US` (default 150 µs, configurable over BLE, clamped to 10…1000 µs). A glitch is dropped before any interval logic runs, exactly as before, and the ISR stays at roughly a microsecond. Ring overflow drops the newest edge and is counted as `drop=` in the `HALL:` telemetry line; the accept latency is reported as `lag=`.
2. **Layer 2: Anti-Collapse Timing Baseline (Integer Guard) + Period Guard:** 100% integer timestamping and period guard with zero floating-point math, in the validation step that runs on the sensor task (`processHallEdges()`). When actively rolling, candidate intervals faster than $2\times$ previous speed ($gap \times 2 < last$) are dropped without updating `lastHallPulseTimeUs` or the stable baseline `hallStableIntervalUs`. This prevents spark bursts during braking from collapsing the guard baseline and producing >200 km/h spikes. The complementary upper bound is `HALL_PERIOD_GUARD`: an interval more than $N\times$ the last accepted one is dropped too (a wheel cannot slow $N$-fold in a single revolution; a genuine stop is handled by Layer 3 instead). $N = 1$ disables it.
3. **Layer 3: Standstill Detection, Buffer Purge & Deceleration Decay:** If time since the last pulse exceeds `STANDSTILL_TIMEOUT_US` (1.5 s), the wheel was stopped. The first pulse synchronizes the timing baseline, holds its odometer credit until a confirming pulse follows, and completely purges the history ring buffer. During deceleration, if elapsed time $dt$ since the last pulse exceeds $1.5\times$ the rotation period (plus the recorded accept latency `lag`, so deferred validation cannot make an on-time pulse look overdue), dynamic decay constrains speed smoothly to 0 km/h without mid-revolution diving.
   - **Layer 3b: Confirmed-Roll Speed Gate:** the purge in Layer 3 also disarms Layer 2 (which is conditioned on the rolling state) and leaves the median window with a single sample, so before this gate *one* accepted inter-edge gap became the displayed speed — two ignition-EMI edges 12 ms…1.5 s apart on a parked machine reported a plausible reading (100 ms → 59 km/h on a 1650 mm wheel). The speed output now stays at 0 until `HALL_CONFIRM_REVS` (3) consecutive accepted intervals agree pairwise within $2\times$ — the same physical bound Layer 2 uses while rolling. Cost: a genuine roll start is displayed two revolutions later (≈0.6 s at 12 km/h, ≈0.2 s at 30 km/h). Distance credits are unaffected (the odometer is guarded by the pending-anchor logic). Below ~4 km/h the 1.5 s standstill timeout already reports 0, so the usable low-speed floor does not change.
4. **Layer 4: Physical Slew-Rate Limiter (Max Accel / Decel):** Terrestrial motorcycles cannot exceed physical acceleration limits (~1.7g / 60 km/h/s) or emergency braking (~2.3g / 80 km/h/s). Clamping $\Delta V$ between update ticks (~20 ms) mathematically prevents instantaneous multi-hundred km/h jumps on the speedometer.
5. **Layer 5: Sensor Fusion Outlier Rejection:** In Sensor Fusion mode (2), if Hall speed reads $> V_{\text{gps}} + 30\text{ km/h}$ while GPS has a solid satellite lock, the Hall reading is rejected as an anomalous spike and the dashboard displays GPS speed.

#### Speed Source & Fusion Logic
The displayed speed source is selected by `SPEED_SOURCE_MODE`: `0`=Hall only, `1`=GPS only, `2`=Sensor Fusion (default). The on-screen speed-source badge (`HAL` cyan, `GPS` yellow, `G+H` green) fills its rounded box with a darker shade of its colour and repaints whenever the source changes.

In **Sensor Fusion mode (2)**, the engine dynamically balances both sensors:
- **Rock-Solid Standstill:** When $V_{\text{hall}} = 0$ and $V_{\text{gps}} < \text{GPS\_START\_KMH}$ (3.0 km/h), speed is forced to solid `0.0 km/h`, eliminating GPS drift at traffic lights.
- **Immediate Response:** As soon as wheel pulses arrive ($V_{\text{hall}} > 0$), speed is displayed immediately without clamping.
- **Dynamic Throttle Tracking:** When $|V_{\text{gps}} - V_{\text{hall}}| > \text{MAX\_SPEED\_DELTA\_KMH}$ (such as normal GPS lag during rapid acceleration), Hall is trusted directly so throttle response is never suppressed.
- **Dual Failsafe Redundancy:** If the Hall sensor fails or disconnects at speed, the system automatically falls back to valid GPS ($V_{\text{gps}} \ge 3.0\text{ km/h}$). If GPS signal is lost in a tunnel, Hall sensor carries 100% of the speed. Speed never drops to 0 while moving.
- **Dynamic Confidence Blending:** When both sensors are healthy and consistent ($\Delta V \le \text{MAX\_SPEED\_DELTA\_KMH}$):
$$C_{\text{sat}} = \text{constrain}\left(\frac{N_{\text{sat}} - N_{\text{min}} + 1}{N_{\text{opt}} - N_{\text{min}} + 1}, 0.0, 1.0\right)$$
$$C_{\delta} = \text{constrain}\left(1.0 - \frac{\Delta V - \Delta V_{\text{min}}}{\Delta V_{\text{max}} - \Delta V_{\text{min}}}, 0.0, 1.0\right)$$
$$W_{\text{gps}} = C_{\text{sat}} \cdot C_{\delta} \cdot 0.5$$
$$V_{\text{fused}} = (W_{\text{gps}} \cdot V_{\text{gps}}) + ((1 - W_{\text{gps}}) \cdot V_{\text{hall}})$$
Capping $W_{\text{gps}}$ at 0.5 ensures Hall sensor's zero-latency dynamic throttle/brake response is always preserved, while GPS anchors long-term tire wear accuracy.

#### Odometer Persistence Strategy
To protect the ESP32 NVS Flash memory from wear, distance accumulation runs continuously in RAM. The odometer writes to non-volatile storage **only after accumulating a full 1.0 km increment**:
$$\Delta D_{\text{ram}} \ge 1.0\text{ km} \implies \text{Preferences.putDouble("odo", } D_{\text{total}}\text{)}$$

**Sharing the odometer across cores.** The odometer is a 64-bit `double`, and a 64-bit load/store on ESP32 is two 32-bit bus cycles: a read that lands between the two halves of a write returns a mixture of two different distances. The totals therefore live file-local in `src/sensors.cpp` and every other task reaches them through the locked accessors `odoGet()`, `odoSet()`, `odoAdd()` (read-modify-write in one critical section), `odoLastSaved()` and `odoMarkSaved()`, guarded by a dedicated spinlock (`odoMux`) — deliberately *not* `g_stateMutex`, so the display never waits behind sensor or NVS work and the critical sections stay a few instructions long. The accessors never write flash; the 1 km wear discipline above is unchanged.

#### UBX Frame Parser (receive-only)

The module streams UBX and NMEA on the same UART, so `src/sensors.cpp` runs a byte-at-a-time state machine (`ubxParseByte`) alongside TinyGPS++: it locks onto `0xB5 0x62`, reads class/id/length, seeds both Fletcher-8 accumulators by stepping through each header byte individually, and hands a checksum-valid NAV-PVT to the NMEA side. It never transmits anything (see the receive-only rule).

- **Length is honoured, including zero.** A zero-length payload goes straight to the checksum states — entering the payload state with `len = 0` used to consume `CK_A`/`CK_B` as payload, corrupt the accumulators and raise a spurious `CKFAIL`, leaving the parser to resync by luck on the next `0xB5` (issue #33).
- **Oversize frames are dropped at the header** (`len > 92`) rather than overflowing the payload buffer, and a bad checksum drops exactly one frame before resyncing.
- **Counters, not silence:** `ubxSyncSeen`, `ubxCkFail`, `ubxOversize` are reported in the GPS debug telemetry so a framing problem is visible instead of looking like lost satellites.
- **Checked offline:** `python scripts/verify_ubx_parser.py` runs a host replica of the state machine against hand-built frames — NAV-PVT (92 B), ACK (10 B), zero-length, poisoned checksum, garbage/false-sync, oversize, back-to-back frames — and asserts that the old zero-length path still fails, so the regression cannot come back unnoticed.

---

### 2. Anti-Aliased GFX Engine & 7-Segment Fonts

Graphics rendering is built on `LovyanGFX` with specialized antialiasing routines and a PROGMEM-mapped VLW font system (compiled into flash — no runtime filesystem lookups, zero DRAM per glyph).

#### Text Bounds Contract (`getTextBounds`)

`LGFX_ST7789_4::getTextBounds()` (declared in `src/dashboard.h`, defined in `src/gfx.cpp`) reports **advance-based** bounds, not ink bounds: `w` is `textWidth()` (the advance the string consumes), `h` is the font line height, `y1` is `-baseline`, and **`x1` is always `0` by contract** (issue #44). Every layout path — 7-segment digit cells, the weather/accel badges, the centred splash and signature strings — places text on advances, and the `- x1` terms those expressions carry are the documented slot where a real per-glyph left bearing would flow through, not a live correction. Code must not treat `x1` as a measured bearing; if ink bounds are ever needed, a separate helper gets added rather than these semantics changing. The `digitXOff[]` / `ds15_digitXOff[]` tables fed from it are therefore advance-only offsets by construction.

#### Alpha Blending Math
Sub-pixel anti-aliased primitives draw edges with fractional coverage $\alpha \in [0, 1]$. Color blending uses fast integer arithmetic:
$$R_{\text{out}} = \lfloor (R_{\text{bg}} \cdot (256 - a) + R_{\text{fg}} \cdot a) \gg 8 \rfloor$$
$$G_{\text{out}} = \lfloor (G_{\text{bg}} \cdot (256 - a) + G_{\text{fg}} \cdot a) \gg 8 \rfloor$$
$$B_{\text{out}} = \lfloor (B_{\text{bg}} \cdot (256 - a) + B_{\text{fg}} \cdot a) \gg 8 \rfloor$$

#### Sprite-Based Speed Rendering
The main speed display is rendered to an off-screen `LGFX_Sprite` using the VLW 120px 7-segment digital font. Ghost digits (888 backdrop) and active digits are drawn once per frame into the sprite, then pushed to the display in a single DMA transfer — drastically reducing SPI bus transactions compared to per-digit draw calls. The sprite is why the big number is **not** part of the per-character path below: it already composites off-screen and reaches the panel as one DMA blit, so there is no visible row-clear to remove.

#### Per-Character Dirty Rendering (`drawDsCells`, `drawTextRun`, `drawStaticText`)
Since V2.1.5 every text readout on the dashboard repaints **one character at a time**. Three helpers in `src/ui.cpp` own the whole job, each keyed off a small per-cell cache of what is currently on the glass:

| Helper | Serves | Cache |
|---|---|---|
| `drawDsCells()` | the 28px DS-DIGIT readouts — clock, satellite count, battery, timer, instant / avg / max / average speed, fuel litres, odometer | `CellRunCache` |
| `drawTextRun()` | proportional Conthrax text — unit strings and small labels that change | `TextRunCache` |
| `drawStaticText()` | text that never changes once drawn — the `:` `"` `/` `,` separators, `" S"`, `" V"`, the fuel and odometer units | `StaticTextCache` |

Each cell compares its incoming glyph with the cached one and touches only the differences; unchanged neighbours are not redrawn at all. The erase box is sized from the **font's own ink records**, not from an advance-based width: `measureDs15Ink()` (`src/gfx.cpp`) walks the compiled VLW glyph arrays once at boot and reports the real top/bottom ink rows for the font, so the cleared band wraps the glyph tightly instead of the full line height. `getTextBounds()` above is deliberately not used for this — it returns advances (and `x1 == 0`), which would leave a band too wide and vertically offset.

Three cases force a wider repaint than a single glyph, all by design:
- **colour change** — the whole readout is redrawn in the new colour, because the neighbours' pixels are still the old colour;
- **width change on a right-aligned string** — value `10.0 → 9.5` shifts every surviving digit left, so all cells repaint (this is why fuel narrowing needs no separate clear path any more);
- **`SHOW_GHOST_DIGITS`** — a changed cell draws the ghost `8` and its digit together in the same erase box, so the backdrop stays intact and untouched cells keep their ghost.

The old whole-readout clears (`clearInstH`, `clearAvgH`, `clearMaxSpdH`, `clearAvgSpdH`, `batClearTop` / `batClearH`, and the fuel row's `clearX/Y/W`) are gone with this change; the battery glyph additionally keeps its own geometry so its outline is redrawn only when it moves or changes colour, and a fill-level change repaints only the rows between the old and the new fill top.

#### VLW Font System
All typography is compiled into flash as PROGMEM byte arrays (`include/*.h`, generated from the `.vlw` sources in `Fonts/` by `scripts/vlw_to_header.py` — the `DS-DIGIT` pair is mirrored byte-for-byte into `data/Fonts/` for the LittleFS image):
- `DS-DIGIT_120px.vlw` → `DS_DIGIT_120px_vlw.h` — Main speed readout (sprite-rendered)
- `DS-DIGIT_28px.vlw` → `DS_DIGIT_28px_vlw.h` — Secondary digits (time, odometer, satellite, battery, fuel economy, average speed)
- `Conthrax_SemiBold_28px.vlw` → `Conthrax_SemiBold_28px_vlw.h` — Section headers and badges
- `Conthrax_SemiBold_16px.vlw` → `Conthrax_SemiBold_16px_vlw.h` — Unit labels and sidebar text
- **There is no `Conthrax_SemiBold_10px.vlw` in the build.** `loadVLWFont()` (`src/gfx.cpp`) only matches 120px / DS 28px / Conthrax 28px / Conthrax 16px out of the path string it is given; every `loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw")` call site in `src/ui.cpp` and `src/gfx.cpp` falls through to the `else` and gets the compiled `Conthrax_SemiBold4pt7b` GFX font instead. The "10px" name survives in the call sites and comments as the role it was meant to fill.

Legacy compiled-in GFX font bitmaps (`Conthrax_SemiBold4pt7b`, `Conthrax_SemiBold7pt7b`) are retained as fallbacks for the badge/label sizes.

#### Digit Metrics in the 120px Speed Font
In a VLW glyph a record is seven big-endian `int32`s — `code`, `height`, `width`, `xAdvance`, `dY`, `xOffset`, `bitmapOffset` — 28 bytes each after a 24-byte header, and the bitmap is raw `width * height` 8-bit alpha with no stride padding. LovyanGFX draws a glyph at `(cursorX + xOffset, cursorY - dY)` and recomputes bitmap offsets sequentially as it loads (`bitmapPtr += width * height`) rather than trusting the stored offset field — so anything that rewrites a `.vlw` has to keep both in step.

This font shipped with three digits off the shared cap line. Measured on **solid** ink (alpha > 60) against the single cursor its draw path uses, `1` and `4` sat at `y-73 … y-3` (cap 3 px low, foot 2 px high) and `7` had a 2 px-high foot, while `0 2 3 5 6 8 9` all sat at `y-76 … y-1` — a short-topped `4` next to a full-height ghost `8`. It is raster data, not placement code: the record box is padded by faint antialias rows (peak alpha 22), which is why the shortfall only shows up when the ink, not the record, is measured.

`scripts/fix_vlw_digit_metrics.py` repairs it — dry run by default, `--apply` to write. For each off-band digit it resamples only the **solid block** into the reference band (solid cap row → `y-76`, solid foot row → `y-1`) and copies the antialias/blank pad rows above and below **unchanged**; resampling the whole bitmap drags those faint rows along and smears the cap line. It then rewrites `height` / `dY` and recomputes every `bitmapOffset` the way LovyanGFX will, and never touches `width` / `xAdvance` / `xOffset`, so no digit can move sideways. The tool is idempotent and re-measures its own output. `Fonts/` is the directory `scripts/vlw_to_header.py` compiles into `include/*.h`; `data/Fonts/` is the LittleFS staging copy, and the two `DS-DIGIT` files are kept byte-identical in both directories (the `Conthrax` files there are a different raster, so the identical-pair requirement is about these digit fonts, not a general repo invariant). `include/DS_DIGIT_120px_vlw.h` is regenerated by `pio run` and committed alongside the font (rule 15). Post-patch, every digit's solid ink is `y-76 … y-1` (`1` h77/dY77, `4` h78/dY77, `7` h76/dY76, the rest h76/dY76; advance 62, 35 for `1`).

---

### 3. Marine Resistive Fuel Sender: Divider, Ohm-Domain Table & Filtering

Fuel level is read from a standard marine resistive sender wired as a voltage
divider on `FUEL_TOUCH_PIN` (GPIO32). The capacitive pad this input used to carry
is gone; the pin is now a plain ADC input (issue #18):

```
3V3 ─── FUEL_EXC_RES_OHM ─── GPIO32 (ADC1_CH4) ─── sender ─── tank ground
```

#### From ADC code to ohms
`FUEL_OVERSAMPLE` conversions are averaged into a raw code $\bar{S}$ (software
oversampling — the core exposes no hardware averaging for this pin), turned into
a voltage with `FUEL_ADC_VREF` (the 3.3 V rail — since issue #55 it is not a Web
UI field any more), and the sender resistance is recovered from the divider:

$$V = V_{\text{ref}} \cdot \frac{R_{\text{sender}}}{R_{\text{sender}} + R_{\text{exc}}} \qquad\Rightarrow\qquad R_{\text{sender}} = R_{\text{exc}} \cdot \frac{V}{V_{\text{ref}} - V}$$

The calibration table (`fuelCalOhms`) stores **ohms, not ADC codes**. That is
what makes any sender standard work on the same firmware — SAE **10–180 Ω**
(low = empty), European/VDO **240–33 Ω** (high = empty), GM **0–90 Ω** — and it
means a captured table still means the same thing after the excitation resistor
(or the sender) is swapped. `FUEL_OHM_EMPTY` / `FUEL_OHM_FULL` describe the
sender: they size the exciter, define the fault band, and pre-fill the table
ramp; they do not replace the table.

#### EMA + piecewise interpolation
Smoothing stays in the ADC-code domain (linear, and the same domain the table was
captured against), then the ohm value walks the table:
$$\bar{S}_t = (\alpha \cdot S_t) + ((1 - \alpha) \cdot \bar{S}_{t-1}) \qquad \alpha = \texttt{FUEL\_FILTER\_ALPHA}\ (default{=}0.08)$$
Given $N$ table points $T[0 \dots N-1]$ mapped to tank slots $0 \dots N-1$, find
segment $i$ containing $R_{\text{sender}}$:
$$L_{\text{fuel}} = i + \left(\frac{R_{\text{sender}} - T[i]}{T[i+1] - T[i]}\right)$$
$$\text{FuelPercentage} = \text{constrain}\left(\left\lfloor \frac{L_{\text{fuel}}}{N - 1} \times 100 \right\rfloor, 0, 100\right)$$

The traversal direction is taken from the table's two ends, so a rising (SAE) and
a falling (European) sender are both handled without a mode switch.

#### Sender fault detection
The failure that makes a self-built sender useless is an open line that still
looks like a plausible reading, so the input is classified every sample and shown
in the app's settings page instead of being turned into a tank level:

| Condition | Reported as |
| :--- | :--- |
| `FUEL_INPUT_ENABLED` off | **no input** — gauge pinned at 0, a floating pin never invents a level |
| pin within 0.5 % of the rail, or $R > 3 \times$ the entered full/empty maximum | **open circuit** — sender unplugged, wire broken, arm off the pivot |
| $R$ below `min(EMPTY, FULL)` by more than `max(5 Ω, 25 %)` | **shorted input** — signal wire on ground |

Demo mode drives the same pipeline: the simulated level is converted back through
the calibration table into a divider code and read forward again, so the table,
divider math and fault band are exercised with no hardware fitted (rule 20).

#### Excitation resistor sizing
$R_{\text{exc}}$ is a trade: the geometric mean of the sender range spreads the
span over the most volts, but pushes more current through the sender element. The
app suggests the best E12 value for the entered range under a **15 mA** sender
current budget and keeps the top of the span below 2.6 V, because a reading
pinned near the rail is indistinguishable from an open circuit. For the shipped
10–180 Ω default that suggestion is 220 Ω — the same value the firmware ships
with — giving a 1.34 V span at 14.3 mA.

Check the whole chain on a host with `python scripts/verify_fuel_ohms.py`
(divider round-trip, both conventions, resolution per tank slot, demo round-trip,
fault band, exciter suggestion).

---

### 4. Steinhart-Hart Coolant Temperature Math

Engine temperature is measured via an NTC thermistor connected in a resistor divider configuration with a balance resistor $R_{\text{balance}}$ (default=10,000 $\Omega$).

#### Voltage Divider Resistance Calculation
$$V_{\text{out}} = \text{ADC}_{\text{raw}} \times \left(\frac{3.3}{4095}\right)$$
$$R_{\text{ntc}} = R_{\text{balance}} \times \left(\frac{V_{\text{out}}}{3.3 - V_{\text{out}}}\right)$$

#### Steinhart-Hart B-Parameter Equation
$$T_{\text{Kelvin}} = \left( \frac{1}{\beta} \cdot \ln\left(\frac{R_{\text{ntc}}}{R_{\text{room}}}\right) + \frac{1}{T_{\text{room}}} \right)^{-1}$$
$$T_{\text{Celsius}} = T_{\text{Kelvin}} - 273.15$$
where $R_{\text{room}} =$ `NTC_R25` (default=10,000 $\Omega$), $T_{\text{room}} = 298.15\text{ K}$ ($25^\circ\text{C}$), and $\beta =$ `NTC_BETA` (default=3950). A fixed `NTC_TEMP_OFFSET` (°C, default=0.0) is added to the result to correct a systematic reading bias.

#### Sensor Calibration in the App
The **Sensors Tuning** cards on the app's dashboard-settings page calibrate the two analog sensors against a reference, reading the 1 Hz frames the unit already pushes on its telemetry characteristic (`live` / `snapshot` — no raw-ADC conversion needed). On a ≤ 1.4.x unit the same cards were in the portal and polled `GET /api/live`:
- **Fuel level Sensor** — the live sender resistance (Ω) is shown next to a fault state (`open` / `shorted` / `out of range` / `no sender`). Two ways to build the table (`fuelCalOhms`): **Fill from empty/full ohm** pre-fills a linear ramp from `FUEL_OHM_EMPTY` to `FUEL_OHM_FULL` (a good start, no driving needed), or drive the tank through its levels and **Capture** the live reading into each slot — slot `0` = empty, slot `N-1` = full. Changing the point count regenerates the ramp. The card is titled without the pin number (issue #55), and the excitation-resistor suggestion is computed from the empty/full ohms on the page plus the fixed 3.3 V rail.
- **Speedometer** — `SPEED_SOURCE_MODE`, `SPEED_SOURCE_HOLD_MS`, the two hall-vs-GPS deviation bands (`GPS_MIN_DEV_KMH`, `MAX_SPEED_DELTA_KMH`), the GPS start/stop pair (`GPS_START_KMH`, `GPS_STOP_SETTLE_MS`) and the wheel-signal filters (`HALL_MEDIAN_SAMPLES`, `HALL_PERIOD_GUARD`, `HALL_PULSE_MIN_US`), in that order (issue #56). The GNSS hardware rows (baud, satellite counts) stay in the GPS block.
- **Engine Temperature** — the live reading is shown; type a reference temperature and press **Apply** to set `NTC_TEMP_OFFSET`. `NTC_R25`, `NTC_R_BALANCE` and `NTC_BETA` are the same card's advanced rows, drawn under the offset row.
- **Battery Voltage** — the live reading is shown; type a reference voltage (e.g. a multimeter) and press **Apply** to set `BATTERY_OFFSET`. `BATTERY_SCALE` (divider ratio) is the same card's advanced row, drawn under it.
- Calibrating against a live reading means no raw-ADC arithmetic in the browser: the offset is derived on the device from the value it is currently seeing.

---

### 5. Fuel Economy & Performance Drag Timer

#### Instantaneous & Trip Fuel Economy
- **Trip Average (KM/L):** $KM/L_{\text{avg}} = \frac{D_{\text{trip}}}{C_{\text{consumed}}}$. The trip is zeroed only by an explicit trip reset — the physical button on GPIO25, the app's `trip.reset` RPC, or a factory reset (the old HTTP path was `POST /api/trip/reset`) — never by a detected refuel (issue #17). A fuel-level rise still re-anchors the consumption baseline so the average stays sane, but it leaves the trip distance and the averages alone.
- **Instantaneous (KM/L):** Calculated across a 3-second sliding window:
  $$KM/L_{\text{inst}} = 0.4 \cdot \left(\frac{\Delta D_{3\text{s}}}{\Delta C_{3\text{s}}}\right) + 0.6 \cdot KM/L_{\text{inst, prev}}$$
- **Trip Average Speed (KM/H):** $V_{\text{avg}} = \frac{D_{\text{trip}}}{t_{\text{elapsed}}}$, displayed in the bottom row alongside fuel economy readouts.
- **Session Max Speed (Vmax):** The highest fused/filtered speed reached this power-on session; held on screen until the next reboot (RAM-only, no NVS persistence, no manual reset). Rendered as the **MAX** icon in the bottom row — same 28px 7-segment structure as the Instant KM/L readout — in MPH under imperial. Controlled by `SHOW_ELEMENT_MAX_SPEED`, `OFFSET_MAX_SPEED_X/Y`, `ALIGN_MAX_SPEED`, `MAX_SPEED_INT_DIGITS`, `MAX_SPEED_DEC_DIGITS`, and the `REFRESH_MAX_SPEED_MS` redraw throttle.

#### Acceleration Performance Timer
Measures time taken to accelerate between configured speed thresholds (`ACCEL_START_SPEED` to `ACCEL_TARGET_SPEED`, e.g., 0–50 km/h or 0–100 km/h) using a 3-state state machine with configurable timeout (`ACCEL_MAX_TIME`, default=30s):

```
  ┌─────────┐    Speed >= StartSpeed     ┌─────────┐
  │  READY  │ ─────────────────────────> │ RUNNING │
  └─────────┘                            └─────────┘
       ▲                                      │
       │ Speed < Start (Reset)                │ Speed >= TargetSpeed OR Timeout
       └──────────────────────────────────────┼───────────────────────┐
                                               ▼                       │
                                         ┌──────────┐                  │
                                         │ FINISHED │ <────────────────┘
                                         └──────────┘
```

---

### 6. Power Management & Dynamic CPU Scaling

To balance processing performance, power consumption, and thermal stability, Dashboard++ includes dynamic CPU management and ignition sensing.

#### Hysteresis Dynamic Scaling Matrix

The governor uses a 3-state machine with hysteresis deadbands to prevent frequency oscillation:

```
                      ┌──────────────────────────────┐
                      │ Read Current Measured FPS &  │
                      │ Die Temp (temperatureRead()) │
                      └──────────────┬───────────────┘
                                     │
                     Is ENABLE_DYNAMIC_CPU true?
                     ├─── NO  ──> Set MANUAL_CPU_FREQ (80 / 160 / 240 MHz)
                     └─── YES ──> Check current state:
                                    ├── State = 240 MHz:
                                    │    └── FPS > 85% Target → 160 MHz
                                    │    └── else → stay at 240 MHz
                                    ├── State = 160 MHz:
                                    │    ├── FPS < 65% Target → 240 MHz
                                    │    ├── FPS > 95% Target → 80 MHz
                                    │    └── else → stay at 160 MHz
                                    └── State = 80 MHz:
                                         ├── FPS < 45% Target → 240 MHz
                                         ├── FPS < 70% Target → 160 MHz
                                         └── else → stay at 80 MHz
                                    │
                                    └── Apply Thermal Throttling:
                                          ├── Temp >= CRIT (70°C): Force 80 MHz
                                          └── Temp >= WARN (60°C): Cap at 160 MHz
```

#### Ignition Loss & Deep Sleep Transition
When `ENABLE_POWER_SENSE` is enabled and `POWER_SENSE_PIN` (GPIO4) stays **continuously LOW for `POWER_SENSE_OFF_MS`** (default 10 s, 500–120000 ms):
1. Plays goodbye screen animation (`showGoodbyeScreen(true)`).
2. Fades display backlight down to 0% via LEDC PWM.
3. Configures RTC EXT0 wake-up trigger on GPIO4 (High level).
4. Invokes `esp_deep_sleep_start()`.

The line is debounced in software (`powerSenseOffConfirmed()` in `src/sensors.cpp`): the timer restarts on every HIGH, so ignition bounce, a load-dump dip or a flaky ground of a few milliseconds up to several seconds cannot stall the GPS/odometer task or put the unit to sleep (issue #26). A single LOW sample used to be enough. Side effect: key-off costs `POWER_SENSE_OFF_MS` of live current draw before the goodbye screen and sleep; wake behaviour is unchanged (EXT0 on GPIO4 going HIGH).

---

## The BLE Link: GATT, Framing and RPC Methods

> [!IMPORTANT]
> **This is the only phone-to-unit door.** Everything a phone can do to a unit
> built from this tree travels over one GATT service: settings, live data, calibration,
> odometer, factory reset, the weather the panel prints, the clock, log reads and firmware.
> There is no HTTP server, no IP and no hotspot to fall back on. The implementation is
> `src/bt.cpp` (profile, pairing, framing, reassembly, the BLE task), `src/bt_proto.h`
> (the wire format, shared verbatim with the app) and `src/bt_rpc.cpp` (the JSON methods).

### The GATT profile

| Object | UUID | Properties | Access |
| :--- | :--- | :--- | :--- |
| Service | `d9a1f000-6c1e-4b8a-9f2d-3e7c1a5b9d40` | — | — |
| Telemetry (unit → phone) | `d9a1f001-6c1e-4b8a-9f2d-3e7c1a5b9d40` | `notify` (+ CCCD) | read/notify encrypted |
| RPC (both ways) | `d9a1f002-6c1e-4b8a-9f2d-3e7c1a5b9d40` | `write`, `write-nr`, `notify` (+ CCCD) | `ESP_GATT_PERM_WRITE_ENC_MITM` |
| OTA (firmware image) | `d9a1f003-6c1e-4b8a-9f2d-3e7c1a5b9d40` | `write-nr` | `ESP_GATT_PERM_WRITE_ENC_MITM` |

- **Advertised name `DPP-####`**, the last four hex digits of the unit's eFuse base MAC — the
  same identity the app binds a garage card to. The name is written explicitly into both the
  advertisement and the scan response: left to Bluedroid, the primary packet (flags + TX power
  + 128-bit service UUID + name) overflows the 31-byte limit and the name is silently dropped,
  which is what a Windows scanner reported as "no `DPP-*` advertising".
- **The CCCD (`BLE2902`) is mandatory on both notify characteristics.** Without it a central has
  nothing to write to switch notifications on, and every answer the unit sends — responses and
  config chunks both travel on RPC — is dropped (Windows answers "Write Not Permitted" on
  subscribe). The RPC characteristic also needs `setCallbacks()`: without it the ATT layer
  acknowledges the write and the bytes never reach the reassembler.
- **Pairing is LE Secure Connections with a 6-digit passkey** shown full-screen on the panel
  (`Just Works` is refused). The bond is what makes the link usable: every characteristic
  requires an encrypted, MITM-protected write, so an unpaired central can see the service and
  nothing else. `factory.reset` clears the bonds, and a unit whose passkey nobody can read
  (panel dead, backlight off) cannot be paired — that is by design.
- **`BtTaskCore0`** (Core 0, priority 1, 8 KB stack) owns the radio: Bluedroid's callbacks run on
  it, request handling runs on it, and the 1 Hz telemetry pump runs on it. Priority 1 is
  deliberate — the GNSS and vehicle-sensor tasks outrank it, so a config save or an image write
  can never starve a real reading.

### The wire format (`src/bt_proto.h`)

Every message is an 8-byte header plus a payload; a message larger than one MTU is split into
fragments that all carry the same `seq`, with `FIRST` on the first piece and `LAST` on the
last. The receiver reassembles by `seq` and refuses a second open message, so a lost fragment
can never grow an unbounded buffer.

```
0  version   1
1  type      see BtFrameType
2  flags     bit0 FIRST, bit1 LAST
3  reserved  must be 0
4  seq       message id, little endian
6  len       payload bytes in this fragment, little endian
```

Payload per ordinary fragment = negotiated MTU − 3 − 8 (frame header) − 8 (headroom); at the
negotiated MTU of **517** that is **498 bytes**, carried in a **506-byte notification including the
frame header**. `bt_proto.h` states the pre-headroom ceiling as 506 B payload; `bt.cpp`'s
`btMaxPayload()` subtracts the additional 8 B headroom and caps the result at 512 B. The last 8
bytes are deliberate headroom: a notification whose payload is exactly `MTU − 3` is accepted by the
unit's BLE stack and then silently lost, so the fragmenter stops short of the ceiling (see the
2026-11-05 changelog entry — this was the whole of the "138 keys the schema knows are missing from
the read" report). OTA image writes use a different calculation: **496 B payload at MTU 517**, not
this notification budget. `BT_MAX_MSG` (**8192 B**) caps what the firmware will reassemble in either
direction — a full config export is the biggest thing either side sends as a single message.

| Type | Name | Direction / meaning |
| :---: | :--- | :--- |
| 1 | `BT_F_REQ` | phone → unit, one JSON request |
| 2 | `BT_F_RESP` | unit → phone, one complete JSON response |
| 3 | `BT_F_TELEM` | unit → phone, the 1 Hz snapshot, unprompted |
| 4 | `BT_F_WEATHER` | enum declaration only; current weather traffic uses the `weather.set` RPC method |
| 5 | `BT_F_TIME` | enum declaration only; current clock traffic uses the `time.set` RPC method |
| 6/7 | `BT_F_PING` / `BT_F_PONG` | link keepalive |
| 8 | `BT_F_OTA` | unit → phone install events on the RPC characteristic; raw image bytes use the OTA characteristic instead |
| 9 | `BT_F_LOG` | unit → phone, serial-ring log lines |
| 10 | `BT_F_CHUNK` | one slice of a streamed `config.get` |

A `config.get` answer is streamed as `BT_F_CHUNK` frames carrying
`{"id":req,"i":n,"last":bool,"d":{…}}` and the stream closes with an ordinary `BT_F_RESP`
carrying `{"id":req,"ok":true,"r":{"chunks":n,"keys":n,"rows":n}}`. It gets its own frame type
so the app never has to guess from the shape of a JSON object whether it is looking at a complete
answer or one more slice.

### The RPC methods

One JSON request per write (`{"m":"<name>","p":{…},"id":n}`), and one `BT_F_RESP` per ordinary
answer (`{"id":n,"ok":true,"r":{…}}` / `{"id":req,"ok":false,"e":"<reason>"}`), matched back to the
request by `id`. Streamed `config.get` chunks are the exception described above. The complete set as
implemented in `src/bt_rpc.cpp`:

| Method | What it does | Replaces |
| :--- | :--- | :--- |
| `snapshot`, `live`, `sensors`, `fuel`, `ambient`, `noise`, `perf`, `health`, `boot` | the read-only surfaces, same JSON bodies as the old `GET /api/…` endpoints (`perf.mac` is still the identity the app binds a card to) | `GET /api/snapshot`, `/api/live`, `/api/sensors`, `/api/fuel`, `/api/ambient`, `/api/noisematrix`, `/api/perf`, `/api/health`, `/api/boot` |
| `config.get` | full NVS export, streamed as `BT_F_CHUNK` frames | `GET /api/config` (backup download) |
| `config.set` | apply a config object; a save whose NVS writes partly failed answers with `nvsErrors`, `nvsFailedKeys`, `nvsAvailable` | `POST /api/config` (restore upload) |
| `config.reset`, `factory.reset` | reset the settings / clear settings **and** bonds | `POST /api/reset` |
| `bond.clear` | clear **only** the pairing bonds, settings untouched — the recovery for a one-sided bond: the phone believes it is paired, the unit no longer agrees, and neither side can repair that alone | nothing — the phone cannot drop its own bond either (`removeBond` is not public) |
| `odo.get`, `odo.set`, `trip.reset` | odometer read/write, trip zero (same reset as the GPIO25 button) | `/api/odo`, `/api/trip/reset` |
| `reboot`, `sleep` | graceful restart, immediate deep sleep | `/api/reboot`, `/api/sleep` |
| `cal.ambient` (`dark`/`bright`) | ambient-light calibration points | `/api/ambient/cal-dark`, `-bright` |
| `bench.run`, `noise` | start the 4-run ADC noise bench / read its last result | `POST`/`GET /api/noisematrix` |
| `log.get` | the 4 KB serial ring, pulled on demand | `GET /api/serial` (which streamed) |
| `weather.set`, `time.set` | the unit has no radio of its own: the phone supplies the weather widget and the clock | nothing — the unit used to fetch weather itself and sync NTP; both fetchers are deleted |
| `ping` | keepalive | — |
| `ota.begin`, `ota.end`, `ota.status`, `ota.abort` | firmware install control — **implemented in this build** (`src/bt_ota.cpp`; the wire shape is spelled out in *Firmware over the link* below) | `POST /api/ota` (≤ 1.4.x only) |

**Pairing and bonds** (as fixed 2026-11-09, after a bench loop where every reconnect
demanded the passkey again). The unit is configured to pair once: LE Secure
Connections, MITM, bonding, identity keys exchanged both ways, and every
characteristic gated on an encrypted link. A bond is meant to last until a person
forgets the device. Two failures used to break that promise, and both are now
guarded:

- The unit deleted its bond on **any** auth failure but two. A phone that simply
  hangs up mid-handshake — which its own 20 s connect timeout does routinely —
  produces `reason 102` (`ESP_AUTH_SMP_CONN_TOUT`, *connection* timeout), which says
  nothing about the keys, and the unit answered a dead link by forgetting a good
  phone. `btDropFailedBond` now deletes only the failures that are about the keys
  (wrong passkey 78, auth requirements 81, confirm mismatch 82, key size 83,
  DHKey check 85, repeated attempt 88) and only while the link is still up;
  anything connection-level logs `bond kept` and leaves the pairing alone.
- The app called `createBond()` only **after** the MTU exchange, and the MTU
  exchange is refused often enough on the bench link that the pairing request
  landed after the unit's 3 s grace window — where Bluedroid never answers it.
  The panel sat on `PAIRING — TYPE THE CODE` with no code ever shown, for 30 s,
  forever. `BleLink.connect` now dials pairing first (SMP does not care about
  MTU); `src/bt.cpp`'s "createBond() about a second after the link is up" is the
  contract, enforced by `PairingStartsBeforeTheRadioWaitsTest`.

A one-sided bond is still possible (a phone factory-reset, a half-deleted pairing),
and it is not guessable from either side alone. When the app's protected writes go
on timing out on a link it believes is secured, it asks Android's Security Manager
to settle the link once (`kickSecurity` — which either encrypts with the stored
keys, silently, or falls through to a fresh pairing with a code), and only then
reports `security_stalled`: *the dashboard answered, but pairing did not
complete*. The recovery is `bond.clear` plus forgetting the pairing on the phone —
one fresh passkey, and pair-once resumes.

**A link the stack never reported losing** (self-healed 2026-11-09, after two hours of it on
the bench). `s_connected` used to be cleared by the disconnect event and nothing else. When a
pairing died mid-handshake and took that event with it, the unit kept a phone that had gone
home: `peers 1` in the log forever, **advertising never resumed** (the phone's own scan found no
dashboard at all, so the app said *"No dashboard answered and none was found"*), and the 1 Hz
pump pushed a snapshot a second into a link the controller had dropped — at MTU 23 that is ~40
fragments a second, every one refused, so the serial port filled with
`notify(): rc=-1 Unknown ESP_ERR error` at ~47 lines/s until someone pulled the power.

Nothing could see it, because `BLECharacteristic::notify()` returns `void`; the only place a
refusal surfaces is `BLECharacteristicCallbacks::onStatus(…, ERROR_GATT, rc)`. The RPC
characteristic had such a callback, capped at four log lines per link — it *recorded* the
evidence and acted on none of it. The telemetry characteristic, which is the unit's loudest
sender, had **no callbacks at all**. So:

- `BtTelemCallbacks` now watches the dashboard stream, and `btNoteNotify()` counts refusals
  across both characteristics (`ERROR_GATT` counts, `SUCCESS_NOTIFY` resets). Time, not a count,
  is the verdict: one snapshot is ~40 fragments at MTU 23 and two at 517, but a healthy link
  always accepts *something* within a second of being asked.
- After `BT_PUMP_PAUSE_AFTER` (8) refusals the dashboard stream stands down — that is the flood
  gate, not the verdict — and resumes the instant a send is accepted again.
- After `BT_LINK_DEAD_MS` (15 s) with nothing accepted, `btTask` closes the link it was never
  told about: `esp_ble_gap_disconnect()` for the ACL the controller may still believe in, then
  `BLEServer::disconnect(connId)` (= `esp_ble_gatts_close`) so the library's peer table stops
  naming a phone that is not there, then `btCloseLink()` — the same teardown a real disconnect
  runs, so advertising comes back by itself. The install session is deliberately untouched: a
  link lost mid-install is the resume path, and `src/bt_ota.cpp` owns that clock.
- The heartbeat gained **`ntf=`** — notifications the stack has refused since boot
  (`btNotifyFailures()`). A clean install leaves it where it started; a link that hiccuped
  mid-install shows it even when nobody had a serial port open. `BT: link Ns up` also prints
  **link age** now, not uptime: it used to read "a phone has been connected for two hours" on a
  unit that had been up two hours and had not had a phone for one of them.

### Firmware over the link — how an install runs in this build

A unit built from this tree **can be updated over Bluetooth**, by the Android app or by
any central that speaks the frames below; the HTTP fallback is gone with the Wi-Fi stack.
`src/bt_ota.cpp` is the install state machine, `src/bt.cpp` routes the raw OTA-characteristic
writes into it (copy into an 8-slot ring on the Bluedroid callback task, flash from `BtTask`
— stalling the GATT callback task stalls the whole stack, including the link the phone is
still using), and `src/bt_rpc.cpp` serves its four methods.

| Step | On the wire |
|---|---|
| Open | RPC `ota.begin {"size":N,"crc32":N}` → ordinary RPC reply whose `r` is `{"off":N,"chunk":N}`, plus a `BT_F_OTA` `begin_ok` event on the RPC characteristic. `off` is where the unit stands — which is what makes an interrupted install resumable, and re-stating the same `begin` **is** the resume handshake |
| Data | The OTA characteristic (`d9a1f003-…`, write-without-response, encrypted): `offset (4 bytes little-endian) + payload`, at most `chunk` bytes per write. `chunk` is the MTU less the ATT header and the offset prefix, rounded down to 16 and **capped at 512** — **496 B** at the negotiated MTU 517 (510 B before alignment), so a bigger MTU can increase the chunk up to MTU 519; the 512 B cap means nothing past that |
| Progress | `{"ev":"ack","off":N}` sent as a `BT_F_OTA` frame **on the RPC characteristic** after the configured ACK interval of accepted data (normally 4 KiB, trimmed to half the usable ring when smaller — **1,736 B at MTU 517**) and at the last byte. A resumed install therefore restarts from a boundary that really is on flash, never from bytes that only reached the handoff ring. The OTA characteristic is write-only, so it has nothing to answer on. After a drop the phone asks `ota.status`, gets the offset, and continues from there instead of starting over |
| Watch | RPC `ota.status` — bytes on flash, declared size, and `stage` (`opening` / `receiving` / `rebooting` / `failed` / `off`); `ota.abort` hands the slot back |
| Close | RPC `ota.end`. It drains the handoff ring into flash **before it counts anything**: the app holds one write mutex for the image frames and for this RPC, so the link keeps their order, but `btTask` picks the RPC up before its next poll pass — an install that received every one of 1,590,912 B answered `bad_length` at 1,590,176 B, short by exactly the two frames still sitting in the buffer (bench, 2026-11-03). The unit then CRC-32s what it actually received — the polynomial and chaining written out in `bt_ota.cpp` so the two ends cannot drift, matching `java.util.zip.CRC32` and `crc32(1)` — then `esp_ota_end()` verifies the image (magic, checksum, its own SHA). Success gives an RPC reply whose `r` is `{"verified":true,"off":N}` and a `BT_F_OTA` `{"ev":"done","off":N}` event; failure gives an RPC `ok:false` reply and a `BT_F_OTA` `error` event |

Windows and limits, each one decided on purpose:

- **120 s of silence closes an install** (`reason: "stalled"`). It was 60 s until 2026-11-02, and on the first bench install after that window was added the unit threw away a healthy transfer (162,192 of 1,590,912 B accepted, and an unusable slot) while the phone sat on its own 60 s resume deadline — the two ends were closing the same door from different rooms. The app carries the same number (`OtaController.RESUME_WINDOW_MS`) so its wording stays true.
- **A client is allowed to ask for a faster link, and this app does** (`a7e9f6bb`): while the image is flowing the phone calls Android's `requestConnectionPriority(CONNECTION_PRIORITY_HIGH)` and releases it when the writes stop. Nothing on the unit changes for it, and it is a request rather than a guarantee — the controller gives what it can. Matched runs on the bench: **132.8 s without the request, 76.5 s with it**. A client that never asks still finishes; it just waits twice as long.
- **15 min** is the ceiling on a whole install — the escape hatch for a client that opens a session and never sends `ota.end`.
- An image must be **≥ 4 KiB** (smaller is a truncated download or a text file) and **≤ the app slot** (`0x1D0000` = 1,900,544 B). That is why the build gate is **1.80 MB**: a normal build must never ask a question this gate answers with "no".
- The bytes go to the **inactive** app slot; the running firmware is untouched until the image verifies, and only then does `otadata` flip (`esp_ota_set_boot_partition`). A failed install leaves the unit booting exactly what it booted before — no half-written slot, and no way to brick a dashboard from a phone.
- On success the panel holds **UPDATE COMPLETE / REBOOTING** for 3 s (the `delay(3000)` the display task takes before `bootinfo_tag_reboot("ota")` + `ESP.restart()`) — long enough for the driver to read it and for the `done` event to leave over BLE, because a restart that beats that event leaves the phone guessing, and a guess is how a finished install gets reported as stalled — then tags the reboot (`lastRebootTag='ota'`) and restarts. A failure frame draws the reason on the panel and the dashboard comes back by itself.
- While an install is open: the display task replaces the dashboard with the install screen, `otaMemReleaseRequested` tells it to **hand back the panel's flash-resident buffers** for the window — `ensureSpeedSprite()` in `ui.cpp` refuses to build while the flag is up, and `processOtaMemRelease()` frees the sprite and the 120 px VLW font that already exist (bench 2026-11-03: heap 40.7 KB before the window, 48.5 KB at `begin`; heartbeat `otaReq=1 sp=0`). A refused install gets them back — `otaFail()` clears the pair and the dashboard's next frame rebuilds them (post-failure `maxAlloc` came back 13.8 KB against 31.7 KB before the window: that rebuild costs fragmentation, so it happens once per *failed* install, not once per attempt). The RPC plane answers **only `ping` and `ota.*`** — everything else is `ota_in_progress` (the gate at the head of `btRpcHandle()`) — and the panel's hold-to-restart is refused while the OTA slot session is open (`otaFlashWriteActive()` inside `processOtaScreenButton()`), because a reset mid-write is exactly the half-written slot this whole flow exists to avoid. A client can always ask "are you alive?" while 1.5 MB go past.
- **The producers are parked.** From the moment a session opens until it is accepted, refused or timed out, `otaQuietActive` holds `loop()` at its own top: no telemetry snapshot, no clock refresh, no dashboard draw, no CPU scaler, no factory-reset button watch — and the sensor task waits at its own loop top, because it carries 6–8 KB of stack and produces data no update screen will ever show. The update screen ticks at **120 ms** rather than 60 frames a second. Measured twice on the bench with the same 1,590,912 B file: **2:23 and 2:26** — parking changed the throughput not at all, because that rate is the link's round trip and not the dashboard's — but the loop stopped competing for the heap and the flash cache, the handoff ring went from full to **2 of 15** usable slots, and a stale dashboard can no longer be drawn underneath an update frame. What does still run inside the window: the memory release above, the panel's frames and progress bar, the panel's hold-to-restart gesture (hold 3 s to force a restart, refused while the OTA slot session is open), and the BLE liveness guard. A refused install closes the window and everything comes back on its own.
- **The window is not allowed to look like a stall.** The heartbeat's `maxFrame=`/`sMaxGap=` watches and the `STALL: loop gap` line are re-seeded by the display task on the window's own way out (it is the task that was parked): before this, one bench install printed **1,064 `STALL` lines** during the transfer and then a **181 s `maxFrame`** in the next heartbeat — numbers that described a parked loop, not a fault.
- **Measured shape of a finished install** (bench 2026-11-03, `dpp-a53.bin` = 1,593,664 B, MTU 517, chunk 496 B, app `versionCode 57`): **75.4 s / 76.8 s / 79.0 s** wall clock from `START` to *installed*, three runs, no stall and no retry — 3,214 ATT writes in ~74 s of transfer, **42–44 writes/s ≈ 20–21 KB/s**. On the unit: `esp_ota_begin` **5.94–5.99 s** (390 sectors erased up front, before a byte moves), `esp_ota_write` **3,214 calls, mean 3,108 µs, max 15,371 µs, total 9.99 s**, which is ~5.9 µs per byte — page programming, not per-call overhead (~230 µs of it); handoff ring high-water **2 of 7** usable slots, longest gap between drains **123 ms**, longest gap between arrivals **135 ms**; CRC-32 plus `esp_ota_end()` verify **507–510 ms**. The install prints all of it (`OTA: open+erase …` when the slot opens, `OTA: flash … writes mean … max … total …; open+erase …; longest … between arrivals` when it closes, `OTA: ring high-water N/7 frames, longest Nms between drains`), and the ring pair is in the `perf` reply as `ring_high` / `ring_gap_ms` so a soak run leaves those numbers behind without an install failing. What moved that wall clock from the 2:23–2:26 measured for 2.0.0 is one phone-side change: the app asks Android for the fast connection interval for the duration of the chunk phase (`requestConnectionPriority(CONNECTION_PRIORITY_HIGH)` in `ble/OtaController.kt`, `a7e9f6bb`) — 132.8 s → 76.5 s mean on matched runs. Two candidates were measured and reverted: phone-side write pipelining (`850c9ae2` → `f7274ad3`: 140.6 s, and 0-byte sessions) and a unit-side byte FIFO with batched writes (`17f95096` → `5d890308`: 1,781 writes, flash 9.99 → 9.33 s, wall 76.2 / 78.7 s, FIFO at 81 % of depth). Both stay in the history with their numbers.
- **Re-measured 2026-11-09** (same bench idea, different day: Mi 9 Lite, app 2.0.3, MTU 517,
  chunk 496 B): a full install ran **1,595,248 B in 43.3 s / 3,217 writes = 36.9 KB/s at
  74 writes/s**, and an interrupted run held **36.5 KB/s / 76.6 writes/s** for the 19.8 s it
  ran before the link was cut. That is **1.8× the 2026-11-03 figure**, and nothing in the tree
  between those two dates explains the difference — it is *not* the parked producers
  (`otaQuietActive` predates both measurements, 2026-11-02). Both numbers are in the history
  with their dates; quote the one you re-measured, not the one nearest to hand.
- **Where the wall clock still is.** At MTU 517 the chunk is 496 B, and the air rate on this
  bench measures **36–37 KB/s** (74–77 writes/s) as of 2026-11-09 — the 20–21 KB/s figure
  above is the 2026-11-03 measurement and is kept for provenance, not for arithmetic. At
  36 KB/s a 1.59 MB image lands in **~44 s**, so 60 s now carries 2.16 MB — well over the
  image, which is the difference between "the erase is on the critical path" and "the erase is
  a third of the wall clock": ~9.9 s of page programming sits at the physical floor and ~6 s
  of up-front erase is the only sizeable block that is *not* on the data path's critical round
  trip. The remaining structural win is a protocol change that moves that erase earlier
  (`ota.arm`-style, when the file is picked); connection-interval and write-scheduling work is
  no longer where the second is, at this rate. Neither is in this build.

**No signature, and no version gate on this path.** The unit checks that the image fits, that
the bytes match the CRC-32 the client declared, and that what lands in the slot is a valid app
image. It does not ask *which* version the client meant, and nothing on a device can verify a
signature — signatures are out of every update path by the maintainer's instruction
(`AGENTS.md` rule 3). The version judgement belongs to the client that can show both sides:
the app reads the `DPPVER=x.y.z` marker out of the file it is about to send, prints it next to
the unit's running version, and wants a second press (`CONFIRM FLASH`) before sending an image
that claims the version already installed.

Wi-Fi firmwares (≤ 1.4.x) still take `POST /api/ota` from their own portal, and a current-build
unit still takes a wired `pio run -t upload --upload-port COM7`. *Over-The-Air (OTA) Updates*
below stays as the Wi-Fi-era quiet-window design; the BLE path implements the same shape —
gates that live in the unit, a window that always closes, a panel that shows the truth — with
the frames above. See also `Implementation plans/` for the phased BLE plan.

---

## Historical: the Web Portal and REST API (units running ≤ 1.4.x)

> [!IMPORTANT]
> **Nothing in this section exists in a current build.** `src/web.cpp` (SoftAP + station join,
> every REST handler, the portal, the LAN install route, the weather-fetch task),
> `src/webui.html` and `scripts/gzip_webui.py` were **deleted on 2026-11-02** and there is no
> `build_src_filter` line left to put them back — a unit flashed from this tree has no
> `Dashboard_Config` hotspot, no `192.168.4.1`, no REST endpoint and no IP address. The
> sections below stay because units in the field still run 1.4.x and behave exactly as
> described; the sources are recoverable from git (`git show 7104bf96^:src/web.cpp`,
> `…:src/webui.html`). Read them as a reference for those units, not as the current API.

Dashboard++ embeds a single-page management portal directly into flash memory (`index_html`).

### WiFi Network Connectivity
- **SoftAP Mode:** Emits AP SSID `Dashboard_Config` (Default IP: `192.168.4.1`). Always up alongside the client connection (`WIFI_AP_STA`), secured by `AP_PASSWORD` (empty or 8–63 characters).
- **Multi-SSID Client Mode:** Stores up to 5 networks. They are tried in slot order, and the search **never expires** — a failed cycle is simply followed by another one, forever (there is no search-policy parameter to set). The order is **automatic**: when a network joins, it is moved to slot 0, so the network this unit actually reached last is the first one tried after a reboot or a dropout — no hand-ordered “primary / fallback 1…4”. Credentials are only ever removed by an explicit **Forget**; being out of range is the normal state for a vehicle and never deletes a network by itself.
- **Phone-style network picker (Web UI → Network → Wifi):** press **Scan Networks**, tap the network, type the passphrase once. Open networks join without a password, a network that is already stored reconnects without asking for it again, and a hidden network is added by name. The scan is a cached list of the 30 strongest SSIDs (channels 1–13); it is never refreshed automatically, because a scan moves the radio off its working channel — it runs when asked and after a failed search cycle. With all five slots full the device refuses to guess: the UI asks which stored network may be replaced.

> [!IMPORTANT]
> **Access model (deliberate).** The config portal and the REST API have **no login** — access control is the Wi-Fi itself. `AP_PASSWORD` must be empty or 8–63 characters; a shorter value is rejected and the default (`12345678`) is restored, so the hotspot can never come up with a password the ESP32 silently refused. **Change that default before using the dashboard on a public network**: anyone who joins the hotspot (or reaches the dashboard's LAN IP) can change settings and flash firmware.

### Web UI Features
The management portal features a modern grouped card-based layout:
- **Collapsible sections** with smooth accordion animations (non-JS fallback)
- **Live search bar** to filter configuration parameters across all sections
- **Autosave** triggered 2 seconds after any input change
- **Visible checkboxes** (UI Layout → Screen Elements) control only what is drawn on the display; sensors, GPS, odometer and every calculation keep running whether the element is visible or not, so hiding a readout never stops the data behind it
- **Advanced Mode** switch in the header reveals the technical parameters, so the common setup path stays short (see `ADV_MODE`)
- **Color pickers** with inline preview for all UI color values
- **Slider + number inputs** with mouse-wheel scroll protection for all range parameters
- **XY offset controls** with linked sliders for UI element positioning
- **Real-time performance panel** displaying FPS, CPU frequency/temperature, RAM usage, flash storage utilization, and live serial output monitor
- **Weather Widget group** with city, latitude/longitude, refresh interval, locale, and a day/night icon
- **Ambient light calibration** (dark / bright reference points)
- **OTA firmware upload** via file picker — on a Wi-Fi unit this was the only upload path. The Android app used to reach the same endpoint through its WebView of this page; a Bluetooth-only client never could. It now does the same job over the link without HTTP at all (`src/bt_ota.cpp`; see *Firmware over the link*)
- **NVS backup/restore** (export downloads `GET /api/config` as `dashboard_backup.json`, import posts it back to `POST /api/config`)

### REST API Endpoints

| Endpoint | Method | Description | Request Payload / Params | Content-Type |
| :--- | :---: | :--- | :--- | :--- |
| `/` | `GET` | Serves pre-gzipped single-page Web UI | None | `text/html` |
| `/debug` | `GET` | Dump first bytes of the pre-gzipped UI buffer (build sanity check) | None | `text/plain` |
| `/api/config` | `GET` | Exports complete NVS configuration plus read-only `build_version` | None | `application/json` |
| `/api/config` | `POST` | Updates NVS parameters and applies changes; on a save where N values could not be written the answer carries `nvsErrors: N`, `nvsFailedKeys: "KEY,…"` and `nvsAvailable` (free NVS entries) | Config JSON object | `application/json` |
| `/api/wifi/scan` | `GET` | Cached Wi-Fi scan plus the stored networks: `scanning`, `ageMs`, `count`, `max: 30`, `nets[]` (`ssid`, `rssi`, `ch`, `auth`, `authName`, `saved`) and `saved[]` (`slot`, `ssid`, `connected`). Reading it never touches the radio | None | `application/json` |
| `/api/wifi/scan` | `POST` | Queues a background scan of channels 1–13 (the radio leaves its channel for a few seconds, which is why the firmware never scans on its own); poll `GET` for the result | None | `application/json` (`{"status":"requested"}` / `{"status":"scanning"}`) |
| `/api/wifi/join` | `POST` | Stores one network and searches for it immediately. An SSID already stored keeps its slot (with no `pass` field the stored passphrase is reused, not blanked); otherwise the first free slot is used. With all five taken the answer is `status:"full"` plus the stored list, and re-sending with `"slot":n` names the network to displace | `{"ssid":"…","pass":"…"}` — `pass` omitted = reuse stored / open network; `"slot":n` = overwrite that slot | `application/json` (`status`, `slot`, `ssid`, `nvsOk`, `overwrite`) |
| `/api/wifi/forget` | `POST` | Removes one stored network from RAM and NVS and restarts the search. Credentials are never dropped by the device on its own | `{"slot":n}` (0–4) | `application/json` (`status`, `slot`, `ssid`, `nvsOk`) |
| `/api/time` | `POST` | Syncs system clock from browser | JSON body `{"timestamp":1700000000}` (integer epoch s; must fall in 2020–2100) | `application/json` (`{"status":"ok"}` / `400` with reason when out of range) |
| `/api/odo` | `GET` | Reads odometer distance in km | None | `application/json` |
| `/api/odo` | `POST` | Sets odometer distance | `{"km": 123.45}` | `application/json` |
| `/api/trip/reset` | `POST` | Zeros the trip stats (same reset as the GPIO25 button); the odometer and session max speed are untouched | None | `application/json` |
| `/api/reboot` | `POST` | Triggers graceful device restart | None | `text/plain` |
| `/api/sleep` | `POST` | Triggers immediate deep sleep | None | `text/plain` |
| `/api/reset` | `POST` | Factory reset — clears the `cfg` namespace; WiFi credentials and the odometer survive | None | `text/plain` |
| `/api/ambient` | `GET` | Reads raw ambient light sensor value | None | `application/json` |
| `/api/sensors` | `GET` | Reads calibrated battery voltage (`v`) and coolant temperature (`t`) | None | `application/json` |
| `/api/fuel` | `GET` | Reads the fuel input: `raw` averaged ADC code, `liters`, `pct`, `ohm` sender resistance, `st` input state (0 = disabled, 1 = ok, 2 = open circuit, 3 = shorted) | None | `application/json` |
| `/api/live` | `GET` | Single 1 Hz snapshot for the Web UI's live readings: `ambient`, `odo` (km), `fuel_raw`, `fuel_ohm`, `fuel_st`, `volts`, `temp`. One response feeds all five cells, so they always show the same instant | None | `application/json` |
| `/api/snapshot` | `GET` | Full 1 Hz vehicle + GNSS snapshot for external consumers (the Android app reads this same JSON over the BLE RPC `snapshot`, and the unit pushes it unprompted on its notification characteristic): `ver`, `up` (uptime s), `spd`, `src` (0 = Hall, 1 = GPS, 2 = fused), `avg`, `max`, `trp_km`, `trp_l`, `ikml`, `akml`, `odo` (km, demo-aware), `fuel_l`, `fuel_pct`, `fuel_st`, `volts`, `temp`, `amb`, `sats`, `hdop`, `alt`, `lat`, `lon`, `fix`, `tmr_st`, `tmr_s`, `fps`, `heap`. Fetched on demand over the BLE RPC `snapshot`, the answer also carries `mac` (the unit's eFuse Bluetooth MAC as `XX:XX:XX:XX:XX:XX`) — the pairing ladder needs that identity, and this reply is one frame on any link; `perf` carries the same MAC but its answer measured 1307 B and arrives as three fragments, which is a request timeout waiting to happen on a phone whose reassembly of a split message is not perfect. The unprompted 1 Hz notification keeps its old byte count. `fix` is 1 only while the GNSS location is valid (`lat`/`lon` meaningful then); `hdop` and `alt` print `-1` when the fix carried neither. Read-only and allocation-free like `/api/live` | None | `application/json` |
| `/api/noisematrix` | `GET` | Noise-bench snapshot: `status` (`never` / `running` / `done`), completed runs, and per run / per channel `mean`, `sigma` and peak-to-peak in mV and ADC codes (`_mv` / `_lsb`) | None | `application/json` |
| `/api/noisematrix` | `POST` | Starts the four-run sensor noise bench (`idle`, `tft`, `bl10`, `bl90`); runs in the background for ~17 s, so poll the `GET`. Answers `409` while a job is running | None | `application/json` |
| `/api/ambient/cal-dark` | `POST` | Sets dark-reference ambient light value (auto-brightness floor) | None | `application/json` (`{"status":"ok"\|"saved-ram-only","value":N}` — `saved-ram-only` means the value is applied but the NVS write failed) |
| `/api/ambient/cal-bright` | `POST` | Sets bright-reference ambient light value (auto-brightness ceiling) | None | `application/json` (same shape as `cal-dark`) |
| `/api/ota` | `POST` | Firmware install over the LAN — version, size, image-header and one-writer gates always; no signature step on any path; an **older** image is accepted without a flag (see *LAN install (`POST /api/ota`)*) | `multipart/form-data`: `target_version`, `firmware` (file part); optional `total_bytes`, `force=1` (reflash the identical build). A `signature` part may still be sent: it is counted, ignored and logged | `application/json` |
| `/api/ota/check` | `GET` | Reports **install state** for whoever is pushing the image: `state` (`idle|staging|receiving|verifying|writing|done|error`), `percent` (`-1` when no `total_bytes` was declared), `bytes`, `bytes_total`, `quiet`, `quiet_silent_ms`, `screen`, `hold_to_restart_ms`, `error`, `last_target_version`, plus the unit's identity — `current_version` (the compiled-in build, which is what every gate compares against), `build_version`, `image_tag` (the `DPPVER=` marker this build carries inside its own image file), `previous_version`, `status`, `status_updated`. The pull-era fields `enabled`, `url`, `ca_bundle` and `ca_mode` are gone: this unit fetches nothing by itself. Answers normally even during a quiet window — it is on the allow-list | None | `application/json` |
| `/api/serial` | `GET` | Streams internal 4 KB ring buffer logs | None | `text/plain` |
| `/api/perf` | `GET` | Live telemetry (CPU, Heap, task stack headroom, FPS, WiFi, partitions), plus the web task's own timing: `web_serve_ms_last` / `web_serve_ms_max` (what one `handleClient()` pass costs) and `web_slow_iters` (loop iterations over 100 ms). Also reports `mac`: the base eFuse MAC (uppercase, colon-separated) - the stable device identity, mirrored as `perf.mac` on the BLE RPC and what the companion app binds its vehicle card to, unchanged by Wi-Fi mode or DHCP | None | `application/json` |
| `/api/health` | `GET` | Health probe: heap, FPS, partition layout and the NVS entry budget (`nvs_bytes`, `nvs_entries_used` / `_available` / `_total`) | None | `application/json` |
| `/api/boot` | `GET` | Boot/reboot forensics (reset reason, storm, last-reboot tag, heap watermark). `reset_reason` covers the whole core enum — `POWERON`, `EXT`, `SW (clean restart)`, `PANIC (crash/abort)`, `INT_WDT`, `TASK_WDT`, `WDT (other)`, `DEEP_SLEEP_WAKE`, `BROWNOUT`, `SDIO`, `USB`, `JTAG`, `EFUSE_ERR`, `PWR_GLITCH`, `CPU_LOCKUP`, `UNKNOWN`; anything unmapped prints `RST_<n>` (issue #42) | None | `application/json` |

### Noise Bench

A bench instrument (master plan step 8) that answers "how steady are the sensor
readings, and what on the board makes them wobble?" It samples the four real
sensor inputs — `BAT_SNS`/GPIO35, `COOL_SNS`/GPIO36, `LDR_SNS`/GPIO34,
`FUEL_SNS`/GPIO32 — 4,000 times per channel at ~1 kS/s and reports mean,
standard deviation and peak-to-peak in millivolts and ADC code counts. The four
runs are normal running conditions only: `idle`, `tft` (full-frame repaint on
every display tick), `bl10` and `bl90` (backlight held at 10 % / 90 %).

The sensor task pauses its own ADC reads while a job runs (ADC1 has one
converter), so the dashboard keeps animating but its sensor values hold for the
~17 s duration. Nothing is written to NVS; the result is transient.

**Before you start:** power the board as it will run in the vehicle (12 V on J1,
real sensors on their connectors — the battery divider is on-board, the coolant
NTC, LDR and fuel sender plug into theirs). If no fuel sender is wired, fit a
resistor across `FUEL_SNS` to GND (100 Ω is a sane reference) so the pin is not
floating. Do not change settings or touch the power wiring during a job — a
brightness change or a connector wiggle is itself a disturbance.

**From the app (no PC needed):** connect to the unit, open its dashboard
settings, expand **Sensors Tuning** and press the noise-bench action in that
card. The app sends `bench.run`, then polls `noise`; the card shows progress and
then the full table — per input, the mean, the wobble (σ), the extra wobble
against the quiet baseline (green at the target, amber above it) and the worst
jump. The result lives in RAM, so it is gone after a reboot.

**From the link / serial (automation):** `scripts/ble_bench_central.py` is a
desktop BLE central for exactly this kind of bench work: write
`{"m":"bench.run","id":1}` to the RPC characteristic, then read `{"m":"noise"}`
until `status` is `done`. On a ≤ 1.4.x unit the same job was
`POST /api/noisematrix` and `GET /api/noisematrix`. Either way, watching the
serial log on COM7 at 115200 baud needs no client at all: the job prints one
`NB <run> <channel>: …` line per channel per run, then `NB DONE`.

**Reading the numbers:** `sigma_mv` is the wobble (the number to compare
between runs); `pp_mv` is the worst single jump. The `_lsb` fields are the same
statistics in ADC code counts (1 count ≈ 3.3 V / 4095 ≈ 0.806 mV — this is the
"LSB" the sensor conversions use, not a calibrated eFuse value). `interval_ms`
reports the sampling period actually achieved.

**Pass target (sensor plan D3, pin-referred):** a run's wobble (`sigma`) should
add no more than 0.5 ADC counts ≈ 0.40 mV on any pin compared with `idle`. This
is a design target to establish the baseline, not a hard failure; record the
numbers before and after a board change (respin, new harness) and compare.


---

## NVS Configuration Parameter Reference

Dashboard++ keeps every configuration parameter as one row of a single table, `CFG_TABLE` in `src/config.cpp`: the C++ global, the JSON key, the NVS key, the default, the allowed band and the kind (`CK_INT` / `CK_UINT` / `CK_FLT` / `CK_BOOL` / `CK_STR` / `CK_SECRET`) all on one line. `processConfig()` walks that table in its three modes — boot load, export (`config.get`, streamed as `BT_F_CHUNK` frames; `GET /api/config` on a ≤ 1.4.x unit) and apply/restore (`config.set`; `POST /api/config` on a ≤ 1.4.x unit) — across **182 parameters**, plus the fuel-calibration table kept beside it. The `CK_SECRET` kind still exists in the struct but **no row uses it**: the five Wi-Fi / hotspot secrets left with the Wi-Fi stack on 2026-11-02, so a config export carries no credential of any kind and a backup file is safe to mail.

### Numeric Range Validation (issue #21)

Every numeric parameter carries an explicit **known-good band** in its `CFG_TABLE` row in `src/config.cpp` (`lo`/`hi` for `CK_INT` / `CK_UINT`, `flo`/`fhi` for `CK_FLT`) — that table is the single source of truth. The band is enforced on boot load and on configuration writes through `config.set`/restore (the old `POST /api/config` path is for ≤ 1.4.x units): an out-of-range value is **clamped to the nearest end of the band, logged by name, and the clamped value is what gets written to NVS** — a bad value never reaches the running system, and a restore is never rejected outright because one field is off.

- **Non-finite floats** (`nan`, `inf`) fall back to the parameter's default rather than poisoning a calculation.
- **Cross-field rules** are repaired after the per-field clamps, in one place (`sanitizeConfigPairs()`): `TEMP_BAR_MIN < TEMP_BAR_MAX`, `TEMP_BAR_MIN <= TEMP_WARN_LOW <= TEMP_WARN_YEL <= TEMP_WARN_RED <= TEMP_BAR_MAX` (the three temp color fade points, repaired cold→hot so a band can never flip direction), `FUEL_WARN_RED <= FUEL_WARN_YEL` (fuel is mirrored — it turns red *below* its marker), `LIGHT_SENSOR_DARK_VAL < LIGHT_SENSOR_BRIGHT_VAL`, `MIN_SATELLITES <= OPTIMAL_SATELLITES`, `CPU_THROTTLE_TEMP_WARN <= CPU_THROTTLE_TEMP_CRIT`.
- **Enumerated parameters** are snapped to the nearest legal step: `GPS_BAUD` to a standard u-blox rate (1200…921600), `MANUAL_CPU_FREQ` to 80 / 160 / 240 MHz. `DISPLAY_ROTATION` is masked to 0–3, `WHEEL_CIRCUMFERENCE_MM` has always been floored at 1 (it is a divisor).
- **Fuel calibration table** (`fuelCalOhms`) cells are clamped to the sender band 0–100000 Ω on load and on restore. The table is in **ohms** since issue #18 (it used to be raw ADC codes under the name `touchTable`); old `touchTable` values in a backup are ignored rather than re-injected as ohms. The table is also required to be **monotonic in one direction** (the direction its first and last entries already imply): out-of-order points are sorted by `repairFuelTable()` on boot load and on save, written back to NVS, and named in the log, because a gap in the ramp would otherwise freeze the needle (issue #19). The gauge walk in `src/sensors.cpp` carries a second layer — a reading that matches no segment parks on the nearer end and logs once every 5 s instead of leaving the last value in place.
- The **app's settings page mirrors the same bands** so a bad entry is caught before it is sent: every numeric field takes its `min`/`max` from `android/app/src/main/assets/config_schema.json`, which `python scripts/gen_config_schema.py` generates out of `config.cpp` (labels, groups and icon data come from `scripts/config_schema_presentation.json` in the same run). Regenerate the asset after any band change — it is generated, never hand-edited. An out-of-range entry is clamped in the field, and an emptied numeric box falls back to the row's default instead of sending a blank (which the device used to read as `0`).

Bands are also checked offline by `python scripts/verify_config_ranges.py`: every numeric parameter must have a band, no shipped default may fall outside its own band, and the cross-field rules must hold for the factory values.

### NVS Access, Locking & Write Errors (issue #32)

ESP-IDF's NVS layer has its own internal locking, so a torn write is unlikely — what is *not* protected is the session. Two tasks opening and closing the same namespace independently can still collide: one task's `end()` closes the handle the other is still using, which comes back as `ESP_ERR_NVS_*` from `putInt()`/`putString()` and shows up as a setting that quietly reverted after a reboot. The old code took `prefsMux` at some call sites and not at others, so the protection depended on which file the code happened to live in.

- Every namespace open now goes through **`NvsSession`** (`src/dashboard.h`): an RAII wrapper that holds `prefsMux` for the whole `begin()`/`end()` pair, logs when a namespace cannot be opened, and closes on scope exit so an early return cannot leak the handle. It skips the lock while `prefsMux` is still `NULL` (early boot, single-threaded). The long-lived `preferences` object for the `dashboard` namespace keeps its explicit `prefsMux` pairs.
- **Write results are checked.** `nvsWriteFailed(key, esp_err_t)` logs the failing key with `esp_err_to_name()`; the table-driven save counts them (`cfgApply()` bumps `cfgNvsWriteErrors` for every row that fails) and a save ends with `Config save: N parameter(s) failed to reach NVS … they will revert on reboot` instead of pretending nothing happened. The same check covers the fuel-table writes, the factory-reset credential restore, the bootinfo writes and the ambient calibrations.
- **A failed read is not a default.** Where an unreadable NVS would previously have produced "no value" and triggered a factory seed, the seed is now skipped with a log line — a flash that cannot be read must never be answered by overwriting it.
- **Factory defaults are the table.** On first boot (`CFG_VER` missing or below 5) the seed writes each `CFG_TABLE` default straight into NVS and RAM (`cfgSeedDefaults()`, one `NvsSession` for the whole pass) — there is no second copy of the defaults in flash and no `JsonDocument` to build one. There is nothing secret left to seed, so a lost `CFG_VER` stamp can only ever restore settings, and the fuel ramp is rebuilt from the seeded `FUEL_OHM_EMPTY`/`FUEL_OHM_FULL` only when the stored table is not already the factory ramp.
- `prefsMux` is a plain (non-recursive) mutex: nothing inside a locked NVS region may open NVS itself.

### Key Configuration Categories

#### System & Performance
- `TARGET_FPS` (default=60): Desired display refresh rate, **5–120 FPS** (band-checked on load and in the app). It sets the derived `DISPLAY_REFRESH_MS` frame budget (120 → 8 ms, 60 → 16 ms, 5 → 200 ms); values above what the SPI panel can carry simply drop the FPS counter rather than saturating the display core (issue #36).
- `SPI_BUS_SPEED` (default=60000000): SPI bus frequency in Hz. Accepted range **1000000–80000000** (1–80 MHz; the app shows MHz). Out-of-range values are clamped on load/save — a `0` or a negative (wrapped) value would otherwise feed LovyanGFX a degenerate clock divider and blank the panel. The read clock is derived as `SPI_BUS_SPEED × 8/5`, computed in 64-bit and clamped to the same band.
- `ENABLE_DYNAMIC_CPU` (default=false): Toggles automatic CPU frequency scaling (hysteresis-based).
- `MANUAL_CPU_FREQ` (default=240): Fixed CPU clock frequency (80, 160, or 240 MHz) used when `ENABLE_DYNAMIC_CPU` is off. The value is snapped to the nearest legal step, and every `setCpuFrequencyMhz()` call now checks its result — a refused switch logs `CPU: refused to switch to …MHz` instead of claiming a frequency the chip never switched to (issue #34).
- `ENABLE_CPU_THROTTLE` (default=true): Enables thermal frequency capping.
- `CPU_THROTTLE_TEMP_WARN` (default=60): Warning temperature threshold in °C.
- `CPU_THROTTLE_TEMP_CRIT` (default=70): Critical temperature threshold in °C.

#### Power, Sleep & Advanced Mode
- `POWER_SENSE_OFF_MS` (default=10000): How long `POWER_SENSE_PIN` (GPIO4) must stay continuously LOW before the unit plays the goodbye screen and deep-sleeps (500–120000 ms). Any HIGH restarts the window, so ignition bounce and supply dips cannot stall the GPS task or sleep the dash (issue #26). Only used when `ENABLE_POWER_SENSE` is on. The app row (**Sleep After Power Loss**) is shown and edited in **seconds** (0.5–120, in 0.5 s steps) and converted on save; NVS, config backups and the firmware keep milliseconds (issue #57).
- `ADV_MODE` (default=false): the old **Advanced Mode** filter. It is a settings-surface flag, not a firmware one: nothing in `src/` reads it (the only references are its `CFG_TABLE` row and the `dashboard.h` extern), so it changes no behaviour on the unit — it used to decide which rows the WebUI and then the app drew. Since 2026-11-08 the app draws **every** row the unit reports and offers no switch for this key, so the phone neither shows nor writes it. It stays in `CFG_TABLE` because it is an NVS row that config backups are written from and restore to, so an existing owner's value survives; changing it takes a backup restore (or a `config.set` over the link by hand). See *The settings tab* for the removal.

#### Display & Visual Design
- `DISPLAY_ROTATION` (default=3): Screen rotation (0, 1, 2, 3).
- `BACKLIGHT_BRIGHTNESS` (default=100): Backlight duty cycle (**0–100%**, clamped on load/save). The percent is turned into the 8-bit LEDC duty in one place (`backlightDuty()` / `applyBacklight()` in `src/main.cpp`), so no path - the app's slider, boot splash, sleep/wake fade or auto-brightness - can put an out-of-range duty on the panel (issue #20).
- `BL_PWM_HZ` (default=12000): Backlight LEDC PWM frequency in Hz (**1000–40000**, clamped on load/save). The 12 kHz default sits above the audible range — the old fixed 1 kHz was audible as a whine off the panel wiring. Boot attaches with the stored value; a config save retunes the live channel at a frame gap (`ledcChangeFrequency()` in `processConfigApply()`, `src/main.cpp`) and re-asserts the duty, so the panel never blinks off mid-save. Shown in the app in kHz (1–40).
- `TFT_DRIVE` (default=0): Display-ribbon output drive strength (**0–3**). 0 = the ESP32 chip default, untouched — the shipped setting, so nothing changes unless you opt in. 1/2/3 select the 5 / 10 / 20 mA pad drivers (`GPIO_DRIVE_CAP_0/1/2`, `gpio_set_drive_capability()` in `src/main.cpp`) on the five panel outputs — SCLK GPIO18, MOSI GPIO23, DC GPIO27, CS GPIO5, RST GPIO14 — because weaker drivers mean slower edges and less radiated noise into the analog corridor that runs beside the display ribbon. **Bench-gated:** the weaker levels are experimental until a display test (full-frame fill, no artifacts) passes. For reference, the ILI9488 datasheet rates the serial interface at 20 MHz (50 ns minimum write cycle); this board has run the 60 MHz default (`SPI_BUS_SPEED`) reliably since bring-up, so the drive knob is an emissions tool, not a clock change.
- `ENABLE_ANTIALIASING` (default=true): Anti-aliased line rendering toggle.
- `AA_SHARPNESS` (default=1.0): Anti-aliasing gamma correction factor.
- `GHOST_COLOR_STR` (default="#212021"): Hex color code for inactive 7-segment digit background.
- `COLOR_TEMP_NORM` (default=`#00ff00`), `COLOR_TEMP_WARN` (default=`#ffff00`), `COLOR_TEMP_CRIT` (default=`#ff0000`): the three colors of the engine temperature sidebar ramp, one per color fade point below.
- `TEMP_BAR_MIN` / `TEMP_BAR_MAX` (default=10 / 110): the two ends of the engine-temp sidebar bar in °C. **Scale only** — since the three-fade-point ramp they carry no color; what sits below the first fade point and above the last one is flat (issue #46 follow-up).
- `TEMP_WARN_LOW` (default=20): **color fade point 1** — °C where the bar leaves flat `COLOR_TEMP_NORM` and starts fading toward `COLOR_TEMP_WARN`. Below it the cold color is held (this is the app row *Color fade point 1*). The width of this first band is `TEMP_WARN_YEL - TEMP_WARN_LOW`, which is the knob for a short or long cold hop.
- `TEMP_WARN_YEL` (default=45): **color fade point 2** — °C where the ramp reaches `COLOR_TEMP_WARN`; the `COLOR_TEMP_WARN`→`COLOR_TEMP_CRIT` fade starts there.
- `TEMP_WARN_RED` (default=90): **color fade point 3** — °C where the ramp reaches `COLOR_TEMP_CRIT`. **Above it the bar stays flat `COLOR_TEMP_CRIT`** all the way to `TEMP_BAR_MAX`; there is no fourth stop and `TEMP_BAR_MAX` no longer turns the bar red. Kept ordered `TEMP_BAR_MIN <= TEMP_WARN_LOW <= TEMP_WARN_YEL <= TEMP_WARN_RED <= TEMP_BAR_MAX`; equal neighbours collapse a band to a hard switch. The three stops are blended in RGB565 (`rampColor3()` over `blendColorLinear()`), so a yellow→red band walks through orange on its own, while a cyan low stop blended to amber goes through a muddy green that is in neither endpoint — which is why the shipped defaults stay on the green→yellow→red arc (issue #46). The dead `TEMP_WARN_GRN` marker removed in issue #29 is what `TEMP_WARN_LOW` replaces, this time stored in NVS, present in backups and editable through `config.set` or the Android app.
- `COLOR_FUEL_NORM`, `COLOR_FUEL_WARN`, `COLOR_FUEL_CRIT`: Hex color strings for fuel status bar — the same three-stop model, mirrored: `COLOR_FUEL_NORM` at 100%, fades down through `FUEL_WARN_YEL` (app *Color fade point 1*) and `FUEL_WARN_RED` (*Color fade point 2*), flat `COLOR_FUEL_CRIT` below the last one. Its drawing code (`src/ui.cpp`) is unchanged.

#### Sensors & Vehicle Calibration
- `WHEEL_CIRCUMFERENCE_MM` (default=1650.0): Tire rolling circumference in millimeters.
- `FUEL_FILTER_ALPHA` (default=0.08): EMA filter coefficient applied to the raw fuel ADC code.
- `FUEL_INPUT_ENABLED` (default=false): Turns the resistive fuel sender input on. Leave it off until a sender is actually wired to GPIO32 — with no sender the pin floats and the gauge reports "no input" and stays at 0 (issue #18).
- `FUEL_OHM_EMPTY` / `FUEL_OHM_FULL` (defaults=10.0 / 180.0): Sender resistance at empty and full, in ohms. Any standard works — 10–180 Ω (SAE), 240–33 Ω (European/VDO), 0–90 Ω (GM). Used to size the excitation resistor, define the fault band and pre-fill the calibration ramp.
- `FUEL_EXC_RES_OHM` (default=220): Resistor from 3V3 to GPIO32 that the sender forms a divider against. The app suggests the best E12 value for the entered range (15 mA sender current budget, top of span below 2.6 V).
- `FUEL_ADC_VREF` (default=3.30): ADC reference / actual rail voltage in volts, used to turn the code into a divider voltage. It is not an app field either — `gen_config_schema.py` keeps it in the schema's `hidden` list (`APP_HIDDEN_KEYS`), so the settings page cannot draw it by accident — the divider hangs off the 3.3 V rail and typing a different value only corrupted the excitation-resistor suggestion (issue #55). The parameter keeps its NVS key and its slot in config backups, so an existing backup still restores; a rail measured to be off should be corrected in the wiring, not here.
- `FUEL_OVERSAMPLE` (default=16): ADC conversions averaged into one sample (1–64). The ESP32 converter only delivers ~9–10 usable bits; oversampling is what buys the resolution back for a sender whose useful span can be a few hundred codes.
- `FUEL_TOUCH_POINTS` (default=8): Number of valid entries in the fuel calibration table (`fuelCalOhms`): index 0 = empty, index `N-1` = full, so the number of tank slots is one per litre for the shipped 1 L-per-step default. Changing this regenerates the table as a linear ramp between `FUEL_OHM_EMPTY` and `FUEL_OHM_FULL`.
- `TRIP_RESET_HOLD_MS` (default=1500): How long the physical trip-reset button on GPIO25 must be held to zero the trip stats (200–10000 ms). Shorter holds are ignored so a knock on the dash cannot wipe a trip. Refuelling no longer resets anything by itself (issue #17).
- `BATTERY_SCALE` (default=5.7): Battery divider ratio `(R1+R2)/R2`. Leave at `5.7` for the stock wiring; set to `4.7` for a 4.7 kΩ / 1 kΩ divider.
- `BATTERY_OFFSET` (default=0.2): Fixed voltage offset added to the divided battery reading.
- `NTC_R_BALANCE` (default=10000.0): Balance resistor value in ohms for NTC divider.
- `NTC_R25` (default=10000.0): Thermistor resistance at 25 °C (R25) in ohms.
- `NTC_BETA` (default=3950.0): Thermistor Beta coefficient.
- `NTC_TEMP_OFFSET` (default=0.0): Fixed temperature offset (°C) added to the Steinhart result.
- `GPS_BAUD` (default=115200): UART baud rate for the GNSS module. On boot the ESP listens passively across the common baud rates and stores the first rate at which the module's own traffic is seen. The module is **never** configured or reset by the firmware — no UBX command is ever transmitted; use u-center2 to change the module itself.
- `MIN_SATELLITES` (default=5): Minimum GPS satellite lock requirement.
- `OPTIMAL_SATELLITES` (default=8): Satellite count threshold for full GPS speed reliance.
- `MAX_SPEED_DELTA_KMH` (default=5.0): Maximum allowable difference between GPS and Hall speed before falling back.
- `SPEED_SOURCE_MODE` (default=2): Speed source — `0`=Hall only, `1`=GPS only, `2`=Sensor Fusion.
- `HALL_MEDIAN_SAMPLES` (default=3): Speed window size W (accepted pulses averaged); 1 = raw single interval.
- `HALL_PERIOD_GUARD` (default=8): Reject an interval longer than N× the last accepted one (the lower bound is fixed at 1/2 by Layer 2); `1` = off.
- `HALL_PULSE_MIN_US` (default=150): Layer 1 pulse-width qualification window in microseconds — a pulse whose measured `rise − fall` width is below this is dropped as EMI. Clamped to 10…1000 µs. Raise it when ignition EMI gets through; a genuine magnet pass is hundreds of µs wide, so 150 µs costs nothing. Measured from the stamped edges since 1.3.x (issue #30) — it no longer costs interrupt time.
- `ACCEL_MAX_TIME` (default=30.0): Acceleration timer maximum duration in seconds before auto-finish.

#### Weather Widget (phone-fed)
- `SHOW_ELEMENT_WEATHER` (default=true): Toggle the weather widget on/off.
- `WEATHER_WIDTH` (default=480) and `WEATHER_HEIGHT` (default=28): Weather card size in pixels — width 160–480, height 20–120, set with the **Widget Size** sliders under *UI Layout → Weather Widget*. The card is anchored on its **centre**, so `OFFSET_WEATHER_X/Y` stay the point the card grows out from and a resized card does not slide sideways or down. The shipped defaults are the size the widget was before this was a setting, so a unit that never touches the sliders gets exactly the picture it had. The stat icons stay 16 px at any height (only `Conthrax_SemiBold_16px` and `28px` are compiled in), and the text stays 16 px: a taller card gives the rows more breathing room rather than bigger glyphs. **Rows:** the card keeps everything on one line whenever it fits, which is why the default 480×28 looks exactly as it always did. When a narrow card cannot hold the stats beside the city name it wraps them onto extra rows instead of dropping them, and each extra row costs about 20 px of height: a card at least ~40 px tall can use a second row, ~60 px a third. With a short city name and typical values, 240×48 shows city + temp + humidity on the first line and wind + sunset on the second, 160 px width needs ~60 px of height for all four stats, and a 160×20 card only has room for city + temp + humidity. Sunset is the group dropped first and wind second, and only when there is no row left to put them on; the exact cut depends on the city name and the current values, which are measured at draw time.
- **Gone with the Wi-Fi stack (2026-11-02):** `WEATHER_CITY`, `WEATHER_LAT`, `WEATHER_LON`, `WEATHER_REFRESH_MIN` and `WEATHER_LOCALE` left the parameter table, the settings page and the backup template. A unit from this tree has no radio, so it never picks a place to ask about, never geocodes, never re-spells a city name into another language and never re-fetches on an interval. The widget is fed from outside: the phone sends `weather.set` as an RPC request/response with the values it fetched itself, the label it chose, sunrise/sunset as epoch seconds and a `valid` flag. A backup that still carries the old keys restores without them, and `CFG_VER` is deliberately **not** bumped over the removal — bumping it would wipe every other setting on units that already exist.

#### Time, Date & Daylight Saving
- `TZ_OFFSET_HOURS` (default=1): Zone offset in whole hours — **the standard (winter) offset**, range −14…14. With DST on, this is the offset the clock uses outside the DST period; the rule below adds the extra hour. New York is `-5`, Paris is `+1`, Athens is `+2`.
- `TZ_DST_ENABLED` (default=true): Master switch for daylight saving. When off the clock keeps `TZ_OFFSET_HOURS` all year.
- `TZ_DST_RULE` (default=1): Which calendar `TZ_DST_ENABLED` applies (issue #22). `0` = none, `1` = **EU/EEA** (last Sunday of March and October, both at 01:00 UTC), `2` = **US/Canada** (second Sunday of March, first Sunday of November, both at 02:00 local wall clock — converted to UTC through `TZ_OFFSET_HOURS`, so a GMT−6 zone springs forward at 08:00 UTC and a GMT−5 zone at 07:00 UTC). The rules are integer arithmetic on the UTC date (no zone database); `scripts/verify_dst_rules.py` checks them against the published 2024–2026 transition instants. Before this parameter the DST half was hard-wired to the EU calendar, so a US zone was wrong for roughly three weeks a year.
- **The unit never inherits a timezone from the phone:** these three rows are the whole clock policy, applied in firmware.
- **Gone with the Wi-Fi stack (2026-11-02):** `NTP_ENABLED` (`NTP_EN`) and `NTP_SERVER` (`NTP_SRV`). With no network there is no SNTP client. The clock is set by a GNSS fix (`UBX NAV-PVT` / NMEA epoch → `settimeofday()`), or pushed by the phone through the `time.set` RPC method at link-up and every six hours. On a ≤ 1.4.x unit, NTP ran as soon as the station joined and a browser could post `/api/time`.

#### Settings deleted with the Wi-Fi stack
The parameter table shrank on 2026-11-02, when the portal and the network stack went out of the tree (`git show 7104bf96`). **No row was replaced by a Bluetooth equivalent** — the link carries no settings of its own to store:

| Deleted JSON key(s) | NVS key(s) | What it used to do |
| :--- | :--- | :--- |
| `WIFI_SSID`, `WIFI_PASSWORD` | `WIFI_SSID`, `WIFI_PWD` | the station credentials the unit joined (plus the multi-slot list on older builds) |
| `AP_PASSWORD` | `AP_PWD` | the `Dashboard_Config` hotspot passphrase |
| `WIFI_ATTEMPT_SECONDS` | `WIFI_ATTEM_S` | how long one network got per join try |
| `NTP_ENABLED`, `NTP_SERVER` | `NTP_EN`, `NTP_SRV` | the SNTP client |
| `WEATHER_CITY`, `WEATHER_LAT`, `WEATHER_LON`, `WEATHER_REFRESH_MIN`, `WEATHER_LOCALE` | `WEATH_CITY`, `WEATH_LAT`, `WEATH_LON`, `WEATH_RFR`, `WEATH_LOCALE` | the unit's own Open-Meteo forecast |

- **Retired earlier, same behaviour:** `WIFI_RETRY_MODE`, `WIFI_RETRY_SECONDS` and `WIFI_TX_POWER_DBM` (search policy fixed to *search forever*, TX fixed at 19.5 dBm), `OTA_PULL_ENABLED` / `OTA_PULL_URL` (the self-fetch path deleted 2026-10-31), and `VERSION_OVERRIDE` (`VER_OVR`), a hand-typed display label that is not a parameter at all any more.
- **What a restore does with a key it does not know:** on the firmware side, `config.set` walks `CFG_TABLE` and ignores keys with no row, so an old `dashboard_backup.json` restores cleanly into a BLE-only unit and quietly drops the settings that no longer exist. `config.reset` is different: it returns `unknown_key` for a key with no row. Nothing is migrated into a replacement key, because no deleted setting has one.
- **One exception — renamed, not deleted:** the Wi-Fi status icon became the **Bluetooth** icon and its three settings kept their meaning: `SHOW_ELEMENT_WIFI` → `SHOW_ELEMENT_BLE` (`SH_WIFI` → `SH_BLE`), `OFFSET_WIFI_ICON_X/Y` → `OFFSET_BLE_ICON_X/Y` (`O_WIFI_X`/`O_WIFI_Y` → `O_BLE_X`/`O_BLE_Y`). `cfgCarryRenamedKeys()` in `src/config.cpp` copies an existing unit's stored values across once at boot; it fires only when the new key is absent (`getType()` answering `PT_INVALID` — the only way to tell "never stored" from "stored as `false` / `0`") and the old key is present, so a unit that already has real values under the new names is never overwritten and the copy never runs twice.

#### Settings deleted with night mode (2026-11-12)

Night mode — a fixed hour window that dropped the backlight to its own duty — left the firmware entirely: the four `CFG_TABLE` rows, the four globals, `checkNightMode()` in `src/ui.cpp` and the single `loop()` call that ran it. A firmware from this tree has no night mode to configure, and no backlight path but the ones `BACKLIGHT_BRIGHTNESS` and auto-brightness already describe:

| Deleted JSON key | NVS key | What it used to do |
| :--- | :--- | :--- |
| `ENABLE_NIGHT_MODE` | `EN_NIGHT` | master switch for the whole feature |
| `NIGHT_MODE_START_HOUR` | `NGHT_SRT` | hour the window opened (0–23) |
| `NIGHT_MODE_END_HOUR` | `NGHT_END` | hour it closed (0–23) |
| `NIGHT_BACKLIGHT` | `NGHT_BL` | backlight duty (0–100%) held while the window was open |

- **The keys orphan, they are not carried.** `cfgCarryRenamedKeys()` has no entry for them because none of them became anything: they simply stay in the unit's `cfg` namespace unread, and the next factory reset takes them with everything else.
- **The weather widget is the one feature that touched them.** `weatherIsNight()` in `src/ui.cpp` drew the moon from the sun times the phone pushes, and fell back to the night window when no sun times had arrived; it now asks the photoresistor instead. The smoothed reading (`filteredAmbientValue`) is compared with the midpoint of the *same* calibrated band auto-brightness normalises over, so "dark" is the line the panel already starts dimming at and it moves with a calibration taken in the owner's own garage. A reading of nothing counts as dark: a sun on a unit that has never seen light would be a lie.
- **The app's restore drops exactly these four keys by name** — `ConfigStore.LEGACY_REMOVED_KEYS` — before anything is sent. This is an app-side filter for a feature that left, not a whole-batch refusal: the firmware's `config.set` ignores unknown keys rather than rejecting the batch. Nothing is said about the four in the report. Any *other* key this app has no row for still goes back to the unit; the firmware applies only keys in `CFG_TABLE` and ignores the rest (`ConfigStoreTest.aBackupFromAFirmwareThatHadNightModeRestoresWithoutThem` covers the app-side filter).
- **A bench unit flashed before this change still reports them**, and since the regenerated schema no longer names them the app has no row to draw. They are simply invisible on the settings page now (the menu that used to list them came out on the same day), and re-flashing the unit does not remove them either — only a factory reset does.

#### Ambient Light (Auto-Brightness)
- `LIGHT_SENSOR_DARK_VAL`: Dark-reference ambient light value — set through the `cal.ambient` RPC method (`dark`), or `POST /api/ambient/cal-dark` on a ≤ 1.4.x unit.
- `LIGHT_SENSOR_BRIGHT_VAL`: Bright-reference ambient light value — set through the `cal.ambient` RPC method (`bright`), or `POST /api/ambient/cal-bright` on a ≤ 1.4.x unit.

#### Digit Boundaries (Configurable 7-Segment Formatting)
- `SPEED_DIGITS`, `SAT_DIGITS`, `TMR_INT_DIGITS`, `TMR_DEC_DIGITS`, `BAT_INT_DIGITS`, `BAT_DEC_DIGITS`, `INST_INT_DIGITS`, `INST_DEC_DIGITS`, `AVG_INT_DIGITS`, `AVG_DEC_DIGITS`, `AVG_SPEED_INT_DIGITS`, `AVG_SPEED_DEC_DIGITS`, `MAX_SPEED_INT_DIGITS`, `MAX_SPEED_DEC_DIGITS`, `FUEL_INT_DIGITS`, `FUEL_DEC_DIGITS`, `ODO_INT_DIGITS`, `ODO_DEC_DIGITS`: Configurable integer and decimal digit limits for all UI numerical readouts. These values size fixed 16-slot cell arrays in the display renderer, so they are range-checked on every load and save (issue #6): integer counts `1..14` (1-4 for `SPEED_DIGITS`, 1-3 for `SAT_DIGITS`), decimal counts `0..4`, and per readout `int + dec + 1 <= 16` (+1 is the decimal-point slot). Out-of-range values are clamped on boot load and on `config.set`/restore (the `POST /api/config` path is for ≤ 1.4.x units) and logged; the renderer keeps a hard bounds guard as a second line of defence. A readout also caps its *value* to what its configured digits can print (e.g. `FUEL_INT_DIGITS=1` + `FUEL_DEC_DIGITS=1` shows at most `9.5`; raise the int count to `2` in the Android app's generated settings schema (or with `config.set`) — for two-digit litres), so a value with more digits than the cells never draws outside its cell array (issue #7). `SAT_DIGITS` (1–3) sizes the satellite readout the same way since issue #41: the count is capped to what N digits can print and the erase box is measured from N × `'8'` instead of a hardcoded two-digit string — before that the parameter was stored, exported, adjustable in the WebUI and documented, but no code ever read it. Separately, every digit loop resolves its character through `digitIndex()` in `src/ui.cpp` before touching the per-glyph metric tables (`digitWidth[10]`, `ds15_digitXOff[10]`, …): a character outside `'0'..'9'` returns `-1`, the cell is skipped and keeps whatever the ghost/erase pass already painted, instead of indexing a 10-entry table with `-3` (issue #31).

#### UI Layout Offset Coordinates
- `BIG_CENTER_X`, `BIG_CENTER_Y`: Screen anchor origin point.
- `OFFSET_BIG_TIME_X/Y`, `OFFSET_BIG_DATE_X/Y`, `OFFSET_BIG_SPEED_NUM_X/Y`, `OFFSET_BIG_SPEED_UNIT_X/Y`, `OFFSET_BIG_ODO_X/Y`, `OFFSET_BIG_SAT_X/Y`, `OFFSET_BIG_TMR_X/Y`, `OFFSET_BIG_BAT_X/Y`, `OFFSET_BLE_ICON_X/Y` (default `204 / -108`), `OFFSET_INDICATOR_X/Y` (default `-117 / 15`), `OFFSET_HEADLIGHT_X/Y` (default `-117 / 57`), `OFFSET_INST_KML_X/Y`, `OFFSET_AVG_KML_X/Y`, `OFFSET_AVG_SPEED_X/Y`, `OFFSET_MAX_SPEED_X/Y`, `OFFSET_FUEL_LTRS_X/Y`, `SIDEBAR_LEFT_X/Y`, `SIDEBAR_RIGHT_X/Y`: Fine-grained pixel coordinate offsets for every UI component. The BLE icon pair (`OFFSET_BLE_ICON_X/Y`) names the top-left corner of its 16×16 glyph box relative to the big-display centre; the indicator and headlight pairs (`OFFSET_INDICATOR_X/Y`, `OFFSET_HEADLIGHT_X/Y`) name the centre of their 38×38 icon box relative to `BIG_CENTER_X/Y`, matching the centre-anchored elements (clock, speed digits, badge, weather card), so `0 / 0` puts an icon at screen centre while each keeps its own offset. The indicator and headlight icons default to a column left of the speed digits and are toggled by `SHOW_ELEMENT_INDICATOR` / `SHOW_ELEMENT_HEADLIGHT`. In the app each pair is edited as one thing — a position block per screen element on the UI Layout page (see *Dashboard settings: the generated schema, drawn natively*), with the slider spanning the screen and the bare figure beside it holding the firmware band (±4096).
- `SIDEBAR_LEFT_BAR_WIDTH/HEIGHT`, `SIDEBAR_RIGHT_BAR_WIDTH/HEIGHT` (default=8 / 190 each): Each sidebar bar's own size in pixels (1–2048), so the temperature and fuel bars no longer have to share one box. They sit inside their bar's sheet on the UI Layout page — *Left Bar (Engine Temp) → Bar Dimensions* and *Right Bar (Fuel) → Bar Dimensions* — and the element row's summary shows the current size (`8x190`). The old shared pair (`SIDEBAR_BAR_WIDTH/HEIGHT`, NVS `SBAR_W`/`SBAR_H`) is carried into both bars once on the first boot after the upgrade by `cfgCarryRenamedKeys()`; after that the four keys are independent.

---

## Android Companion App

The companion app lives in `android/`: Kotlin + Jetpack Compose, Gradle (`gradlew.bat`), package `com.alefinot.dashboardpp`, `minSdk 26` (Android 8.0), compile/target SDK 35, JVM 17. It is a second product on the same ESP: it does not drive the display, it **pairs with the dashboard over Bluetooth LE**, holds a garage of vehicles, records the telemetry the unit pushes into a CSV trip log, configures the unit from the generated settings schema, and shows what those drives did. Current build: `versionName 2.1.8`, `versionCode 266` (rule 24: every shared APK bumps `versionCode`).

**One transport to a unit, on purpose.** The app reaches a unit over GATT and nowhere else. The unit-facing HTTP client, NSD/subnet discovery, the WebView that used to hold the unit's own page, the manual-IP panel, the BLE bench panel and the Wi-Fi / network-state permissions are all deleted (commits `1a10c71`, `6a15b33`, `7c34220`, `352429b`). Outbound HTTP remains for public services only: GitHub release listings and APK/firmware assets, weather and place-name providers, and map tiles. None of those clients is pointed at a unit. The consequence is accepted and it is stated where a driver runs into it, on the vehicle's card: **firmware older than the BLE GATT server — 1.4.x and older — cannot be reached from the app at all.** Those units still have their own Web UI over Wi-Fi (that is the firmware they were flashed with — the build from this tree no longer includes it, see the note at the top of *Embedded Web UI & REST API Reference*), and they are flashed as before: wired `pio run -t upload`, or their own Web Portal at `http://192.168.4.1`. What changed is that the phone is no longer a second way in.

### The shell: one bar, one pager, one list

`BarLayout` (`ui/screens/BarLayout.kt`) is the shell as data: one list, `pages`, used by both the icon row and the swipe pager, so a slot can never point at a page that does not exist and a page can never be unreachable from the bar. Left to right:

| Slot | `AppTab` | Screen | |
|---|---|---|---|
| 0 | `LIVE` | `LiveTab` | The app's own live screen: one full-screen map with the telemetry the unit pushes (1 Hz) drawn as glass shelves over it, and nothing about the dashboard's own health (see *The Live page*) |
| 1 | `TRIPS` | `TripsTab` | Recorded drives, badges, filter, detail, and the recording card — the live drive while one is being written, the page's START when none is |
| 2 | `VEHICLES` | `VehicleScreen` | **The garage, and the only place a pairing or a connection is made. `centre` and `home`: the app opens here.** |
| 3 | `WEB` | `DashboardSettingsScreen` | The unit's configuration, drawn natively and read over Bluetooth. The enum case is still spelled `WEB` — renaming it means touching every `when` that switches on it — and the bar's glyph says "Dashboard settings" |
| 4 | `SETTINGS` | `SettingsScreen` | This app's settings: recording, motion, storage, trips folder, and the linked unit's name and firmware |

Index 2 is the middle of five and the app opens there (`BarLayout.home`, which is the pager's `initialPage`). The garage became the home screen because it is where a connection is made: before it, every page assumed a dashboard was already there and an unreachable one left the whole app with one sentence and an address box. The bar carries one glyph size (`BarLayout.glyph`) - the centre larger - and a dimmed slot means "nothing behind this right now", not "quieter".

Pages are composed lazily but kept warm once reached, and the pager distinguishes two questions that used to be collapsed into one: "is this page inside the viewport" (may it paint and take touches) and "is this the settled page" (may it put requests on the one link). Collapsing them made swipes sluggish; two pages polling the same link was a real bug in the HTTP era, and the same rule keeps the recorder and the settings page from reading over each other now.

### The icon grammar: one mark per meaning

Every action verb in the app speaks the same hand-drawn vocabulary (icon plan `UNIFIED-ICON-GRAMMAR-2026-11-12`, shipped 2026-11-12 across `versionCode` 125–134). `ui/components/HudIcons.kt` draws the marks on the 24-unit grid; `ui/components/HudGlyphLedger.kt` records which mark owns which meaning and is the only way a screen asks for one (`HudGlyphLedger.mark("file.out")` — a typo'd id throws); and `GlyphLedgerTest` fails the build on an unregistered mark, an unjustified second meaning, a missing a11y sentence on a glyph-only control, a fourth icon size, or a word-only `HudButton` past the ratchet — which closed at **zero**: every button in the app wears its ledger mark beside its word.

The rules, as the tests enforce them: **one drawing per meaning** (a mark may answer several ids only when the meanings are one act, and each merge says why in `HudGlyphLedger.SHARED`); **three sizes, never a fourth** (`HudGlyphSize`: Card 30 dp, Action 22 dp, Row 18 dp); **one ink inherited downward** (caption, badge, ring and wash all paint in the glyph's state ink — a dimmed control cannot keep a bright word); **words survive only** in page titles, generated schema labels, data readouts and their units, and one sentence of consequence — except the risky verbs (`START`/`CONFIRM FLASH`, the DELETE family, the dialog `CONFIRM`/`CANCEL`: glyph **and** word, never bare) and the labels naming a system screen this app cannot draw (`ALLOW INSTALLS`, `GRANT STORAGE ACCESS`, `PHONE BLUETOOTH SETTINGS`, `OPEN VEHICLE PAGE`, `RETRY`: glyph + word); **a state is said twice**, tint *and* mark (`HudStateChip`); **no typed character is ever a glyph** (`−`, `+`, `▾`, `✓`, `…` are drawn marks or the turning ring — `TypedPseudoGlyphTest`); **destructive = Red + Bin + confirm dialog** whose confirm button wears the Bin and names the target (`HudConfirmDialog`). `HudButton(label, glyph = …)` is the shape the exceptions come in; its KDoc in `Hud.kt` is the legal-shapes list.

### Text fields: Back closes the keyboard and the field lets go

Every text and number input in the app is the shared `HudInput` (`ui/components/Hud.kt`), and one window-level rule is installed above the whole shell in `MainActivity` (`ui/components/KeyboardFocus.kt`). It measures the keyboard from two signals — the Compose IME inset on API 30+, and the visible frame / window shrink on Android 10 and `adjustResize` — takes the larger of the two, and on the shown → hidden edge calls `FocusManager.clearFocus()`. Back therefore hides the keyboard and drops the field's focus mark with it — the 1 dp cyan rule under a bare value, the ring around a boxed one — caret and selection handle included, while leaving the typed text untouched.

The edge is the point: clearing on "keyboard not visible" instead of "keyboard just closed" would fire on the first frame and whenever a page has no keyboard, stealing focus from a field the user has just tapped. The two signals are combined rather than latched separately because either one can read zero on a device where it does not apply; folding them with `max` keeps a quiet signal from cancelling the one that reports the keyboard. `isImeVisible` is deliberately not used — on the Android 10 bench phone it reads `true` from the first frame and never changes. A new screen gets the rule for free as long as it types through `HudInput`; `KeyboardFocusTest` pins the two signals, the closing-edge guard and the single installation point above `DashboardRoot`.

### The Live page: the map is the page, and the readings are glass over it

`ui/screens/LiveTab.kt` is a full-bleed live map now (App 2.1.0/183, 2026-11-19). The telemetry the unit pushes is a HUD over it, in two glass shelves drawn by `ui/screens/LiveHud.kt` — because the shape of a drive is what the page exists for, and the figures are what a cockpit puts *around* the map rather than under it. The top shelf carries the run-state pill, the GNSS capsule (one row of four — `FIX`/`SATS`/`HDOP`/`ALT` — over the position line, which wears `Signal`, or `Warn` in amber when there is no fix) and the trip ribbon — `DIST`, `TIME`, `ODO`. The bottom shelf is **one row**: `SPEED` over the `AVG`/`MAX`/`TIMER` strip, then `BATT` and `TEMP` as fill bars on the fuel rail's own shape (label, bar, and the reading at the bar's right end — drawn on the unit's own scales and through its own colour ramps, `ui/screens/PowerScales.kt`, see below), then the fuel rail — its bar and litres with `INST`/`AVG`/`USED` and the level's `PCT` cell under it — stacked in a column on the left, with the round speed gauge (its `km/h` unit over the measurement source, and **no word over its figure**) beside them. The 52 dp heading, the four card headers, the card gaps and the page scroll are gone: together they were most of a screen spent on chrome. **The shelves are then priced in what they leave uncovered** (same day, same page: *"compact the UI more to make more of the map visible"*): a shelf's own air is `ShelfPadX` 10 dp over `ShelfPadY` 6 dp rather than the 12 dp a card spent, the strip figures are `StripFigure` 14 sp instead of the page's card-era 17, and the gauge is `GaugeBox` 96 dp instead of 132 - it shares a row now instead of owning one. It also says **no word**: `SPEED` over a 96 dp figure was a line taken out of the circle the number lives in, for a word the page has no use for - the dial *is* the speed (maintainer, same day: *"remove the word SPEED from the speed gauge"*), so `HudGauge` has no `label` parameter any more and `theRoundGaugeSurvivedTheRedesign` fails the build if the word or the parameter returns. The three rows of glass that used to stack under the gauge collapsed into the column beside it, and `SideRow`/`SideNum`/`SideFigure` went with them: `AVG`/`MAX`/`TIMER` are a `Strip`, like every other triple on the page, and the same guard test that pins the compaction (`theShelvesStayCompensatedForTheMapTheyCover`) fails the page if the row stacks up again or the vocabulary comes back. Nothing the cards drew was dropped — `LivePageReadoutsTest` still guards every one of the 22 `Snapshot` fields the page reads, and still holds the removed `UNIT` card's three readings out, naming where each of them went.

The run-state pill is the shared `HudStateChip`, and it is also the recorder's control (see *Trip log*): the state's tint **and** its mark, one ink for hairline, wash, mark and word — `Record` green and breathing while it records, the link marks and `Warn` through the link and data states, all six mapped from the trip runtime in `LiveTab` itself. The two words that say *nothing is recording* are the exception (2.0.7/179-180): their hairline and wash are the warning's red, and **`LOGGING IDLE` is red all the way through** — hairline, wash, mark and word — because a pill offering START in the link's own cyan reads as a readout about the radio rather than a control about the drive. `NOT RECORDING` keeps its dim word: it makes no claim about the link at all. The ribbon's `TIME` is the one figure whose clock is the phone's, not the unit's: the recorder opened the file at `tripStartMs`, so it runs on a 250 ms tick scoped to the ribbon and keeps counting between frames — and while the link is quiet, which is exactly when it is the only live number — where `DIST`/`AVG`/`ODO` follow the 1 Hz snapshot. `TIME` and its meta note share `H:MM:SS`, so the stopwatch visibly moves every second, and `ODO` is drawn to a tenth although the unit sends hundredths: a whole-kilometre figure sits still for most of a minute at road speed and reads as dead. The tick is keyed to the pager's viewport flag (`LocalEnterActive`), because every page stays composed in this pager and a ribbon nobody can see has nothing to keep current.

**STOP freezes the readings; START lets them go** (maintainer, 2026-11-20: *"when i stop the recording the live data stop being recorded but they still visible and then when i press start again the data reset"*). The display lane keeps hearing the unit after a drive is sealed — the map, the arrow and the `RE-CENTER` note go on following the car (2.0.7/179) — but the shelves stop following it: `LiveTab` holds the last frame of the drive that just ended (`shown` / `holding`), so every figure on both shelves stays visible and stays still, and START releases the hold so the new drive's first frame takes its place. A forgotten unit clears the hold with the rest of the runtime (a null `deviceKey` is a blank page, not a still of somebody else's ride), and the hold is a `remember` in the page: nothing about it is written to storage.

**The two power bars wear the unit's scales and its inks** (maintainer, 2026-11-20: *"the batt bar should go from red for low voltage, to yellow, to green for optimal voltage… the temp bar from blue for cold to yellow for operating temp to red for hot, basically simulating the behaviour of the display of the esp"* — and, asked whether the app should keep its own fixed scales, *"change the scale dynamically based on the scales in the ESP settings"*). So `ui/screens/PowerScales.kt` is the unit's sidebar in Kotlin, and `LiveTab` asks the unit for it **once per connection**: a `LaunchedEffect(state.deviceKey)` calls `api.config(timeoutMs = 10_000)` as soon as the shell has named the dashboard — 10 s rather than the link's 30, because that read sits in the same request mutex as the display lane's snapshots — and a forgotten unit (`deviceKey == null`) puts the defaults back, so a new bike never inherits the last one's bar. The coolant's bar is the unit's own: `TEMP_BAR_MIN`/`TEMP_BAR_MAX` are its ends, `TEMP_WARN_LOW`/`TEMP_WARN_YEL`/`TEMP_WARN_RED` its three fade points and `COLOR_TEMP_NORM`/`_WARN`/`_CRIT` its three inks, all off the same `config.get` mirror the settings page uses, clamped in `cfgValidate()`'s own order (`src/config.cpp`), with a `min >= max` answer refused outright instead of clamped into a one-degree bar. **The battery has nothing to ask** — its fill and its zones are compiled into the firmware, not NVS — so they are mirrored as constants: 10.5–14.5 V from `drawBatteryIcon()`'s `(v - 10.5) / 4.0` for the fill, red below 11.8 V and green from 13.1 V from the digit colouring in `src/ui.cpp`, with the ramp's yellow at the centre of that span (12.45 V) so red, yellow and green still land where the bike's own display puts them. The ramps are `rampColor3()`: flat outside the two end stops, and between them a **channel-by-channel** blend — `blendColorLinear()`'s arithmetic, deliberately not Compose's `lerp`, which is a perceptual OKLab mix and walks blue→yellow through mint, an ink the dash never puts down (`PowerScalesTest` pins both the stops and the blend). The figure now follows the bar's colour, so the figures' old `> 15.0 V` and `> 105 °C` thresholds are gone and the ramp owns the verdict — one ink for bar and reading, the way the unit paints its battery digits beside its icon. Each reading sits right-aligned in a fixed 56 dp `BarFigureBox`, which is what makes the BATT, TEMP and FUEL bars end at the same x. Until the answer lands the bars draw the firmware's compiled defaults (10–110 °C, 20/45/90 °C) over the app's own palette, and that fallback is the one place the app leads the unit: its cold stop is `HudColors.Blue`, because blue is the word the owner used for cold, where the firmware defaults to green. `PowerScalesTest` checks the numbers as numbers (the clamp order, the flat ends, the exact blends, the fallbacks) and `theScalesComeFromTheUnitAndFallBackToItsDefaults` pins both ends of the wire — the keys read, the fetch kept, the battery constants un-drifted. Bench proof of the whole path, on the unit actually on the table, which was found running a **0–110 °C** bar with fade points at **33/35/90 °C** and a cyan `#00fffb` cold stop: at 86 °C the app's TEMP bar filled 78 % of the rail — the 0–110 scale, not the app's own 10–110 — and its ink was `#FF1400`, blue channel exactly 0. That blue channel is the tell: the app's own hot stop is `HudColors.Red` `#FF1744`, and no blend of it can come out blue-free, so the red it painted is the unit's `#ff0000`.

The map is `ui/map/LiveRouteMap.kt` — the same osmdroid view the drive pages use, with the same follow camera and the same recorded-route vocabulary (amber `PAUSE` dots, a red `END`). It is mounted at the first *position*, not the first recorded one: since 2.0.7/179 the shell keeps a display-only frame lane open whenever a dashboard is linked and the app is on screen — widened for this page, so it runs before a drive was ever started — and the map, the HUD and the traces all follow the unit's 1 Hz stream with no file on disk. Before the first fix the page holds the whole slot with a dark placeholder instead of a basemap (`Waiting for the dashboard…` with no frame at all, `WAITING FOR GNSS FIX` when the unit is talking and the receiver has not settled): 0,0 is a place in the Gulf of Guinea, not "where the car is". What is under the glass is the **ground the owner chose** on App Settings (see *The map ground the app draws on*) — since 2.1.1/198 no map file names a basemap any more — and the cockpit wash that used to be two static full-screen rects painted by Compose over the whole slot now lives inside the map view as a ground overlay (`ui/map/MapChrome.kt`), so it dims the tiles and **not** the drive's own line, dots and arrow, and takes its strength from the style instead of one pair of numbers asked to suit pale streets and aerial imagery at once. The tile provider's credit is a `MapCredit` chip at the map's bottom-left, lifted by the same inset as the `RE-CENTER` note. It pans and zooms; a drag takes the camera and stops the follow, and a tap gives the car back. The `RE-CENTER` note is drawn by the map, because a Compose pill over an osmdroid view would receive nothing, and the page hands the map the bottom shelf's measured height (`recenterBottom`) so the note clears the glass at any font scale.

**The rail over the map** (same day, with the compaction: *"+ and - buttons on the right side to zoom the map"*, and then *"add a button to show and hide the HUD"*) is the page's third piece of glass and the only control column on it: `HudRail` in `ui/screens/LiveHud.kt` is a glass pill on the right, carrying four ledger marks top to bottom since 2.1.1/199 - `action.hud-visibility`, `action.step-up`, `action.step-down`, `action.map-ground` (the fourth changes the basemap; see **"The map ground the app draws on"**). The two steppers zoom the map: zooming one level *is* a stepper press, so drawing a second pair of plus and minus shapes would be the second meaning the ledger exists to catch, and a typed `+` or `-` is not a glyph this app allows at all (`TypedPseudoGlyphTest`). Their presses are handed down as two counters and the map acts on the **difference** since its last pass, so the frame-rate recompositions the gliding figures cause ask for no zoom at all; the rail is only drawn when there is a map to zoom, and it grows by one row and re-centres itself on the page rather than shifting the marks an owner has learned.

**The eye puts the readings off the map.** Its press hides **both shelves** and leaves the map, the `RE-CENTER` note and the rail itself (`hudVisible` in `LiveTab.kt`, one `remember`): the top shelf, the bottom shelf, and every refusal they were making stop existing on the same recomposition. The choice is deliberately **not remembered** - the readings are the page's reason, so a clean map is something an owner asks for on a particular drive, not a preference the app wakes up in; nothing is written to storage, and the trip keeps recording behind hidden glass, because hiding the numbers hides the numbers, not the recorder. Two things follow from hiding rather than removing. The refusal list is rebuilt from `hudVisible`, because a shelf that is not on the page must not go on refusing a DOWN with the rectangle it had the last time it was measured - `remember(topShelf, bottomShelf, hudRail, mapOrigin, hudVisible)`. And the `RE-CENTER` inset falls back to the map's own default, since there is no shelf left to clear. The eye is **one mark for one act in two voices**, cyan while the glass is up and `TextDim` while it is away, with the sentence on the node naming the press (`hide the telemetry HUD` / `show the telemetry HUD`) - the same idiom as the pill's tint saying what the recorder is doing. A slashed twin of the mark was *not* drawn, and `HudIcons.Eye` says why: an eye with a strike through it is a line crossing a line with a dot behind it, which at 22 dp is a smudge and not a "hidden". So the lens is one stroked path and the pupil a filled disc, and what keeps them legible is measured on the path data (`the eye keeps its pupil clear of its lens and stays an eye`): a 2.0-unit floor of daylight between the drawn lid and the pupil at the lens's crown, which is what forced the lens open to 18 × 11.6 units - rounder than an eye by taste, because at the shallow almond the drawing hand would rather cut (18 × 9) the pupil left over is 1.55 units of radius, and a pupil that size is a hair on the bench phone.

**A step travels; it does not jump** (maintainer, same day: *"make the zoom smooth"*, then *"add an easy ease effect to the zoom animation"*). The holder ramps the level across `ZOOM_RAMP_MS` (260 ms), one `postOnAnimation` frame at a time, and the shape of the travel is `easeEase` - **ease-in-out**, a cubic in two mirror halves: the level leaves the value it is on gently, crosses the middle of the step at its fastest and is caught at the value it was asked for. The first pass was one-sided (ease-out): it launched at full speed on the frame the button went down and only braked at the end, which reads as a shove rather than as a lens being pushed. A camera is not the figures either - the telemetry glide stays linear on purpose (see `ui/components/HudFlow.kt`) because a wall of twelve numbers easing in step reads as one pulse with dead air after it, while a single object the owner just pushed has a wind-up. It is the holder's own animation and not osmdroid's, for two reasons: `MapController.zoomToFixing` returns `false` and does **nothing** while its animator is already running (verified against the 6.1.20 source, 2026-11-19), so the library's animated `zoomTo` would silently drop the second and third press of a run; and it would be a second authority over a camera this file keeps one of. A press during a travel **re-aims** it, and re-aims from the level the travel is *heading to* - never from wherever the view happens to stand mid-frame - so three fast presses are worth three levels and no press is lost. A step never takes the camera: asking for more detail is not the same claim as taking the map. The drive's one zoom at its first fix outranks a travel and cancels it, and a parked page animates nothing (`stopTicker` cancels the ramp and keeps the level a half-finished travel reached).

**The level it travels to is an owner's level, and the view is handed a different number** (2.1.1/198, maintainer: *"la modalità di zoom deve restare fissa nella center screen con fix continuo… un tile dimensionato al massimo per evitare sgranamenti in zoom continuativo"*, proposing `movementMode = POSITION`, `setZoomWithCenter(true)` and `setTileSizeMultiplier(2.0)`). None of those three exist in osmdroid 6.1.20 — nor in its current `master` — and the fourth would make the blur worse; the centre-locked zoom the owner described is already what `setZoomLevel(double)` does, so what was actually wrong was the **tile generation** a fractional level fetches. `FOLLOW_ZOOM` stays the readable `15.0` and reaches the view as `MapZoom.toView(FOLLOW_ZOOM)`; the rail and the ramp work wholly in the view's numbers, where a step is still one level of ground. *The map ground the app draws on* has the whole finding, the half-size world tile and the tests that pin it.

The one piece of engineering this layout needs is the **touch door**, and it is the finding the recording thumbnail taught in 2.0.7: a Compose control painted over an osmdroid `AndroidView` receives nothing at all — the platform view owns the slot's touches at the ViewGroup level, and an interop filter never sees a consumed DOWN (bench, 2026-11-15). So the shelves measure their own rectangles (`boundsInRoot`), the page converts them into the map's local pixels and hands them over as `touchRefusals` - the rail's bounds join that list, and a shelf the eye has put away leaves it, because its state keeps the last rectangle it was measured at and the map would otherwise go on declining a DOWN over ground nothing covers - and the map refuses exactly one event: an `ACTION_DOWN` that lands inside one. MOVE and UP are never re-checked, so a pan that started on the open map keeps the whole stream across a shelf's edge, and a second pointer is not refused either. That refusal is what lets the pill be pressed and a swipe that starts anywhere on a shelf page the tabs — both proven on the bench phone. It is consulted after the show-only refusal (`interactive = false`, the Trips thumbnail), which stays the first door.

Between those frames the page **flows** rather than steps. The unit pushes one snapshot a second, and the page used to format each figure the moment it landed, so a wall of numbers teleported once a second - it read as frozen-then-broken even when every jump was honest. The continuous figures now travel across one sample period through `ui/components/HudFlow.kt`: `flow(target)` glides over `FLOW_MS` - the telemetry period itself, one shared token so the figures and the map cannot disagree about how long the app's own second is - **linearly, exactly one period, never past either sample**: what is displayed is always a value the unit actually had, at most a second late. Easing was rejected on purpose, and so was a hand-rolled 30 Hz stepper (measured A/B on the bench phone: identical jank, within noise): an eased glide settles early and then rests, and a wall of figures doing that in unison reads as a pulse with dead air, which is the complaint this answers. Two rules keep it affordable, and both are guard-tested: **the glide lives in the leaf that paints the number** (`FlowBar`, `FlowFigureText`, `Figure`'s `num =` path — every cell of `PowerCell`, `FuelRail` and the speed strip — and the Trips row's `TripFlowLine`) and never in a shelf's body - a body that recomposes at frame rate redraws its trace, its strip and the map beneath it for one caption's motion, and that measured as the page's entire frame budget, which is why the shelf captions (`meta =`) stay raw steps; and **discrete readings stay steps too** (satellites, fix, sender state, the clock, peaks and records - a count gliding through 9.4 is not smoothness, it is fiction). One gate covers everything: `flowSpec()` animates only while its page is in view (`LocalEnterActive`) and snaps off screen - the pager keeps its neighbours composed, and a build without the gate rendered the idle App Settings page at 60 fps. The map's dot and camera glide their own way, in the ticker: the segment from the dot's actual position to the newest fix is lerped across the measured fix interval (clamped 250-3000 ms), so a late glide never teleports, and a frame whose picture moved less than a whole pixel is not drawn at all. The newest position wears an **arrow** rather than a dot since App 2.0.7/177 (`ui/map/LiveHeading.kt`, `MapMarkers.heading` in `ui/map/RouteMap.kt`): its head points the way the drive is going, and that direction is read out of the very same positions the recorder holds — the bearing from the newest fix back to the newest one at least **6 m** behind it, so a parked receiver's jitter never clears the baseline and never steers. A drive that has not covered 6 m keeps the last heading it honestly had, and a new drive gets north back rather than the last drive's heading. The head turns through the segment the dot travels (`shortestArcDeg`, so a 350° → 10° turn goes the short way round, on the frames the glide draws anyway), while the word `LIVE` beside it stays upright: these maps are north-up, and a rotated label is only harder to read.

### The garage: a card is a vehicle and the unit that belongs to it

`vehicles/Vehicle.kt` is one record with two halves on purpose. The user's words - `name`, `type`, `customType`, `plate`, `maker`, `model`, `year` (a `String`: "c. 1998" and "1998/99" are answers a number field would throw away), `notes`, `photoFile` - are never written by a connect. The app's evidence about a physical unit - `mac`, `bleAddress`, `lastConnectedAtMs`, `firmwareVersion` - is never typed. Keeping them in one record is what lets a card mean *this dashboard* instead of *whatever answered at this address*.

- `id` is app-generated and stable across renames (`v1`, `v2`, ...: the next free name, `VehicleStore.nextIdName`). Trip files tag themselves with it, so renaming a vehicle does not rewrite recorded history.
- `type` is the stable JSON category chosen from the editor's `TYPE` dropdown: `CAR`, `MOTORCYCLE`, `SCOOTER`, `VAN`, `TRUCK`, `BUS`, `CAMPER`, `BICYCLE`, `E_BIKE`, `BOAT`, `TRACTOR`, or `OTHER`. The menu is the shared `HudSelectMenu` (`ui/components/HudSelectMenu.kt`), the same field-shaped control, opaque sheet and flat rows used by the firmware release picker; three choices remain in view, and the rest are reachable by scrolling. Its enum `name` is what `vehicles.json` stores; `label` is what the HUD draws, so `E_BIKE` reads as `E-BIKE`. `customType` carries the user's own vehicle type only while `type` is `OTHER`; the editor shows that free-text box conditionally, `vehicleTypeLabel` uses it for the header and card (uppercased to match the surrounding HUD text), and `mergeTypedFields` clears it whenever the saved selection returns to a preset. A `type` this build does not know still falls back to `OTHER`, and a record written before `customType` existed reads with the field empty.
- `photoFile` is a bare file name (`v1.jpg`) inside the garage's `vehicles/` directory, never an absolute path: the folder can change (a storage grant arriving, a restore, an app moved to adopted storage), and a persisted path would become a dead link. A missing JPEG reads as "no photo", and the record stays valid.
- `bleAddress` is stored **exactly as Android reports it**, and is never derived from the eFuse MAC. The ESP32's Bluetooth address is not its base MAC, so deriving one invents an address that may belong to a different device. It is the phone's way back to a link, not an identity; `mac` stays the identity (see below).
- The old `ips` list is gone. Records written before the change still decode (an unknown key is ignored, so an existing garage survives the upgrade), and the list is simply dropped the next time the record is written. One BLE address per card.
- Storage is one JSON document the owner can open: `Documents/Dashboard++/vehicles.json`, every card plus the card-id counter and the selected card, written whole through a `.tmp` and a rename (`vehicles/GarageFile.kt`). It used to be the `vehicle_store` preferences DataStore with one row per card. A file the app cannot parse is never written over. Sorting, the next-name rule and the per-record codec stay pure functions in `VehicleStore`'s companion so they can be argued about in tests (`VehicleCodecTest` — including the `ble` round-trip and a record that still carries `ips` — `VehicleOrderTest`, `VehicleMatchTest`, `GarageFileTest`).

### Identity: which dashboard belongs to which card

The ESP reports its **base eFuse MAC** as `perf.mac` over the Bluetooth RPC (uppercase, colon-separated, six pairs) - an identity that survives radio and link changes, unlike whatever address the phone happens to hold. The app reads it once per link-up, and `vehicles/VehicleMatch` is the only place that text is ever interpreted:

- A unit whose reported MAC equals a card's `mac` is that card, whatever BLE address it advertises at.
- A card with no `mac` is matched by its stored BLE address instead — the narrower rule that keeps a unit whose firmware predates `perf.mac` usable.
- A card made by pairing alone is **upgraded** to the MAC on the first link that reports one: the first half of the record is untouched, only the evidence gets stronger.
- A unit that answers with a MAC another card already owns is refused and reported (`notice` on the vehicle page) rather than silently adopted; an advertising unit that no card claims is offered as *adopt this unit* instead of being ignored.
- `mac` is `null` or a canonical `XX:XX:XX:XX:XX:XX`. Anything else (an empty string, half a value, `"garbage"`) counts as unbound: `VehicleMatch` rejects it, the next connect clears it, and the store round-trips it verbatim, because remembering is not the store's judgement. The shape check lives in front of the typed value: `VehicleMatch.normalizeMac(typed) != null`.
- The recorder's device key comes from `vehicles/UnitIdentity.key(mac, bleAddress)`: MAC when the unit gave one, BLE address when it did not, `unknown` when neither is known. It is deliberately not a name — names are typed, and typed things collide.

### Connection: one page, one ladder, and a reason line

`ConnectionCore` (`viewmodel/ConnectionCore.kt`) is the whole decision — pure, no Android, so every branch of it is a JVM test. `ConnectionViewModel` drives the real GATT link (`ble/BleLink`, `ble/BleRuntime`), which is **process-wide**: a GATT connection belongs to the phone, not to a page, so swiping away from the settings tab does not drop a pairing the user spent a minute setting up.

`ConnectionUiState` (`viewmodel/UiState.kt`): `Idle(reason?)`, `Connecting(mode, stage, vehicleId?)` where the mode is `SILENT` (a launch-time redial), `PROBE` (a card's fast retry), `SEARCH` (a card press that may sweep) or `DISCOVER` (the ADD VEHICLE card's own search), `Connected(address, name, version, mac?, vehicleId, mtu)`, `Failed(reason, mode?)`. The reason line is what used to be three screens (`NoWifi`, `ManualEntryNeeded`, `ConnectionLost`) and is now a sentence under the card that was being reached for, with the rest of the app still on screen. A `DISCOVER` attempt is drawn on the ADD VEHICLE card and never on a vehicle card: pressing its SEARCH button only sweeps the radio (`ConnectionViewModel.rescan` publishes `addSearch`, not `uiState`), so a connected card goes on saying `CONNECTED` while the phone listens.

- **Pairing.** `ADD VEHICLE` scans (filtered by the firmware's service UUID, so the list is dashboards and not the neighbours' headphones), lists each `DPP-####` unit with its signal in dBm, and the tap calls `createBond()`. LE Secure Connections then needs a six-digit passkey entered on the phone — the app does not draw its own key pad, it lets Android's pairing dialog ask — and once that matches, the link comes up encrypted, subscribes to telemetry and RPC, negotiates a 517-byte MTU, reads `perf` for the name/MAC/version, and `NAME IT` opens the editor with that evidence already filled in. Nothing about the unit is typed by hand on this path. The SEARCH button itself is a **pure radio sweep**: it locks nothing and changes no card, its progress and failure are drawn under that button, and only tapping a listed row starts a reach (`pairWith`), which is what may dial or bond.
- **Where the six digits come from: the dashboard's own screen.** The unit is the display
  side of this exchange (`ESP_IO_CAP_OUT`), so the number the whole encrypted link rests on
  has to be readable from where a person actually is. While the pairing window is open the
  LCD shows:

  ```text
  PAIRING
         ┌──────────────┐
         │ 4 2 8 5 6 1  │   ← the passkey, big 7-segment digits
         └──────────────┘
      TYPE THIS CODE ON YOUR PHONE
     IN THE APP: VEHICLES - ADD VEHICLE
       THIS DASHBOARD: DPP-B594
  ```

  The name line is there because two units in range is the normal case at a workshop: the
  name on the glass is the name in the phone's scan list, so the two can be matched by eye.
  The panel is drawn by the display loop from `btPairingActive()` / `btPairingPasskey()`
  (`src/gfx.cpp`, `showPairingScreen`) and never from the BLE security callback, because
  that callback runs on the BLE task and the panel belongs to the display task. It repaints
  when the stack hands out a new code and steps out of the way — with a full redraw — when
  the pairing lands or the window closes. The number is deliberately **not** readable over
  the link: there is no RPC that returns it, and handing it to the side that is supposed to
  be typing it over an unencrypted connection would make the pairing pointless.
  On the bench the same information is on COM7 at 115200 (`BT: advertising as DPP-1234`,
  `BT: pairing mode: passkey NNNNNN`, and the pairing outcome), which is where to look if a
  pairing is refused; no cable is needed to pair a unit any more.
- **Reconnecting.** `CONNECT` on a card dials the stored BLE address with no scan. A dropped link retries on `viewmodel/ReconnectLadder.kt` — 2 s, 5 s, 15 s, then a `Failed` reason — and any user action restarts it. A ladder that gave up is no longer the end of the story: while the vehicle page is open the app restarts it quietly on a slow tick, once after **60 s** and then every **5 min**, and returning to the foreground after a give-up dials immediately rather than waiting for the next tick (`ReconnectLadder.rearmDelayMs` / `rearmWanted`, fed by the `ON_START`/`ON_STOP` pair in `ui/screens/DashboardRoot.kt`). That restart is the only automatic thing the app does with a radio, and it is bounded three ways — never in the background, never while a link is up or being built (which is also why a quiet dial can never interrupt a BLE firmware install), and never as a scan: the tick dials the stored pairing and nothing else. There is no `ConnectivityManager` in this code and that is the point: the phone's Wi-Fi state says nothing about a GATT link, so "check your Wi-Fi" was a sentence about a network the transport never used.
- **Radio and permissions.** Bluetooth off or permission denied is one line plus the system-settings handoff, never a dialog storm. `BLUETOOTH_SCAN` carries `neverForLocation` for Android 12+, and `ACCESS_FINE_LOCATION` is capped at `maxSdkVersion="30"`, because on Android 11 and below a BLE scan counts as a location scan. `INTERNET` stays for the trip map's tiles — whichever ground the owner picked on App Settings (see *The map ground the app draws on*); all of them keyless, so no credential ever rides with a tile request; the Wi-Fi and network-state permissions the discovery sweep used are gone, and `AppXmlWiringTest` asserts the block both ways so a leftover permission cannot survive its own deletion.
- **Forgetting.** `FORGET` on a card (shortened from `FORGET THIS UNIT` on 2026-11-08 so `CONNECT`, `EDIT` and it fit one line) clears the app's binding and says out loud that Android may still hold the bond, and offers the system Bluetooth settings. There is no hidden un-bonding API in this app.
- **Everywhere else there is no connect furniture.** The covers on the other pages offer exactly one button - `OPEN VEHICLE PAGE` - and carry no connect vocabulary and no address in either transport's spelling. App Settings cannot run a connection. That is enforced by the guard test `ConnectActionsOnOnePageTest`, whose allowlist is now the single file `VehicleScreen.kt`, and which strips comments first because half of that redesign is written down in doc comments naming the controls it removed.

### Pairing a phone to a unit: what you actually do

The mechanical version is above (*Connection: one page, one ladder, and a reason line*);
this is the sequence a person follows, and what to do when it does not work.

1. **Power the unit up.** It advertises as `DPP-<last 4 of its own MAC>` — the name is on
   the unit's own boot log (`BT: advertising as DPP-B594`), and once a pairing attempt has
   started it is on the panel too.
2. **In the app: the VEHICLES slot** (the middle of the bar, and the page the app opens on)
   → **ADD VEHICLE** → **SEARCH FOR DASHBOARD++** (the same button reads **SEARCH AGAIN** once a
   sweep has run). The sweep lists only units carrying the Dashboard++ service UUID, with
   signal strength; a unit missing from the list is not advertising (see below).
3. **Pick it.** The app asks Android to bond (`createBond()` in `ble/BleLink.kt`, and it watches
   `ACTION_BOND_STATE_CHANGED`). The dashboard starts a fresh 6-digit number, fills the whole
   screen with it, and says where to type it. The same line appears on COM7 at 115200
   (`BT: pairing mode: passkey NNNNNN`) for anyone on a cable.
4. **Type the number into Android's pairing dialog.** No dialog appears until the stack
   asks for one, so a dialog-free app screen does not mean the unit is fine.
5. **The panel goes back to the dashboard** when the pairing completes or the window closes.
   The unit's log says `BT: auth ok` / `BT: auth FAILED (reason N)` / `BT: connected`.
   Name the card in the editor (**NAME IT**) and the identity is remembered.

**Handing a unit from one phone to the next.** When a link drops the unit does not offer
pairing again on the spot: it goes silent for **10 s** (`BT_PAIR_DELAY_MS` in `src/bt.cpp`)
and then logs `BT: pairing mode on, 10000 ms after the link dropped`. The pause is there
because the peer that just fell off usually redials within a second and takes the single peer
slot, and because a phone that walked away from a pairing attempt used to keep the link open
indefinitely - which left the unit unreachable by anyone else until it was reflashed.
Android still *lists* the unit for a moment during that window (its scanner answers from the
cache), but a connect attempt will not land until the unit advertises again. On the app side a
search that ends in failure now drops the link it made along the way, so the hand-over
finishes with the old phone gone and the unit advertising 10 s later.

**When it does not work:**

| What you see | What it means | What to do |
|---|---|---|
| Nothing in the scan list | The unit is not advertising: already connected to a phone (it closes advertising once a link is up), in the 10 s quiet window after a link dropped, on a firmware with no GATT server (1.4.x and older), or out of range | Move closer; check the unit's boot log for `BT: advertising as …`; if another phone holds the link, disconnect there first and wait for `BT: pairing mode on` |
| A unit appears but tapping it changes nothing | Usually Android's pairing dialog is behind the app, or the attempt was refused and closed | Pull the dialog up; retry from the card. The unit's log names the reason |
| No number on the panel | The pairing never started (the panel follows `btPairingActive()`, and it cannot be started from the radio), or the panel code is older than this build | Look at COM7 for `BT: pairing mode: passkey …`; if it is not there, the attempt never reached the unit |
| The code is refused | The attempt window has closed (the stack's 30 s, and the unit's own 60 s backstop), or the typed number belongs to a different unit | Type the number the panel is showing **now** — a new attempt mints a new one; then retry from the card |
| Two `DPP-####` in range | Two units advertising | The panel names the unit it is showing, and the scan list shows names plus signal strength |
| Paired, but the card still says not connected | The bond exists and the GATT link was never made, or it dropped | `CONNECT` on the card dials the stored address; failures retry on the 2 s / 5 s / 15 s ladder and say which step failed. After the ladder gives up the app keeps dialing that pairing quietly while the vehicle page is open (once at 60 s, then every 5 min), so a unit that was merely booting relinks on its own — `CONNECT` is still the instant path. Android may hold a bond to a unit that has since been reflashed — *forget* it in the system Bluetooth settings |
| The unit is bonded and you reflashed it | The bond is per unit; reflashing does not erase it, and a stale bond breaks pairing | `FORGET` in the app plus the system Bluetooth settings, then pair again |

The passkey is the part that carries the security: the ESP is `ESP_IO_CAP_OUT` only, so it
displays and cannot type, and the code the panel shows is the same one the app's instructions
ask for. It is deliberately not readable over the link — an RPC returning it would hand the
proof to the side that is supposed to be typing it.

### Telemetry: the unit pushes, the app stopped asking

The V2 firmware streams a `snapshot` frame on its own characteristic at roughly 1 Hz, and neither the LIVE gauges nor the trip log asks for it. `trips/TelemetryFeed.kt` decides what a frame is worth: a frame whose `up_s` was already seen is a duplicate and does not become a sample, and a link that goes silent for 5 s while still reporting `Ready` gets one `snapshot` request rather than a return to polling. `TripLogService` rides that stream, which retires the one-lane request arbitration that service used to carry when its polling shared a socket with whatever page was open — the app-side twin of the fix the unit's own page needed
for the same reason (see *V1.4.2 — live readings that never skip a second* in the Changelog).

Around that stream, the link carries three more things: the app pushes the phone's clock at link-up and every six hours (`time.set`; a unit with no GNSS fix keeps a correct clock this way); the performance monitor reads `perf` / `health` and runs the page's live 1 s tick **only while that section is open on screen**; and **weather is phone-fetched**: the app gets the forecast and place names, then pushes them with the `weather.set` RPC method. A current-build unit has no Wi-Fi or weather-fetch task; before the first valid push its widget draws `Weather Offline (waiting for phone...)`, after a valid push it shows the received values, and the app sends `valid=false` when that feed becomes stale. The weather data is RAM on the unit, so a reboot does not preserve a forecast from an earlier firmware.

### Dashboard settings: the generated schema, drawn natively

Slot 3 draws the unit's configuration in Compose from the app's bundled generated schema, instead of loading a web page in a WebView. The current firmware has no settings page of its own; the schema supplies the labels, groups, cards and controls.

- **The schema is generated, not retyped.** `scripts/gen_config_schema.py` reads the 182 rows of `CFG_TABLE` in `src/config.cpp` (through `scripts/cfg_table.py`, so every generator parses the table the same way) plus the labels, groups, cards, help text and icon names from `scripts/config_schema_presentation.json`, and writes `android/app/src/main/assets/config_schema.json`: control types, bounds, units, formats, `reboot_required`, the advanced gate, the action widgets, and the `hidden` list of keys that exist in the table but must not be drawn — one today, `FUEL_ADC_VREF`, which the firmware still applies and every backup still carries but no phone is allowed to move (issue #55, and `APP_HIDDEN_KEYS` in the generator, which is kept apart from the dead-key list because a live parameter hidden from the app and a parameter V2 has no feature for are two different things to a future reader). The 14 dead V2 keys the list used to name were deleted with the rest of the Wi-Fi settings rather than hidden. The generated asset carries `rows: 182`, `schemaVersion` and the `firmware` version it was generated against. Since 2026-11-15 the presentation tree can also name **screen elements** — an `"element_header"` item opens a block, and every row item under it is stamped `"element": {"id": …, "label": …}` in the asset. Only the UI Layout group uses it today (24 elements over its 84 UI items); the stamp is additive and optional, `schemaVersion` is unchanged, and an app build that predates it ignores the field and keeps drawing the flat cards. `--check` re-derives the file and reports any drift instead of writing it. That check is run by hand — nothing in Gradle calls the generator — so keeping the asset and the firmware together is a discipline on whoever touches `CFG_TABLE`, not a build gate. Group badges come from `scripts/icons_to_drawables.py`, which reads the same presentation file and converts its `iconSVG` paths into `VectorDrawable`s — `res/drawable/ic_grp_*.xml` for the four groups and the leftover `more` bucket (five files), plus `ic_perf.xml`, the WebUI's own `activity` glyph on the Performance Monitor header; the schema carries only the icon *name*, so there is one source for each picture and one for each path. Until 2026-11-02 both generators read their presentation data out of `src/webui.html`; when the page was deleted that data moved to the JSON file rather than being rewritten by hand.
- **An accordion, not a tab strip.** Four groups under the schema's titles — System & General, Display, Sensors Tuning and UI Layout — each with the badge the page draws above its heading, one group open at a time, and no advanced filter: the tab draws all 158 schema items (181 rendered keys when pair/extra keys are counted separately), with the 16 items the schema marks `advanced` included — the maintainer had the header's Advanced Mode switch removed on 2026-11-08, so `ADV_MODE` is still read with the rest of the table and still restored by a config backup, but nothing in the app gates on it any more. The old app had six group pills plus a separate tools page; standing on the System tab and typing "gps" found nothing, on a page that could not say the rows were one tap away.
- **Search is word-prefix, not substring** (`GPS` finds `GPS Module`, `exc` finds `EXC_RES_OHM`, `cu` does not find "fuel"), and typing a query opens the groups it finds and **hides** the groups it does not, with each group header naming how many other groups have hits. A row is searchable by its label, its key (and the second key of an `x`/`y` pair) and its unit — not by its help sentence, and not by its current value, because those are not what a person sees on the row they are looking for. A card whose title matches keeps all of its rows (typing "noise" asks for the noise bench, not one row of it), and a search can never walk through the advanced gate: the gate is a statement about the row, not about how hard someone looked.
- **Cards flow.** One column below 600 dp, two from 600, three from 900 — the app's breakpoints, 900 being where a tablet's landscape width lands. Cards fill their row in schema order, and a card that carries an action widget (the noise bench, the odometer setter, the firmware panel) takes a row to itself rather than being squeezed into a third of a tablet.
- **The UI Layout group draws its elements, not its cards** (since 2026-11-15, `ui/screens/settings/LayoutElements.kt` + `LayoutElementControls.kt`). The generator stamps every UI Layout row with the `element` it belongs to, and this group is drawn as a **list of the 24 things on the unit's screen** instead of the card wall: one row per element — its name, a one-line summary of where it stands right now (`offset 0 / -13 · 2 digits`, `center 240 / 160`, `hidden`, a widget size like `96x48`), and the element's own **Visible switch** on the row itself, because hiding a readout is the most common visit and should cost one tap. Since 2026-12-08 (maintainer's order, three redraws in one day) **every row also carries a cyan pen glyph** (`HudIcons.Edit`, 18 dp in a 44 dp press box — now a clicky ballpoint pen: slim barrel, stepped clicker, pocket clip and a long cone to the point; the same mark the vehicle card's corner draws) — the sheet's door drawn where a finger looks for an edit — and that box is what makes the rows uniform: Viewport Center, the one element with no Visible switch, used to sit a switch's height short of its neighbours. Tapping the row (or its pen) opens that element's **sheet** — a modal panel on the app's own `hudGlass` modal vocabulary, not Material's sheet, which **slides up from the bottom of the window and slides back down the way it came on dismiss** (one `Animatable` fraction carries both the panel's translation and the scrim's alpha, so the dim leaves with the sheet; the curve is the sheet's own easy ease — `FastOutSlowInEasing` over 280 ms, in both directions; the X and the back button close it, and with motion off it appears and vanishes in one frame) — and holds every remaining row of the element in schema order: its toggles, digit counts, widget sizes and colour rows render with the same `SettingsRow` controls and the same `ConfigStore` debounce as everywhere else, and its `x`/`y` pair renders as a **position block**: one row per axis — a full-width slider over the screen, the axis's own bare figure in the page's value column, and the pair's reset. The slider is the aim and its window is the limit — for an offset it spans half the panel either way of centre, for `BIG_CENTER_X/Y` it spans the panel, always intersected with the firmware band so the track can never ask for a value the unit would clamp (window recomputed from the unit's live `DISPLAY_WIDTH`/`_HEIGHT`, fallback 480×320); the typed figure keeps the whole band the `+`/`-` steppers allowed until 2026-11-16 (±4096 for most offsets) because a thumb cannot aim at 468 px, and the store clamps a typed figure into the band and reports a clamp like any other typed number. A drag rewrites the figure as the thumb moves, so the number under the finger is the number the thumb is on. A drag commits one **rounded pixel on release**, never per frame. The reset sends `config.reset` for **both** axes — the unit keeps a position as two keys and resets one at a time, and a Y the phone quietly kept was a pair that only looked restored (fixed same day, `ConfigStoreTest.aPositionRowResetsBothAxesAtTheUnit`). Search reaches into the sheets: a query that names an element or any row inside it keeps the row (`Fuel LTRS — 4 rows match your search`) and hides the rest; an element with no rows left hides too. Rows the presentation never placed land in a trailing *Other rows* element, so the redesign cannot make a setting unreachable — `LayoutElementsTest` holds that against the real asset (every UI Layout key in exactly one element).
- **Range settings are one line, drawn in the page's own vocabulary** (`ui/components/HudSlider.kt`, since 2026-11-16). Every slider — a brightness band, a fade or transition, a widget size, and the UI Layout positions — is the same control: an 8 dp field-coloured rail with the page's hairline, the travelled run in flat cyan, the toggle's 14 dp knob in a 2 dp black ring — and nothing else. The control is only the rail: the readout chip it used to draw (the `HudSliderSpec.Readout` / `ValueGap` knobs and the `valueText` argument) is deleted, because the row draws the value itself, as the same bare editable figure every other row on the page draws, in the page's one value column (next bullet). The rail carries no end figures: that figure is the number the row exists to show, and every rail runs the full width the row leaves it, because a longer track is what makes a drag land on the value the driver wants (the store still clamps to the schema's window and the firmware band). It replaced Material's slider (a 48 dp layout box, a pill track and a 20 dp thumb) plus a `0 – 100` caption on a line of its own, which made a slider the tallest row on the page: on the bench phone a number row measures 56 dp, the new slider row 72, and the old shape added its caption's line on top of that. The number the thumb is setting is now on the row — the old shape had the label, the band's caption and nothing that said where the thumb was. That figure is a `HudInput`, not a display: one tap puts the caret in the number the thumb sits on and `Done` commits it, clamped into the row's own window, and a drag rewrites it as the thumb moves, so the reading under the finger is the reading the finger is setting; a key the unit has never reported shows `—` rather than the bottom of the window. Its width is the shared column's, so crossing 99 → 100 during a drag does not resize the rail. The 30 dp rail is the finger target (Material's 48 dp layout floor is lifted locally with `LocalMinimumInteractiveComponentSize`; drag, tap-anywhere, keyboard and TalkBack stay Material's), and the reset keeps its 48 dp box beside the figure: the rail gives up the glyph's ~34 dp, not the row its height. That last part also fixed a phone-only bug the Material slider had carried — its `fillMaxWidth` claimed the whole row before the reset was measured, leaving a zero-width 48 dp box that still set the row's height and could not be tapped.
- **Every value on the page is a bare figure, and they all share one column** (maintainer's order, 2026-11-16: *remove all the value boxes across the entire app and just keep the value and make it clickable and editable natively without the boxes*, then *make the value number bigger*, then *align all the value numbers in the center between the sliders and the reset button*). No settings row, form field, vehicle editor field, odometer setter or position axis draws a box around what can be typed, and nothing carries `+`/`-` buttons any more — the figure is the control. It is `HudInput` in `HudInputStyle.BARE`: no fill, no hairline, no shadow, and the only mark it ever paints is the 1 dp cyan rule under the text while it holds focus. `BARE` is now the style's **default**, so a box has to be asked for by name (`FIELD` stays as a named recipe, unused; the header's search box keeps `SEARCH`, and `KeyboardFocusTest` still fails any screen that builds its own `BasicTextField`). One tap puts the caret in, the keyboard opens beside the row, `Done` commits, Back lets go (see *Text fields*). The figures are drawn at the page's value band, `HudeBareValue` (17 px / W500 / 22 px leading, `ui/theme/Type.kt`) — big enough for a thumb to aim at, and the reason the fuel table overrides back down to 13 px: twenty figures on one line is a table, not a value. And they all sit in the same place: `SettingsValueSlot` (92 dp, `ui/screens/settings/SettingsRow.kt`) is the page's **one** value column, every figure `TextAlign.Center` inside it, the column filling the gap between whatever the row leads with — a slider rail, a colour swatch, an axis name — and the reset glyph, so a brightness `31`, a PWM `12`, a rotation `1` and a drive strength `0` share one vertical line from the top of the page to the bottom. The switches join the same column the same day (maintainer's order, 2026-11-16): a `TOGGLE` row's `HudToggle` is drawn inside a `SettingsValueSlot` `Box` centred in it, so the 34 dp pill — and the 48 dp press target around it, which does not move — land on the figures' line: measured on the bench phone, the pill's ink centre is x=743.5 px against `0.2`/`31`/`700`/`432`/`2851` at 740–743.5. It used to draw at its own 48 dp at the trailing edge, which parked it about 22 dp right of the number beside it and made the page read as two columns, one for values and one for switches. Two controls are the honest exceptions and they are exceptions of space, not of style: a colour row shows **only its swatch** — since 2026-12-08 (maintainer's order: *remove the 4 colors near the picker and hide the color code near the setting name, keep it only inside the color picker*) the row's typed hex and its four preset chips are gone and the swatch is the door to the app's real colour picker (`ui/components/HudColorPicker.kt`: saturation/value field, hue strip, the hex typed and shown **inside the picker only**, DONE/CANCEL, committing through the same store path every row uses) — and the swatch is drawn centred in this same value column, the box the switch rides in, so the two sit on one vertical line (same day, *align the color picker with the toggle switch*); a position block's `x`/`y` figures share the slot and the centring inside the sheet that draws the pair, whose rows are wider than the page's cards. The per-row width ladders this replaced (`numberWidth()`'s 78/104/132 dp sized to each row's band, plus a second 58/74/90 dp ladder for slider readouts) made the page's numbers a ragged edge and put a slider row's number somewhere else again. Measured on the bench Mi 9 Lite through the accessibility tree: on the Display group's rows every figure's box is `left=617 right=851` — `Screen Rotation`'s `1` and `Display Width`'s `480` land on the same pixels — and a slider row's figure measures the same box as a number row's, because the rail is what gives up the width. Inside a UI Layout element's sheet, whose rows are wider, the figures agree with each other instead (`left=689 right=923` for width, height and every fade value). The widest thing the page can produce, `999999.9`, still fits the slot at 17 px. `HudStepButton` survives only where it was never a settings control: the photo-crop zoom.
- **An option row is a dropdown, not a wall of chips** (maintainer's order, 2026-11-16: *the dst rule, time zone and manual cpu frequency should be dropdown menus* — Speed Source came with them so no option row on the page is styled unlike its neighbours). The four rows whose schema carries an `options` list — `TZ_DST_RULE`, `TZ_OFFSET_HOURS` (27 zones), `SPEED_SOURCE_MODE`, `MANUAL_CPU_FREQ` — open the same `HudSelectMenu` the vehicle-type editor and the firmware card use (`ui/components/HudSelectMenu.kt`): a field-shaped trigger wearing the label of the value the unit holds, a chevron that turns rather than a character the font does not carry, and a popup of the app's own 44 dp rows on the HUD sheet — three visible, the current one scrolled into view on opening with its drawn check beside it. The chips this replaced drew every choice at once, which suited three short names and ruined the time-zone row: 27 options wrapped into a block some twenty lines tall, with labels like `(GMT+01:00) Paris, Berlin, Rome, Madrid, Lagos` breaking across three of them. Two things the unit's own data forced. The menu viewport is widened to `widthIn(min = 220.dp, max = 360.dp)` for these rows because the component's 280 dp default ellipsized exactly the part of a zone name that tells two of them apart (a `DropdownMenu` is clamped to the window, so a phone never gets a popup wider than its screen), and a trigger prints a stored value the option table does not offer — a number an older firmware wrote, or one set over RPC — instead of naming a nearby option the unit never reported. A pick commits through the row's ordinary edit path (`onEdit(value, null)`), so the debounce, the clamp and the status note behave exactly as they do for a typed figure, and Back closes the menu without touching the value. In the stacked (phone) shape the menu is weighted the way a slider is, because an unweighted `fillMaxWidth` would starve the row's reset glyph to a zero-width 48 dp box — the bug the Material slider carried. `SettingsOptionMenuTest` pins the dispatch, the weighting and the trigger's fallback. The two DST labels also stopped printing the literal text `u2014`: an escape in `scripts/config_schema_presentation.json` had lost its backslash, which the chip wall hid inside a wrapped option and a dropdown trigger puts on its first line (`gen_config_schema.py --check` green with the regenerated asset).
- **A string takes its setting's whole line** (maintainer's order, 2026-11-16: *fix the custom signatures card it's looking like shit*, then the same shape for the two rows that had the identical defect). Text rows were drawing their strings like any other value: a 230 dp, end-aligned bare figure at the end of the label's line. On the bench phone that leaves a row's label about 60 dp, so **Custom Signatures** (`SPLASH_SIGNATURE` 48 B, `REBOOT_SIGNATURE` 48 B, `DASHBOARD_SIGNATURE` 96 B) showed roughly a third of a 45-character `<<<<<<    Dashboard++ by @ale.finot    >>>>>>` and squeezed the setting's own name into a three-word sliver (`Main / Dashboard / Watermark`), and the two **Acceleration Timer** badge lines wrapped `Badge Line 1 (e.g., '0-50')` over five lines beside a wide empty field — all measured on the bench Mi 9 Lite. `RowControl.TEXT` is therefore in `NeedsItsOwnLine` with the slider, the dropdown, the X/Y pair and the fuel table: the label gets the line above, the field the whole line below, `fillMaxWidth` weighted so the row's reset glyph keeps its 48 dp box (an unweighted fill is the zero-width-box bug again), `widthIn(max = 420.dp)` in the wide shape, and `TextAlign.Start` because a string's first words are what says what it is. An empty one says `empty — tap to type`: a bare field with nothing in it is an invisible target. Only the **band** still depends on width — `LongTextChars` (32) separates the three signature rows, drawn at the page's small 13 px so the stored value fits the card in one read, from the two 16-byte badge lines, which keep the value band's 17 px. The threshold is the **firmware's** field size, not the length of the current value, so a row cannot change size under the finger as it is typed into. `SettingsTextRowTest` pins the shape in the source and reads the generated asset to hold the band rule to exactly those rows.
- **Writes go to the unit as you type, and the unit decides what that cost.** An edit is sent after a 600 ms debounce (the former unit web page autosaved on a 2 s timer; the app is quicker because the flush glyph is sitting in its bar), and `config.set` applies the value live **and** writes it to flash in the same call. When the flash write fails the unit says so — `nvsErrors` — and the row is marked *in RAM only*: it is on the dashboard until it reboots, and the row says that rather than pretending otherwise. The flush is therefore not a commit button; it is a flush — write everything still waiting out its debounce, right now — and its note counts rows written and rows that never reached the unit separately, because a row the unit refused has already reverted and there is nothing to resend. `pending` is measured in rows, not in edits, so a slider dragged through ten values is one thing to save.
- **The header is three lines: the page's name, the five action glyphs with one word under each, and its search box.** The title reads **Dashboard++ Settings** (it was `Dashboard++ Setup` until 2026-11-13), and the action line sits above the box: the maintainer moved it there on 2026-11-13 so the top bar carries the actions and the search box follows where the next tap lands. Everything else that used to sit above the first card came out on 2026-11-11 at the maintainer's request — the identity pill (`unit V2.0.4 · schema V2.0.4`, which had itself already swallowed the separate link line, `linked to Motosbu · MTU 517` / `no Bluetooth link` / `pairing — confirm the code shown on the dashboard` / `link failed: …`), the read's own line (`read 182 keys (178 table rows) in 6 chunks`), and the count line (`4 groups · 156 settings · tap a group to open it`, which became `N settings and M cards match "gps"` while typing). The standing `SYNC` button went the same way: every read it was ever pressed for already happens on its own — the read follows the link into `Ready`, re-entering the tab past the store's 60 s TTL (`DEFAULT_SYNC_TTL_MS`) re-reads, and the actions that move unit-side numbers (factory reset, the ambient capture in `SettingsWidgets.kt`) force their own read — so a button labelled `SYNC` was a refresh wearing a commit button's name, the word the flush glyph's documentation spends a paragraph denying. It was not even free: `ConfigStore.applyFetch()` sets `pending = 0`, so a read landing between an edit and its 600 ms debounce dims the flush glyph while that write is still on its way. The header's one control is now drawn **only** for `SyncPhase.Failed`: an amber `RETRY` (`HudButtonStyle.WARNING`, amber because red on this page means FACTORY RESET) growing out of the right of the search row — nothing else re-runs a read the unit never answered while the link stays up, and since the status line came out it is the only thing on the page saying a read failed at all. On the bench Mi 9 Lite the first group's label moved from **y 684 to y 533** across this change — **151 px, 55 dp** of a 748 dp scroll viewport handed back to the settings. What the page no longer says anywhere else, said plainly because it is the price: which firmware it is talking to, which schema it expects, that the link is up, how many keys the read covered, that a read came back before the link dropped, or **why** a read failed — a `SyncPhase.Failed` now shows only as that amber `RETRY` growing out of the search row, with the header's red line printing the bare `config.get`; and while typing, what the search found is said by the groups that opened and the ones that vanished, not in words. `SettingsLayout.searchSummary` is kept and still tested, drawn by nothing, for a page that wants the sentence again. What still draws under the search row is only what happened since the last look — the flush and restart notes, a refused action, the reboot prompt, and keys the unit left out of the read (`missingKeys`) — and that block takes its 4 dp gap only when one of them is actually on screen. `PhoneViewportTest.theSetupHeaderSpendsItsChromeOnTheSettingsNotOnItself` pins the shape: no `HudBanner`, no `linkLine` / `syncLine` / count line, and title → action glyphs → search row in that order.
- **The five actions that belong to no row sit in one line in the page's sticky header, directly under the page's title and above the search box**, drawn as glyphs since 2026-11-11 rather than written as the word buttons (`SAVE 3` / `RESTART` / `BACKUP` / `RESTORE`, with a full-width `FACTORY RESET` as the last item of the scroll) they were before: one `Row`, five equal 48 dp slots sharing the search box's left edge, each holding a 22 dp glyph from `ui/components/HudIcons.kt` — an arrow onto a line (flush), the power mark, an arrow leaving an open box, the same box with the arrow pointing in, and a bin. Under each of the five is **one word** — `SAVE` / `RESTART` / `BACKUP` / `RESTORE` / `WIPE` — the captions the maintainer asked for the same day the glyphs went in: the shape is what a thumb finds, the word is what it checks afterwards, and the word is not a label bolted under the button but drawn inside the same pressed `Box`, in the ramp's tiny-label role `HudeMetricUnit` (11 px / 600 / 0.15 em, the style that marks a metric's unit) and painted in the slot's own `ink`, so a glyph that is not available keeps a dim word rather than an available-looking one. `WIPE` and not `RESET` because `RESTART` sits two slots away on the same line. On the bench Mi 9 Lite the glyphs hold y 211–272 and the words y 278–307, both inside the slot's 48 dp floor; the search box follows at y 337–469, and the first group's label stayed exactly where it had been at y 523 — neither the captions nor the move above the box cost any scroll. The line does not scroll, which is the point: five glyphs an owner taps by position are worth more holding one y than moving with the note lines that appear under them when something has just happened. (The line was pinned at the foot of the page for part of the same day before the maintainer had it moved up; both places depend on the list taking `weight(1f)` — under a `fillMaxSize()` list the line was left zero pixels tall and none of the five could be pressed at all.) Each glyph keeps its sentence where a finger cannot read it, in `contentDescription` and `onClickLabel`, so a screen reader names all five — and the word really is part of the target, not decoration beside it: on the bench a tap on `BACKUP` brings up the Storage Access Framework sheet that glyph owns. **The colour is the count**: the flush glyph is `Amber` while rows wait out their debounce and `TextDim` when the phone has nothing left to write, which replaces the number the button used to spell; the rows themselves still say which ones are waiting and why, and the slot's spoken name still carries how many. The bin is `Red`, the two file glyphs `Cyan` when the page can use them and `TextDim` when it cannot, and the caption under each is painted that same colour, so an unavailable action says so twice. A pixel check on the bench confirms it with one caveat for whoever repeats it: a filled 22 dp glyph lays full-coverage pixels and photographs as the token itself (`#00E5FF`, `#FF1744`, `#64748B`), while `#64748B` text at 11-13 px never reaches full coverage and photographs as `#8697AF` — the flush caption matches the search placeholder's dim text exactly, which is what "the caption carries the slot's ink" looks like through a screenshot. Factory Reset came up into that line from the end of the scroll, and what makes it safe there is that it is the only action on the page that asks first: the glyph opens `HudConfirmDialog` (`FACTORY RESET` / `CANCEL`, `HudButtonStyle.DANGER`) and the `factory.reset` RPC exists only inside that box's answer — the two-press button that used to be the guard, "press again to confirm", is gone. The box's wording follows what the unit really wipes: `factory.reset` clears the `cfg` namespace and calls `btClearBonds()`, so the settings and every pairing go, while the odometer, which lives in the `dashboard` namespace, is kept. Because the header is drawn before the page's "nothing read from the unit yet" early exit, the five glyphs are on screen even with no link; they are `TextDim` and disabled there, so nothing can be pressed by accident.
- Rows the unit marks `reboot_required` set `rebootPending`, which is what arms the `RESTART NOW` prompt; the restart itself is the power glyph in that same line (`reboot`), and the two file glyphs are a `config.get` / `config.set` pair for the backup, its keys split into as many messages as the unit's 8 KiB reassembly ceiling allows, less a 128-byte reserve for the envelope.
- **Actions live in the card they belong to:** trip reset, odometer set, ambient (photoresistor) capture, the noise bench. The **firmware card drives an install over the link** (`ui/screens/FirmwareOtaControl.kt`): it names the running unit FW / ESP IDF / app image, offers released firmware assets downloaded by the phone from GitHub as well as a file picked with Android's Storage Access Framework, prints its real name, size, CRC-32 and the `DPPVER=x.y.z` marker read out of the bytes, refuses to send an image whose CRC it could not compute, asks for a second press (`CONFIRM FLASH`) when the file claims the version already installed, then pushes it and reports progress in bytes and KB/s, the `off` the unit last ACKed, and the reason when the unit refuses (`image too large`, `stalled`, `crc_mismatch`, `ota_in_progress`, …), with elapsed seconds and the unit's write count on the finished card (`33899a8d`) so an install can be judged against the last one instead of against a stopwatch, and since 2026-11-13 it keeps the install alive while the phone is not looking at it: `OtaController.start()` arms `service/OtaGuardService.kt` (a short connectedDevice foreground service plus a capped wake lock, self-releasing when the job ends), the card warns in amber and offers `ALLOW` while the phone's battery manager is still free to trim the app, and the phone paces its writes to the unit's ring size instead of 32 KiB (`RING_PACE_FRAMES`, see the V2.0.5/142 changelog entry — the two together are what ended the "starts, then stalls mid-transfer" field report). A selected file the unit has never seen is checked against the unit's own version **before** anything is sent, because the unit itself has no version gate (see *Firmware over the link*). The two "match to reference" calibrations (`tempCalibrate`, `batteryCalibrate`) draw no button, because the unit's version subtracts a live reading this page does not have; they name the offset row that is editable instead. **The ambient card does carry its live reading**, because there the reading is the input: `cal.ambient` takes no number the owner typed, it stores whatever the photoresistor says at the instant a capture is pressed (`bt_rpc.cpp` assigns `ambientLightValue` to the point's row), so `SettingsLayout.CARD_READINGS` draws *Ambient light reading (ADC)* on the Auto Brightness card above `CAPTURE DARK` / `CAPTURE BRIGHT` - where the unit's own page kept it, in that card's toolbar - and that is the only place on the page the reading is drawn. Bench, Mi 9 Lite: the ADC's `3675` sat on the card at `y 1531-1565`, above the buttons, and the accordion's count went from 3 to 2. It is a snapshot of the last read rather than a stream (the settings page has no telemetry feed of its own), and the capture's forced `config.get` is what makes the number on the card the number that just went into the row. A reading stays unsearchable here as it was on the unit's page, so a query that matches none of the card's rows still hides the card.
- **A restore drops four named legacy keys in silence.** Night mode left the firmware on 2026-11-12 (see *Settings deleted with night mode*), and a backup written before that still carries `ENABLE_NIGHT_MODE`, `NIGHT_MODE_START_HOUR`, `NIGHT_MODE_END_HOUR` and `NIGHT_BACKLIGHT`. `ConfigStore.LEGACY_REMOVED_KEYS` is the only key list a restore throws away by itself: those four never reach the link because they are an app-side filter for a feature that left, not because the firmware refuses the batch. The firmware's `config.set` ignores unknown keys. It is silent on purpose, and it is keyed on purpose — every other key the app has no row for still goes back to the unit, though the page no longer has a menu that draws it; the firmware applies only keys in `CFG_TABLE`.
- The **performance monitor** is one more card in the accordion (`ui/screens/settings/PerfMonitorCard.kt`) and it behaves like one: its header opens and closes it the way a group does, wears the same 32 dp badge — the unit page's own `activity` glyph, back on 2026-11-12 — a search whose words match its title opens it in place (`SettingsLayout.matches`, the same matcher the rows use), and its 1 s read runs only while the card is open — closing it, or scrolling it out of the list, cancels the loop rather than leaving a poller on the link the settings read shares. It used to be a second page behind the last row of the scroll, with `BACK`, `READ NOW` and `CADENCE` in a toolbar of its own; the header's status chip (`reading…` / `polling every 1 s` / `last read 11:24:59`) replaced the toolbar, and opening the card replaced `READ NOW`. The panel draws four tiles — **Display**, **System**, **CPU Performance** and **Memory & Storage**. Five more sat under them until 2026-11-11, when the maintainer had them taken out: the unit's side of the Bluetooth link, task stacks, why the unit is running, the inputs the unit is measuring, and the spread over the time the card has been open. The card stopped asking for `live` and `boot` with them, so a tick is now `perf` plus `health` — every figure the panel draws and nothing it does not. What the link *is* still gets said once, in the status banner over the body (the phone's own name and MTU for the unit, which is all the panel needs about the radio), and `ui/screens/settings/UnitDiag.kt` still parses the retired methods, because the unit answers them and a tile that comes back has its reader.

`ui/screens/settings/SettingsLayout.kt` holds those rules as pure functions — open/close, search semantics, column count, card packing, advanced gating, which widget a card carries — with the app settings behaviour as the test oracle (`SettingsLayoutTest`). `ui/screens/settings/ConfigStore.kt` holds the write model (debounce, mirror, pending, flush), tested in `ConfigStoreTest`.

### Trip log: one file per drive, tagged with the card

Files land in `Documents/Dashboard++/trips/` - a real folder, visible in a file manager and over USB, because the owner asks for their drive logs by name and should not have to know what `Android/data` means (see *Storage: the folder the owner can open*). The name is `trip-YYYYMMDD-HHMMSS-NNN.csv`, one file per drive: by default a drive follows the ESP power session, so `up_s` going backwards or the link ending seals it and opens the next file, and a manual START opens a new file without waiting for a reboot. Format is a header line and one fixed 25-column line per sample (`trips/TripFormat.kt`), append-only, oldest first.

**Closing or killing the app is not a drive boundary** (since App 2.1.4/215). The recorder persists its session note with every open file, and a launch that finds it - same ESP boot, within the 24 h window - re-opens the same file instead of starting another, so a relaunch mid-drive continues the drive where it was left; that is also why an unsealed note is re-openable (a killed process never gets to seal). **STOP is the one app action that ends it**: the service deletes the note when the owner stops, so the next automatic start after a STOP is a new drive, not the stopped one continued.

**The dashboard's trip can share the file's boundary** (since App 2.1.4/214, App Settings → **Trips & Storage** → **SYNC TRIP WITH DASHBOARD**, on by default, key `trip_sync_enabled` in `trip_settings`). With it on, the two manual resets move both counters: a manual **START** in the app sends `trip.reset` to the unit before the first sample (one attempt, no retry - a lost answer leaves the counter alone rather than risking a second reset), and a reset of the unit's trip (the GPIO25 hold, or the app's **RESET TRIP** action) is read from the first `trp_km` that comes back lower than the previous frame (`trips/TripSync.kt`), seals the open file and opens the next one. The reboot check runs first, so a restart that zeroes the RAM-only trip is still one `esp-reboot` split, and a reset seen after the 120 s seal drops the remembered session path so the 24 h re-open cannot continue the file the reset closed. **The two directions are manual only, and that is the point**: a reconnect, the auto-start lane and an app restart (`manual = false`, and no previous snapshot to compare against) never reset the unit and never split the file - the recorded drive continues where it left. The app's own START reset is marked on the recorder (`noteOwnTripReset`) so the drop it causes is not mistaken for a second, manual one; the marker clears when the counter is seen back at zero and expires after 10 s if the unit never applied it. A reset while paused seals the file and leaves the recorder paused - RESUME opens the new one.

**The recorder is controlled by the two things that already name its state** (since App 2.0.7/178): the run-state pill at the left of the Live page's top shelf (`HudStateChip`) and the recording card at the top of the Trips list. Both take the same two gestures, and what a press means comes from the state (`trips/RecordingControls.kt`) rather than from a row of buttons: a press on **NOT RECORDING** starts a drive, on **RECORDING** pauses it, on **PAUSED** resumes it, and on **STARTING** (the service is alive, no file open yet) backs out. A **three-second press** fills the control red from its left edge and **stops** the drive, with a haptic at the deadline. The fill *is* the countdown, so it reads as one: it stays flat for the first **0.5 s** — still inside the tap window, where a moving edge would promise a stop the press cannot yet cause — and then sweeps to the right edge across the remaining **2.5 s**, arriving exactly when STOP fires. Letting go after the tap window (`HoldRules.TAP_MS` = 500 ms, matching the fill's delay, so the two halves of the grammar cannot disagree) but before the three seconds does nothing at all, because a thumb resting on a status pill must not pause a drive, and the fill drains when the press ends. Where the control cannot act - no link, or a firmware with no trip store - the card prints the reason and the shelf prints it under the pill; CONNECTING and NO DATA stay readouts, because they describe the radio rather than the recorder. **Every surface that says nothing is recording says it in the same warning skin** (2.0.7/179): `NOT RECORDING` and `LOGGING IDLE` both draw a red hairline at 55 % over a 12 % red wash (`edge` / `borderAlpha` / `washAlpha` on `HudStateChip`, the same recipe on the Trips card), because the sentence those two words tell the driver is the one that deserves the colour - and the `LOGGING IDLE` word and its link mark are red with it (2.0.7/180) - a pill that offers START in the link's cyan gets read as a readout, which is the mistake the maintainer pointed at. The notification keeps its own PAUSE/STOP and RESUME/STOP actions. START turns **AUTO-START ON CONNECT** on and begins a drive; PAUSE stops appending but keeps the file open, so RESUME continues the same drive and a long pause is a timestamp gap (the distance is the ESP odometer delta between the first and last samples, so kilometres covered while paused are included); STOP seals the drive and stops the service, and **touches no preference** (changed in 2.0.7/180, at the maintainer's request): the AUTO-START switch is a decision about the *next* ride - "record when a dashboard connects" - while the press answers a question about *this* one, and every earlier stop was quietly switching off the next journey because of how this one ended. So START turns the switch on, nothing in the recorder turns it off, and the only thing that turns it off is the owner on the App Settings page. The held press stays, because ending a drive is the one action there that cannot be undone. The notification's STOP behaves identically since 180: its `EXTRA_DISABLE_AUTO` and the service's `stopAndDisableAuto` are gone, and a stop from the shade, the pill or the card is one action with one meaning. The shell's own stop, when the link is lost, never wrote the preference either. **The stop does not put the map down** (2.0.7/179): while the app is open the frame lane keeps reading the unit with no recorder behind it - no foreground promotion, no notification, no wake lock - so the arrow, the heading and the live readouts go on moving over the finished shape the drive just left; `MainActivity.onStart()` raises that lane (`TripLogService.watch()`, action `ACTION_WATCH`) and `onStop()` puts it down, and a stop by the app's own control re-arms it on the way out. Since the Live page became a map (2.1.0/183) the lane is the page's normal reader rather than a post-drive courtesy: the shell starts it from the owner it just resolved (`TripLogService.watch(context, owner.deviceKey)`) as soon as a dashboard is linked and the app is in front, with or without a route on the maps, so the page is live before anybody presses START. It still asks nothing when no unit is linked, and `MainActivity.onStop()` still puts it down: a lane nobody puts down would stream for the rest of the day. The pill words that state is **LOGGING IDLE**, and `RecordingControlState.of` reads the lane's own flag so a press there means **START**: read as plain `WAITING` its one press was STOP, and the app that owns the lane puts that stop straight back down, which left the owner pressing a pill that answered nothing, ever (found on the bench the day it shipped). Closing the app while a drive is *paused* takes that pause's position as the drive's **END** rather than leaving an orange dot on a map nobody is looking at. A manual START always begins a new file (`initialSession = null`), while the automatic path may re-open the drive it was recording before a link drop or an app kill (24 h window); STOP drops the session note, so it never re-opens a drive the owner ended. The notification's STOP carries `EXTRA_DISABLE_AUTO`; the shell's own stop, when the link is lost, does not write the preference.

Above the header, a file may carry one comment line naming whose drive it is:

```
#vehicle=v1|94:B5:55:F8:B8:58|Motosbu
ts_ms,up_s,spd,src,avg,max,trp_km,...
```

- The id is the card's key, the MAC is what the dashboard reported when the drive started (the BLE address when a unit reports no MAC), the name is a copy of what the card said at that moment - so a deleted vehicle still has a readable history while the current name is always looked up live from the id. That tag format did not change with the transport, which is why trips recorded before the move to Bluetooth still list and parse.
- It is a `#` comment because the data rows are a fixed-width table that `parseLine` demands at their exact width: the only way to add anything without breaking every file already on disk is a line that is not a data line. Readers skip `#` lines and the header (`TripFormat.skippable`).
- It is written **once, when the file is created**, and never rewritten. Renaming or re-pointing mid-drive changes the tag of the *next* file, not the one being written, and a file that vanishes mid-drive is recreated without a tag rather than with a guessed one.
- A card with no MAC on record (firmware predating `perf.mac`) writes its BLE address, and a unit that reported neither writes `unknown`; a drive taken with no card selected writes no line at all. An untagged file is honest: the Trips list files it under `UNKNOWN` rather than guessing.
- Identity reaches the recorder as extras on the start command (`vehicle_id`, `vehicle_name`, `eff`, built by `ConnectionViewModel.recorderTarget()`), because a telemetry frame says nothing about which unit sent it and a trip file outlives the connection that created it.
- The summary cache (`trip_index`) keeps the tag in its own row (`mtime;size;<tag or ->;<summary>`); rows written before tagging existed decode with `tagKnown = false`, get their tag read from line 1 once, and are re-seated so the next pass reads nothing.
- The same cache holds each drive's **route shape** under its own `trk:<path>` key, a **512-point decimation** (`trips/TrackPreview.kt`) written in the same `edit` as the summary row. It is a separate key on purpose: the summary row's encoding predates it, rows already on phones must keep decoding exactly as they did, and a *missing* key is the only "not scanned yet" — `v4` alone means "scanned, no route". The decimation is **spatial**: a position survives only while it lies further than a tolerance from every position kept before it, and the tolerance climbs (doubling from 16 m) while the skeleton overflows the budget — so the shape is the drive's own geography at a resolution the tile's pixels can show, and a drive that drove the same road over and over collapses to the outline of the ground it covered, once: the twelve-hour bench lap of 2026-12-04 covers 706 km of the same 5.8 km circuit, and every per-sample rule this replaced — halving, a stride, a sequential thin — spent its budget four points per lap and drew the circuit as a polygon of chords. A drive that ends on ground it already covered leaves that last position as a piece of its own, the card's red end dot and nothing more, instead of a stroke across the covered ground; a line likewise closes wherever the drive jumped over ground the outline already draws — a repeat lap's end meeting the outline's start a chord's length away — and on drives too small to decimate, across a fix no road could produce, so no stroke ever cuts across ground the drive went around instead of through. The row's codec carries integer deltas in hundred-thousandths of a degree (the ~1 m the old five-decimal form carried) so the whole index stays around six hundred kilobytes across a folder of two hundred and twenty-six drives; `v1`, `v2` and `v3` rows are deliberately not decoded — one drew a flat polyline across every hole in the log, one halved runs into chords, one spent a multi-lap drive's budget per sample — all stale answers of superseded rules — so they read as "not scanned yet" and each card rebuilds its shape once, from the file it belongs to. A drive recorded before this existed is scanned once in the background, **one file at a time**: launching a scan per row is what took the app down on a real folder (175 files, 1 M objects and 50 MB allocated together, every thread stalled in a blocking GC, MIUI killed the process before it painted).

On the Trips page each card carries a badge - the vehicle name in cyan, or `NO VEHICLE` in amber keyed on the *id*, not on the label, because a file can have an id and still have no readable name. Left of the numbers sits a **72 dp square sketch of the drive** (`ui/map/RouteSketch.kt`): cyan route, green start dot, red end dot, drawn from the cached preview by a pure projection (`ui/map/TrackFit.kt` — north up, uniform scale, centred with an inset, longitude unwrapped across ±180°) rather than a per-row basemap, which would mean a tile fetcher, a thread and a bitmap cache behind every card in a scrolling list and would draw nothing without a data connection. A card whose drive has fewer than two positions draws no square and gives the width back to its numbers. A chip row (`ALL`, one per vehicle that actually has drives, `UNKNOWN` when something is untagged) appears only when there is something to narrow: with one vehicle and nothing untagged, the list is already filtered and a control with one choice is decoration. The one exception is the chip that is **on**: while a filter hides rows that chip stays on screen, because a filter with no way back to `ALL` is a trap rather than a control. When a filter is on the header count says `N of M` instead of quietly shrinking, the empty state names the chip that is on and says how many drives exist in total, and a remembered filter pointing at a card that no longer has drives falls back to `ALL` rather than showing an empty page labelled with an id the user has never seen. The list's staggered entrance ramp is keyed to the rows as well as to the visit: an animation may delay the cards, it may not decide whether they exist. The detail page states it in one line: `Vehicle: Motosbu · dashboard 94:B5:55:F8:B8:58`, with `(that card is no longer in the garage)` when the id has no card. Deleting a card never deletes its drives.

The detail page's map (`ui/map/RouteMap.kt`) draws **the drive's own positions** — thinned by geometry, not the decimated preview and not a stride: since V2.1.4 the line is bounded to **3 000 positions** by `trips/RouteThinning.kt`, which applies the live map's own redundancy rule (`deviationM`, exported from `LiveRoute.kt` so there is one definition in the app) to a finished list: a position is dropped when it lies no further than **2 m** from the line joining the kept position before it and the next raw one after it, which is under GPS noise, so a 30 km drive still reads as the road it was while a 43 000-row file costs a thrift of its vertices. That matters because osmdroid rebuilds the projected part of a polyline on **every** draw — the point count is the price of every pan, pinch and repaint on this page, not a one-off at open. The polyline in the HUD's cyan, the first position as a green dot labelled `START` and the last as a red dot labelled `END`. The labels are permanent — drawn into the marker's bitmap beside its dot, with a dark halo so they survive both pale and dark tiles — because a `Marker` title only appears in an info window a tap opens, which cannot answer "which end is this?" while the map is just looked at. The dots therefore **swallow their tap** (`MapMarkers.labelled` returns `true` from `setOnMarkerClickListener`): osmdroid's default marker-click handler is exactly that info window — a grey `LIVE`/`START`/`END` callout popping out of the dot — and on the live map a tap is the resume-follow gesture, so aiming at the car popped one every time (found on the bench, 2026-11-15). `MapMarkers` draws two kinds of art: a **disc** for a position a drive visited (`labelled` — START, END) and a **dart** for the position it is at right now (`heading` — LIVE, App 2.0.7/177). The dart turns itself, inside its own `Drawable` and around its own centre, rather than through `Marker.setRotation`: that one feeds its bearing through osmdroid's screen-rotation maths (`-mBearing` on a flat marker, `-orientation - mBearing` otherwise), so which way the head ended up pointing would depend on a library internal; degrees clockwise from north on a north-up map is arithmetic this app owns. Nothing is built per frame — the `Path` is made once in pixel offsets around the origin, the ticker moves one float, and the map draws the frame it was drawing anyway. The points reach the overlay through `Polyline.setPoints()` and the paint through `getOutlinePaint()`: in osmdroid 6.1.20 `getPoints()` hands back a **copy** of the ring's list, so the older `getPoints().addAll(track)` drew no line at all — which is exactly what the trip map did (two markers, no route) until this was found. The drive being recorded is not exempt from that promise: the Trips page's `RECORDING` row carries the open drive's **live tile map** on the **left of the numbers** — the corner a sealed card wears its sketch in, so the row reads as the card — the same 72 dp square as that sketch, the live **arrow** and the START dot both without labels and **fully show-only** (`interactive = false`: no pan, no pinch or double-tap zoom, no `+/−` control, and the view refuses every touch at `dispatchTouchEvent` itself, so no gesture that starts on it belongs to the map — a *status picture*, not a second map; the refusal must live at that door because osmdroid's own `dispatchTouchEvent` answers Compose's interop directly and never consults `onTouchEvent` — found the hard way on the bench, 2026-11-15) — drawing `TripRuntimeState.liveTrack` as it grows (see *The Live page*; `ui/map/LiveRouteMap.kt`). So the live drive looks like the card it becomes, and both share one rule about the first fix: before there is a position, there is no square, and the numbers stand alone.

**The detail page is painted before it is read** (V2.1.4/211; maintainer, 2026-11-24: *"the individual trip page is so laggy"* on a long drive and a low-end phone). Composition used to parse the file: `TripsViewModel.detail(row)` walked every row of a ~43 000-line drive on the caller's thread, so the first frame of the page **was** a full parse. Now `detail(row)` is `suspend`, runs on `Dispatchers.IO`, and hands the work to `trips/TripDetailReader.kt` — **one pass** that fills the figures, the 0-50 runs (a streaming `RunReplay`, so a drive that logged 27 launches never builds 27 rows it will not draw) and every route rung and chart series at once. Since App 2.1.4/212 the chart series arrive **whole**: `trips/Bucketing.kt`'s `TrendChannel` keeps every logged sample with its **own** whole-second stamp from the drive's start, and nothing is decimated during the walk — a series cut to 600 buckets can never be zoomed, and an index axis shared by three channels made a time label under ALTITUDE a lie, because the rows that channel dropped silently shifted everything after them. Reducing to fit the screen is the chart's job (`trendEnvelope`, below), not the reader's. `TripDetailScreen` holds that as a real state (`produceState`: `Loading` / `Ready` / `Unreadable`), so the page draws its map frame, its scrim and `reading the drive…` the moment it opens and the numbers arrive when the reader does. **There is no cache of an opened drive, deliberately**: a drive can be deleted or replaced on disk while the app is alive, and an opened-from-memory copy would be a claim about a file that may no longer be true. `trips/TripDetailReaderTest` reads the reader against real temporary files, including the runs and the caps.

The reader also builds the **route ladder** in that same pass: `RouteThinning.ladder` returns the drive at each budget in `RouteThinning.BUDGETS` — **3 000 / 1 500 / 750 / 400** — finest first, each rung the 2 m line whenever that already fits, so a short drive comes back as **one** rung and the page has nothing left to spend, and rungs that would come out the same size as the one above are dropped because a step that changes no pixel is not a step. A phone that says it cannot keep up then spends a rung instead of dropping frames: `ui/map/AdaptiveQuality.kt` holds `FrameRateWatcher`, a pure frame clock that ignores the first 2 s (`WARMUP_MS`) so the cold map's own setup is never blamed for a slow drive, measures **1 s** windows, and steps the route one rung after **two** consecutive windows under **20 fps** (`LOW_FPS`, `STRIKES`). `rememberAdaptiveRouteLevel(driveKey, enabled, rungs)` is the composable over it, keyed on the file's path so a second drive always starts at its own finest rung, and the whole thing is a switch: App Settings → **Trips & Storage** → **AUTO QUALITY**, on unless the owner turns it off (`adaptive_quality` in `trip_settings`, warmed at boot so a cold page never paints the finest rung and then step). **What a step never touches is the camera or the file**: `RouteMap` is framed by `fitKey` — the drive, not the point list — and guards its overlay redraw on list identity (`points !== drawnPoints || runs !== drawnRuns`), so stepping down swaps the line inside a viewport the owner may have panned, and the old fit key that hashed the point count is gone precisely because a rung step would have moved it. `FrameRateWatcherTest` pins the clock (warm-up, strikes, recovery), `RouteThinningTest` the ladder, and `AdaptiveQualitySettingTest` walks the page → store → view-model → page lane that four files which never import each other would otherwise be free to break.

**How many launches a drive keeps is a policy, not a cap that grew by accident** (V2.1.4/211, maintainer: *"only the best 10 runs of the accel timer should be kept no need for more"*). One `RunSelection` in `trips/AccelRun.kt` says which ten: the **live** lane runs `RECENT_AND_BEST`, keeping the newest 10 **plus the quickest**, because while a drive is running the interesting line is the one that just happened and the record must not be spent on it; a **sealed** file is replayed with `QUICKEST`, spending the ten slots on the ten fastest launches the drive ever made, oldest-first so the list still reads as a timeline. `AccelRunTracker(maxRuns, selection)` owns the trim, `RunReplay` streams the same rule over a file without holding it, and the detail page folds the list into a **`0-50 RUNS` accordion** (`HudAccordion`, collapsed by default since ten rows of earlier launches pushed the charts off the first screen while the map already carried the lines) whose header says what is behind it — `10 of 27 runs`, with `BEST 4.82 s` beside it. A row's number is `run.id`, never its position in the list, so dropping a run to hold the cap never renumbers the launches that stayed.

**The figures are a ledger, and the three charts are one chart you can zoom** (App 2.1.4/212; maintainer, 2026-11-24: *"the graphs are useless without reference points and they should be zoommable and should approximate while zoomed out to guarantee a certain visibility standard"*). Both surfaces were rejected on the bench, so both are guarded by reading their sources (`ui/screens/TripPageLayoutTest`), because the module has no Compose test harness. Sign-off record: `Implementation plans/TRIP-FIGURES-AND-ZOOMABLE-CHARTS-2026-11-24.md`.

- **Figures → ledger rows** (`ui/screens/TripLedger.kt`, new). `VEHICLE` and `LOG QUALITY` were a grid of nine `StatCell` tiles — some of them reading `0.00` on a drive that measured none of those things, a card border around every number, and ~420 dp of page for what ~300 dp says. A ledger is what the same facts look like when they are read rather than admired: name at the left margin, figure with its small dim unit at the right margin, **on the same line** (a figure wrapped under its own label cannot be compared with its neighbour, so both `Text`s are `maxLines = 1` and the label yields width first), and one `1 dp` hairline per gap — never above the first row, never under the last. Kept from the old shape, on the maintainer's decision: an unmeasured fact still says `0.00`, not hidden, not an em dash, not footnoted — the drive did not report it, and that *is* the answer — so only its **ink** recedes (`ink =`, the successor to the old `dim`). `DASHBOARD++ TRIP` keeps its wording: it is the unit's **cumulative** counter and can read 201.91 km beside a 2.62 km drive, and the rename to `ESP TRIP COUNTER` was refused. The one thing allowed to make a row taller is a `3 dp` coverage bar under `GNSS FIX`, because it is the page's only fact whose meaning *is* a proportion of the drive; no animation, because a growing bar implies a measurement arriving.
- **Charts → one trend card** (`ui/components/TrendChart.kt`, new; `TrendCard` holds the chips and `TrendChartView` the plot, in one card). Three 96 dp sparklines became one ~200 dp plot with **one chip per channel the drive logged** — `SPEED`, `ALTITUDE`, `ECONOMY`, and `COOLANT` since App 2.1.4/213 — wearing the Trips page's own filter-chip treatment (`hudCard` + `HudeSectionCaps` on `HudMotion.CONTROL_MS`) rather than Material chips. A channel the drive did not log is **not offered** — the card says `This drive logged no economy.` in words, because a flat line at zero reads as a measurement of zero. Every mark on the plot is a reference point: labelled y gridlines on a 1/2/5 ladder that **refit to the visible window** (the window's bounds always include the average, so the rule below is never clipped) with `Text` labels in a 44 dp gutter so they keep the page's typography; time labels on nice time steps, printed as the drive's own **wall clock** (`HH:mm:ss` while the window is ≤ `600` s, `HH:mm` above it) with the window's own end always labelled; the **whole-drive average as a dashed rule that does not move when you zoom**, declined when the window does not contain it; a tap cursor reading `10:20:57 · 63.4 km/h` off the bucket it stands on.
- **Gestures.** Pinch zooms, anchored on the midpoint between the fingers so the part of the drive being pinched stays under them; one finger horizontally pans; tap places the cursor; double-tap or the `⟲` glyph (`HudIcons.Reset`) refits to the whole drive. Living inside a scrolling column is the hard part, and the answer is to decide who owns the gesture **before** taking it: the handler waits until horizontal movement beats both `viewConfiguration.touchSlop` and the vertical movement so far, and the instant the finger is clearly travelling vertically it leaves the gesture entirely and lets the page have it. Nothing is consumed until then, so a fling that began on the plot still scrolls the page — the maintainer rejected the alternative, a chart that swallows the screen it sits on. The card and the plot read and write **one** `TrendViewState` held by the page (`remember(detail.file.absolutePath) { TrendViewState() }`, opened on the drive's span from a `LaunchedEffect(spanSec)` so a recomposition cannot clobber a zoom), so switching SPEED → ALTITUDE keeps the window: that continuity is why there is a time axis at all. `panBy` accumulates fractional `panDebt`, because at a ten-second window a one-pixel drag is under a hundredth of a second and would otherwise stick at zero.
- **The visibility standard, as numbers.** The plot reduces **per view, never per file**: `trips/Bucketing.kt`'s `trendEnvelope(channel, fromSec, toSec, buckets, sink)` collapses only the samples inside the current window into at most one bucket per plot pixel (capped at `EnvelopeSink.DEFAULT_CAPACITY` = 1500, and the sink is `remember`-ed so a pan rewrites the same arrays instead of allocating) keeping each bucket's **low, high, mean and mid-time**. That is what makes zooming honest: a single-sample spike and a single-sample dip both survive any amount of zoomed-out reduction, and once the window holds no more samples than the plot has pixels the reduction **stops**, so a zoomed-in chart *is* the raw drive, never less of it. The window is half-open `[fromSec, toSec)` in whole seconds — the same index `TrendChannel` uses, so a pan never re-derives anything from a timestamp — clamped between `TrendViewState.MIN_WINDOW_SEC = 10` and the drive's own length, so zooming out invents no time the car did not log and a committed pinch cannot park on an empty sliver. The painter skips buckets that held no sample (`hi[j] < lo[j]`), so a window running past the last logged second stops drawing instead of repeating the last value.
- **The arithmetic is outside Compose on purpose** (`ui/components/ChartScale.kt`, new): `niceScale` (a 1/2/5 value axis with ~8 % headroom, rounded out to the step so the extremes land on round labels, and widening a flat window by half a unit instead of dividing by itself), `timeTicks` (nice time steps: 1/2/5/10/15/30 s, then min, then h), `formatTick` (a label carries only the decimals its step can justify) and `showSecondsOnAxis`. A chart's most common bug is not a crash, it is a picture that lies — labels that do not cover the data, a step on 3.7, a trace glued to the ceiling — so `ChartScaleTest` and `TrendEnvelopeTest` hold those, and the painter only maps numbers to pixels. **No charting library entered `dependencies`**: one hand-painted `Canvas` on the app's own tokens, like the route map, and `TripPageLayoutTest` reads the imports of both new files to keep it that way. `ui/components/HudCharts.kt`'s `Sparkline` is untouched — the Live page and `LivePageReadoutsTest` still use it.
- **The card holds its shape, the yellow comes off, and coolant joins the chips** (App 2.1.4/213; maintainer, 2026-11-24: *"while zooming i want the graph to stay the same size, the yellow parts on the speed graph must be removed, and i want a temp graph"*). **Size:** the window readout and the `⟲` refit both mean something only while the plot is zoomed, so both used to be added and removed with `isZoomed` — and the card grew by two lines and ~28 dp of header (the glyph's touch box is 48 `HudTouch.Min`, the title is not) the instant a pinch began, sliding the plot out from under the fingers. Their space is now **reserved in both states**: the readout is one always-present `Text` that prints `""` when there is nothing to report, and the glyph sits in a `Box(Modifier.size(HudTouch.Min))` that is laid out whether or not it holds anything. Nothing under this card moves for a zoom, a pan or a refit. **Yellow:** `drawRunTicks`, `Channel.runStarts` and `runStartSeconds()` are deleted, so the speed plot draws its trace, grid, rule and cursor and nothing else; `TripPageLayoutTest` fails if `HudColors.Yellow` ever appears in the card's source again. The `0-50 RUNS` list and the route map's yellow run lines stay — the owner asked for the marks off the chart, not the runs off the page. **`COOLANT`:** a fourth channel off the log's `temp` column at whole degrees, offered on the reader's own `temp > 0` test — the same rule `TripAccumulator` applies before a drive gets a coolant range at all, so the chart and the `COOLANT 83-88 °C` figure in the VEHICLE ledger cannot disagree about which rows were measurements — with its dashed rule at its own mean and inked `HudColors.Red`: cyan, amber and green are worn by the three channels above it, blue reads as cyan at a glance, and red is the hot end of the ramp `PowerScales.tempColor` gives that same reading on the Live page. Ink is by **position**, so a drive that logged no altitude does not get a cyan coolant trace. Four chips are wider than a phone card, so the chip row took the Trips row's own `horizontalScroll` rather than clipping `COOLANT` off the end. **Ambient air** is logged per sample too (`amb`) and is deliberately not charted: on a coolant page a second, far flatter trace would cost a chip and answer nothing an owner asks about an engine.

**The live shape is a route, not a track** (2.0.7/179). `trips/LiveRoute.kt` carries `driveId`, a list of **segments**, the `pauses` the drive left behind and the `endAt` of a closed drive; `LiveTrack` owns the segments and hands out cached views of them, so a page that repaints once a second does not rebuild a list that grew by one point. The rule the segments exist for is honesty about a pause: **a pause freezes the recorded path at an orange `PAUSE` dot, and the resumed piece is not joined to it** - no line is drawn across ground the file never saw recorded, which is the one thing a single polyline would have invented. The dot is written when the drive *resumes* (`TripRecorder.pauseMarks`, oldest first, cleared only by a new drive), so a drive that pauses and is closed while paused ends at that position as a red `END` instead of a `PAUSE`. Both ends of every gap persist - one `PAUSE` and one `START` per cycle, as many cycles as the drive likes - and the finished drive's shape stays on the Live map and on the Trips thumbnail **until the drive that replaces it has a position of its own**, not until the service ends - and not at the moment of the press either (2.0.7/180). A manual START used to clear the picture on its way in, and since the new drive has nothing recorded until its first fix lands, the page spent that whole sample period showing no map at all ("the live map disappears for a moment", owner, 2026-11-18). `routeToShow` (`trips/LiveRoute.kt`) is the handover - keyed on `driveId`, so an incoming route that can still be drawn never erases a drawn one, and the new drive's `driveId` is what tells the map to drop its overlays and reframe on the same frame - and the follow map's tail is gated on `!route.closed`, so a leftover finished shape is never drawn growing toward the live cursor across a drive that is over. The arrow is deliberately **not** part of the route: it is steered by `CursorTrail`, the last 64 fixes the frame lane accepted (`TripRuntimeState.liveTrail`), which is why it keeps moving and turning through a pause and after a stop while the recorded line stays where the recorder stopped writing. Two things make the line read as one continuous stroke instead of a step function: while a piece is being written its **newest fix is held back from the polyline** and drawn as a two-point tail ending at the gliding dot, so the cyan always arrives exactly under the arrow and the segment the dot is still travelling is never drawn twice (a thumbnail is a picture of a finished thing, so it passes `writing = false` and takes its newest fix as drawn); and thinning is by **geometry, not by count** - a point is dropped only while it stays within `TOLERANCE_M` = 2 m of the line between its neighbours, examined from the 4,096th point and re-examined at doubling intervals, with a hard `TOTAL_THIN_AT` = 60,000-point backstop. The old "keep halving past a cap" model threw away a city drive's turns at a few hundred points; a 1,000 km motorway now keeps its 2 m fidelity because nothing on it deviates from the chord. `LiveRouteTest` pins the thinning (a straight line collapses, a corner survives, a tolerance ceiling is respected, the backstop fires) and the trail's cap.


### Always On: the link and the recorder outlive the app

The companion stops living inside the app window (App 2.1.4/216–217; maintainer, 2026-11-26: *"i want the app to be a always running like the mi fitness app ... after a phone reboot"*). A single persistent foreground service — `service/TripLogService.kt` — owns the BLE link, the recorder and the weather heartbeat while the app is closed, the way a band companion does: a permanent ongoing notification says why the process exists. It is not a second background connection stack — one dialer serves both worlds (below), because there is still only one thing allowed to hold the GATT handle. Sign-off record: `Implementation plans/BACKGROUND-LINK-PLAN-2026-11-26.md`.

**The switch is App Settings → Always On → FOLLOW THE CAR IN THE BACKGROUND** (`background_enabled` in `trip_settings`, **on by default**, and the card is off the tour with a badge so it can be found). On means: the app keeps one link to the dashboard it last talked to, starts recording when the ignition does, and keeps the weather feed fresh — with the app closed, and again after the phone reboots. Off ends the service, and nothing dials for a car from the background until it is switched back on. The card also carries the three permissions the lane needs to survive an OEM: **BATTERY** (a `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` exemption, state read back from `isIgnoringBatteryOptimizations`), **NOTIFICATION** (the ongoing notification is the service's licence to exist), and on Xiaomi/HyperOS **AUTOSTART** — MIUI offers no API to read its autostart flag, so that row deliberately shows **no status dot** (`ok = null`, `ui/screens/BackgroundPermissions.kt`): it gives the button that opens the Security Center's autostart list — falling back to the app-details page when the ROM moved it — and prose saying to make sure Dashboard++ is allowed there. A green tick the OS never confirmed would be a lie with a colour.

**The background asks one car: the one it last talked to.** The candidate is the paired card with the newest `Vehicle.lastConnectedAtMs` (`viewmodel/BackgroundTarget.kt.pick` — pure functions, unit-tested; fallbacks are the selected paired card, then the first paired card, because the timestamp postdates older installs and an upgraded phone has nothing written yet). A card that has never been paired is not a candidate: the phone will not chase someone else's dashboard. Nothing paired means nothing starts. The dialer is `ConnectionViewModel`, now **constructed in app scope** (`DashboardApp`), with `backgroundWanted` beside `foreground`: the service's standby dials and a CONNECT button on screen drive the same ladder, the same backoff and the same one radio — a second view-model would have meant two owners of one link. Automatic dials **yield while a firmware install is running** (`OtaController.busy()`); an owner who presses CONNECT is never held waiting behind a transfer they did not start.

**Boot: `service/BootReceiver.kt`** answers `BOOT_COMPLETED` (and the `QUICKBOOT_POWERON` some OEMs send instead), logs one decision line, and starts the service only when the master switch is on, Bluetooth is enabled, and the target resolves without being paused. Bench record (Mi 9 Lite / MIUI, this build): real reboot, nobody touched the phone — service up, direct dial to `Motosbu`, BLE connected and auto-recording within ~90 s of the lock screen. Two things had to be true for that sentence: the battery exemption, and MIUI autostart allowed for the app. A reinstall resets the exemption and MIUI has been seen to forget autostart, so the card's rows are worth re-checking after flashing a new APK — and the receiver's own log line (`DPP-BG: boot: chasing Motosbu` / `boot: nothing to start enabled=false target=v1 bluetooth=true`) is where a silent boot starts being explained.

**The service has two faces.** *Recording* is what it always was: the `Recording · 0:12:45 · 8.2 km` ticker with **Pause** and **Stop** actions, the wake lock, the frame feed, `backgroundMode = true`. *Standby* is the face with no drive: the notification reads *Dashboard++ on watch — Linked · a drive starts when the car does*, no frames are pulled, no wake lock is held, and a **60 s heartbeat** does nothing but re-run the decision — target resolved? pause cleared? weather due? — and end the service when there is no target and no drive to watch. Standby publishes no `watching` state, so `MainActivity.onStop()` cannot tear down a lane it did not ask for. When `watchLink()` sees the link drop and come back, it clears the STOP latch and refreshes the notification; **auto-record itself stays where it always lived** — `applyConnect → autoRecordInBackground(newLink = true)` in the view-model — because that is the only place holding the firmware's version, hence knowing the unit has a trip store worth opening, and in app scope the view-model is alive with or without a window.

**STOP ends a drive; DISCONNECT ends the link — and only one of those is second-guessed by nobody.** STOP's contract with the background is the one already written for the screen: the link stays, the recorder latches shut, and the notification says *Drive ended — records again when the link does*; nothing re-records while the same dashboard stays connected. DISCONNECT is different: `disconnect()` calls `dropLink(pauseKey = UnitIdentity.key)`, and that key persists in `background_paused_units` (`trip_settings`), so a hand-disconnect survives the process dying, a reboot, even an app update. A paused target resolves to **null**, which ends the service rather than letting it "helpfully" ask the next vehicle in the garage — and the latch clears only where the owner says so: **CONNECT on that vehicle's card**, or the master switch off → on. Forgetting a vehicle drops its pause key, so a deleted card cannot leave a latch no one can press (`DeletingAVehicleForgetsItTest` pins the call).

**The one bug the full bench pass found** was a notification that outlived its service: sealing the last drive calls `notify()` *after* `stopForeground()` had run, re-posting the pill with no foreground owner and nobody left to cancel it — on the toggle-off it looked like the lane never ended. `notify()` now returns once the lane is coming down and `stopLane()` cancels the id outright. (Anyone checking this over `dumpsys notification`: read the shade, not `mArchive` — a *dismissed* notification stays in the archive forever, and it will happily show a bug as still-present after it is fixed.) The guards: `WhichCarDoesTheBackgroundChaseTest` pins the target and pause rules, `AlwaysOnLaneIsWiredWhereItMustTest` pins the wiring that four files which never import each other would otherwise be free to break — receiver starts the service, master-off ends it, `onDestroy` revokes the dialer's background licence, STOP does not.

### Weather: the phone fetches it, the unit displays it

A unit from this tree has no radio, so it cannot ask anything about the sky. The widget is fed from outside: the app fetches a forecast and hands it over with the `weather.set` RPC request/response. Nothing on the unit fetches or schedules, and there is no new NVS parameter or schema row — the whole feature lives in `android/.../weather/` and in one card on the App Settings page. The firmware side (`methodWeatherSet` in `src/bt_rpc.cpp`) converts the epoch sun times and stores the values for the panel.

**The position ladder** (`WeatherPolicy.positionLadder`) decides what to ask about, in this order:

1. **The unit's own GNSS fix** — a `snapshot` reply with `fix == 1` and a real coordinate (`Snapshot.hasPosition`, which rejects the `lat == 0 && lon == 0` a unit reports before it has any satellites).
2. **The last position this app fed that unit**, if it is less than 24 h old (`weather:cache:<identity>` in the `weather_settings` DataStore).
3. **A city typed in App Settings**, geocoded once when it is saved, not once per feed — and since 2026-11-16 the *chosen* place, not the gazetteer's top hit (see the picker below).
4. Nothing — the pass stops and says so on the card rather than pushing a frame with no place in it.

**A button may name one rung instead of climbing the ladder** (`WeatherPolicy.positionFor`, since 2026-11-16). The card's two forced pushes ask for different positions, so neither one uses `positionLadder`: **REFRESH** names the unit's own GNSS rung, and **PUSH NOW** names the typed-city rung — the button sits under the city field, and it pushes what the field holds. There is deliberately **no fallback inside `positionFor`**: an empty named rung is `null`, and the pass prints which rung came up empty (`No fallback city to push — save one above, then pick a match from the list.` / `The unit has no GPS fix to ask about — PUSH NOW uses the fallback city instead.`). A button that promises the car's position must not quietly deliver the town already on the panel, because that town is the reason it was pressed. A forced pass also skips the three shortcuts a scheduled pass takes — the pending frame, the held-frame handover to a unit that just woke, and the staleness goodbye — and fetches; those three exist to save a network call, and "here is the weather I was already holding" is the one answer that ignores what was asked for. Everything after the fetch is the ordinary path: the same cache row is written (so the forced fetch resets the 5 min timer and records its position for the 2 km rule), the same `weather.set` goes out with the same back-offs, and the status line reports which source was used.

**The label ladder** (`PlaceNames.label`) decides what to call it: a reverse-geocoded name, else the typed city, else `47.398 N 11.000 E`. The name that goes to the unit goes through `panelLabel`, because the panel's fonts carry exactly 95 glyphs (U+0020–U+007E in both `Conthrax_SemiBold_16px.vlw` and `28px.vlw`) and `copyFixed` keeps 47 bytes of its own: accents are folded away (München → Munchen, Ørland → Orland), a name with no Latin form is dropped rather than mangled, and the result is cut at 47 characters. The App Settings card shows the name in full, accents and all — the card can wrap, the unit cannot.

The reverse rung is **Nominatim** (`nominatim.openstreetmap.org/reverse`, `zoom=12&addressdetails=1`) and the forward rung is **Open-Meteo geocoding** (`geocoding-api.open-meteo.com/v1/search`). **Both are asked in the owner's language** (since 2026-11-16): Nominatim takes `accept-language=<tag>`, Open-Meteo takes `language=<tag>`, and a third host, `geocoding-api.open-meteo.com/v1/get?id=`, re-fetches one saved place by id so a language change can rename it (it answers **one place object at the root**, not a `results` array — a bad id answers an error object, which the caller treats as "no answer", not as a place). BigDataCloud's free reverse endpoint was the plan's first rank and is **not** in the build: its fair-use policy gates the free client-side API to browser pages with an origin, which a native app cannot present honestly. Nominatim's own policy is enforced in code rather than trusted to the caller — one request per 1.1 s (`MIN_REVERSE_INTERVAL_MS`), and the caller caches per place, so a drive across town costs one query, not one per feed.

**The schedule** (`WeatherCoordinator`, one instance per process via `WeatherRuntime`, same shape as `BleRuntime`): woken by the ViewModel at link-up (through `unitWoke` — see below), by a 60 s ViewModel tick that runs **whether or not a link is up** (it used to start with the link and stop with it, which is what made a re-connected unit wait out the interval), and by the trip service on each handled frame (throttled to one wake per 10 s; the frames themselves are handed over free through `HostFrames`). A pass then decides whether anything is due: fetch when the last fetch is **≥ 5 min** old or the car has moved **> 2 km** since it, and never more than one fetch per pass. **A unit that came up between two fetches is handed the frame the phone is holding** (RAM, keyed by unit, stamped with its fetch time): `g_weatherData` is RAM and its `lastUpdated` is stamped by `millis()`, so a reboot deletes whatever the app last sent, while the schedule's answer to that unit was "nothing is due" — the `Weather Offline (waiting for phone...)` placeholder, from the owner's side, for up to a whole interval (bench, 2026-11-06). `unitWoke` delivers the held frame — no network, no `snapshot` RPC, one `weather.set` — and fetches only when there is nothing fit to hand: nothing sent yet, an app restart, or a held frame older than the interval. Back-offs are separate from the schedule: **+5 min** after a provider that did not answer, **+60 s** after the unit answers `ota_in_progress` (it is writing firmware; `src/bt_ota.cpp` refuses non-`ping`/`ota.*` RPCs mid-install and the weather feed is not going to call that a link failure), **+5 s** after `busy`, and one immediate retry for `busy` because that is the unit's own 100 ms settings mutex. **`bad_param` is treated as our bug**: the payload is printed in the card's note and not re-queued.

**Staleness is a frame, not a silence.** When the last feed to a unit is **> 3 h** old, the next pass sends exactly one `weather.set` request with `valid = false` and the last label, and the unit's card reads `Weather Offline (waiting for phone...)` (the firmware already owned that copy — `F2` in the plan's ledger). The `offlineSent` flag is stored with the cache row, so an app restart cannot spend a second goodbye on a unit that already shows one; the next live frame ends it.

**The clock re-pushes every 6 h** (`time.set`, `WeatherPolicy.TIME_REPUSH_MS`), riding this same timer so there is one heartbeat for both periodic jobs. The first push per link stays the ViewModel's (`pushClock`); the timer starts counting from that moment, so a link-up never spends two RPCs on the same second.

**What leaves the phone, and how often:** at most one `snapshot` RPC and one `weather.set` per cycle, one reverse geocode per > 2 km move or empty cache, one forward geocode per city save. No Android location permission is requested or used, and the only user text that leaves the phone is the typed city name, sent to Open-Meteo's geocoding host. OkHttp (4.12.0) is the app's single HTTP-client dependency, used by two files: `weather/WeatherHttp.kt` for provider requests and `update/FirmwareReleases.kt` for GitHub release and asset downloads. `SettingsTabReplacesTheWebPageTest` pins those two imports and the seven URL-bearing files, including the map-tile configuration and the GPX XML namespace; none of the URLs targets a unit. Weather requests carry the `Dashboardpp-Android/<version> (+<repo URL>)` user agent both providers ask for by name; map tiles use osmdroid's own fetcher and user agent.

**The card** (App Settings → **Weather Feed**) is the whole settings surface: a **PUSH WEATHER** switch (default on — the owner turns it off, never on), **REFRESH** directly under it (forced push for the unit's own position), a **PLACE LANGUAGE** dropdown, a **FALLBACK CITY** field that geocodes on save and shows which of the twins it picked (`Munich, Bavaria, Germany`) or says plainly that nothing came back, one status line (`fed Munich | unit GNSS | 7 min ago`, or `asking the weather service now...`, or `this app has not fed the dashboard yet`), a reason line in amber when a provider or the unit refused (a failure nobody expected carries the exception's own name and the line it came from — the app logs nothing, so the card is the only window), and the two forced pushes: **REFRESH** (under the switch) fetches for the unit's own position, **PUSH NOW** (beside **SAVE CITY**) fetches for the saved fallback city — both ignore the 5 min schedule, neither falls back to the other's position (see the two rungs above), and each says plainly on the note line when its position is not there. And the attribution both providers' terms ask for: `Weather data by Open-Meteo.com · place names by OpenStreetMap Nominatim contributors`. Turning the switch off stops every call this app makes for weather, the clock re-push included — one switch, one promise. (Since 2026-11-15 the page's three blocks — **Updates**, **Trips & Storage**, **Weather Feed** — are accordion dropdowns with header badges, like the dashboard settings page: one open at a time, tapping the open header closes it.)

**Saving a city is a choice, not a guess** (since 2026-11-16). Typing `Roma` and pressing **SAVE CITY** used to store whatever the gazetteer put first, and for that query the first hit is **Romania** — a country of 19 million, so the panel cheerfully reported Bucharest's weather. Now `PlaceNames.searchCandidates` takes up to five candidates (`CANDIDATE_COUNT = 5`), and the card stores nothing until the owner picks one: a query that comes back ambiguous prints `"Roma" is 4 places — tap the one you mean.` and a **PICK THE ONE YOU MEAN** dropdown lists the candidates with their region, country and population (`Roma, Lazio, Italia · 2,318,895 people`), so the choice is made with evidence in front of it. The gazetteer's own ranking is not trusted either: `PlaceNames.settlementFirst` puts settlements (`PPL*`) ahead of countries, states and other features before the rows are shown, which is what keeps `Romania` off the list at all, and the non-settlement rows survive only for a query that returns no settlement whatsoever. Picking a row stores that place's coordinates **and its gazetteer id** (`weather:city_id:<identity>`), which is what makes the language below able to rename it. One candidate is stored straight away, exactly as before — a list of one is not a decision.

**PLACE LANGUAGE** (also 2026-11-16) asks both providers for names in the owner's language: `language=` on Open-Meteo, `accept-language=` on Nominatim, held in `weather:lang`, defaulted from the phone's locale (`PlaceLanguages.fromLocale`) and stored as the code the providers actually answer. It is not decoration — language is what makes the search *find* the place, because Open-Meteo prefix-matches the name **as indexed in the requested language**: `language=en` searching `Roma` answers Romania, `language=it` searching `Roma` answers Rome first. The default is the phone's own language when the panel can draw what that language writes, else English. **The list is the main languages and nothing else** (23 rows as of 2026-11-16: `ca cs da de en es fi fil fr hr hu id it nb nl pl pt ro sk sl sv tr vi`), because the row is a dropdown, not a catalogue — and membership is still measured, not assumed. Changing it **re-names the city that is already saved**: `WeatherCoordinator.renamePlace` re-fetches the stored place by gazetteer id (`v1/get?id=`) in the new language, so `Roma, Lazio, Italia` becomes `Rom, Latium, Italien` under Deutsch without typing anything again — and if that lookup fails the card says so and keeps the old name rather than emptying the field. Languages are deliberately **not offered when the panel cannot draw their answers**: both the unit's fonts carry exactly 95 glyphs (U+0020–U+007E), so every tag on the list was probed live against five names and required to come back foldable into that range. That is why `sr`, `ru`, `uk`, `el`, `he`, `ar`, `hi`, `th`, `ja`, `ko`, `zh`, `fa`, `ur` and friends are absent — Serbian included, because the gazetteer answers Serbian in Cyrillic despite its own Latin alphabet. Offering them would promise a name and deliver a coordinate pair. The list is app data, never fetched (rule 19); an old stored tag that is no longer offered is shown as the raw tag, because that is the truth about a setting the current list cannot honour.

**Per unit identity, not per link.** The cache row is keyed by `UnitIdentity.key(mac, bleAddress)` — the same key as the trip files and the recorder's session row — so a re-pair does not restart a drive's weather history and a second car on the same phone never inherits the first one's position. Deleting a card clears its weather row and its in-memory frame, beside its session row (`ConnectionViewModel.deleteVehicle`); the typed city survives, because it belongs to the owner and not to the unit.

### Photos: pick, crop, one JPEG per vehicle

The editor hands a picked image to `vehicles/PhotoCrop.kt`, which writes one JPEG per vehicle into `Documents/Dashboard++/vehicles/` (`v1.jpg`) - beside the drive logs, for the same reason; there is no separate thumbnail file. Every JPEG lands through a staged `.jpg.tmp` in the same folder and a rename onto the final name, with a `finally { delete() }` behind it: the target's parent is never created (a card with a photo whose folder vanished is a bug, not a state to write off), and a half-written file is never left where a reader could open it. A camera capture is staged in the app's **cache** under `captures/` and handed to the camera app through `FileProvider` (authority `${applicationId}.fileprovider`), whose roots are declared in `res/xml/files_path.xml` - `exports/` for the generated GPX, `captures/` for the scratch JPEG, `Documents/Dashboard++/trips/` and `trips/` for the CSVs, and `Documents/Dashboard++/vehicles/` so a card's picture sits under a declared root too, even though nothing hands one out today (see *Sharing a drive*). The names have to agree: `getUriForFile` throws for a file under no declared root, which the store reports as "no camera" rather than launching an intent for a picture nobody could read back - `AppXmlWiringTest` fails if either side drifts, and it also reads the manifest and the XML directly, in plain JVM, because there is no Robolectric in this project.

Deleting a card deletes its JPEG, and the id that named it is never handed out again: card ids double as trip tags (`#vehicle=v1|...`), so a new vehicle wearing a dead card's id would inherit its drives.

**The editor is built like the rest of the app** (`ui/screens/VehicleEditorScreen.kt`): a page-black sheet rather than the overlay glass, so the garage behind it cannot read through the form; the page's `h2` in its gradient, with the live name and type in the `ip-banner` pill under it; and four `.card`s — PHOTO, VEHICLE, DASHBOARD (the read-only MAC / pairing / firmware evidence) and DELETE, whose heading alone is red — instead of one undifferentiated stack of labels. The photo card pairs a 120 dp well with its `CHOOSE PHOTO` / `TAKE PHOTO` doors, and shows `RE-FRAME` / `REMOVE` only when there is a picture to act on. SAVE and CANCEL are a pinned footer outside the cards' scroll, so a filled form or an open keyboard cannot put the two ways out of the editor below the fold. The sheet consumes the system bars and the IME through `safeDrawingPadding` on its wrapper, and API 29 and below additionally resize the activity for the keyboard (`android:windowSoftInputMode="adjustResize"`, where the platform default panned instead); either way the footer stays above the keys, and the cards scroll in what is left.

### The garage: one JSON file the owner can open

Every vehicle card lives in one document, `Documents/Dashboard++/vehicles.json`, written by `vehicles/GarageFile.kt`:

```json
{"version":1,"nextSeq":7,"selectedId":"v3","vehicles":[ {"v":"v1","id":"v3", ... } ]}
```

It used to be a preferences DataStore - a `vehicle:<id>` row per card, plus `vehicle:last` and `vehicle:nextseq` - and the move is not decoration: the garage is now something the owner can back up, read and repair, in the same folder as their drive logs, and it is written by code that can be tested off-device. `VehicleCodec` is reused per record, unchanged, so a record means the same thing in either container. `nextSeq` is the card-id counter (its job is to survive a delete: a freed row never reissues its name), and `selectedId` is the card the garage opens on.

**A file it cannot parse is never written to.** A truncated `vehicles.json`, a `version` this build does not know, two cards sharing an id, or one record that will not decode, reads as damage: the UI shows an empty garage (there is no safe way to draw a document the app does not understand), `put`/`delete`/`select` refuse, and the editor says so in one sentence that names the file - because the alternative, writing an empty garage over someone's cards to "fix" a typo, is the one failure a storage layer is not allowed to have. An empty garage is now said out loud too: with a damaged file the vehicle page stops reading *Nothing has been met yet* (a sentence about a phone that has never paired, which is a lie about a phone that has) and says in amber that a file is there, that this build cannot read it, and that the app will not write over it - the reason string from `GarageRead.Damaged` is carried by `VehicleStore.damageNote()` and printed in that line, so a file from a newer build reports the version the file itself claims (`VehicleCodec.textOf()` keeps the file's own digits; interpolating the parsed number directly used to print `VehicleCodec$Num@47e2e487`). Bookkeeping is treated more gently than cards: a broken `nextSeq` restarts above the highest id in the file, and a `selectedId` naming a card that is not there simply selects nothing.

Writes go through `<file>.tmp` and a rename, so a reader never sees half a garage, and a failed write leaves the previous file byte-for-byte in place - which is the only reason "nothing on disk changed" is a truthful sentence. The garage is process-wide state behind a `Mutex` (one in-memory copy, one writer), because `VehicleStore` is constructed by two ViewModels and two copies of a garage would be two writers overwriting each other's cards. `VehicleOrderTest` still tests ordering and id allocation as pure functions; `GarageFileTest` tests the format, the damage rules and the atomic writer against a real temporary folder.

There is **no migration** from the old private store, and that was a decision, not an omission: the app has no way to tell "this user upgraded" from "this user cleared the folder on purpose", and silently copying an old garage into the shared one would overwrite cards the owner deleted on purpose. The upgrade path is to clear the app's data once, or to move `vehicles.json` in by hand.

### Storage: the folder the owner can open

`storage/AppRoot.kt` answers one question for the whole app - where do my files live - and everything else asks it. The answer is `Environment.getExternalStoragePublicDirectory(DIRECTORY_DOCUMENTS)/Dashboard++/` (never a hardcoded `Documents`, which would break on a device whose public directory is mounted elsewhere), holding `trips/`, `vehicles/` and `vehicles.json`, all three named once in that file. When All files access is not granted, or the shared folder cannot be created, the same three names resolve under `getExternalFilesDir(null)` instead - the app's private folder, where writing is always allowed. The two roots are deliberately shaped alike so that switching is a matter of which root is named, and nothing in the app knows the private path: `AppRootTest` pins that parity, and a trip path carrying `Android/data` fails the suite.

The grant is a different thing per Android version, and both halves are declared. **From API 30 (Android 11+)** it is `MANAGE_EXTERNAL_STORAGE`, which **no dialog can request**: the app sends the owner to the system's All files access page (and falls back to the all-files page, then to the app's details page, because some devices route the first action nowhere), and `Environment.isExternalStorageManager()` - API 30+, which is why it sits behind an `SDK_INT` check - reports the answer, along with `Environment.getExternalStorageDirectory()` writable, which is the part that actually decides whether a drive will be recorded. **On Android 8.1 through 10** it is `WRITE_EXTERNAL_STORAGE`, which the app asks for itself in the system's ordinary dialog at first launch: on 8.1/9 because scoped storage does not exist on those devices, on Android 10 because the manifest carries `android:requestLegacyExternalStorage="true"` and Android 10 honours that flag whatever an app targets - measured 2026-11-06 on a Mi 9 Lite (MIUI 12) and a Galaxy Tab A at `targetSdk 35`, both reporting `appops … LEGACY_STORAGE: allow` after install and both creating and writing `Documents/Dashboard++/trips` once the dialog was allowed (on the tablet, `Documents/` did not exist until the app made it). The permission is capped at `maxSdkVersion="29"`, because past API 29 it grants nothing to this app and an uncapped declaration is a promise the listing makes to users whose devices ignore it. `AppXmlWiringTest` pins the block both ways - the permissions, the cap and the legacy flag. The app still declares none of the Wi-Fi-era permissions.

**Both states are said out loud, because a silently-degraded folder is how a user loses a drive.** App Settings has a **Trips & Storage** dropdown group - one group holding the recording switches (only the **START** control on the Live and Trips pages writes the AUTO-START value - STOP ends the drive and touches nothing, since 2.0.7/180 - and the note under the row says so), the **SYNC TRIP WITH DASHBOARD** switch (since App 2.1.4/214: **on by default** - a manual START resets the unit's trip, and a unit trip reset (GPIO25 or RESET TRIP) starts a new app trip; a restart, a reconnect and the auto-start lane reset nothing, so the recorded drive continues where it left - see *Trip log: one file per drive*), the **ROUTE QUALITY** slider (since 2.0.9: how hard the live route line keeps its shape - full quality pins the thinning tolerance at 2 m where it never climbs and budgets 1 000 000 positions, enough for 10 000 km; recorded trip files are unaffected, every fix still reaches the CSV, and a drive picks the value up when it opens), the **AUTO QUALITY** switch (since 2.1.4: whether a trip page that cannot hold **20 fps** may spend a coarser rung of its own route, **on by default** - it changes the drawn line and nothing else, so the file on disk, the Trips thumbnail and the live line are never affected), the drive actions, and this storage half: the folder in use, how many trip files and cards are *in that folder*, a tail admitting the drives the Trips list shows from somewhere else (`+ 5 trip files in the app's own folder`, or *in another folder* when a revocation left them in Documents), free space, and a button, because every Android version the app runs on has a way in. `AppRoot.grantPath(sdkInt)` answers `ALL_FILES` (API 30+, where the answer is a settings page the app can hand them) or `RUNTIME_PERMISSION` (API ≤ 29, where the answer is a dialog the app can raise), and every storage sentence in the app is a pure function of that answer (`storage/StorageCopy.kt`). The card reads `STORAGE ACCESS GRANTED` when the folder is open, `GRANT STORAGE ACCESS` from API 30 up and `ALLOW STORAGE` below it - two different verbs for two different actions, and the second one is the system's own dialog, raised on the owner's behalf from the page they are already standing on. What the copy never does is point at a switch the version does not have: an Android 10 owner sent hunting for *All files access* finds an app-info page offering AUTO-START, Displays and Manage Space, which is what the old sentences did to the owners of a Mi 9 Lite (MIUI 12) and a Galaxy Tab A 10.1. The Trips header and the Trip detail page pick their sentences from the same table (and count with the same helper, so a header cannot say `1 drives`); and since V2.1.3 the Trip detail page names the folder it opened a drive from in one line above **DELETE THIS TRIP** (`CSV: Documents/Dashboard++/trips/`), because one install can hold drives from both. (Before this release the manual promised a *Shared from* / *Copy path* pair that the page never had — corrected here rather than left to be rediscovered.) Recording, sharing, photos and the garage all keep working in the private folder - only the visibility changes.

**One install, two folders, both read.** The recorder writes where the grant says to write. It used to be that the Trips list read only the folder in use, so granting storage access - or revoking it - made old drives disappear from the app while they stayed on disk, which reads as deletion. `TripStore.dirs()` now lists both roots (the folder in use first, then the private one; deduplicated by canonical path, because with no grant the two names resolve to the same directory), and the Trips header adds a line naming the folder the drives it is *not* writing to hold, so the count in the header and the folder in the line above cannot disagree. Nothing is copied or moved: the recorder still writes to one folder, the list simply reads both shelves. Nothing migrates on the app's own initiative, for the same reason the garage does not (see *The garage*): the app cannot tell an upgrade from a deliberate clearing, and quietly copying files between the two roots is how a user ends up with two of each.

### The map ground the app draws on

Since 2.1.1/198 the basemap is a **choice the owner makes**, not a constant in a map file (maintainer: *"add different map styles and allow the user to choose between them in the app settings"*), and since 2.1.1/200 the question *"are there more map styles to add?"* has a measured answer in the list: **ten grounds**, one `MapStyle` record each, and a style is a tile server **plus the ink decisions that go with it**. The order below is `MapStyles.ALL` — the order the Live page's rail cycles through, and a new ground is inserted **beside the family it belongs to**, not appended, because an owner who has learned "the press after Satellite is the one with labels" should still find it there: `osm` **OpenStreetMap** (`tile.openstreetmap.org`, the shipped default, carrying exactly the wash this page had before, so an owner who never opens the picker sees the map they already have), `quiet` **Quiet** (Wikimedia's own OSM renderer — same data, less ink, lighter wash), `dark` **HUD Dark** (the *same* OSM tiles through a `ColourMatrix`, built for this dashboard's palette), `graphite` **Graphite** (Esri World Dark Gray Base — charcoal streets, ceiling **z16**), `street` **Street Atlas** (Esri World Street Map), `satellite` **Satellite** (Esri World Imagery), `hybrid` **Hybrid** (that same aerial image with Esri's transparent reference overlays laid over it — the labels back), `topo` **Terrain** (OpenTopoMap, contours and hillshade, ceiling **z17** — the source's own), `esritopo` **Relief** (Esri World Topographic Map: contours, spot heights and shaded relief, ceiling **z19** — it keeps zooming where Terrain stops) and `none` **HUD Ground** (no tiles at all: the drive on the app's own black, and nothing to fetch). Every one of them is **keyless**: no API key, no account and no token anywhere in the tree, so the tile lane stays an anonymous HTTP read and `AGENTS.md` rule 21 has nothing to bite on — and `MapStyleContractTest.noSourceAnywhereAsksForAKey` fails the build over a `key=`/`apikey`/`token` in any URL, style **or layer**.

**Which candidates did not make it is a measurement, not a taste call** (probe pass, 2026-11-22, every host fetched through the app's own tile User-Agent, then read back from the saved bytes): **CARTO** is unchanged and still out — since 25 September 2026 `basemaps.cartocdn.com` answers a keyless request with one placeholder image, byte-identical at every zoom, ETag prefixed `wm-`, which makes it a keyed source. **Stamen / Stadia**'s legacy host answers `503` with no key. **OpenRailwayMap** no longer resolves at all. **Waymarked Trails** serves real ink only to z16 and a placeholder beyond it. **National Geographic** serves the same kind of placeholder keyless. And the vector route stays the door that cannot be opened from here: OpenFreeMap serves free dark *vector* tiles and osmdroid draws raster only, so that is a renderer swap, not a style.

**The zoom ceilings are byte signatures, not folklore.** Every Esri host in the catalogue answered the same two out-of-range probes in one of **three** shapes, and the three mean different things, so each is hashed rather than eyeballed: a **2,521-byte grey card** (`c0d6b6be`) is a source that has run out of generations — a real ceiling, and the app must clamp for it (that is how the Canvas dark base behind **Graphite** was found to stop at **z16**: Milan, Berlin, New York and open country all answer z17 with the same card); a **2,420-byte flat single colour** is the basemap's *own* featureless tile for open country, which is a correct answer at any depth and must **not** be clamped for; and an **872-byte all-transparent PNG** is a reference layer saying "nothing here", which needs no clamp at all — measured the same way, Esri's roads layer is real to z18 over Milan (5.9 KB) and z19 over Berlin (6.0 KB) and answers z17+ over open country with that transparent tile. From that: `graphite.maxZoom = 16`, while `street`, `satellite`, `hybrid` and `esritopo` all hold **z19** — Relief's own proof being Milan z18 at 8.1 KB and Berlin/New York z19 at 7.5 KB / 8.8 KB. One earlier claim from this project did not survive the same probe and is retracted: **Street Atlas does have tiles above z16** — Berlin at z19 is 12,319 B of ink and NYC 9,419 B. The blank that had been taken for a ceiling was (a) an empty-area tile of shape two and (b) a bug in the probe itself, which passed longitude where the template wanted latitude and so fetched Togo while claiming Milan. The rule the retraction leaves behind: **a "this host stops at zN" claim needs a hash, a coordinate, and a second coordinate.**

One cache detail is load-bearing beyond looks: `MapStyle.sourceName` is osmdroid's **tile cache key**, so two styles may share it **only** when they fetch the same image — which is why HUD Dark names itself `Mapnik` exactly as OpenStreetMap does (a tinted copy of a planet is not a second planet, and re-downloading one to tint it would be absurd), while two styles with *different* URLs under one name would quietly serve one provider's tiles under another's label. Since a ground can now stack layers, the same rule reaches them — and Hybrid itself borrows Satellite's `EsriImagery` key **on purpose**, because it fetches the same aerial image and a second copy of the world's satellite photography under a second name would be the waste this rule exists to prevent. `MapStyleContractTest.aCacheKeyIsSharedOnlyByStylesDrawingTheSameTiles` walks both collections at once, every style and every layer, so a layer that starts sharing a key with a different host — a road-label tile filed under the imagery's key would show a name pasted on a field — fails the build the same way a style would. What that key is a key *inside* was measured on the bench rather than assumed: osmdroid 6.1.20 keeps every tile in **one SQLite file** — `files/osmtiles/cache.db`, 27.4 MB holding 2,533 tiles, columns `key`/`provider`/`tile`/`expires`, the key packing `z/x/y` as `((z·2^z + x) << z) + y` (read off `SqlTileWriter.getIndex`, and confirmed by decoding every row of a real cache back to the demo circuit's tiles) with `provider` carrying this name. There are **no per-style folders**; one file answers for every ground and every label layer in the catalogue — measured again after the three new grounds went in: the same store holding **3,590 tiles at 46.4 MB**, with `EsriRefRoads` (94 tiles, 1.16 MB) and `EsriRefPlaces` (94 tiles, 0.25 MB) filed in it beside the basemaps' own keys. One detail of that dump is recorded so the next reader does not chase it as a regression: **224 of those rows carry a `NULL` `provider`**. They are not the label layers — both of those are accounted for, row for row, in the parentheses above — and nothing in this release writes them or changes them. What does write them is not established here; it is a fact about osmdroid's writer, not about the catalogue.

The choice lives where the app's own choices live: App Settings → **Live Map** (a new dropdown group, `map` in the page's one-open-at-a-time rule, `ic_app_map` badge) → **MAP GROUND**, a `HudSelectMenu` over `MapStyles.ALL`, with the style's own one-line sentence and its provider's credit under it. It persists in `trip_settings` as `map_style` (`Stores.kt`: `KEY_MAP_STYLE`, `mapStyle`, `setMapStyle`), is warmed during the splash (`MainActivity.warmPreferences()`, so the first map of a cold start does not draw the default and swap a beat later), and is mirrored into the process-wide `MapStylePref` both by that boot seed and by a `LaunchedEffect` in `ConnectedTabs.kt`, so a write from anywhere moves the mirror. Both map holders read it as state — `val style = MapStylePref.current` — and re-apply on change, so a pick made on the settings page moves a map that is already on screen. `MapStyleSettingTest` walks that five-file lane by source text and fails if the row leaves App Settings, if the store stops being warmed, or if either map picks a tile source or a zoom ceiling for itself again.

The ground also changes **under the finger, on the map itself** (maintainer: *"add a map icon in the live map that allows the user to change map style in realtime"*). The fourth mark at the bottom of the Live page's `HudRail`, under the zoom steps, is `HudIcons.Layers` — a sheet over a sheet, ledger id `action.map-ground`, because every glyph the HUD paints is registered and geometry-tested before it is allowed on screen (`HudGlyphGeometryTest`: the two rhombi hold an even 2.38 units of daylight at the seam, and the mark carries no closed `Z`, which no line glyph on this HUD may do). It lives on the rail rather than in its own floating island for one structural reason: that rail is already the page's only map-control surface, the one thing a driver finds by feel in the right-hand margin, so the ground joins the control the driver already reaches for instead of teaching a second place to look. Its `content-desc` says what it will do and what is laid now — `change the map ground (now Satellite)` — and the rail, which was page-centred with three marks, stays page-centred with four: the block grows by one 48 dp row and re-centres itself (`HudRail`, `LiveHud.kt`). One press lays the **next** ground in `MapStyles.ALL` order and wraps at the end (`MapStyles.nextAfter`), so ten presses are one tour and back; it writes **both** doors the settings picker writes — `MapStylePref` for the map under the finger, `RecorderSettings.setMapStyle` so the choice outlives the drive and the settings row shows it. A press is therefore a real setting change, not a preview, and `MapStyleSettingTest` fails if the rail ever starts writing only one of them. Since the glyph can say "ground" and cannot say *OpenTopoMap*, the name it laid appears for **2.4 s** (`GROUND_NAME_MS`) as a glass chip beside the mark and then puts itself away; it is never stored, because a name that outlived the press would be a claim about a map somebody else has since changed. The chip is deliberately **not** in the map's `touchRefusals`: it is not a control, so a swipe that starts on it pans the map, exactly as one that starts on the credit chip does. `MapStyleContractTest.theLivePageCycleWalksTheCatalogueAndComesBackAround` pins the order and the wrap, so a style inserted into the catalogue cannot silently drop out of the tour.

**Both directions were read off the phone, not inferred.** Seven presses walked the whole catalogue and came back around — `Street Atlas → Satellite → Terrain → HUD Ground → OpenStreetMap → Quiet → HUD Dark → Street Atlas` — each one naming its ground in the mark's `content-desc` and showing that ground's own credit line under it (`© Esri, Maxar, Earthstar Geographics` under Satellite, `© OpenStreetMap contributors © OpenTopoMap (CC-BY-SA)` under Terrain, `No basemap — this drive is drawn on the app's own ground` under HUD Ground), so Street Atlas, the one ground never exercised in the 198 session, is now exercised too. The chip was empty four seconds after a press. The choice then survived `am force-stop` and a relaunch, and App Settings → **Live Map** → **MAP GROUND** read `HUD Ground`, which the rail had written. And the other way: picking **Terrain** in that menu moved the rail mark's label to `Terrain` and the map's credit to OpenTopoMap while the Live page was still open — the mirror is one value with two hands on it, which is the whole reason the rail reads `MapStylePref.current` for its label instead of keeping a `var` of its own.

**The 2.1.1/200 walk re-ran that tour over ten grounds, and the new ones earned their places.** On the Mi 9 Lite (`pyxis`), demo telemetry, the picker listing all ten with each ground's own sentence and credit: the rail cycle produced `Terrain → Relief → HUD Ground → OpenStreetMap → Quiet → HUD Dark → Graphite → Street Atlas → Satellite` in ten presses' order with Hybrid confirmed alongside, every press naming itself in `content-desc`, and the credit line changing with the ground — Graphite under `© Esri, HERE, Garmin · © OpenStreetMap contributors`, Relief under `© Esri, HERE, Garmin, USGS, GEBCO · © OpenStreetMap contributors`. Relief drew contours and spot heights where the demo circuit runs into the hills, and it kept taking deeper levels where **Terrain** stopped. Graphite drew the charcoal base — Esri's own faint road linework and almost no text — and no labels of any kind, including none left behind: switching **Hybrid → Graphite** leaves no street name, no place name and no ghost of the aerial image, which is the teardown working, and the switch **Graphite → Hybrid** brings both label layers back in the same session. The detail page was opened on Hybrid after that, so the drive's `clear()`-and-`restoreChrome()` path ran with a stacked ground, and the trip came back with its imagery, its street names and its START/END pins all present. The pick again survived `am force-stop`, and the two directions were read again rather than trusted: the rail parked on Quiet showed `Quiet` on the settings row, and picking **Relief** on that card moved the rail's label to `Relief`. No FATAL, ANR or crash-buffer entry for the package across the whole session.

**What Hybrid costs, stated because it is not free.** A stacked ground is a tile fetch and a half more: one screen asks for **three requests per tile** instead of one, and at Milan z15 the bytes measured **~35 KB of imagery + ~31 KB of road labels + ~0.9 KB of place labels** — about **2.3× Satellite**, since the road overlay is not a thin coat of text but a full cartographic layer with its own casing and shields. The store pays for it too: the bench cache that walk left behind held **3,590 tiles / 46.4 MB**, of which the two label layers were 188 tiles, and the byte histogram proved they carry ink rather than the transparent placeholder (84 of 94 road tiles and 66 of 94 place tiles above 900 B). **What it does not cost is frames — and the honest version of that sentence is a null result, not a clean one.** Interleaved 12 s `gfxinfo` windows with the recorder running, alternating Satellite and Hybrid: Satellite **666 frames / 39.94 % janky, 659 / 55.54 %, 660 / 29.70 %, 665 / 30.23 %**; Hybrid **667 / 68.82 %, 667 / 54.27 %, 674 / 36.35 %, 665 / 69.77 %**. The two grounds sit in the same band and overlap, so the label layers cannot be separated from the cost the aerial image already had on this phone — which is the useful conclusion, and the confound is named: every window here was a partly-cold cache, so the view was decoding a screenful of PNGs while the drive line grew. Anyone tempted to "optimise" the label layers first should read these four pairs again.

**One thing the bench caught that is nobody's bug and everybody's policy.** Cycling grounds quickly — ten of them, each asking for a fresh screenful — got the **Quiet** ground's host to answer a run of tiles with `429 Your bot is making too many requests. Please reduce your request rate` (osmdroid logs it as `Problem downloading MapTile: /16/34463/23412 HTTP response: …`, and the same host had throttled the probe pass the same morning). Nothing in the app retries in a burst, osmdroid's own cache holds what did arrive, and a drive never cycles grounds at that rate — so this is a rate question about the tile lane, not a defect in the ground. It is recorded here rather than silently fixed because the honest fix is a **policy** one (Wikimedia's tile usage policy asks for a descriptive User-Agent carrying a way to reach the operator, and our lane sends one descriptive string for every host — `OsmdroidSetup.USER_AGENT`), and whose contact details go in a shipping app's User-Agent is the maintainer's call, not an agent's.

Proving a 2.4 s chip from a bench is its own lesson, and it is written into `LiveTab.kt` and pinned by a test so the next person does not relitigate it. `uiautomator dump` waits for a window that never goes idle on this page (the map moves the arrow every fix), so a dump costs **2-3 s** and its snapshot lands whenever it lands; a dump fired "450 ms" after a press is usually reading a tree two seconds on, and reports nothing. That read as "the fade is hiding the node from accessibility", and the fade came out; re-running the **identical** burst against both builds gave the same answer on each — twelve dumps after presses caught the name once on the faded build, once, in the same position of the sequence, on the build with no transition (bench, 2026-11-22, `text="Street Atlas" bounds="[724,1098][876,1127]"`). The name is exposed either way; the instrument was the problem. The fade is back — it is the page's own motion language — and the honest probe is a burst across the window, with the rail's `content-desc` read alongside it, since that names the same ground and never races a timer.

What a style carries is more than a URL: its own zoom floor and ceiling, its tile filter, its wash and its casing, and the attribution sentence the `MapCredit` chip draws. The order `MapStyleApplier` (in `ui/map/MapChrome.kt`) applies them in is not free — **tile size, then zoom bounds, then the source, then the filter, then the label layers, then the ground overlay above them**. The bounds must precede `setTileSource` because that call ends in `setZoomLevel(mZoomLevel)`, which clamps against whatever bounds the view already had — a view still holding a 19 ceiling when Terrain goes in is left pointing at a level with no tiles, and the owner sees a grey box rather than a mountain. `none` switches `TilesOverlay.isEnabled` off, which is the only reliable way in 6.1.20 to stop all tile fetching. And the credit rides at the map's bottom-left corner, on the map's own ground and lifted by the same inset as the `RE-CENTER` note: the tile policies ask for attribution where the tiles are seen, and it is a string in the catalogue, never a fetch.

**One ground is not one tile server.** Hybrid's value over Satellite is the *labels*, and a label on a raster basemap is not an ink decision — it is a second fetch from a second host, so it cannot live in `MapStyle`. It is `MapTileLayer` in `MapStyles.kt`: a fetch, with its own source, ceiling, cache key and credit, hanging off `MapStyle.overlays`. It is deliberately **not** a style, and two guards say so — `MapStyleContractTest.aLayerIsALayerAndNeverAGround` refuses a layer in `MapStyles.ALL` (it would land in the ground picker as a basemap-less entry the owner would read as broken), and `MapStyleSettingTest.aGroundStackingLabelsDrawsThemUnderTheWashAndLetsThemGo` refuses a style that draws its labels **over** the wash or over the vectors. The second is the design, stated in `MapChrome.kt`: the manager is asked for the ground at its insertion index, the label layers are inserted in catalogue order **under** it, and the drive goes in at `lineInsertAt` (read live as `layers.size + 1`, never a hard-coded 1) on top. That makes the cockpit wash scrim a label exactly like it scrimmed the road that label names — which is the whole argument for Hybrid over satellite-and-eyeballing it.

A detail nobody will report as a bug if it gets lost: a layer's `TilesOverlay` must load with **`Color.TRANSPARENT`** for its loading colour and line. `TilesOverlay`'s default is `Color.GRAY`, so a loading label layer would paint an ordinary grey brick *between* the tiles of an aerial image — a hole in the imagery that reads as a broken map rather than as a layer that has not arrived, which is why this app's label layers draw nothing until they have something, and why `MapStyleSettingTest.aGroundStackingLabelsDrawsThemUnderTheWashAndLetsThemGo` pins the property on the *new* overlay rather than trusting the look. And when the ground changes, the layer's provider is torn down through `detach()` — the door `MapView.onDetach` itself calls: `MapTileProviderArray.detach()` walks every module provider's `detach()` and clears the in-flight map, and the storage provider's unregisters the broadcast receiver it registered. Two sentences this release wrote down first and the 6.1.20 bytecode corrected, recorded because both are the kind of confident claim that gets copied. **(1) There is no `dispose()` to reach for instead.** `MapTileProviderBase` declares `detach()` and `clearTileCache()` on this path and nothing else — the second door everyone expects is not in the artifact. **(2) Nothing in the teardown closes the tile database, and the app depends on that.** `SqlTileWriter.mDb` is a **static** field opened once behind a static lock, and `SqlTileWriter.onDetach()` — the one hook `MapTileDownloader.detach()` calls on its writer — is an empty method, `0: return` in the bytecode. So a ground change cannot empty another map's cache; the shared store survives every press of the rail. The same `MapTileProviderBasic(view.context, source)` that feeds the layers is what puts their tiles there: the two-argument constructor hands a **null** writer to the three-argument one, which fills it in itself (`SDK_INT < 10` gets the file-per-tile `TileWriter`, everything since a `SqlTileWriter`), so on any phone this app runs on a label layer is cached by the same writer as the ground under it. Proof from the phone rather than from the bytecode: the tile store the bench session left behind — a session that had visited most of the catalogue and passed through **Hybrid** twice, with the label layers torn down and rebuilt between — held **3,590 tiles in one 46.4 MB `cache.db`**, with 84 of the 94 `EsriRefRoads` rows and 66 of the 94 `EsriRefPlaces` rows carrying real ink. What that teardown does leave in `logcat` is osmdroid's own debug line `TileLoader failed to load tile due to mWriter being null (map shutdown?)`: an in-flight tile landing after the provider that asked for it was detached, which is the correct outcome (nobody wants it any more, and whoever wants it next will fetch it) and a line that simply becomes common now that changing the ground detaches providers.

The cockpit wash moved with it. It used to be two static full-screen rects painted by Compose **over** the map slot, which dimmed the drive's own cyan line and the START/LIVE markers along with the tiles, and wore one pair of numbers asked to suit pale streets and aerial imagery at once. It is now `MapGroundOverlay` in `ui/map/MapChrome.kt` — an osmdroid overlay re-inserted at index 0 of the overlay manager, so it sits **above the tiles and below the vectors** — and its `scrim` and `vignette` are per-style fields, from `0.18`/`0.55` on OpenStreetMap (the shipped look, kept exactly) down to `0.05`/`0.35` on Satellite, where imagery is already the darkest and busiest ground on the list and a heavy wash only muddies it. Both holders insert their route pieces at `chrome.lineInsertAt` (1) instead of 0. And because the cyan line has no edge against either aerial imagery or a dark ground, every route piece in `LiveRouteMap.kt` draws a **casing**: a real second `Polyline`, mirrored point-for-point and wider than the route by `MapCasing.extraDp` — dark ink on a pale map, darker and wider on imagery, a translucent cyan bloom on a dark ground — because osmdroid 6.1.20's polyline has exactly one paint (`getOutlinePaint()` and nothing else), so a casing costs one more path per recorded piece and is spent only on maps big enough to show it.

Two maintenance doors come with the ground: `OsmdroidSetup.clearTileCache()` deletes what the tile store holds, and **CLEAR TILE CACHE** on the Live Map card offers it behind a confirm dialog (deleting every cached tile should not be one careless tap deep, and the card's own note says what it holds). Since the grounds share one database, the door is one: a clear empties every style's tiles at once, and the next pass over that ground fetches from whichever server is in use. It reports **bytes, not tiles** — the store is a database, so the first version of that sentence counted *files* and told the bench it had removed `2 cached tiles` when the truth was **27.4 MB** (measured 2026-11-21). And because the trip detail map redraws its track by emptying the overlay manager, `MapStyleApplier.restoreChrome()` puts the ground — and since 2.1.1/200 the label layers that belong to it — back afterwards: a `clear()` is not a style change, and a map that lost its wash or its labels mid-redraw is a bug nobody would name as one. The name says that now; it was `restoreGround()` while there was only ever one thing to put back.

The style with **no** tiles is not a void, either: `MapGroundOverlay` paints the ground itself for it — the HUD's recess colour with a hairline grid — and that grid is deliberately **screen-fixed**, because a grid that scrolled with the geography would read as terrain the app does not have, while this one reads as the same inset tile the Trips cards' `RouteSketch` is drawn on. Nothing in the overlay is built per frame: `rebuild()` runs when the drawn rectangle changes (once per rotation at most), and a frame after that is two `drawRect` calls, or one fill, one path and two rects. That discipline is not decoration — this overlay sits in the Live page's draw path, where one second of frames measured **361 frames with 126 over the deadline**.

**Why the zoom is measured in two worlds.** The maintainer's next ask was that the zoom "rest in the centre with a continuous fix" and that tiles be "sized to the maximum to avoid pixelation during a continuous zoom", naming `movementMode = POSITION`, `setZoomWithCenter(true)`, `setTileSizeMultiplier(2.0)` and `setTilesScaledToDpi(true)`. Checked against the artifact this app builds against (`org.osmdroid:osmdroid-android:6.1.20`, also the newest published release, and against osmdroid's current `master`): **none of the first three exist**, and the fourth does the opposite of what is wanted. The centre-lock was never the problem — `setZoomLevel(double)` keeps the fraction and re-anchors on `projection.currentCenter`, the pinch keeps a continuous scale factor, and `zoomToBoundingBox(animate = true)` animates fractionally. The problem is what a level *fetches*: `TilesOverlay` always asks a host for `TileSystem.getInputTileZoomLevel(zoom)`, which is `floor(zoom)`, and stretches the answer by `2^(z − floor z)`; on this phone `setTilesScaledToDpi(true)` has already sized the *global* tile to `density · 256 · tilesScaleFactor` (704 px for a 256 px delivery), so every fractional level was enlarging an already-enlarged tile. `setTilesScaleFactor(2.0)` makes that number bigger still.

So the fix is the only knob 6.1.20 has, and it lives in one place: `MapZoom` in `ui/map/MapStyles.kt`. `MapStyleApplier` calls `setTilesScaledToDpi(true)` then `setTilesScaleFactor(0.5f)` — half the DPI world per level — and every level the app decides is translated through `MapZoom.toView` (+1) on the way into a view and `MapZoom.fromView` (−1) on the way out, including the view's zoom bounds (`viewMin`/`viewMax`, the ceiling held a hair under the source's own so `floor` never asks a server for a level it does not have). The result: the same ground at the same apparent scale, but every level — whole or fractional — asks its host for **one tile generation deeper** and draws it at half size, so a tile is never blown up at any point in a continuous zoom. The rule this imposes on future changes is stated in the file and pinned by tests (`MapStyleContractTest.everyLevelAsksItsHostForOneGenerationDeeper`, `aViewNeverAsksASourceForALevelThatSourceDoesNotHave`, `MapStyleSettingTest.zoomLevelsAreTranslatedToTheDeeperTileWorld`): **a level in the interface is not a level in a view** — decide a level in owner terms, translate at the boundary, and only `MapStyleApplier` is allowed to write osmdroid's one global tile size, because a second writer silently changes every other map in the process.

The claim was then proved on the bench the only way that counts — by reading what the phone actually stored. With the tile cache emptied over the demo circuit, `cache.db` filled with **z16** rows at the follow level (owner 15.0 → view 16.0); three rail presses to owner 18.0 → view 19.0 left rows at **z17, z18 and z19** — every stored PNG the full 256 px the server sent, and **not one z14 or z15 row in the database**: the app never asks a host for the shallow generation. Terrain proved the ceiling from the other side — its rows stop at **z17** in the same file where the two uncapped sources went to z18 and z19, and parked at `viewMax` 17.999 it still drew those z17 tiles (enlarged, no loading tiles, no grey wall), while Satellite's `provider` column showed the same one database serving aerial imagery under its own key.

### Sharing a drive

Sharing does not copy a drive. `trips/TripExport.kt` hands `FileProvider` the trip file where it already is and grants read access to it, so the owner gets `trip-20261108-175512-001.csv` under its real name instead of the `document-1.csv` a bare `ACTION_SEND` produces; the name is carried in the intent's `EXTRA_STREAM` label because some receivers show it and others show the last path segment. Only the generated **GPX** is built, into `cacheDir/exports/`, and `prune()` keeps that folder bounded (five files, one day) the same way `VehiclePhotoStore` bounds `captures/`. A drive still being written is shareable: the grant is read-only, and the recorder holds its own open `RandomAccessFile`, which Android's permission model does not disturb. The two roots that make this work - `Documents/Dashboard++/trips/` and, for the degraded case, `trips/` - are declared in `files_path.xml` and cross-checked against `AppRoot`'s constants by `AppXmlWiringTest`.

### Updating the app itself

The app's own half of App Settings' **Updates** dropdown group — the other half pushes the unit's firmware — fetches the app's own `app-debug.apk` from this repository's GitHub releases (`update/FirmwareReleases.kt`, one of the app's two OkHttp-using files) and hands it to the system package installer. `update/AppUpdate.kt` owns the state: a silent check at startup plus an explicit REFRESH, **newest release only**, and only when its tag is newer than the running `versionName` under the same dotted-number comparator the firmware dropdown uses — a downgrade is never offered, because the installer would refuse it anyway. DOWNLOAD fetches into `cacheDir/apk/` (size-capped, length-checked against the advertised asset, reused without a second fetch, one APK kept); INSTALL publishes that file through FileProvider — the `apk/` cache root in `files_path.xml`, pinned to `AppUpdate.APK_DIR` by `AppXmlWiringTest` — and starts the installer's own confirmation.

Two things the card cannot promise and says so. **`REQUEST_INSTALL_PACKAGES` is a special access**: no dialog can request it, so until the owner grants it on the system page the primary button is **ALLOW INSTALLS**, the same jump shape as the Storage card's grant, re-checked when the app resumes. And the released APKs are debug-signed: an update installs in place, data kept, only when it carries the same signing key as the running app — an APK from another machine needs an uninstall first, and the installer, not this card, is the verifier (`AGENTS.md` rule 3: no signing, anywhere). What an update never is: silent. Android shows its own screens — on MIUI the grant carries a scary-confirm pass and the install a Play Protect scan — and the app process is expected to die in the install hand and come back replaced.

The bar marks the Settings slot with an amber dot while an offer is unread; the dot belongs to the process-wide updater's own flow and goes out when the Settings page settles into view — "the page was composed" proves nothing, "the page settled there" does.

### Building and testing the app

```
cd android
./gradlew.bat testDebugUnitTest          # unit tests (plain JVM; no Robolectric anywhere)
./gradlew.bat assembleDebug              # rule 8: the work is not done until an APK exists
```

The testable APK is the debug build at `android/app/build/outputs/apk/debug/app-debug.apk` (rule 27 attaches it to every release). `versionCode` bumps on every shared APK (rule 24). The launcher icon layers are generated and geometry-checked by `python scripts/preview_icon.py` - never hand-edited, the same rule as the firmware's generated headers. Installing over USB on a development tablet is `adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk`; UI behaviour is then read back from the running app (`uiautomator dump`), not only from the build.

The suite is 1,159 plain-JVM tests (2 skipped), and the ones that no screen can be tested through read **sources** rather than composing UI, because the module has no Compose test harness and a guard that only ran on a phone would never run in CI:

| Guard | What it keeps true |
|---|---|
| `ConnectActionsOnOnePageTest` | Only `VehicleScreen.kt` may call a connection action; a cover offers exactly one button and no address; no screen in `ui/screens/` reaches for the deleted transport |
| `SettingsTabReplacesTheWebPageTest` | The ESP slot draws the native page and the settings page holds no URL, socket or old HTTP lane. The old unit-facing transports and their files/packages stay deleted; OkHttp imports are allowed only in `update/FirmwareReleases.kt` and `weather/WeatherHttp.kt`; and the URL-bearing files are exactly seven — the GPX namespace, map styles/tile user agent, release fetcher, and the weather URL builders/client. None points at a unit |
| `MapStyleSettingTest` | The MAP GROUND row is on App Settings and writes both the store and the live mirror; the `map_style` key is warmed at boot and re-seeded from the shell; every map surface — Live, the sealed drive's detail page, the credit chip — follows `MapStylePref` and keeps no basemap, no zoom ceiling and no tile-size write of its own; the wash stayed out of Compose and under the vectors, with casings still drawn; and the zoom levels a caller hands a view go through `MapZoom`, with `MapStyleApplier` the only writer of osmdroid's one global tile size. The cache door is on that same card, behind its confirm, and reports **bytes** — because the store is one database, a version that counted files said `Removed 2 cached tiles` about 27.4 MB. The rail mark on the Live page is guarded here too: it writes **both** doors in one press or it is not a settings change, it reads the mirror for its own label so a pick made elsewhere re-inks it, the ground's name is said beside it and puts itself away through a window that re-arms on every press, and the note telling the next person how to actually catch a 2.4 s chip with a 2-3 s `uiautomator dump` is pinned — because the first reading of that instrument called a working chip invisible. And since a ground can stack labels: `aGroundStackingLabelsDrawsThemUnderTheWashAndLetsThemGo` fails if the label layers are ever inserted above the ground overlay, above the drive, or never detached when the ground changes — and fails if a layer starts loading with the overlay's default grey placeholder brick, which paints over an aerial image |
| `MapStyleContractTest` | The catalogue itself: ids unique with the default first and an unknown id falling back to it rather than crashing, every ground that fetches carrying its credit and the one that does not carrying nothing, a tile-cache key shared only by sources drawing the same bytes (`aCacheKeyIsSharedOnlyByStylesDrawingTheSameTiles` now walks **styles and layers together**, since both are filed in the same table — Hybrid's imagery borrowing Satellite's key is legal, a road-label tile landing under that key is not), no API key anywhere in a URL template — `noSourceAnywhereAsksForAKey` reads both collections and rejects a query string outright, every style able to draw the follow camera, each style deciding its own wash/casing/ink, `washTo` being the identity matrix at full saturation and gain, a desaturating matrix keeping grey grey, `MapZoom` sending every level one generation deeper and never asking a source for a level it does not have, `nextAfter` walking the catalogue in `MapStyles.ALL` order and wrapping so the Live page's rail mark can cycle grounds the settings page owns — `theLivePageCycleWalksTheCatalogueAndComesBackAround` walks all **ten** and back and fails unless the first press from the shipped default lands on the picker's second row, so the rail walks App Settings' order rather than a list of its own (which is what makes inserting a ground **beside its family** rather than appending it the rule it is), `aLayerIsALayerAndNeverAGround` refusing a `MapTileLayer` in `MapStyles.ALL` — it would surface in the picker as a basemap-less ground the owner reads as broken — alongside the rest of its invariants: layer ids unique and never a ground's id, every layer carrying an attribution and a server, **exactly one** ground stacking labels, that ground being an imagery ground reusing another plain ground's URLs ("one planet, cached once"), and a ground with no tiles stacking nothing, `everyLayerCoversTheZoomTheLivePageHoldsTheCameraAt` holding every layer to `maxZoom ≥ 15` (the follow zoom) **and** `maxZoom ≥` its own ground's ceiling — a layer shallower than its basemap would drop the names off the screen while the imagery kept zooming, which is the one thing the ground exists to add — plus the inverted-range check, and ArcGIS hosts addressed `{z}/{y}/{x}`, for a layer exactly as for a style |
| `AppRootTest` | The shared root wins only when the access is granted *and* the folder can be made, the private root is never null, `trips/` `vehicles/` and `vehicles.json` carry the same names in both roots, the folder name lives in exactly one constant, `AppRoot.kt` never spells a public path by hand, and `sameFolder` recognises one folder through two spellings |
| `StorageCopyTest` | The two storage paths by API level with the boundary pinned at API 30 (≤ 29 gets the runtime dialog, 30+ the All files page), one-of-a-thing counting (`1 car`, `1 drive`, `12 trip files`), the label each version's button carries (`ALLOW STORAGE` / `GRANT STORAGE ACCESS` / `STORAGE ACCESS GRANTED`), the Storage card's count line — the named folder's files alone, plus a tail that says whether the rest is the app's own folder or not — and a guard that no runtime-path sentence promises an All files switch |
| `GarageWritesAreSaidOutLoudTest` | Every `vehicles.put(`/`vehicles.delete(` in the app checks the `false` that means the file did not take the change, the number of watched sites has not fallen, and the vehicle page explains a garage that is empty only because the file will not parse |
| `DrivesFromBothFoldersTest` | Drives recorded outside the folder being written to are counted and placed by the same walk that built the list, an all-old list still names the other folder, a folder reached by two spellings is one folder, `countsFor` separates the folder in use from the rest, `TripStore.dirs()` is pinned to read the folder in use *and* the private one, deduplicated so a name in both is listed once, and the Storage card is fed that split rather than the whole list |
| `AppXmlWiringTest` | FileProvider roots match the directory names the stores actually write - the cache roots and both trip roots - the camera `<queries>` block is declared, the manifest declares the storage access the app uses (`MANAGE_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE` capped at API 29) and asks for the radio it uses and none of the ones it dropped (no `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `ACCESS_NETWORK_STATE`), the folder names `AppRoot` publishes are the ones `files_path.xml` grants, a shared CSV is the recorded file rather than a cache copy, and no store names the private `Android/data` path |

The pairing and the GATT protocol cannot be tested in JVM at all — they need a unit. The bench acceptance for this transport (unit `DPP-B594`) is in `Implementation plans/ONE-CONNECTION-STORY-2026-11-01.md`: scan → passkey → `Ready`, reconnect from a cold app without a scan, 1 Hz LIVE, a trip tagged to the card, and the settings page exercised end to end.

---

## Codebase Architecture & File Map

```
Dashboard++ for ESP32/
├── platformio.ini         # PlatformIO project configuration & dependencies
├── partitions.csv         # Custom flash partition table (OTA + LittleFS)
├── Fonts/                 # VLW font sources the build compiles (scripts/vlw_to_header.py -> include/*.h)
│   ├── DS-DIGIT_120px.vlw         # 120px 7-segment font (speed sprite)
│   ├── DS-DIGIT_28px.vlw          # 28px 7-segment font (time/odo/telemetry)
│   ├── Conthrax_SemiBold_28px.vlw # 28px header font
│   └── Conthrax_SemiBold_16px.vlw # 16px label font
├── data/
│   └── Fonts/             # LittleFS staging copy (the two DS-DIGIT files are kept identical to ../Fonts/)
├── scripts/
│   ├── vlw_to_header.py   # Compiles .vlw font files into PROGMEM C headers
│   ├── fix_vlw_digit_metrics.py # Repacks off-band 120px digits onto one cap line + baseline (--apply; dry run by default)
│   ├── cfg_table.py       # Reads CFG_TABLE out of src/config.cpp so every generator shares one source of truth
│   ├── cfg_table_migration.py # The rename/carry table behind cfgCarryRenamedKeys() (old NVS key -> new)
│   ├── config_schema_presentation.json # The ONE copy of labels, groups, hints and icon paths for the app's settings page
│   ├── gen_config_schema.py # CFG_TABLE + the presentation JSON -> android config_schema.json (--check guards drift)
│   ├── icons_to_drawables.py # iconSVG paths in the presentation JSON -> android VectorDrawable group badges
│   ├── size_report.py     # Post-build: bin size, partition fit, the ≤ 1.80 MB gate, the DPPVER= image tag
│   ├── verify_config_ranges.py / verify_dst_rules.py / verify_fuel_ohms.py / verify_ubx_parser.py
│   │                      # Offline guards for the parameter bands, DST calendars, fuel ohms, UBX framing
│   ├── ota_sign.py        # Out-of-band tool only: nothing on a device verifies its output (no signing anywhere)
│   ├── fix_upload_layout.py  # post: build step - otadata at this table's real offset, never 0xe000 (inside nvs)
│   ├── ble_bench_central.py  # A desktop BLE central for the RPC link (bench work, not part of any build)
│   ├── gen_demo_track.py  # OSM raceway ways -> src/demo_track.h, the Monza centreline the demo GPS drives
│   └── preview_icon.py    # Generates + geometry-checks the Android icon layers (android/app/src/main/res/drawable/)
├── include/
│   ├── Conthrax_SemiBold7pt7b.h  # GFXfont fallback (Small badge size)
│   ├── Conthrax_SemiBold4pt7b.h  # GFXfont fallback (Micro label size)
│   ├── DS_DIGIT_120px_vlw.h      # 120px 7-segment VLW font (PROGMEM)
│   ├── DS_DIGIT_28px_vlw.h       # 28px 7-segment VLW font (PROGMEM)
│   ├── Conthrax_SemiBold_28px_vlw.h  # 28px VLW font (PROGMEM)
│   ├── Conthrax_SemiBold_16px_vlw.h  # 16px VLW font (PROGMEM)
│   └── Conthrax_SemiBold_10px_vlw.h  # 10px VLW font (PROGMEM)
├── lib/
│   ├── ArduinoJson/       # Optimized embedded JSON parser/serializer library
│   └── TinyGPSPlus/       # NMEA 0183 GPS stream parser library
├── android/               # The companion app (Kotlin + Compose, Gradle; see Android Companion App)
│   └── app/src/main/
│       ├── java/com/alefinot/dashboardpp/
│       │   ├── ble/           # GATT client: protocol & framing, the link state machine, the OTA installer (OtaCore pure / OtaController live), process-wide runtime
│       │   ├── vehicles/      # The garage: records, identity matching, photo crop
│       │   ├── trips/         # Trip recorder, CSV/GPX format, the rules for the unit's 1 Hz stream
│       │   ├── viewmodel/     # ConnectionCore (the connection ladder) and per-screen state
│       │   └── ui/            # The BarLayout shell, the screens, the settings accordion
│       └── assets/config_schema.json  # GENERATED by scripts/gen_config_schema.py - never hand-edited
└── src/
    ├── dashboard.h        # Central global header, structure definitions, API declarations
    ├── main.cpp           # System setup(), dual FreeRTOS task spawns, main display loop
    ├── config.cpp         # One CFG_TABLE row per NVS parameter (global, keys, default, band); load/export/restore,
    │                      #   renamed-key carry on boot, and the NVS backup-JSON template
    ├── gfx.cpp            # LovyanGFX display device class, PROGMEM VLW font loader, AA primitives, icons
    ├── sensors.cpp        # Core 0 GPS task (bulk UART drain, TinyGPS++/UBX parser, speed fusion, odo, time-sync) + Core 1 sensor task (Hall ISR, ADC sensors, snapshot)
    ├── ui.cpp             # Dirty-rendering dashboard visual layout engine
    ├── bt.cpp             # BLE GATT server: advertising (DPP-####), service & characteristics, bonding, MTU, chunked framing
    ├── bt_proto.h         # The wire protocol shared by the firmware and the app's ble/ package
    ├── bt_rpc.cpp         # The JSON RPC methods served over that link (config, telemetry, actions); mid-install it answers only ping and ota.*
    ├── bt_ota.cpp         # The firmware install state machine: begin/ack/end, CRC-32 written out, spare-slot write, resume window, gate
    ├── noisebench.cpp/.h  # The 4-run ADC noise bench (idle / tft / bl10 / bl90), on demand over the link
    ├── bootinfo.cpp/.h    # Reset-reason forensics, boot-storm detection, last-reboot tag
    ├── demo_track.h       # GENERATED Monza centreline the demo GPS drives (scripts/gen_demo_track.py)
    └── units.h            # km/mi and °C/°F helpers shared by the panel and the payloads
    # web.cpp and webui.html are GONE - deleted 2026-11-02 (`git show 7104bf96^:src/web.cpp`
    # and `…^:src/webui.html`). There is no HTTP server, no portal source, and no build flag
    # that brings either back.
```

---

## Build, Installation & Flashing Guide

### Prerequisites
1. Install [PlatformIO Core](https://platformio.org/install/cli) or VS Code with the PlatformIO extension.
2. Install Python 3.8+ and USB-to-UART bridge drivers (CP210x or CH340).

### Partition Table
The project uses a custom `partitions.csv` with:
- An **80 KB NVS partition** (`0x14000`, 20 pages) — 4× the 20 KB shipped until 1.4.0, see the changelog entry on NVS exhaustion
- Two OTA app slots (0x1D0000 each)
- A 256 KB LittleFS partition (0x40000), kept only so `health`/`perf` can report its bytes honestly (fonts are PROGMEM in the app image, and nothing is uploaded to that partition any more)

Layout (4 MB flash, ends at exactly `0x400000`):

| Partition | Offset | Size |
|---|---|---|
| `nvs` | `0x9000` | `0x14000` (80 KB) |
| `otadata` | `0x1D000` | `0x2000` |
| `app0` | `0x20000` | `0x1D0000` |
| `app1` | `0x1F0000` | `0x1D0000` |
| `spiffs` | `0x3C0000` | `0x40000` (256 KB) |

> [!WARNING]
> A partition-table change is **not** delivered by an OTA update — OTA replaces the app slot, never the table. A unit that updates over the air keeps whatever table it was last flashed with, and the boot log line `NVS 'nvs' <bytes> bytes: …` is how you tell which one it is. Moving a board onto the new table needs a wired re-flash (`pio run -t erase` then `pio run -t upload`), and **the erase wipes NVS**: the settings, the odometer and both calibrations have to be entered again (there are no network credentials left to retype).

> [!NOTE]
> **A wired flash now always boots the image it wrote, and it no longer eats NVS
> pages — `scripts/fix_upload_layout.py` makes both true** (added after V1.5.1).
> Two things were wrong about the stock upload layout against this project's
> custom `partitions.csv`:
>
> 1. PlatformIO writes the framework's `boot_app0.bin` (an "otadata: boot slot 0"
>    image) at the **fixed** address `0xe000`. This table puts `otadata` at
>    **`0x1D000`**, and `0xe000..0xefff` is **inside the 80 KB `nvs` partition** —
>    so every wired flash overwrote two NVS pages with bytes that are not NVS. A
>    page with a bad header magic reads as uninitialised, so what lived there was
>    gone: on the bench unit that cost `WEATH_LOCALE`, `WIFI_S2..S4` and
>    `WIFI_P1..P4` (`[E] Preferences.cpp: nvs_get_str len fail: … NOT_FOUND` in the
>    boot log; the primary SSID and password sat in other pages and survived).
> 2. The real `otadata` was never written, so the chip kept booting whichever slot
>    an OTA install had last selected. A wired flash wrote `app0` and the unit
>    booted `app1` — the upload went green and changed nothing observable.
>
> The `post:` extra script in `platformio.ini` rewrites the upload command: the
> `0xe000` write is dropped and the same image goes to `0x1D000`. Every build says
> so:
>
> ```text
> [upload layout] otadata -> 0x1d000 (8192 bytes), app0 at 0x20000; 1 write(s) at a
> wrong offset removed (0xe000 sits inside nvs on this table). A USB flash now
> boots the image it just wrote.
> ```
>
> Proved on the bench with two builds whose compiled-in version strings differ, so
> the slot is unmistakable: under the old layout a wired flash of the `1.5.1` build
> left a `9.9.9` image booting from `app1`; under the fixed layout the same
> `pio run -t upload --upload-port COM7` ended with the boot report
> — that proof was read from `/api/ota/check`, on a Wi-Fi build, at the time —
> carrying `build_version: 1.5.1`, `previous_version: 9.9.9`, and no further NVS
> keys missing. Today the same facts come off the link: `perf`'s entry for the
> running app slot, `previous_version` in `perf`/`boot`, and the console line
> `FW 1.5.1, image marker DPPVER=1.5.1`.
>
> Which slot is running is still worth checking rather than assuming — the boot log
> line `BOOTINFO: reset=… firmware v…`, and `perf`'s `partitions` array (the running
> app slot reports `used` equal to its full size).
>
> **Serial flakiness is separate from any of this.** `Failed to start stub flasher.
> There was no response.` appears now and then at 460800 baud, usually right after
> another program held the port. One retry clears it; `esptool --port COM7 --baud
> 115200 read_mac` tells you the port is alive; if retries keep failing, hold
> **BOOT** while tapping **RESET** to force download mode.

#### Settings storage budget

On a Wi-Fi firmware, Web UI → Performance panel → **Memory & Storage** shows `Settings storage (NVS …): 420 of 2520 entries used, 1974 available`, served by `/api/health`. On the current build the same figures come over BLE from the `perf` method (`nvs_entries_used` / `nvs_entries_available` / `nvs_entries_total`), parsed in `ui/screens/settings/UnitDiag.kt` and drawn by the app's performance-monitor card (`ui/screens/settings/PerfMonitorCard.kt`). The figures are entry **slots**, not bytes, because slots are what NVS actually runs out of — a partition can report hundreds of free slots and still refuse a write, since its tidier needs one spare page to move live data into. `available` already subtracts that reserve, so it is the number to watch; it turns amber below 15 % of the total and red below 3 %, where saves start failing. ESP-IDF garbage-collects NVS automatically inside its own write path — there is no public compaction call in arduino-esp32 3.3.x — so this readout is deliberately observation only.

### Compiling & Flashing via USB

```bash
# Clone the repository
git clone https://github.com/alefinot/Dashboard-V2.git
cd Dashboard-V2

# Compile project source code
platformio run

# Flash firmware binary to ESP32 over serial USB
platformio run --target upload

# Open serial device monitor (115200 baud)
platformio device monitor
```

> [!NOTE]
> Fonts are compiled into flash as PROGMEM arrays at build time (`scripts/vlw_to_header.py`), so no `uploadfs` step is needed for text. The LittleFS partition remains in `partitions.csv` (read only to report its bytes in `health`/`perf`).

### Over-The-Air (OTA) Updates

#### What is live in a current build, and what is history

**Read this before the rest of the chapter.** The panel and safety side of an install are live,
and the BLE transport that carries the bytes is live too. The HTTP transport and its Web UI card
are history.

*Live in the tree right now* — the panel and safety side of an install, in
`src/main.cpp`, `src/gfx.cpp`, `src/bootinfo.cpp`:

- the three update frames (updating / complete-and-rebooting / failed), their
  stages (`otaScreenStage`, `OTA_SCREEN_*`), the 15 s failure-frame dwell and the
  automatic return to the dashboard afterwards;
- the quiet-window flags the other tasks park on (`otaUpdateInProgress`,
  `otaQuietActive`, `otaQuietLastByteMs`, `otaScreenDrawn`) and the CPU pin that
  goes with them;
- the GPIO25 rules during an install — trip reset dropped rather than queued, a
  3 s hold (`OTA_HOLD_RESTART_MS`) to restart the unit, and that hold refused
  while a flash write is in flight (`otaFlashWriteActive()`);
- the identity machinery: `FW_VERSION` compiled in, the `DPPVER=` tag baked into
  `firmware.bin`, the boot report of running vs previous version, and the
  boot-storm forensics.

*Deleted with `src/web.cpp` on 2026-11-02*: `POST /api/ota` and its multipart
handler, `GET /api/ota/check`, the REST allow-list and its `503`, the NVS mirror
of the install state (`ota_update_in_progress`, `ota_client_hold`, `ota_error`,
`ota_ip`, `ota_port`, `ota_last_reason`, `ota_last_detail`, `ota_prev_ver` —
none of those keys is in `CFG_TABLE` any more, and nothing writes them raw), the
update card in the page, and `scripts/verify_ota_state_line.js`.

*Built, and proven on a bench*: the transport that replaced the HTTP upload **is** the **OTA
characteristic** (`d9a1f003-6c1e-4b8a-9f2d-3e7c1a5b9d40`) carrying raw writes, with `BT_F_OTA = 8`
events on the RPC characteristic, and the state machine on top of `esp_ota` is `src/bt_ota.cpp`.
`ota.begin` / `ota.end` / `ota.status` / `ota.abort` are live, `otaFlashWriteActive()` is true
while the OTA slot session is open, `otaInstallReason()` names why the unit last restarted. Its frames are
the ones the plan defined — `ota.begin {size, crc32}` answered by an RPC reply carrying `off` and
`chunk`, plus a `begin_ok` event; `offset (4 bytes LE) + payload` writes; an `{"ev":"ack","off":…}`
at the ACK interval and last byte; `ota.end` checked by CRC-32 and `esp_ota_end()`, followed by an RPC
`verified` reply and a `{"ev":"done"}` event before the reboot — spelled out under *Firmware over the
link* above. That is phase **2b** of
*Implementation plans/BLE-ONLY-ARCHITECTURE-PLAN.md* (§4.7 for the protocol, §9 for the gate: a
1.6 MB image in ≤ 5 min on the tablet, CRC verified — met: 1,590,912 B in ~2½ min, ≈12.6 KB/s,
verified and booted into the spare slot).

*What the sections below are*: the Wi-Fi-era design as it worked on ≤ 1.4.x
units. It stays because it is the specification the BLE transport has to satisfy
— the gates, the quiet window, the stall timer and the panel rules are still
what this product needs — and because those units are still out there. Every
claim below is true of a Wi-Fi firmware and of nothing else.

On a current-build unit, flash over USB with `pio run`, then `pio run -t upload --upload-port
COM7`, or install a selected release/file through the Android app's BLE firmware card.
`scripts/fix_upload_layout.py` is what makes a wired upload boot the image it just wrote and keeps
it out of the `nvs` partition (see *Partition Table* above). There is no portal to open and no IP
address to point an uploader at.

#### Via PlatformIO CLI over the network (≤ 1.4.x only)
On a Wi-Fi unit the same `upload` target can run over the network instead of a cable: put the host on the same network as the unit — its `Dashboard_Config` hotspot or the LAN:

```bash
platformio run -t upload --upload-port 192.168.4.1
```

#### Via Web Management Portal (≤ 1.4.x only)
1. Open a browser and navigate to `http://192.168.4.1` (or your assigned STA IP).
2. Open the **System Actions** section.
3. Choose `firmware.bin` from a release, confirm the version it says it is
(prefilled from a file name like `firmware-1.4.7.bin`), and upload. No signature
is checked on any path (see *LAN install (`POST /api/ota`)*); the version, size
and image-header gates are what decide the install.

An upload is flashed only if it passes those gates — see *LAN install
(`POST /api/ota`)* below for the request shape and the reasons a device refuses.
Size and image-header checks are not optional: the upload is bounded by the real
OTA partition, and an upload whose byte count is inconsistent or whose ESP image
header does not look like firmware (magic `0xE9`, plausible segment count, at
least 4 KB) is discarded instead of activated.

#### LAN install (`POST /api/ota`) — the Wi-Fi-era request shape


The image arrives over the same unauthenticated LAN HTTP server the dashboard
serves. **There is no signature step on this path, or on any other:** signing was
removed from every update path on 2026-10-30 (see *Signature policy, and what was
removed* below, and `AGENTS.md` rule 3), so no public key is compiled into the
firmware and no image is verified before it is made bootable. What still guards
the endpoint, compiled in and not negotiable: `target_version` present and
version-shaped, the identical-version rule, the declared size against
the real OTA partition, the ESP image magic byte and a plausible segment count,
the bytes that actually landed matching what the client claimed, and one writer on
the slot at a time. The image is hashed (SHA-256) while it streams — never
buffered (rule 14) — and the digest is printed when the install is accepted
(`OTA web: image accepted (1754704 bytes, sha256 32178d87…)`) so whoever pushed
the file can compare it against `sha256sum firmware.bin`; a hash failure costs the
log its digest and nothing else.

That is a trust decision, not an accident to work around: anything that can reach
port 80 on this network can replace the firmware. The controls that matter are the
ones around the network, not inside the image.

**Signature policy, and what was removed.** Up to V1.5.0 the product verified
images; on 2026-10-30 the maintainer asked for signing to come out of every update
path, and that is what ships. The refusal codes `sig_missing`, `sig_invalid`,
`sig_bad`, `no_key` and `hash_failed` are gone, as are the two build flags that
used to control the behaviour (—`-DOTA_REQUIRE_SIG` for this endpoint,
—`-DOTA_ALLOW_UNSIGNED` for the pull path that has since been deleted); both lines
are gone from `platformio.ini` with no replacement, and `include/ota_pubkey.h` is
deleted.

| Part | Required | Meaning |
|---|---|---|
| `target_version` | yes | The version this image says it is. It is what the identical-version gate compares against and what the update screen prints. One leading `v`/`V` is dropped — `1.4.7` and `v1.4.7` both work. Nothing else is normalised |
| `firmware` | yes | The image (`firmware.bin`) |
| `total_bytes` | no | Image size, so `percent` in `/api/ota/check` can be real instead of invented |
| `force` | no | `1` allows reflashing the *identical* version already installed |

A part named `signature` is **accepted and ignored** rather than refused, so an
older client, or a browser still holding the previous page in cache, does not
start failing: its bytes are counted, one line is logged (`OTA web: 'signature'
part ignored (70 bytes, nothing to verify it against)`), and nothing is done with
them.

The ordering is the core's, not a preference: `WebServer::_parseForm()` hands each
part to the handler as it arrives, so a field placed after the image does not
exist yet while the image is being flashed.

A refusal aborts the OTA slot, never reboots, and answers `500` with a sentence in
`msg` and a machine-readable `reason`:

| `reason` | Cause |
|---|---|
| `version_missing` / `version_bad` | `target_version` absent or not a version-shaped string |
| `same_version` | The claim equals the build this unit is running and `force=1` was not sent. Reflashing the identical image is allowed on purpose, never by accident |
| `slot_busy` | Another install holds the OTA slot, or an earlier interrupted write left it poisoned |
| `slot_open_failed` | The OTA slot could not be opened for writing |
| `too_big` / `image_rejected` | Larger than the OTA partition, or not a usable ESP image |
| `write_failed` | Flash write failed |
| `upload_aborted` | The image part ended without completing and nothing else recorded a cause |
| `upload_stalled` | No byte of the image arrived for 120 s — the client died mid-transfer, so the unit closed the window and restored the dashboard by itself |
| `no_upload` / `bad_field` | No `firmware` part; an unexpected file part (a `signature` part is tolerated, see above). An unexpected part refuses the request as a whole — the parts after it are drained and the image part is never examined, so a version verdict never overwrites that reason |


#### Firmware-update quiet window

While an image is streaming into the OTA slot the unit is doing the single most
fragile thing it ever does: writing 1.9 MB of flash at the same moment that the
heap it needs to do it is also the heap every JSON endpoint, TLS client and
telemetry stream allocates from. Starving that write is not a slow update, it is
a failed update — and the failure mode that made the cloud pull unreliable for a
year. So during the window the dashboard stops competing for the flash bus, the
heap and core 0:

| What | What happens |
|---|---|
| Panel | Shows only the update screen. The screen is drawn **before** the first flash write and never redrawn; it reads no flash and allocates nothing, which is what makes it safe to leave up (the display driver's `loadVLWFont()` selects compiled-in font arrays, not LittleFS files) |
| GNSS task | Waits at its loop top. Parked cooperatively, never `vTaskSuspend()`ed — suspending a task that happens to hold `g_stateMutex` would stall the display task with it (rule 11). Nothing watches this task's liveness, so the park cannot trip a watchdog; the cost is a speed/GPS readout frozen behind a screen that already hides it |
| CPU probes | Sleep 250 ms instead of 1 ms per core, so the frequency governor and the idle path stop making decisions around the flash writes (`perf` reads ~100 % busy for the window, which is the truth) |
| Weather (≤ 1.4.x) | An in-flight fetch is asked to drop its result and new fetches are refused — an HTTPS call to a host nobody here controls is exactly the multi-second TLS burst the window exists to keep away. A current build has nothing it could ask the network for, so this is one less producer to park |
| CPU clock | Pinned to 240 MHz (dynamic frequency scaling is allowed to drop the chip to 80 MHz whenever it looks idle, and that decision can land mid-write). The previous setting is restored on the way out; a user's `MANUAL_CPU_FREQ` is not rewritten in NVS |
| Speed sprite + 120 px font | Freed by the display task before the window opens, same handshake the weather fetch uses |
| REST API (≤ 1.4.x) | Everything outside the allow-list answers `503 {"error":"ota update in progress"}` |

On a Wi-Fi unit that allow-list was deliberately three entries: `/api/ota*` (the
install and its progress endpoint — whose handlers already answer busy
themselves), `/api/health` (so a client can tell *alive but busy* from *dead*),
and `/` (so opening the WebUI mid-update showed a page rather than an error).
Everything else — `/api/live`, `/api/config`, `/api/snapshot`, `/api/sensors`,
`/api/perf`, `/api/serial` — was closed, because a route added next month is
closed by default: the failure mode of a gate like this should be *someone could
not open the sensors page during an update*, never *a new endpoint silently
allocated heap in the middle of a flash write*.

Translated to the link, the current rule reads **stop the producers, answer only
the install control plane**: while an install is open, the unit stops pushing its
1 Hz frames and answers **only `ping` and `ota.*`** over RPC. Every other method —
including `perf`, `health` and `config.set` — is refused with `ota_in_progress`.
The image bytes travel on the OTA characteristic; `BT_F_OTA` progress and result
events travel on the RPC characteristic.

**What a client actually sees mid-push (bench, 1.75 MB over Wi-Fi).** The `503` is
the polite answer, and the polite answer is not always what arrives: while the
multipart body is still streaming, the web task is inside that body and does not
get back to `handleClient()` at all, so a concurrent request is neither refused
nor served — it waits and then times out. Measured on the bench: `/api/ota/check`
mid-transfer timed out on a 6 s budget twice in a row, then answered in **150 ms**
once the window closed, and the whole push took **22–25 s** (~80 KB/s). A phone
app has to treat a timeout during a transfer as "busy, still going" rather than
"gone", and read state between the chunks rather than on top of them. The `503`
itself is what arrives when the web task *is* free to answer — before the body
starts streaming, or after it ends.

The gate is a `WebServer` middleware, and it cannot stall an upload that is
already running: multipart bodies are parsed before the middleware chain is
called, so the image bytes reach the flash handler whatever the gate decides.

**The window always closes.** A phone that dies mid-transfer sends no
`UPLOAD_FILE_END` and no completing `POST`, so nothing would unwind it: the panel
would sit on the update screen and four-fifths of the API would answer 503 until
someone pulled the power. The web loop therefore watches the gap since the last
accepted byte and closes the window itself after **120 s** of silence — ten times
the longest natural gap of a healthy push (the few seconds of SHA-256 plus ECDSA
verification at the end), measured per byte rather than from the start of the
window. Closing restores the clock, reports `upload_stalled`, and lets the
endpoints answer again; the panel gets the same sentence as a failure frame
rather than quietly falling back to the dashboard, because the phone that was
pushing the update is not always in the same room as the car.

Three read-only answers let a client mirror this instead of guessing — on a
Wi-Fi build they came from `GET /api/ota/check`: `quiet` (the window is open),
`quiet_silent_ms` (how long bytes have been silent while it is open), and
`screen` — which frame the panel is showing: `off`, `claimed` (an install holds
the panel but no frame has been drawn yet), `updating`, `done`, `failed`. Those
three answers are what an install has to expose over the link too.

#### What the panel shows, and what the trip button does during an update

The update screen is not another widget on the dashboard. From the moment an
install is accepted until it succeeds, fails or is abandoned, the panel shows one
of three frames and nothing else — the frame reader and the flash write want the
same SPI bus, and a driver glancing over must never see a speed number where the
progress bar was.

| Frame | When | Says |
|---|---|---|
| **Updating** | the whole transfer | `UPDATING...` + `DO NOT TURN OFF THE DEVICE` + the streaming bar, and under the warning the accepted-bytes line (`x / y`, `x / y - CHECKING`, or `WAITING FOR PHONE 12s`) |
| **Done** | the reply is out, before the reboot (3 s in the current BLE path) | `UPDATE COMPLETE / REBOOTING` |
| **Failed** | any refusal or stall, for 15 s | `UPDATE FAILED`, the reason sentence, `bytes x/y`, heap, RSSI, the reason code, and the recovery line |

**GPIO25 belongs to the update for its whole duration.** A press can no longer
reset the trip while the panel is taken — the screen that tells you not to turn
the device off is not the screen to be quietly zeroing a trip behind — and a
remote trip reset arriving in that window is **dropped, not queued**, because a
request aimed at the dashboard must not fire on the dashboard five minutes later
when the trip it referred to is history. What the button *does* there is one
gesture: hold it for **3 s** (`OTA_HOLD_RESTART_MS`, twice the trip-reset hold, so
the knock-that-almost-wipes-a-trip cannot reach it) and the unit restarts. That is
the only recovery available with no phone in range, and it is what the failure
frame's last line tells the driver to do.

The hold is **ignored while the OTA slot session is open** — including a gap
between two writes, where a reset would leave a half-written image in the inactive
slot, the exact failure this flow exists to remove. `otaFlashWriteActive()` returns
the slot session's `s_sessionOpen` flag. The session closes on `esp_ota_end()` or
on a failure, so verification, the done frame and an error frame no longer have
that interlock. On a Wi-Fi build the accessor belonged to `web.cpp`; in a current
build `src/bt_ota.cpp` owns it and the BLE install path is the one that fills it.

A failure frame is information, not a cell: after 15 s it hands the panel back,
because a refused image never touched the slot the unit boots from and a
speedometer that hid itself for the rest of the drive would be a second problem
invented to report the first. The two frames an install ends on use only the
compiled-in font arrays and no backlight fades — the panel is already lit and
already showing an update frame, so the only thing to do is replace the picture.

#### The update card in the Web UI: manual flow, live state line (≤ 1.4.x only)

On a **≤ 1.4.x** unit, the **Firmware Update** card (Settings → *Firmware Update*) is the unit's
own view of the same three facts, and it is deliberately explicit that firmware only moves when a
person makes it move. Current-build units have no such card; the Android app's firmware card uses
the BLE path instead:

- **Choose** then **Install** — pushes a file you already have: the `firmware.bin` from a release plus the version it says it is. Nothing verifies the file: the version, size and image-header gates are what decide the install, and the unit logs the image's SHA-256 so you can check afterwards what actually got written. It is the same `POST /api/ota` request a phone client would send on those legacy units; the current Android app does not use this card and sends over BLE instead.
- There is **no third button**. The unit used to have a **Check Updates** control that fetched a manifest URL from GitHub by itself; it is gone, along with the pull task, the manifest parsing, the outbound HTTPS client and the `OTA_PULL_URL` field. If firmware is going to change, something with internet brings it here.

At the top of the card, one line rewrites itself from `GET /api/ota/check` and
colours itself: idle (grey), in flight (cyan), stalled (amber), refused (rose),
installed (green). It is monospace because most of what it prints are numbers the
device reported, and it sits first because it is the only part of the card that
comes from the unit rather than from this page.

The card's controls use the same rows as every other settings card — label at the
left with `min-width: 170px`, control block pushed to the right edge of the card
(`.cfg-controls`, `margin-left: auto`), booleans a bare checkbox on their own row.
Verified against the rendered page on the tablet rather than by eye: every row in
this card has `labelX 219` and `ctlRight 1061`, which is exactly what the reference
card (*General*) reports (`Target Refresh Rate`, `Enable Sensor Demo Mode`, …).
The old card had a single free-floating `.cfg-toolbar` with six controls of two
different flows running across it at whatever width they took; that is what made it
look detached from the rest of the form. Two consequences worth naming:

- The manifest URL input was **85 px wide holding a 73-character value**
  (`scrollWidth 425` against `clientWidth 84`) — the one setting you might need to
  fix was the one you could not read. A row can now opt into `wide: true`, which
  keeps the label in its usual place and puts the control on the line below at full
  width, left-aligned and monospace: measured `660 px` box, `659 px` of content, so
  the whole URL is visible and editable.
- The card used to carry **three prose blocks (866 characters)** plus a signature
  explainer. It now carries none at all, because the state line above it already
  says what the notes were trying to pre-empt.

| Situation | What the line says | Why it is worded that way |
|---|---|---|
| Nothing running | `idle - nothing is installing` + the running and build versions | The two versions side by side is how you notice an update that installed but never booted (the `app0` / `otadata` gotcha above) |
| This page is pushing | `sending 488 KB of 1.67 MB (28%) - the unit cannot answer while the image streams, which is normal` | Sent-byte progress comes from the page's own `XMLHttpRequest`, because `fetch` cannot report upload progress at all **and** the unit cannot answer a status request while its own request is being read. Reporting the device's `bytes` here would show nothing at all for 20 seconds |
| A poll fails during a push | the same sending line, not an error | Mid-transfer unreachability is the healthy shape of a push, so treating it as “lost” would be a false alarm every single time |
| No bytes for > 30 s while the window is open | amber: `no bytes for 40 s - the sender may have gone away. The unit closes the window and restores the dashboard on its own after 120 s` | Turns “is my phone still doing anything?” into a sentence with a deadline in it |
| Refused | `last attempt refused: sig_invalid (v1.4.7)` + “the firmware it was running is still installed and the unit did not reboot” | The two things a driver needs to know after a refusal are whether it is safe and whether anything changed |
| An update frame on the panel | `the unit is showing its failed frame` + `hold the trip button 3 s to restart it` | `hold_to_restart_ms` is read from the device instead of being written into the page, so the instruction cannot go stale when the constant changes |
| The unit said no before the transfer began | `install: refusing an image over 2 MB - it will not fit in the OTA slot` | The unit's own sentence about why it refused, shown rather than guessed at by the page |

Polling adapts to what is happening: **1 s** while a push is in flight or the device
reports an install, **5 s** while the card is open and idle, **8 s** when the card is
collapsed or the tab is hidden. The endpoint is cheap, but the web loop is also the
one serving the upload.

That decision chain used to have its own guard: `scripts/verify_ota_state_line.js`
ran 13 cases over logic sliced out of `src/webui.html` at run time (no duplicated
logic to drift), and could be pointed at a running unit
(`node scripts/verify_ota_state_line.js http://192.168.1.116/`) so it checked the
page the device actually served. It went out with the page on 2026-11-02
(`git show 7104bf96^:scripts/verify_ota_state_line.js`). The app's equivalent
guard is its own suite — see *Tests that have to stay green* above.

#### How firmware reaches the unit: the unit does not fetch it

The unit **has no self-update path at all** as of this build. There is no manifest
URL, no outbound HTTPS client for firmware, no background task, no boot check, and
no build flag that brings any of it back. Firmware arrives from outside — pushed by a client that got it somewhere else. Items 1 and 3 below
are the current-build paths (**USB** and **the Android app over Bluetooth**); item 2 is the
historical Web UI path for ≤ 1.4.x units only:

1. **Wired `pio run -t upload --upload-port COM7`** — the install path that exists
   today: the `firmware.bin` this tree builds, written into `app0` with the layout
   the `post:` script repairs. Same version identity, same image tag, no network
   involved.
2. **The Web UI file picker** (Settings -> *Firmware Update*) — on a **≤ 1.4.x**
   unit only: same endpoint, same gates, for whoever is on that unit's network
   with a PC (or the phone's browser).
3. **The Android app over Bluetooth** is the wireless path. The old app reached the old endpoint
   through the WebView of the unit's own page; that WebView and the unit's HTTP server are
   both gone, and nothing in the app aims a socket at a unit — the transport is the OTA
   characteristic and the frames under *Firmware over the link*. The card's firmware half
   (App Settings → **Updates** → *FIRMWARE*, the two update halves having merged into one
   card on 2026-11-11; this half moved onto App Settings on 2026-11-09) takes its file from either of two doors and runs
   one pipeline from there:

   - **The version dropdown** is the shared `HudSelectMenu` (`ui/components/HudSelectMenu.kt`),
     so its trigger and three-row option sheet match the vehicle-type menu rather than Material's
     default popup. It reads this project's GitHub releases on the phone
     (`update/FirmwareReleases.kt` → `api.github.com`), offers the releases that actually
     carry an uploaded `firmware.bin` newest-first (drafts and assetless releases are never
     offered), marks the row the unit is already running amber with `· on the unit`, checks the
     chosen row cyan, and downloads that asset into the app's cache — reused without a second
     fetch when its length matches what GitHub advertises. When the selected release matches the
     version the unit reports, the status line under the menu is green and reads
     `VX.X.X - Up to date`; a different release keeps its size line. This is the one place the
     app fetches a firmware file; it runs
     **phone → GitHub**, and it was added at the maintainer's explicit request on 2026-11-09
     (`AGENTS.md` rule 5).
   - **CHOOSE FILE** reads a `.bin` the phone already holds, through Android's Storage
     Access Framework.

   Either door ends in the same hand: the app reads the file's size, CRC-32 and `DPPVER=`
   marker, cross-checks the marker against the release it was fetched as and against what
   the unit reports, asks before reinstalling a version the unit already runs, pushes with
   the frames under *Firmware over the link*, shows the unit's ACKs as progress, and
   re-reads the identity when the unit comes back — so the version row says what the unit is
   actually running, not what the card was told to expect. The only integrity check on the
   wire is the CRC-32 the unit re-computes at the end: **no signing, anywhere**
   (`AGENTS.md` rule 3), and the card's `DPPVER=` cross-check is what a person gets in place
   of a signature.

Those guards live in the unit (`src/bt_ota.cpp`) and cannot be talked around from the
client: one writer on the spare slot at a time (`already_active`); a declared size between
4 KiB and the app partition (`too_small` / `no_space`, and the reason the build gate is
1.80 MB); a CRC-32 self-check before a single byte is accepted; every data frame matched
against the open session (`no_session`) and the byte count matched against the declared
length at `ota.end` (`bad_length`); the image re-CRC-32'd from flash (`crc`) and then handed
to `esp_ota_end()`, whose own magic/segment gate names an image built for another chip
(`end_failed`); and a 120 s silence window after which the unit closes the slot and quiet window
and restores the dashboard. BLE advertising is independent of this timeout and is not stopped. The ACK (every 4 KiB,
trimmed to half the handoff ring for the negotiated chunk — 1 736 B at MTU 517) is
the resume token, and `ota.begin` re-stated with the same size and CRC is the resume
handshake: the unit answers with the offset it has actually written to flash, never one that
only reached RAM. The phone paces to that ring, not past it: `RING_PACE_FRAMES` (6) chunks
un-ACKed, one under the ring's 7 usable slots — a 32 KiB ceiling sat 65 frames against the
same ring and produced `bad_frame ring full` aborts on a stalled drain (bench, 2026-11-13).

What the unit does **not** do is gate on version — `ota.begin` installs what it is handed,
because the client is the half that can show both versions side by side. That is why the app
carries the version cross-check described above, and why the identical-version refusal a
Wi-Fi client sent as `force=1` is today a confirmation press on the card.

The image a release carries **describes itself**: `src/config.cpp` embeds the
literal `DPPVER=` followed by `FW_VERSION`, so a `.bin` file on disk or in a release
says which version it is. `scripts/fix_upload_layout.py` prints what it finds after
every build (`[image tag] firmware.bin declares itself 2.1.8 (marker at …)`), the
unit prints it on the console at every boot (`FW 2.1.8, image marker DPPVER=2.1.8` — that
log line exists because the marker had stopped surviving the link: its only reader lived
in `web.cpp`, and once `web.cpp` left the build the linker's section garbage-collection
deleted the literal, which is why every image built for a while carried no tag at all),
and a Wi-Fi firmware also reports it at `GET /api/ota/check` as `image_tag`. A pushing
client is expected to check the file it is about to send for it — because the release tag
and the file contents can disagree, and that disagreement is exactly the class of mistake
that gets a unit reflashed to something nobody meant. Since 2026-11-09 the app is that
client: the card reads the marker out of the file it is about to push and prints it beside
the version the chosen release claims and the version the unit reports, so a disagreement
between a release tag and its asset is visible **before** 1.5 MB crosses the air.

Deleting the pull path also closes **#71** and **#70** by construction rather than by
fix: the TLS failures that made it unreliable (the CDN chain the compiled-in CA
bundle could not verify, and handshakes failing when the heap could not find a
contiguous block) lived only in that path. There is **no outbound network code left
in the firmware**. The phone fetches weather, place names, release assets and map
tiles; weather and firmware then reach the unit over BLE.
**Out-of-band signing (optional, not part of any update path)**

`scripts/ota_sign.py` stays in the repository as a standalone tool. It can still
produce and check a detached ECDSA P-256 / SHA-256 signature over
`sha256(firmware.bin) || 0x0A || version`, so a person can confirm a downloaded
file is the one that was signed, or keep signing releases for their own records:

```bash
python scripts/ota_sign.py sign   1.5.0 .pio/build/esp32dev/firmware.bin
python scripts/ota_sign.py verify 1.5.0 .pio/build/esp32dev/firmware.bin
```

Nothing on the device looks at the result. `keys/` stays gitignored, and
`include/ota_pubkey.h` has been deleted: the `keygen` / `pubkey` subcommands still
run, but the header they write is no longer read by the firmware. USB serial
flashing and ArduinoOTA (`espota`) were, and remain, unsigned local developer
paths.

---

## Simulation & Demo Mode

Dashboard++ includes an integrated simulation engine for bench testing UI rendering without requiring connected physical hardware.

To enable Demo Mode on a **current-build** unit (no Web UI in the build):
1. In the app, open the vehicle and connect.
2. Go to the dashboard-settings slot (bar glyph "Dashboard settings").
3. Open the **System & General** group → **General** card → **Enable Sensor Demo Mode**.
4. Press **SAVE** in the bar (edits are already sent after a 600 ms debounce; `SAVE` flushes whatever is still waiting).

To enable Demo Mode on a **Wi-Fi firmware (≤ 1.4.x)**:
1. Open the Web UI at `http://192.168.4.1`.
2. Expand the **System & Modes** section.
3. Enable **Demo Mode**.
4. Click **Save Settings** (or wait 2 seconds for autosave).

Both paths write the same row of `CFG_TABLE`: `ENABLE_DEMO_MODE`, NVS key `DEMO_MODE`.

In Demo Mode:
- Speed follows a scripted 90 s drive cycle: 0 → 55 km/h over 8 s, a cruise that climbs to ~95 km/h with ripple, a brake to standstill over 25 s, then a 5 s stop before the loop restarts. The cycle is deliberate — it exercises the acceleration timer, the standstill logic and the parked-refuel path.
- The GPS stream is synthesized as genuine GPRMC/GPGGA pairs once per second and parsed by TinyGPSPlus, so the whole GPS path runs for real. The car starts on the Monza main straight (45.61619 N, 9.28077 E) and traces the **Autodromo Nazionale di Monza** F1 centreline — 5.79 km per lap, heading taken from the track tangent, altitude 181 m. A lap takes about six minutes at the demo speeds, and the stream reports no fix while the cycle is at standstill.
- Engine temperature, fuel level, battery voltage, satellite count (6–10, so the fix dips below `MIN_SATELLITES` part of the time), instant/avg KM/L, and average speed simulate active riding telemetry.
- The speed-source badge follows the fusion decision with `SPEED_SOURCE_HOLD_MS` hysteresis (500 ms by default): `HAL` while only Hall has a usable reading, `G+H` when both agree within `MAX_SPEED_DELTA_KMH`, `GPS` when Hall is silent but GPS shows movement. In demo mode the badge cycles `HAL` → `GPS` → `G+H` every 5 s so all three appearances can be checked on the bench.
- The vehicle light inputs run a scripted 30 s cycle through the same raw-level → debounce → snapshot path the real inputs use (indicator feeds pulse at ~1.5 Hz): 0–5 s off, 5–10 s left indicator, 10–15 s right indicator, 15–20 s hazard (both), 20–25 s low beam (green headlight icon), 25–30 s high beam (blue headlight icon). This exercises the turn-indicator flash and the headlight priority logic without any wiring.

The circuit table lives in `src/demo_track.h`, generated by `scripts/gen_demo_track.py` from OpenStreetMap raceway ways (data © OpenStreetMap contributors, ODbL 1.0).

---

## Changelog

### V2.1.8 - Chakra Petch and redesigned bar icons (firmware 2.1.7 → 2.1.8, `versionCode` 265 → 266, `versionName` 2.1.7 → 2.1.8, released 2026-12-30)

A combined release of the app changes collected since V2.1.7, with the firmware patch bump required by rule 3:

- **Chakra Petch** replaces the previous app typefaces. The regular, medium, semibold and bold fonts are bundled with their SIL Open Font License.
- **The five bottom-bar icons are redesigned** (`HudIcons.kt`, `BarLayout.kt`, `ConnectedTabs.kt`): the trips icon is a folded map with a route and pin, and the garage icon is a car with an open front. The shared glyph geometry and bar-layout tests were updated with the new artwork.
- **Documentation** is aligned with the current BLE-only firmware and Android implementation. There is no BLE protocol or OTA backend change in this release.
- **Firmware behaviour is unchanged since `v2.1.7` apart from the version string.** The built image carries `DPPVER=2.1.8`.

**Numbering.** Both lines move to **2.1.8**; the shared APK moves `versionCode` 265 → **266**. The release title is `V2.1.8`, tag `v2.1.8`.

**Verification.** `pio run` green — RAM 22.7 % (74,332 B), flash 83.0 % (1,577,543 B), `firmware.bin` 1,600,064 B tagged `DPPVER=2.1.8` (marker at `0x2481c`); `gen_config_schema.py --check` green (`"firmware": "2.1.8"`, 182 rows). Android: `testDebugUnitTest --rerun-tasks` green — 116 test classes / 1159 tests, 0 failures, 2 skipped; debug APK `versionCode 266` / `versionName 2.1.8`, 12,850,122 B. No Android device was connected to ADB, so install/launch verification was not run.

**Assets**: `firmware.bin` + `app-debug.apk`, no `.sig` (rule 3).

### V2.1.7 - turn indicator and headlight icons, graphics quality tiers, startup screen and performance work (firmware 2.1.6 → 2.1.7, `versionCode` 260 → 261, `versionName` 2.1.6 → 2.1.7, released 2026-12-25)

A combined release: the ESP gains the two vehicle light icons (detailed below), while the app gains its graphics quality ladder, the new startup screen, and the performance pass, plus the app fixes documented in the App 2.1.6/238–247 entries below.

- **Graphics quality tiers** (`ui/theme/Graphics.kt`, new; App Settings → **GRAPHICS** group). Four profiles — **Auto** (shipped default), **High**, **Balanced**, **Low** — resolve over the three tiers HIGH / BALANCED / LOW and five per-knob overrides (shadows, glides, charts, chrome, memory tiles). HIGH is today's drawing untouched; Auto starts at HIGH and steps down only if the phone cannot hold the frames.
- **Startup screen** (`ui/screens/StartupScreen.kt`, new; `MainActivity`). The gauge logo and gradient "Dashboard ++" title, shown for a minimum 1.9 s while preferences warm, then faded into the shell. The shell composes only after the warm completes, so its first frame is drawn on the owner's choices rather than shipped defaults.
- **Performance pass.** Route thinning and trip detail reading moved off the main thread (`ladderAsync` / `readAsync`), cached `HudBrushes` gradients, faster `Sparkline`, `formatFixed` replacing per-frame `String.format`, explicit `android:hardwareAccelerated="true"`, and the baseline-profile dependency wired in. Bench Mi 9 Lite: janky frames 17.54 % → 14.42 %, slow-UI frames 37 → 27, slow bitmap uploads 0 → 0.
- **Trip previews** (`1c53b9a9`, `307b55c4`, `338fb1cc`): drive thumbnails spread points evenly, decimate repeat-lap drives spatially, and close the line where a drive jumped over ground already drawn.
- **App polish** (App 2.1.6/238–247 below): visual UI Layout canvas removed; real colour picker behind every colour swatch; clicky-pen edit glyph; UI Layout rows at one height with a sliding element sheet; colour row reduced to its swatch.
- **Firmware** (detailed below): turn indicator and headlight icons driven by GPIO26/21/22/19 on the J15 pads, with a 30 s demo-mode cycle; six new `CFG_TABLE` rows (182 rows total).

**Numbering.** Combined release on the maintainer's order of 2026-12-25: both lines move 2.1.6 → **2.1.7** and `versionCode` 260 → 261. The `DPPVER=2.1.7` marker is baked into `firmware.bin`.

**Verification.** `pio run` green — RAM 22.7 % (74,332 B), flash 83.0 % (1,577,543 B), `firmware.bin` 1,600,064 B tagged `DPPVER=2.1.7`; `gen_config_schema.py --check` green (`"firmware": "2.1.7"`, 182 rows). Android: 116 test classes / 1157 tests, 0 failures, 2 skipped; debug APK `versionCode 261` / `versionName 2.1.7`, 12,697,692 B, installed and launched on the bench Mi 9 Lite (`4a8bd532`, `pyxis`).

**Assets**: `firmware.bin` + `app-debug.apk`, no `.sig` (rule 3).

### Firmware 2.1.7 - turn indicator and headlight icons driven by the vehicle light inputs

Two new configurable screen elements on the big dashboard, fed by the vehicle's real lighting circuits through an external conditioning module on the `J15` spare pads (no carrier PCB change; pins GPIO26/21/22/19, active-high with internal pull-down):

- **Turn Indicator Icon** — a green double outward arrow, visible while either the left or right indicator lamp feed is active. The feeds are the car's own flasher output (~1.5 Hz), so the icon flashes at the vehicle's rhythm; the firmware only debounces (30 ms) and ORs both sides (hazards light both). No software flasher.
- **Headlight Icon** — green lamp with downward-angled rays on low beam; blue lamp with level rays on high beam (high beam takes priority when both feeds are on).
- **Config:** six new `CFG_TABLE` rows — `SHOW_ELEMENT_INDICATOR` (`SH_IND`), `OFFSET_INDICATOR_X/Y` (`O_IND_X`/`O_IND_Y`, default `-117 / 15`), `SHOW_ELEMENT_HEADLIGHT` (`SH_HEADL`), `OFFSET_HEADLIGHT_X/Y` (`O_HEADL_X`/`O_HEADL_Y`, default `-117 / 57`). Both icon offsets name the icon's centre relative to `BIG_CENTER_X/Y` (like the clock and badge), each keeping its own independent offset; the defaults keep the same on-screen stack left of the speed digits. Both appear in the app's **UI Layout** group as "Turn Indicator Icon" and "Headlight Icon" with a Visible toggle and a Position block. Schema regenerated; 182 rows, 24 UI Layout elements.
- **Demo mode** drives the four raw input levels on a 30 s cycle (off, left pulses, right pulses, hazard, low beam, high beam) through the same debounce and priority path, so both icons can be verified on the bench without wiring.
- **Docs / verification:** README pinout matrix + *Vehicle Light Inputs* section, `hardware/PINOUT.md` `J15` row, regenerate schema (`--check` green), `pio run` green (RAM 74,332 B / 22.7 %, flash 1,577,543 B / 83.0 %, image tag 2.1.7).

### App 2.1.6/247 - the colour swatch joins the **toggle's column** (firmware unchanged at 2.1.6, `versionCode` 246 → 247, `versionName` stays 2.1.6, 2026-12-08)

On the maintainer's order (*align the color picker with the toggle switch*), the colour row's swatch is now drawn inside the page's value column (`SettingsValueSlot`), centred in it — the exact box the `TOGGLE` branch of the row dispatch draws its switch in. Before, with its chips and hex gone the swatch trailed off at the reset glyph's side, ~65 px right of the pill above it; now a colour row's swatch and the row above it's switch sit on one vertical line (bench, Mi 9 Lite: both press boxes measure `left=750 right=882`). The swatch keeps its 26 dp face and its press target inside the slot, and the picker is unchanged. `PhoneViewportTest`'s wide-cap pin moved with it: the colour control's cap left with its chips because a 26 dp face in a fixed slot cannot compete with the label at all.

### App 2.1.6/246 - a colour row is **just its swatch**; the hex lives in the picker alone (firmware unchanged at 2.1.6, `versionCode` 245 → 246, `versionName` stays 2.1.6, 2026-12-08)

On the maintainer's order (*remove the 4 colors near the picker and hide the color code near the setting name, keep it only inside the color picker*), the colour row loses its typed hex field and its four preset chips — the row is the swatch wearing the stored colour and nothing else, and the swatch is the picker's door. The hex is typed and shown **inside** the picker and nowhere on the page; the commit path is unchanged (normalised `#rrggbb` through the same `ConfigStore` debounce). `COLOR_PRESETS` leaves the file with the chips that used it. Bench, Mi 9 Lite: the ghost-digit row shows swatch + reset only, and the swatch opens the picker seeded on the stored `#474747`.

### App 2.1.6/245 - a **real colour picker** on every colour setting (firmware unchanged at 2.1.6, `versionCode` 244 → 245, `versionName` stays 2.1.6, 2026-12-08)

On the maintainer's order (*add a real color picker across all the settings that require it*), every row the schema marks `color` — the ghost-digit colour and the temperature/fuel ramp fade points — gains a picker behind its swatch: `ui/components/HudColorPicker.kt`, a window-level dialog in the app's own modal vocabulary (`HudOverlayScrim` + `HudEnter` + `hudGlass`, the confirm dialog's pieces) holding a saturation/value field over the whole current hue, a hue strip beneath it, the live hex beside a preview swatch, and the house's DONE/CANCEL buttons. The row keeps its typed hex and its four preset chips; the swatch is now the tap target that opens the picker, and the picker commits through the **same** `ConfigStore` path the typed hex uses (normalised `#rrggbb`, debounced like every other edit), so a drag cannot spam the link. The typed hex inside the picker re-seeds the fields on `Done` and re-spells itself when it does not parse. The colour maths (`rgbToHsv` / `hsvToHex`) lives away from Compose and is held on a JVM by `HudColorPickerTest`: the unit's own defaults land on their hues, hexes survive the round trip, and the output is the `#rrggbb` form `CFG_TABLE` stores. It is a dialog rather than an in-row overlay because the rows live in the settings list's scroll, which would clip and carry away an overlay composed inside them. Bench, Mi 9 Lite: the ghost-digit row's swatch opens the picker seeded on the stored `#474747`, a drag on the field moves the hex live, DONE commits and the row shows the new value, and the value was set back.

### App 2.1.6/244 - the element sheet opens **only as tall as its settings** (firmware unchanged at 2.1.6, `versionCode` 243 → 244, `versionName` stays 2.1.6, 2026-12-08)

On the maintainer's order (*open only till all the settings are shown on screen — it defaults full open even when there are only position settings*), the sheet no longer claims 88% of the window by default: the panel **hugs its content** — Viewport Center's two-axis sheet is two axes tall, Fuel LTRS's sheet is as deep as its visible/digits/position rows — and the old 88%-of-the-window figure survives only as a **cap** (`heightIn(max = …)` on a `BoxWithConstraints` measure, replacing `fillMaxHeight(0.88f)` and the weighted body that always filled it). A fourteen-row element still reaches the cap and scrolls inside it; the slide, the easy ease and the scrim fade are unchanged, and the slide distance now follows the panel's own height. Bench, Mi 9 Lite: Viewport Center's sheet measures about a quarter of the window, Fuel LTRS's a third, both showing every row without scrolling.

### App 2.1.6/243 - the element sheet's slide gets an **easy ease** in both directions (firmware unchanged at 2.1.6, `versionCode` 242 → 243, `versionName` stays 2.1.6, 2026-12-08)

On the maintainer's order (*make the edit menu animation smoother, add an easy ease on both the opening and the closing*), the sheet's slide leaves the page's control easing and gets a curve of its own: **`FastOutSlowInEasing`** — gentle out of the start, gathered through the middle, gentle into the landing — over a slightly longer **280 ms** beat (the page's `SHORT_MS` is 200), so the glide reads as a glide. The same curve and beat ride the opening **and** the closing, and the scrim's fade still rides the panel's fraction, so the dim leaves with the sheet. Motion-off behaviour is unchanged: one frame in, one frame out.

### App 2.1.6/242 - the edit glyph is now an **actual clicky pen**, across the entire app (firmware unchanged at 2.1.6, `versionCode` 241 → 242, `versionName` stays 2.1.6, 2026-12-08)

The fountain pen lasted one commit. On the maintainer's order (*it looks like shit, make it look like an actual clicky pen across the entire app*), `HudIcons.Edit` — the shared edit mark, so the UI Layout rows **and** the vehicle card's corner alike — is redrawn a third time as a **clicky ballpoint pen**: a slim barrel (3.4 units across, against the pencil's 5), a stepped clicker button proud of the top, a clip riding the barrel's upper side with daylight under it, and a long cone running to the point. Two solid bodies, same 24-unit grid and lower-left diagonal; the step, the clip's gap and the cone are the only details that survive ~18 dp. `BarLayoutTest`'s pin moved with it: two closed bodies with area.

### App 2.1.6/241 - the edit glyph stops being a **pencil** and becomes a **pen** (firmware unchanged at 2.1.6, `versionCode` 240 → 241, `versionName` stays 2.1.6, 2026-12-08)

On the maintainer's order (*the pen icon looks more like a pencil, style it better*), `HudIcons.Edit` — the shared edit mark, drawn on the UI Layout rows and the vehicle card's corner alike — is redrawn as a **fountain pen**: a barrel with a flat capped end, a gap for the ferrule band, and a nib split by a slit running from the point back up its centre. Same solid-fill rule and the same lower-left diagonal as the pencil pentagon it replaces (three disjoint closed bodies instead of one, still nothing finer at ~18 dp — the band gap and the slit are the only interior detail that survives the phone's anti-aliasing). `BarLayoutTest`'s pin moved with it: three closed bodies with area, on the 24 grid, point to the lower-left.

### App 2.1.6/240 - the UI Layout row's pen and switch **trade places** (firmware unchanged at 2.1.6, `versionCode` 239 → 240, `versionName` stays 2.1.6, 2026-12-08)

One-line shape change on the maintainer's order (*invert the toggle on off and the pen icon* — confirmed as a position swap, not a colour or meaning change): a UI Layout element row now reads **name … pen glyph, Visible switch**, the two trailing controls having swapped since the pen arrived the day before. Nothing else moves: the pen still opens the element sheet, the switch still edits the element's `SHOW_*` row through the same `ConfigStore` debounce, both keep their 44 dp press boxes (so the rows stay the same height and Viewport Center stays even), and the sheet is unchanged.

### App 2.1.6/239 - the UI Layout rows grow a **pen**, stand at **one height**, and the sheet **slides** (firmware unchanged at 2.1.6, `versionCode` 238 → 239, `versionName` stays 2.1.6, 2026-12-08)

Three app-side touches on the UI Layout group, on the maintainer's order, one day after the Visual canvas left (above). **Every element row now carries a cyan pen glyph** (`HudIcons.Edit`) in a 44 dp press box at its trailing edge — the sheet's door drawn where a finger looks for an edit, and the same box that **evens the row heights**: Viewport Center, the one element without a Visible switch, used to render a switch's height short of its neighbours, and now every row stands at the same 44 dp control box. Tapping the row, the pen, or anywhere on the card opens the same element sheet as before. The sheet's journey is animated: it **slides up from the bottom of the window** on the page's control easing (`HudMotion.SHORT_MS`, 200 ms) and on dismiss **slides back down the way it came** before leaving — one `Animatable` fraction drives both the panel's translation and the scrim's alpha, so the dim fades out with the panel instead of blinking a frame later. The X and the back button route through the same exit; with system motion off, the sheet appears and disappears in one frame, as it always did. No firmware change, no config key touched, no new setting: purely `ui/screens/settings/LayoutElementControls.kt` and its docs.

### App 2.1.6/238 - the UI Layout group's **picture face is gone**: the drag-to-place canvas leaves the app, the list keeps every control (firmware unchanged at 2.1.6, `versionCode` 236 → 238, `versionName` stays 2.1.6, 2026-12-08)

An app-side removal on the maintainer's order, one day after `V2.1.6` shipped the feature: the Visual half of the UI Layout group is deleted — `ui/screens/settings/LayoutCanvas.kt` and `LayoutSimGeometry.kt` go, with `LayoutSimGeometryTest`, and with them the group's `List ⟷ Visual` switch and its `LayoutModeChoice` words. The group now has **one face**: the row list (22 elements, visible switch on the row, the element sheet with every remaining row and its **position block** — slider plus typed figure per axis). Nothing the unit stores became unreachable: the canvas and the list always wrote the same `OFFSET_*`/`BIG_CENTER` keys through the same `ConfigStore`, so the sheet's position block is the whole editing surface left, and the firmware's own `SHOW_ELEMENT_BOUNDS` overlay was already the ground truth for footprints. `versionCode` goes 236 → **238**, skipping 237: that number wore the UI-redesign line that was reverted the same day (`dbfef2d8`), and a reverted build's identity should not be reused by a different binary.

- **What the removal took away, honestly:** dragging a box on a picture of the panel. Aiming at a position is now the slider and the typed figure in the sheet — the same two controls the list always had — which is coarser for a glance-and-drag job and exact for a typed one. The canvas's schematic footprints (calibrated against real glass in `V2.1.6`) left with it; the unit's own overlay still draws them on the panel.

### V2.1.6 - the UI Layout group grows a **picture of the panel you can drag**, and a drive's drawn line **breaks where the log does** (firmware 2.1.5 → 2.1.6, `versionCode` 235 → 236, `versionName` 2.1.5 → 2.1.6, released 2026-12-08)

An app-side release: the firmware line moves by rule 3's default patch bump, but since `v2.1.5` not one byte of `src/` changed besides the version string itself — the widget-mode experiment was built through phase 5 and then removed inside the same cycle (below), and `git diff v2.1.5..HEAD` over `src/`, `include/`, `platformio.ini`, `partitions.csv` is the one-line `FW_VERSION_STR` bump and nothing else. What ships is three things the owner touches: a visual half for the UI Layout settings, drive lines that stop lying at log holes, and a regrouped, compacted App Settings.

- **The UI Layout group grows a Visual half** (`ui/screens/settings/LayoutCanvas.kt`, `LayoutSimGeometry.kt`, new). The group now carries a List ⟷ Visual toggle: the List is the familiar sheet of rows — *is it shown, where is it, how many digits*, in words — while Visual draws the same rows as labelled boxes on a scaled picture of the unit's panel, so **moving the clock is dragging the clock**, and hiding the odometer is tapping it. A drag commits the real number the firmware reads — the element's `OFFSET_*` row — not a separate layout document: both halves write the same keys. The coordinate math lives in `LayoutSimGeometry`, away from Compose so `LayoutSimGeometryTest` can hold it on a JVM: a screen position is `absolute(BIG_CENTER, offset)` and a drag is its inverse, the value window comes from the firmware's own bands (`LayoutElements.axisWindow`), and the commit rounding (`snap`) is deliberately the identical expression to `PositionBlock.commitDrag` — two commit paths on one setting that round differently would land a canvas drag and a slider drag on different pixels from the same thumb position. The drawn boxes are **schematic handles, not hardware measurements**: what matters is where the element is, and the firmware's own `SHOW_ELEMENT_BOUNDS` overlay stays the ground truth for footprints.
- **The footprints were calibrated against the real glass, not guessed.** The first cut placed boxes by dp-per-px scaling; a run of follow-ups walked the geometry to truth: offsets now use screen density (`c55c5486`), the sidebar bars are treated as absolute-positioned like the centre (`c8420611`), boxes anchor by the firmware's own edges — top / left / bottom — instead of being centred (`cbb74814`), and the footprints themselves were recalibrated twice from camera comparisons and a head-on screen photo of the bench dashboard (`cb1eacac`, `b967e57a`). The last fix (`dc477c49`) lifted the clock and date boxes ~20 px: they had been drawn low by the DS-digit clear-gap the per-character repaint work (V2.1.5) introduced around those readouts.
- **A drive's drawn line now breaks where the log does.** A sealed trip file shares one filename, not one continuous line, and every drawn line of a drive used to be one flat polyline: a pause, a dropped BLE link or a two-minute hole in the log became a straight road to a place the ESP never went. Routes are now **TrackRuns** — stretches cut where the trip summary already counts a gap (`dt > TripPolicy.GAP_MS`) — built once by `RunAppender` and drawn run by run: the card sketch, the detail map (per-run line and casing pools), the thinning ladder, the fit, and the preview cache, whose codec goes v1 → v2 so stale single-polyline thumbnails rebuild themselves. The **live map** got the same rule (maintainer, 2026-12-01): `LiveTrack.add` takes the sample's clock, so a quiet stream opens the next piece instead of drawing to where the fix reappeared, and a re-seeded drive is seeded with the pieces the file holds. A pause the recorder announced fills the piece it already opened rather than counting again as a hole.
- **App Settings regroups around a new General card** (`72e1a6c4`, `bf127601`). Getting Started (start tour + `SHOW AT STARTUP`) folds into **General**, which gains **MOTION** from Trips & Storage and wears a new slider-bank badge from the icon pipeline (`sliders-horizontal`; the `app_help` cap is retired with the card). `ROUTE QUALITY` and `AUTO QUALITY` move to **Live Map** under RENDERING; Trips & Storage slim to RECORDING / STORAGE / RECORDED DRIVES; the Always On grants group under **REQUIRED FROM THE PHONE**; named section heads run across the page and identity cards tint by link state. The same pass compacts the page: toggle rows sit on recessed tiles at the switch's 48 dp touch floor — one line each — and the static explanatory sentence under every setting is gone, kept only where it is not prose: the grant rows' status lines, the storage folder readout, the tile attribution credit, the live feedback lines and the amber battery warning.
- **A typed settings value applies when focus leaves the field**, not only on DONE (`0c721b22`) — the number you typed is the number the row carries when you tap elsewhere.
- **Widget mode: built, bench-verified, and removed inside one cycle.** The plan's phases landed between 2026-11-29 and 2026-11-30 — a versioned layout document in NVS (`src/layout.cpp`, key `WLAY`), the `layout.get/set/reset` BLE RPCs, per-element renderers extracted from `updateBigDisplay()`, the widget frame driver on the panel, the app-side plumbing (codec, store, backup integration) and a drag/resize canvas editor — then `8994cfea` reverted the whole lane before any release carried it: storage, renderer dispatch, RPCs, schema wiring and editor are gone from both ends, and the schema is back to 176 rows. Nothing of it ships; the firmware line and the app's RPC surface are exactly V2.1.5's.

**Numbering.** Rule 3's default patch bump puts the firmware at **2.1.6**; as with V2.1.5, the maintainer chose to move **both lines together** (2026-12-08), so the image's `DPPVER=2.1.6` marker, the release title and the app's `versionName` all read one number, and `versionCode` moves 235 → 236.

**Verification.** `pio run` green — RAM 22.7% (74 268 B), Flash 82.9% (1 574 967 B); `firmware.bin` 1 597 344 B, inside the 1.80 MB gate, and the post-build check reports `[image tag] firmware.bin declares itself 2.1.6` (marker at `0x24664`, confirmed again by reading the literal back out of the binary). Byte-compared against the released V2.1.5 image, the two differ in exactly **78 bytes, every one of them version identity or build metadata**: the patch digit in the two version-string copies, the build-time string of a cached object, the ELF SHA-256 embedded in the app descriptor, and the footer's checksum plus esptool validation hash — no instruction or data byte differs. `gen_config_schema.py --check` green with `"firmware": "2.1.6"`. Android: 112 test classes / 1133 tests, 0 failures, 0 errors, 2 skipped; the debug APK carries `versionCode 236` / `versionName 2.1.6` (`aapt dump badging`), 12 648 404 B. **Not verified on a device this cycle**: no phone was connected to the build machine over ADB and the maintainer waved the on-device pass off — the only new bytes in `android/` are the two version strings, and every app commit published here was already on `main`.

**Assets**: `firmware.bin` + `app-debug.apk`, no `.sig` (rule 3).

### V2.1.5 - **every digit on the panel draws on its own**, and the 120 px speed font finally sits on one cap line (firmware 2.1.3 → 2.1.5, `versionCode` 218 → 219, `versionName` 2.1.4 → 2.1.5, released 2026-11-29)

The owner asked for the flicker to go: make **every character update individually**, erasing only around the glyph that actually changed instead of clearing the row it lives in. A second report followed: the `4` in the big speed number looked misaligned next to its neighbours. Both are in this image, and both were the same class of fault — something was asking the panel to repaint a larger area than the pixels it was changing, in one case in the drawing code and in the other inside the font's own raster.

**Numbering.** Rule 3's patch bump would have put the firmware at 2.1.4, but V2.1.4 went out on 2026-11-26 as an **app-only** release (`app-debug.apk` alone, `FW_VERSION` stayed 2.1.3), which had taken both the tag and the release title. Asked how to number a release that carries ESP changes again, the maintainer chose **"both lines to 2.1.5"** — so the image's `DPPVER=2.1.5` marker, the release title and the app's `versionName` all read one number, and 2.1.4 stays a gap in the firmware line with this entry as its explanation.

- **One helper per kind of text, three of them** (`src/ui.cpp`). `drawDsCells()` serves the 28px DS-DIGIT readouts — clock, date, satellite count, battery, timer, instant / avg / max / average speed, fuel litres, odometer — through a `CellRunCache`; `drawTextRun()` serves proportional Conthrax text through a `TextRunCache`; `drawStaticText()` serves the marks that never change once painted — `:` `"` `/` `,`, `" S"`, `" V"`, the fuel and odometer units — through a `StaticTextCache`, so they are painted once and never revisited. Each cell compares the incoming glyph with what its cache says is on the glass and repaints only the differences.
- **Erase boxes come from the font's ink, not from advances** (`measureDs15Ink()` in `src/gfx.cpp`). The cleared band is derived from the compiled VLW glyph records, walked once at boot, with a fixed `-18..0` fallback if the walk finds nothing. `getTextBounds()` cannot be used here: it is advance-based by contract and reports `x1 == 0` (see §2), so it yields a band too wide and vertically off.
- **What a tight box made removable**: the whole-readout clears `clearInstH`, `clearAvgH`, `clearMaxSpdH`, `clearAvgSpdH`, `batClearTop` / `batClearH` and the fuel row's `clearX/Y/W` are gone, along with the old ghost-digit pre-paint loops. The battery keeps its own geometry — the outline is redrawn only when it moves or changes colour, and a fill change repaints only the rows between the old and the new fill top.
- **Three cases still repaint a whole readout, deliberately**: a **colour change** (the neighbours' pixels are still the old colour); a **width change on a right-aligned string** (`10.0 → 9.5` slides every surviving digit, which is why narrowing fuel no longer needs its own clear path); and `forceAll` on a frame where the weather widget has just painted over the panel — the odometer passes `forceDraw || weatherPaintedFrame` so it repairs itself after an overlap.
- **Ghost digits survive the change**: with `SHOW_GHOST_DIGITS` on, a changed cell draws its ghost `8` and its digit together inside the same erase box, so the backdrop stays continuous and unchanged cells keep theirs untouched.
- **Out of scope by nature, not by omission**: the big speed number (the 120px sprite path) was already composited off-screen and pushed in a single DMA blit, so it never had a visible row-clear to remove; the weather widget was left alone at the maintainer's instruction; the splash, pairing and OTA screens are untouched.
- **The `4` was never placement — it was raster data.** The speed digits all draw from one shared cursor per cell, so a horizontal fault was impossible, and measuring the **visible** strokes (alpha > 60) settled it: `0 2 3 5 6 8 9` all sat at `y-76 … y-1` while **`1` and `4` sat at `y-73 … y-3`** — a 3 px-low cap and a 2 px-high foot — and `7` shared the high foot. The glyph record's own box understated the fault because it is padded by faint antialias rows (peak alpha 22 on the `4`'s cap). Right edges already landed together (`x+56` in the lower band, `x+60` overall), which is why the digit read as short rather than shifted.
- **Fixed in the font, not in a nudge table** (`scripts/fix_vlw_digit_metrics.py`, new). The tool resamples each off-band digit's **solid block** into the reference band (solid cap row → `y-76`, solid foot row → `y-1`) and copies the antialias and blank pad rows above and below **unchanged** — resampling the whole bitmap drags those faint rows with it and smears the cap line, which is what the first attempt did and what was reverted. It then rewrites `height` / `dY` and recomputes all fourteen `bitmapOffset` fields the way LovyanGFX's loader will, and never touches `width` / `xAdvance` / `xOffset`. Dry run by default, `--apply` to write, idempotent, self-verifying. Only `1` (`h72→77`, `dY74→77`), `4` (`h73→78`, `dY74→77`) and `7` (`h74→76`, `dY76`) changed; the font grew 44 866 → 45 310 bytes, the `Fonts/` and `data/Fonts/` copies of it stay byte-identical (both now `45310` B, SHA-256 `4221836A81AEF4A7…`), and `include/DS_DIGIT_120px_vlw.h` was regenerated. No placement code moved, `getTextBounds("0")` still returns what the cached `digitWidth[]` / `refY1` were built from, and the repacked glyphs occupy sprite rows 1..78 of the 82-row sprite — the new faint antialias row above the cap fits with nothing clipped. A side benefit: the ghost `8` no longer peeks above a `4`.
- **Docs corrected on the way**: `Conthrax_SemiBold_10px.vlw` is not in the build — every `loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw")` call site falls through to the `Conthrax_SemiBold4pt7b` GFX fallback, and §2 and the file map now say so; the map also now names `Fonts/` as the directory `scripts/vlw_to_header.py` compiles (`data/Fonts/` is LittleFS staging, not the build source).

**Verification.** `pio run` green — RAM 22.7% (74 268 B), Flash 82.9% (1 574 967 B); `firmware.bin` 1 597 344 B, inside the 1.80 MB gate, and the post-build check reports `[image tag] firmware.bin declares itself 2.1.5` (marker at `0x24664`, confirmed again by reading the literal back out of the binary). `gen_config_schema.py --check` green with `"firmware": "2.1.5"`. Android: 111 test classes / 1112 tests, 0 failures, 0 errors; the debug APK carries `versionCode 219` / `versionName 2.1.5` (`aapt dump badging`). Installed on the bench **Mi 9 Lite** over ADB and launched: no `FATAL` / `AndroidRuntime`, process alive, and the settings page builds its rows live from the regenerated schema over BLE — groups **System & General / Display / Sensors Tuning / UI Layout / Performance Monitor**, with the Display card rendering `Screen Rotation`, `Display Width`, `Display Height`, `SPI Bus Frequency`, `Backlight PWM Frequency`, `Display Drive Strength` and both switches.

**The unit was deliberately not flashed from the build machine.** The maintainer asked to update it himself through the app, which is the supported path for this image: **App Settings → the firmware card → pick `V2.1.5`**, and the app fetches `firmware.bin` from this repository's GitHub releases and pushes it over the OTA characteristic (`update/FirmwareReleases.kt` → `ui/screens/FirmwareOtaControl.kt` → `ble/OtaController.kt`, unit side `src/bt_ota.cpp`). The bench unit therefore still runs **2.1.3**, and the Garage tile says `CONNECTED • V2.1.3` for exactly that reason until this release is installed.

**Assets**: `firmware.bin` + `app-debug.apk`, no `.sig` (rule 3). **Known, pre-existing, untouched**: speed-tick frames log `SLOW FRAME ~50ms … spr≈51` (sprite fill + 120px VLW raster + `pushSprite` against a 33 ms threshold; ~17 over-budget frames per 20 s while speed eases, fps still 61.8). Neither change here adds code or measurable ink, so it was flagged rather than retouched without a plan.

### V2.1.4 - the app **follows the car with the app closed**: always-on link, background auto-record, and a **start after reboot** (`versionCode` 211 → 217, `versionName` stays 2.1.4, firmware unchanged at 2.1.3, released 2026-11-26)

The owner asked for the Mi Fitness behaviour (2026-11-26): *"i want the app to be a always running like the mi fitness app... after a phone reboot also"*. The app now keeps its link, its recorder and its weather feed alive with the app closed, on the single-foreground-service model the plan settles in `Implementation plans/BACKGROUND-LINK-PLAN-2026-11-26.md` — and the whole lane is on by default. ESP untouched: no `src/` byte changed since `v2.1.3` (`git diff v2.1.3..HEAD` over `src/`, `include/`, `platformio.ini`, `partitions.csv` is empty), `FW_VERSION` stays **2.1.3**, and `pio run` was re-run as a guard and is green — so this carries `app-debug.apk` alone, like V2.1.2. **This build publishes the whole unreleased 211 → 217 span**: the trip page's one-pass reader and adaptive route (the 211 entry below), the zoomable trend chart (212) and its coolant channel (213), recording **SYNC TRIP WITH DASHBOARD** (214) and drive continuation across an app restart (215) — all documented in *Trip log: one file per drive, tagged with the card* — and the always-on lane described here and in *Always On: the link and the recorder outlive the app*.

- **One service, one dialer, one car** (`service/TripLogService.kt`, `viewmodel/ConnectionViewModel.kt`, `viewmodel/BackgroundTarget.kt`). The foreground service owns the link while no window exists; `ConnectionViewModel` moved to **app scope** (`DashboardApp`) and grew `backgroundWanted` beside `foreground`, so the service's standby dials and the screen's CONNECT run the same ladder into the same one GATT. The target is the **last-connected** paired card (newest `lastConnectedAtMs`, with selected→first fallbacks), never another garage member, and automatic dials yield while a firmware install is busy.
- **It survives a reboot, if the OEM lets it** (`service/BootReceiver.kt`). `BOOT_COMPLETED` (+ the OEM `QUICKBOOT_POWERON`) runs a logged three-question check — master on? Bluetooth on? target unpaused? — and starts the lane. Bench, Mi 9 Lite: real reboot, nobody touched the phone, and auto-recording was running within ~90 s. The **Always On** card (App Settings) carries the switches this needs — battery exemption (read back), notification, and an **AUTOSTART** button for MIUI that shows **no status dot**, because no API can read that flag and the app refuses to paint a tick the OS never confirmed.
- **A hand DISCONNECT stays disconnected** — the pause latch. `disconnect()` persists the unit key in `background_paused_units` (`trip_settings`); a paused target resolves to null, so the service ends instead of chasing the next card, and the latch survives process death, reboot and update until **CONNECT** for that vehicle or a master off → on clears it. STOP keeps its old contract: trip sealed, **link kept**, no re-record until the link drops and returns (`stopLatch`, re-armed by the link watch or by a `EXTRA_LINK_NEW` start).
- **Standby is quiet, not idle-polling** — no link, no frame feed, no wake lock: an ongoing notification (*Dashboard++ on watch*), the link observer, and a **60 s heartbeat** that re-decides (target? pause? weather due?) and ends the service when there is nothing left to watch. Standby never publishes `watching`, so `MainActivity.onStop()` cannot tear the lane down under itself.
- **Fixed on the bench: a notification that outlived its service.** The seal of the last drive called `notify()` after `stopForeground()`, and MIUI kept the pill after the master switch ended the service. `notify()` now stops at the lane boundary and `stopLane()` cancels the id outright — verified by screenshot, not by `mArchive`, which keeps dismissed notifications forever and shows fixed bugs as still present.
- Guards: `WhichCarDoesTheBackgroundChaseTest` (target + pause rules), `AlwaysOnLaneIsWiredWhereItMustTest` (receiver→service, master-off→lane down, `onDestroy`→licence revoked, STOP→lane kept), and the amended `DeletingAVehicleForgetsItTest`. Device matrix run on the Mi 9 Lite with `Motosbu`: boot→dial→link→record, app-closed standby, STOP-with-link, DISCONNECT latch across relaunch, CONNECT resume, master off/on, 90 s screen-off.

### App 2.1.4/211 - a long drive **opens at once**, draws what it can afford, and **keeps its best ten** (`versionCode` 210 → 211, `versionName` 2.1.3 → 2.1.4, firmware unchanged at 2.1.3, shipped in V2.1.4 on 2026-11-26)

The trip page V2.1.3 redesigned was still **laggy on the long drives**, worst on the bench Mi 9 Lite, and the reason was three full walks of the file before the first frame plus a map that rebuilt its projection on every pan. The owner's rule for the fix was **"the app should never show me a drive that is not the file on disk"**, so the answer is not a cache: it is **doing one pass instead of three, and painting before it finishes**. By the maintainer's standing order of 2026-11-23 (*"release both the app and the esp only if changes were made to the esp"*) the ESP did not change - `git diff v2.1.3..HEAD` over `src/`, `include/`, `platformio.ini`, `partitions.csv` is empty, `FW_VERSION` stays **2.1.3** - so this is the second **app-only** release and carries `app-debug.apk` alone. `pio run` was still re-run as a guard and is green: RAM **73,404 B of 327,680 B (22.4 %)**, flash **1,576,127 B (82.9 %)** of the app slot, byte-identical work to the V2.1.3 image.

- **One pass, not three** (`trips/TripDetailReader.kt`, new; `trips/Bucketing.kt`, new). `TripDetailReader.read(file)` walks a drive **once** and fills everything the page draws from the same row in hand: the summary accumulator, the route, the three chart series (bucketed to `MAX_POINTS = 600` by `bucketMax` as it goes, instead of holding 43 000 samples to bucket them afterwards) and the runs, which the replay is fed **row by row** (`RunReplay.row`). Nothing but the finished picture survives: the page used to keep a `List<TripSample>` for as long as it was on screen. The reader appends into `DoubleBuffer`, a growable `double[]`, because three boxed `ArrayList<Double>`s over a long drive were ~130 000 allocations for values read exactly once. `bucketMax` moved out of `ui/components/HudFormat.kt` (its Compose file had nothing to do with it) and grew a `DoubleArray` overload.
- **The page paints before it is read** (`ui/screens/TripDetailScreen.kt`, `viewmodel/TripsViewModel.kt`). `TripsViewModel.detail(row)` is a `suspend fun` running on `Dispatchers.IO`, and the screen holds `Loading` / `Ready` / `Unreadable` in `produceState`: the hero, its figures (from the list's cached summary) and `reading the drive…` appear on the **first frame**, and the content replaces them when the read lands. This is what made the perceived lag actually go away - the parse of the bench's biggest drive was never the thing the finger was waiting for, the *blocked composition* was. A drive is **re-read on every open**: no reopen cache exists, by the rule above, so a file deleted or replaced on disk can never be shown from memory.
- **The route has a point budget, and it is the live map's own rule** (`trips/RouteThinning.kt`, new). A 12-hour drive logs a position every second whether the bike is moving or not, so a detail map could be handed 43 000 points to stroke: `thin()` uses the **same 2 m perpendicular-deviation test** the live route already uses (`deviationM` in `trips/LiveRoute.kt` is `internal` now - one piece of road maths, both maps), and if 2 m cannot fit the budget the tolerance climbs `2 → 4 → 8 → … 64 m` until it does, with a plain stride as the fallback a degenerate file cannot defeat. `ladder()` returns the rungs **finest first** for the budgets `3000 / 1500 / 750 / 400`, and the file's own line is kept when it is already under budget. `RouteMap` gained a required `fitKey`, so *which drive this is* is part of the fit rather than something inferred, and its redraw is guarded on **overlay identity** (`points !== drawnPoints || runs !== drawnRuns`): panning and pinching no longer re-project the line or rebuild the run overlays.
- **AUTO QUALITY - the page that cannot draw 20 fps draws less** (`ui/map/AdaptiveQuality.kt`, new). `FrameRateWatcher` counts real callbacks from `withFrameNanos` (a slow draw delays the next callback, so the callback rate *is* the frame rate), ignores the first window of every open (`WARMUP_MS = 2000`, a frame during layout says nothing), and counts a **1 s window** as slow at **under 20 fps**; **two slow windows in a row** step the page down **one rung**, never more, and never past the coarsest. `rememberAdaptiveRouteLevel(driveKey, enabled, rungs)` returns the rung the screen should ask for, resetting when `driveKey` changes. It is a **switch**, not a policy: **App Settings → Trips & Storage → `AUTO QUALITY`**, key `adaptive_quality`, **default on**, with the note *"Steps a recorded drive's route from 3 000 points down only when the page cannot hold 20 fps. Nothing written to disk changes."* It sits under the ROUTE QUALITY slider and deliberately does **not** move it: the slider is the line the **live** map keeps, this is a last resort on a **recorded** drive, and neither one touches a byte of a trip file. `AdaptiveQualitySettingTest` pins the default, that a stored `false` survives the store's warm-up, and that a watcher cannot drop below the coarsest rung.
- **Ten runs, chosen, on both sides** (`trips/AccelRun.kt`). `AccelRunTracker` grew a `RunSelection`: the **live** lane keeps the **newest 10 plus the best** (`RECENT_AND_BEST` - a run you have just done is on screen *and* the record run never scrolls off mid-drive), and a **sealed file's replay** keeps its **10 quickest** (`QUICKEST`), still in chronological order so the list and the map read oldest-first. `seen` counts every run the drive produced, so the collapsed header can say `10 of 27 runs` rather than implying the drive held ten. `runsFrom()` delegates with `QUICKEST`, and the list rows are numbered from `run.id`, not from their index - dropping a run off the middle must not renumber the survivors. `DEFAULT_MAX_RUNS` / `ARCHIVE_MAX_RUNS` are both **10**; V2.1.2's "live cap 20, archive cap 100" is superseded.
- **The runs block is a drawer** (`HudAccordion` in `ui/screens/TripDetailScreen.kt`). `0-50 RUNS` is **collapsed by default** and says what is behind it before it opens - the count, the seen-count and `BEST x.xx s` - because the runs are the least-looked-at block on the page and they were pushing the charts, the vehicle figures and the log-quality card two screens down. Opening one closes the other drawers; the row → map → card wiring V2.1.3 put there is untouched, so a tapped row still dresses the same line and still floats the same `RunResultCard`.
- **What the cost actually is.** A throwaway probe on the build JVM (written, run, deleted - it is not in the suite), reading a synthetic 37 627-row / 4.88 MB drive (the bench's biggest real file, `trip-20261120-165828-001.csv`, is 37 627 rows): **14 µs per row**, whole read **603 ms** warm (669 ms cold), ladder **4 ms**, series **1 ms** - so `parseLine` is not pathological and the ladder is free. The same reader on the bench phone took **785 ms of wall time for a 2 538-row drive**, far above the JVM's per-row rate: on the phone that figure is FUSE file reading plus a freshly installed debug build running interpreted, not the maths - and it now sits on `Dispatchers.IO`, where it cannot delay a frame.
- **Artifacts and verification:** `app-debug.apk` **12,549,181 B** (SHA-256 `EC35E08F…0DDD123`), `versionCode 211` / `versionName 2.1.4`, no `.sig` (rule 3). **1 021 unit tests, 0 failures, 2 skipped** across 102 classes (four new suites: `RouteThinningTest`, `TripDetailReaderTest`, `FrameRateWatcherTest`, `AdaptiveQualitySettingTest`). Verified over ADB on the bench Mi 9 Lite (`4a8bd532`, `pyxis`) with `Motosbu` in demo mode: the Trips list drew its rows, a drive opened with its hero, scrim figures and the collapsed `0-50 RUNS` drawer painted, and the reader's own bench line read back `rows=2538 pos=2538 parse=785ms ladder=3ms series=1ms` on **one** rung - the 2 m pass already fits 3 000 points, which is the ladder correctly leaving the line at full quality; logcat stayed free of FATAL/ANR all session. **Not measured here, and said plainly:** no scroll-and-pan frame-rate A/B, and no real `AUTO QUALITY` step-down, because no drive on the bench phone needed a second rung; the owner took over the hands-on pass on the long drives, including the 37 627-row file, on the installed `211` build (the final rebuild dropped one unused import and nothing else, so the phone and the artifact are the same code).

### V2.1.3 - **one number for both halves**, and the trip page **becomes the drive it describes** (`versionCode` 206 → 210, `versionName` 2.1.2 → 2.1.3, firmware 2.0.9 → 2.1.3, released 2026-11-23)

**The two version lines are one line again, and this release ships both halves.** The app had run ahead to 2.1.2 while the ESP sat at **2.0.9**, and V2.1.2 shipped no image at all — the named exception to rule 27. Asked how to number a release that carries both, the maintainer chose **"both to 2.1.3"** rather than keep patching a firmware with nothing in it, so `FW_VERSION` moves **2.0.9 → 2.1.3** (one constant, `src/config.cpp`, and the `DPPVER=` marker built from it) and the release carries `firmware.bin` **and** `app-debug.apk`, exactly one `.bin`, no `.sig` (rule 3). **What the image does did not move**: `git diff v2.0.9..HEAD` over `src/`, `include/`, `platformio.ini` is empty, so this is the V2.0.9 build wearing a new name, and the entry says that plainly rather than letting a firmware release imply a firmware change. Rule 3's `+0.0.1` is the default again from here. `pio run` green: RAM **73,404 B of 327,680 B (22.4 %)**, flash **1,576,127 B - 82.9 %** of the app slot, **1,598,400 B** on disk (inside the 1.80 MB gate), tagged **`DPPVER=2.1.3`** at `0x24574`; `config_schema.json` regenerated (46,929 B) so its `firmware` field reads 2.1.3, `gen_config_schema.py --check` green. **The image was not flashed** — the bench unit is flashed by hand by the maintainer.

- **The trip page was rebuilt around the drive** (*210*, `ui/screens/TripDetailScreen.kt`, whole-file rewrite). Two fixed panes: the map is **pinned as a hero** at `weight(2f)` over the top ~40 % and everything else **scrolls under it** - deliberately not a row in the scroll column, so a pan or a pinch on the route is never eaten as a flung list. The figures the owner came for are worn at the map's bottom edge on a 112 dp transparent→near-black scrim: `DISTANCE` alone at `HudeMetric` size, `DURATION` / `AVG` / `MAX` beside it at the page's perf size. A scrim rather than a card, because a framed window over the ground the owner came to look at hides the thing they came to look at. The bar floats over the hero in dialog glass with its own `statusBarsPadding()` (this route is pushed full-bleed and nothing above it applies one): a back chevron and, at the trailing end, a **kebab** - the two shares left the bar because a windscreen glance needs a route and a distance, not two share buttons.
- **A new glyph came with it, and the ledger made it earn its geometry test.** `HudIcons.More` is three r=1.6 discs on the centre line with **2.8 units of daylight** between neighbours, registered in `HudGlyphLedger` as `action.more-menu`; a vertical column (`MoreVert`) was rejected because it lands in `Close`'s neighbourhood at a glance. The new case `more is three dots with daylight between them` measures the gap the way `Pause`'s bars are measured - three dots that touch are a dash, and a dash reads *divider*, not *press me*.
- **The sheet, and the two accidents a Back press can cause.** Its rows are **SHARE CSV** and **SHARE GPX**, both wearing `ExportFile`: one mark for both shares, because a file leaving this system is one act whoever the file is for and the word says which format. The sheet dims the page and closes on the scrim, on the kebab, or on Back - `BackHandler(enabled = menuOpen)` sits ahead of the dismiss handler, so one press never closes the page behind an open sheet.
- **The runs list and the map are one control.** `RunsCard` draws the drive's 0-50 launches oldest first - index, `HH:mm:ss`, finish speed, the seconds big in `HudColors.Yellow`, and **BEST** on the quickest wherever a quickest exists - and a row tap writes the **same `shownRun` state** the map's `onRunTap` writes: the dressed line and the highlighted row (Cyan border, `CardInner` fill) cannot disagree, and `RunResultCard` floats over the hero from either door. No file-format change, no new state: the yellow lines V2.1.2 put on the archive map finally have a list beside them.
- **The 16-cell grid is gone; the figures are grouped by what they answer.** `VEHICLE` (fuel used, economy, battery min-max, coolant min-max) and `LOG QUALITY` (GNSS fix %, GNSS track, the unit's own trip distance, log gaps, samples) reuse the same `StatCell`; the three charts stay hand-drawn `bucketMax` sparklines at `CHART_POINTS = 600` - no charting library entered the app - now 96 dp tall with the verdict in the header (`SPEED peak 94.8 · avg 66.0 km/h`); the folder note and the full-width **DELETE THIS TRIP** keep the foot, the confirm dialog is the old one (bin glyph, rule 7), and every card enters under `HudEnter` on the `STAGGER_MS` ladder. **Carried known look:** a scripted demo drive that launches every ~90 s still stacks ~70 yellow lines into a solid tube on the map - the list makes them readable one at a time, but map-side thinning is still undecided.
- **Copy and choices** (*207-209*): the offline cover's button is **Go to Garage**; user-facing *dashboard* / *ESP32* wording is **Dashboard++** wherever the owner reads it (link copy, service notifications, tab sentences); and the Live rail now cycles **only the grounds the owner picked** - a per-ground picker on the Live Map card stored as `map_cycle`, comma-joined in catalogue order, walked by `MapStyles.cycleFrom`, where an empty row means *never narrowed* so a stale id drops out instead of breaking the cycle.
- **Artifacts and verification:** `firmware.bin` **1,598,400 B** (`DPPVER=2.1.3`) + `app-debug.apk` **12,532,801 B** (SHA-256 `60989A23…F1BD95F5`), `versionCode 210` / `versionName 2.1.3`, no `.sig` (rule 3). **995 unit tests, 0 failures, 2 skipped** across 98 classes. Verified over ADB on the bench Mi 9 Lite (`4a8bd532`, `pyxis`) with `Motosbu` in demo mode: `dumpsys package` read back `210 / 2.1.3` and App Settings printed **2.1.3**; a 43-run drive opened on the redesigned page drew the hero figures over the satellite ground with the yellow run lines intact, held the map pinned while the whole list scrolled, dressed row 43 from the list and floated its card (`0-50 · 7.12 s · 23:08:45 · 54 km/h`), opened the kebab and handed **SHARE CSV** to the system chooser (`Share trip`), cancelled the delete dialog, and left the sheet before it left the page on Back; logcat stayed free of FATAL/ANR all session.

### V2.1.2 - the fuel table **grows up**, the tour **teaches the glass**, and every drive **keeps its launches** (`versionCode` 188 → 206, `versionName` 2.1.1 → 2.1.2, firmware unchanged at 2.0.9, released 2026-11-23)

This is the **first release under the app's own version line**: firmware has changed nothing since V2.0.9 (`git diff v2.0.9..HEAD` over `src/`, `include/`, `platformio.ini`, `partitions.csv` is empty), so by the maintainer's order of 2026-11-23 — *"release both the app and the esp only if changes were made to the esp"* — the ESP is **not released and not shipped**: this release carries `app-debug.apk` only, the one exception to rule 27 asked for, and `FW_VERSION` stays **2.0.9**. The app's firmware dropdown cannot be confused by it: `FirmwareReleases.parseReleases` skips any release without an uploaded `firmware.bin`, so this release never appears in the flash list, while `AppUpdate` reads the APK and offers the upgrade.

- **The fuel calibration is a real table now** (*191–196*, `ui/screens/settings/FuelPointTable.kt`). The ohms array left the generic row list and became the unit page's point table drawn natively: a live sender reading and level bar, ruled columns of bare values, a **READ** button per row that captures into that slot, capture marks on rows that hold a value, end chips, a point count that re-reads itself when it changes (the refresh button is gone because the table watches the setting), index-as-`L` instead of a duplicate number column, and a full-width **Linear Fill** under the table wearing the new fuel-tank glyph, with **Smoothing Factor** moved above the card. A sweep then **stripped the feature-explainer prose app-wide** — the settings page says what a control *is* now, not what it does.
- **The power bars learned the unit's scales and inks** (*189–190*) — BATT and TEMP ride the fuel rail's shape on the unit's own ends, fade points and colours (`ui/screens/PowerScales.kt`), `INPUT OK` became the level's `PCT`, and STOP holds the readings until START. Entries above.
- **The ground under every map became a choice, ten deep** (*198–200*, entries above): keyless grounds in App Settings, a rail mark on the live map that cycles them in place with a naming chip, Graphite/Hybrid/Relief with stacked Esri label layers, tiles fetched one generation deeper.
- **A tour teaches the glass** (*201*, `Tutorial.kt` / `TutorialOverlay.kt`): a Getting Started card and a start-tour switch, with a per-card *don't show* so an owner can retire a card for good instead of dismissing it forever.
- **The garage got its name** (*203*): the vehicles mark is a garage front and the menu tab reads **Garage**.
- **Every drive keeps its 0-50 runs** (*204–205*). `AccelRunTracker` grew a replay — `runsFrom(samples)` walks a recorded file's `tmr_st`/`tmr_s` beside the positions and rebuilds the runs with the **same transition rules** the live lane uses (opens mid-flight at the file's first `1`, closes on `1→2` with the unit's time, drops anything that ended on the cap or went to `0`, keeps only reached targets), so an archived run cannot disagree with the yellow line the live map drew. **No file-format change, no migration**: the drives already on phones get their runs back on open. The ink, the 5 dp yellow over a style casing, the 24 dp tap radius and the white selection live in one `ui/map/RunOverlay.kt` both maps share, and the result card is one `RunResultCard` both pages float — on the detail page it stays until the next tap (or a tap on the card itself, because the card can cover the very line it describes). Live cap 20, archive cap 100, oldest dropped first — superseded in V2.1.4 by `RunSelection`: the live lane keeps the newest 10 **plus the quickest**, a sealed file its **10 quickest**. The bench caught one real bug: the detail map's `manager.clear()` made the overlay's by-identity guard lie, so the first tap erased every run line — the bookkeeping is dropped at the wipe site now, proven on the phone by pixel scan (white 0 → 395 px around the tapped line, yellow intact).
- **Artifacts and verification:** `app-debug.apk` **12,500,033 B**, `versionCode 206` / `versionName 2.1.2`, no `.sig` (rule 3). **991 unit tests, 0 failures, 2 skipped.** Verified over ADB on the bench Mi 9 Lite (`4a8bd532`): `206 / 2.1.2` read back from `dumpsys`, a drive opened on the detail map drew its runs over the route and tapping a run dressed it white with the result card, and logcat stayed free of FATAL/ANR. One known look, maintainer's call pending: a scripted demo drive with a launch every ~90 s stacks ~70 runs into a solid yellow tube at the cap — correct, but unreadable, thinning is undecided.

### App 2.1.1/200 - the map ground grows to **ten**, one of them stacks labels, and one ceiling claim dies (`versionCode` 199 → 200)

- **Three keyless grounds join the catalogue** (maintainer: *"implement them all"*, after the candidate pass below). **Graphite** (Esri World Dark Gray Base, `Canvas/World_Dark_Gray_Base`, cache key `EsriDarkGray`, `maxZoom = 16`) is the dark map this dashboard's palette was asking for and HUD Dark was approximating with a colour matrix over OSM's ink: a basemap drawn dark at source, carrying almost no text of its own, with the lightest wash in the catalogue (0.06/0.40) because a heavy scrim over an already-dark map is just a dimmer map. **Hybrid** (World Imagery with Esri's `Reference/World_Transportation` and `Reference/World_Boundaries_and_Places` layers laid over it) is the answer for Satellite's one real complaint - *"I want the labels back, but I want the aerial image underneath"* - reusing Satellite's exact imagery source and key so one planet is cached once, and adding only the labels. **Relief** (Esri World Topographic Map, cache key `EsriTopo`) is Terrain's answer to *"keep zooming"*: contours, spot heights, indexed relief and cartographic shields at **z19**, where OpenTopoMap's own ceiling is z17 - a real gap at the follow zoom, not a taste difference. Each sits **beside the family it belongs to** in `MapStyles.ALL`, never appended, because an owner learns the rail's neighbours by feel and the rail is guaranteed to walk the settings page's order; the catalogue's own comment says so where a reorder would pass. Full write-up: **"The map ground the app draws on"**.
- **The type that makes a hybrid possible is `MapTileLayer`, not a new style.** A stacked ground is one `MapStyle` plus `overlays: List<MapTileLayer>` - each layer a fetch with its own source, ceiling, cache key and credit - and it cannot be a style, or the picker offers a basemap-less row the owner reads as broken (`aLayerIsALayerAndNeverAGround` holds that and the rest of the stack's invariants: unique layer ids that are never a ground's, every layer carrying a server and an attribution, exactly one ground stacking labels, that ground being an imagery ground reusing another ground's URLs, and a basemap-less ground stacking nothing). `MapStyleApplier` inserts the layers **below** the ground overlay, so the cockpit wash scrimms a label exactly like it scrimmed the road that label names (`aGroundStackingLabelsDrawsThemUnderTheWashAndLetsThemGo`), and the drive goes in above both at `lineInsertAt`, which stopped being a hard-coded `1` and reads `layers.size + 1`. Two 6.1.20 facts are recorded where they can be read, and both were **written down wrong first** and corrected against the bytecode - which is why they are stated with the method, not the vibe: a layer's `TilesOverlay` must load on `Color.TRANSPARENT` or its default grey placeholder brick paints **over** an aerial image while it loads, and teardown is `detach()` - the door `MapView.onDetach` itself calls - because there is **no `dispose()`** on the provider path to reach for, while `SqlTileWriter.mDb` is a process-wide **static** and `SqlTileWriter.onDetach()` is an empty method (`0: return`), so no ground change can close the store out from under another map, and `MapTileProviderBasic(context, source)` - the constructor the layers use - passes a null writer that the three-argument form fills with a `SqlTileWriter`, putting their tiles in the same `cache.db` as every basemap. `restoreGround()` became `restoreChrome()`: the trip detail map empties the overlay manager, and since this release it has label layers to put back too.
- **Every zoom ceiling in the Esri family is now a byte signature, and one project claim was retracted by it.** Out-of-range answers from those hosts come in three shapes that mean different things - a 2,521 B grey card (`c0d6b6be`) is a source that ran out of generations (clamp for it: that is how the dark base and the hillshade were found to stop at **z16**), a 2,420 B flat single colour is the basemap's own featureless tile for open country (never clamp for it), and an 872 B all-transparent PNG is a reference layer saying "nothing here". Probing with the app's own User-Agent also killed a claim this repository had already written down: **Street Atlas does serve tiles above z16** (Berlin z19 = 12,319 B of ink, NYC = 9,419 B). What had looked like a ceiling was an empty-area tile plus a bug in the probe itself, which passed longitude where the template wanted latitude and fetched Togo while claiming Milan. `street.maxZoom` stays **19**, and the rule left behind: a ceiling claim needs a hash, a coordinate, and a second coordinate.
- **Which candidates did not make it, with the reason measured** (2026-11-22): CARTO unchanged and still a `wm-`-prefixed placeholder to a keyless request; Stamen/Stadia's legacy host `503`-ing without a key; OpenRailwayMap no longer resolving; Waymarked Trails serving placeholders past z16; National Geographic placeholder-keyless. The vector door stays shut for the same reason as before - OpenFreeMap's dark vector tiles want a renderer osmdroid is not.
- **The guards that came with it** - 951 → **955 tests**, `MapStyleContractTest` at 16 and `MapStyleSettingTest` at 9 in the map lane: `noSourceAnywhereAsksForAKey` reads **styles and layers together** and rejects `key=`, `apikey`, `token`, `secret`, `signature=`, `subscribe` and any query string at all, so a keyed host cannot enter the catalogue as an overlay; `aCacheKeyIsSharedOnlyByStylesDrawingTheSameTiles` widened to walk both collections, since a layer's tiles are filed in the same table as a basemap's - Hybrid borrowing Satellite's `EsriImagery` key stays legal, a road-label tile filed under that key would not; `aLayerIsALayerAndNeverAGround` holding the stack invariants (unique layer ids that are never a ground's, every layer carrying a server and an attribution, exactly one ground stacking labels, that ground being an imagery ground that reuses a plain ground's URLs, and a basemap-less ground stacking nothing); `everyLayerCoversTheZoomTheLivePageHoldsTheCameraAt` pinning `layer.maxZoom >= 15` **and** `layer.maxZoom >= style.maxZoom` - a label layer shallower than its own basemap would drop every name off the screen while the imagery kept zooming, which is precisely the failure a stacked ground is built to avoid, and it is the rule that would stop a future z14-only layer being bolted onto a z19 ground; and in the settings lane, `aGroundStackingLabelsDrawsThemUnderTheWashAndLetsThemGo`, which fails if the label layers are ever drawn over the wash or the vectors, or are left attached when the ground changes.
- **Bench verification on the Mi 9 Lite (`pyxis`), demo telemetry, `versionCode=200` read back from `dumpsys package`.** Ten grounds cycle on the rail in the new order, every press naming itself in the mark's `content-desc` (`…(now Relief)`, `…(now Graphite)`, `…(now Hybrid)`) and showing its own credit line: Graphite under `© Esri, HERE, Garmin · © OpenStreetMap contributors`, Relief under `© Esri, HERE, Garmin, USGS, GEBCO · © OpenStreetMap contributors`. Relief drew contours and spot heights where the circuit runs into the hills; Graphite drew charcoal streets with its casing and no labels at all; Hybrid drew aerial imagery **with** street names, place names and a numbered shield under the cyan line. Screenshots confirm the stacking: the wash dims a label like the road it names, and the drive stays the brightest thing on the map. **Switching Hybrid → Graphite leaves nothing behind** - no street name, no place name, no ghost of the image - and Graphite → Hybrid brings both layers back in one session. The **trip detail page** was opened on Hybrid so the `clear()`/`restoreChrome()` path ran with a stacked ground: imagery, labels and START/END all present. The picker lists all ten with each ground's sentence and credit; the pick survived `am force-stop` (rail read `Hybrid` after a relaunch); and both directions were read again - the rail parked on Quiet showed `Quiet` on the App Settings row, and picking **Relief** there moved the rail's label. No FATAL, ANR or crash-buffer entry all session.
- **What the extra layers cost, in bytes rather than adjectives.** Hybrid is **three requests per tile** and at Milan z15 measured **~35 KB imagery + ~31 KB road labels + ~0.9 KB place labels**, so ~**2.3× Satellite** - the road overlay is a full cartographic layer, not a coat of text. The phone agrees: the tile store that session left behind held **3,590 tiles in one 46.4 MB `cache.db`**, the two label layers' 188 tiles filed in the same table as every basemap, and the byte histogram proved they carry ink (84 of 94 road tiles, 66 of 94 place tiles above the transparent placeholder's size) after two passes through Hybrid with their providers detached between - the shared database kept taking writes the whole way.
- **Two bench findings recorded rather than quietly patched.** (1) Rapid ground cycling got the **Quiet** host to answer a run of tiles with `429 Your bot is making too many requests. Please reduce your request rate` (same host, same morning, as the probe pass). Nothing in the app bursts retries and a drive never cycles grounds, so this is a tile-lane **policy** question - Wikimedia's usage policy asks for a User-Agent carrying a way to reach the operator - and whose contact details ship in that header is the maintainer's call, not an agent's. (2) The frame cost of the label layers is a **null result**: interleaved 12 s `gfxinfo` windows with the recorder running put Satellite at 666/39.94 %, 659/55.54 %, 660/29.70 %, 665/30.23 % frames/janky and Hybrid at 667/68.82 %, 667/54.27 %, 674/36.35 %, 665/69.77 % - the same band, overlapping, so no label-layer penalty can be separated from what aerial imagery already cost this phone (confound named: partly-cold caches, a screenful of PNGs decoding while the drive line grew).
- 955 tests, 2 skipped, 0 failures across 94 classes. Debug APK 12,466,591 B, reproducible across a `--rerun-tasks` rebuild (SHA-256 `C16242D6…C029E60`), installed and verified on the bench phone. No firmware change: nothing under `src/` was touched, `FW_VERSION` stays **2.0.9** as the tree has it (the bench unit still runs **2.0.8**), and no update backend was touched (rule 32).

### App 2.1.1/199 - the Live page gets **a mark that changes the ground under its own map** (`versionCode` 198 → 199)

- **A ground picker on the map itself** (maintainer: *"add a map icon in the live map that allows the user to change map style in realtime"*). The Live page's rail gained a fourth mark under the zoom steps - `HudIcons.Layers`, a sheet over a sheet, ledger id `action.map-ground`, geometry-tested with the rest of the HUD set. One press lays the next ground in catalogue order and wraps: `MapStyles.nextAfter` plus `MapStyleContractTest.theLivePageCycleWalksTheCatalogueAndComesBackAround`, which walks all seven and back to the first. The rail grew one row and stayed page-centred (bench bounds: the mark at `[956,1285][1017,1346]`, the eye still at the top of the block).
- **A press is a settings change, not a preview.** It writes both doors the App Settings picker writes, in the same press: `MapStylePref.set(next.id)` for the map under the finger and `RecorderSettings.setMapStyle(next.id)` for the drive and the Live Map card. And it reads the mirror for its own label, so a pick made on the settings page re-inks the mark without a restart - the pair of directions proven on the phone, not inferred.
- **The glyph cannot say *OpenTopoMap*, so the page does.** The style's label appears as a glass chip beside the mark for 2.4 s and puts itself away; it is never stored, because a name outliving the press would claim something about a map someone else may have changed since. The chip sits in the map's slot and is deliberately outside the map's `touchRefusals` - it is not a control, so a swipe from it pans the map, like one from the credit chip.
- **What the bench taught about proving a 2.4 s chip.** `uiautomator dump` waits for a window that never goes idle on this page (the arrow moves every fix), so a dump costs 2-3 s and its snapshot lands late: the chip looked absent from accessibility while screenshots showed it painted at full ink. The fade came out on that reading - and the same burst of twelve dumps caught the name **once** with the fade and **once** without it, at the same point in the sequence (`text="Street Atlas" bounds="[724,1098][876,1127]"`). The instrument was wrong, not the widget; the fade is back, and the probe that works - a burst across the window, read alongside the rail's `content-desc`, which never races a timer - is recorded in `LiveTab.kt` and pinned by `MapStyleSettingTest`.
- **Bench verification on the Mi 9 Lite (`pyxis`), demo telemetry, unit `Motosbu` on FW 2.0.8.** Seven presses walked `Street Atlas → Satellite → Terrain → HUD Ground → OpenStreetMap → Quiet → HUD Dark → Street Atlas`, every one naming the ground in its `content-desc` and showing that ground's own credit line (`© Esri, Maxar, Earthstar Geographics` under Satellite, `© OpenStreetMap contributors © OpenTopoMap (CC-BY-SA)` under Terrain, `No basemap - this drive is drawn on the app's own ground` under HUD Ground). The chip self-cleared (empty four seconds after a press). The choice survived `am force-stop` and a relaunch (`HUD Ground` back on the rail), and App Settings → **Live Map** → **MAP GROUND** read `HUD Ground` - written by the rail, shown by the card. The other direction too: picking **Terrain** on that card moved the rail's label to `Terrain` and the map's credit to OpenTopoMap, with no restart. Live-page frame window after a press (20 s, `gfxinfo` reset): **1,142 frames, 312 janky (27.32 %), p50 14 ms / p90 20 ms / p99 29 ms, 0 missed vsync**; no FATAL, ANR or crash-buffer entry for the package.
- 951 tests, 2 skipped, 0 failures across 94 classes. Debug APK 12,466,591 B. No firmware change: nothing under `src/` was touched, `FW_VERSION` stays **2.0.9** as the tree has it (the bench unit still runs **2.0.8**, and said so on the card all session), and no update backend was touched (rule 32).

### App 2.1.1/198 - the ground under the map **becomes a choice**, and the zoom **fetches a generation deeper** (`versionCode` 197 → 198)

- **Seven grounds, chosen in App Settings** (maintainer: *"add different map styles and allow the user to choose between them in the app settings"*). `ui/map/MapStyles.kt` holds the catalogue as one `MapStyle` record per ground: **OpenStreetMap** (the shipped default, keeping the exact wash the page had), **Quiet** (Wikimedia's renderer), **HUD Dark** (the *same* OSM tiles through a `ColourMatrix`), **Street Atlas** and **Satellite** (Esri World Street Map / World Imagery), **Terrain** (OpenTopoMap, its own z17 ceiling) and **HUD Ground** (no tiles: the drive on the app's own ground and hairline grid, and nothing to fetch). A style is a tile server plus its ink - wash, vignette, casing, credit, zoom bounds - and every one of them is **keyless**, so `AGENTS.md` rule 21 has nothing to bite on. CARTO's dark basemap was rejected by measurement, not taste: since 2026-09-25 `basemaps.cartocdn.com` answers a keyless request with a `wm-`-prefixed placeholder tile, which makes it a keyed source. Full write-up: **"The map ground the app draws on"**.
- **One setting, every map surface.** The pick lives in App Settings → **Live Map** → **MAP GROUND**, persists in `trip_settings` as `map_style`, is seeded into `MapStylePref` during the splash so a cold start never draws the default and swaps, and both map holders read the mirror as state and re-apply - so a pick made on the settings page moves a map already on screen. `MapStyleSettingTest` walks that lane by source text and fails when the row leaves the card, the store stops being warmed, or a map starts choosing its own tile source or ceiling.
- **The wash moved from on top of the map to inside it.** The cockpit scrim used to be Compose rects painted *over* the map slot, dimming the drive's own cyan line with the tiles; it is `MapGroundOverlay` now, an osmdroid overlay at overlay-manager index 0 - above the tiles, below the vectors - with per-style `scrim`/`vignette` (0.18/0.55 on OpenStreetMap down to 0.05/0.35 on Satellite). Because the cyan line has no edge against imagery or a dark ground, every route piece draws a real second `Polyline` as a **casing** (6.1.20's polyline has exactly one paint), and the provider's credit rides the map's own bottom-left corner as `MapCredit`.
- **The zoom asks for one tile generation deeper** (maintainer: continuous, centred, *"sized to the maximum to avoid pixelation"*). Checked against the artifact: `movementMode = POSITION`, `setZoomWithCenter` and `setTileSizeMultiplier` do not exist in 6.1.20 or in current `master`, and `setTilesScaledToDpi(true)` alone sizes the global tile to `density · 256 · factor` (704 px here) and then *enlarges* it again at every fractional level, because `TilesOverlay` always fetches `floor(zoom)` and stretches by `2^(z − floor z)`. So `MapZoom` halves the world (`TILE_SCALE_FACTOR = 0.5f`, written once by `MapStyleApplier`) and translates every level the app decides by +1 (`toView`/`fromView`, bounds included, ceiling held `CEILING_EPS` under the source's own). Same apparent scale, same centre lock, and no fractional level ever blows a tile up.
- **Bench proof of the fetch depth, read off the phone's own cache.** With the tile store emptied over the demo circuit, `cache.db` filled at **z16** at the follow level (owner 15.0 → view 16.0); three rail presses to owner 18.0 → view 19.0 left rows at **z17, z18 and z19** - every stored PNG the full 256 px the server sent, and **no z14 or z15 row in the database at all**. Terrain proved the ceiling the other way: its rows stop at **z17** in the same file where the uncapped sources reached z18/z19, and parked at `viewMax` 17.999 it still drew those z17 tiles enlarged - no loading tiles, no grey wall. Satellite's `provider` column showed the one shared database serving imagery under its own key. (Decoded from `SqlTileWriter`'s key packing, `((z·2^z + x) << z) + y`, read off the 6.1.20 bytecode.)
- **The cache door tells the truth about size.** **CLEAR TILE CACHE** on the Live Map card (behind a confirm dialog, bin glyph) empties the store - which in 6.1.20 is **one SQLite file**, `files/osmtiles/cache.db` (27.4 MB holding 2,533 tiles, `key`/`provider`/`tile`/`expires`), not a folder per style as the first version of this assumed. That version counted *files*, so the bench cleared a quarter of a gigabyte and the card said `Removed 2 cached tiles`; `clearTileCache()` hands back bytes now and the card says `Cleared 15.0 MB of cached tiles.`, or `The tile cache was already empty.` when there was nothing to clear. Both sentences verified on the phone, with `ls` showing the directory empty behind them.
- 948 tests, 2 skipped, 0 failures across 94 classes (`MapStyleContractTest` adds the catalogue, wash-matrix, ArcGIS `{z}/{y}/{x}` and the two zoom guards `everyLevelAsksItsHostForOneGenerationDeeper` and `aViewNeverAsksASourceForALevelThatSourceDoesNotHave`). Debug APK 12,524,117 B, installed and verified on the Mi 9 Lite (`pyxis`) over ADB on FW 2.0.8 with demo telemetry: all seven grounds picked from the menu with their own sentence, credit and ground; style surviving a force-stop and relaunch; cache cleared twice; zoom rail run to the Terrain ceiling. Frame cost on the Live page over 20 s windows: **538 frames, 76 janky (14.1 %), p50 12 ms / p90 17 ms / p99 24 ms** on HUD Dark, and **1,096 frames, 243 janky (22.2 %), p50 13 ms / p90 20 ms / p99 28 ms** on Satellite, **0 missed vsync** in both; no FATAL, ANR or crash-buffer entry for the package.

### App 2.1.1/190 - the two power bars **wear the unit's scales and its inks** (`versionCode` 189 → 190)

- **The bars are the unit's bars now** (maintainer, 2026-11-20: *"the batt bar should go from red for low voltage, to yellow, to green for optimal voltage… the temp bar from blue for cold to yellow for operating temp to red for hot, basically simulating the behaviour of the display of the esp"*, and on how wide they should be: *"change the scale dinamically based on the scales in the ESP settings"*). `LiveHud`'s BATT and TEMP cells stopped carrying the app's own numbers. The coolant bar is drawn on the unit's `TEMP_BAR_MIN`/`TEMP_BAR_MAX`, through its fade points `TEMP_WARN_LOW`/`YEL`/`RED`, in its three inks `COLOR_TEMP_NORM`/`_WARN`/`_CRIT`; the Live page reads all eight once per connection through `api.config(timeoutMs = 10_000)` and holds them for as long as that dashboard is on screen. Until the answer lands — or if it never does — the bars draw the firmware's compiled defaults (10–110 °C, 20/45/90 °C) over the app's own palette, and a forgotten unit goes back to them with the rest of the runtime.
- **`ui/screens/PowerScales.kt` is that sidebar in Kotlin**: `cfgValidate()`'s clamp order re-run on the phone so the two never disagree, a `min >= max` answer refused rather than clamped into a one-degree bar, and `rampColor3()`'s shape — flat outside the end stops, and between them a channel-by-channel blend like `blendColorLinear()`, **not** Compose's `lerp`, which is a perceptual OKLab mix and walks blue→yellow through mint, an ink no dash puts down.
- **The battery has no settings to read**, so its scale is mirrored rather than fetched: 10.5–14.5 V from `drawBatteryIcon()`'s `(v - 10.5) / 4.0`, red below 11.8 V and green from 13.1 V from the digit colouring in `src/ui.cpp`, yellow at the centre of that span. It is the one honest asymmetry on the shelf, and `PowerScales` says so in its own header.
- **The reading moved to the bar's right end and took the bar's colour with it.** `PowerBar` draws label, bar, then the figure right-aligned in a fixed 56 dp `BarFigureBox` — the same box the litres use — so BATT, TEMP and FUEL all end at the same x, and one ink carries bar and number the way the unit paints its battery digits beside its icon. That retires the figures' last two colour rules (`> 15.0 V`, `> 105 °C`): the ramp owns the verdict now.
- Proven on the bench unit at 86 °C: it was found running a **0–110 °C** bar, fade points **33/35/90 °C**, cyan `#00fffb` cold stop, and the phone drew exactly that — a 78 % fill (0–110, not the app's own 10–110) in `#FF1400`, whose blue channel of exactly 0 is only reachable from the unit's `#ff0000`, never from the app's `HudColors.Red` `#FF1744`. `PowerScalesTest` (10 cases) pins the clamp order, the flat ends, the exact blends and the fallbacks; `theScalesComeFromTheUnitAndFallBackToItsDefaults` pins both ends of the wire. 915 tests, 0 failures; installed and verified on the Mi 9 Lite over ADB.

### App 2.1.1/189 - BATT and TEMP ride **the fuel rail's shape**, `INPUT OK` becomes **the level's percentage**, and STOP **holds the readings** (`versionCode` 188 → 189)

- **The power figures get the fuel rail's bar** (*"turn the batt and temp into bars styled like the fuel bar and put them between the speed group and the fuel bar"*). `PowerCell` became `PowerBar`: the same caps label and figure, and beside them the shared `FlowBar` filled from the reading. Their scales are the ones the retired five-minute traces were pinned to - `(volts - 10.0) / 6.0 * 100.0` and `temp / 1.3` (0-130 °C) - and their colours are the thresholds the figures always carried: the bar goes red outside 11.5 V / 15.0 V and above 105 °C, cyan otherwise, while the figure keeps its white/red language. The order in the bottom shelf's column is now the order the owner asked for: `SPEED` over the strip, then BATT, then TEMP, then the fuel line - all three bars one shape, one place. (The same two bars shipped once in the reverted 186 band, from that commit's prior art; this time they sit in the column that survived.)
- **`INPUT OK` is the fuel percentage now** (*"remove the imout ok field and turn it into fuel percentage"*). The strip's fourth cell reads `PCT` and the level, coloured by the same `barColor` as the bar above it, so a dim sender dims its own number; the amber sentence under the strip already names the fault, and `fuelStateLabel` is gone. One percentage on the shelf: the fuel line's own row dropped its `%` figure and keeps `FUEL`, the bar and the litres.
- **STOP freezes the readings, START lets them go** (*"when i stop the recording the live data stop being recorded but they still visible and then when i press start again the data reset"*). The display lane keeps hearing the unit after the file is sealed, so `LiveTab` no longer passes `state.snapshot` straight to the shelves: it holds the last frame of the drive that ended (`shown` / `holding`) and both shelves stay visible and still. START releases the hold and the new drive's first frame takes the frozen one's place - no fake zeroes and no blank shelf. The map is deliberately **not** held (where the car is belongs to the map, 2.0.7/179), a forgotten unit clears the hold with the rest of the runtime (`deviceKey == null` is a blank page, not a still of somebody else's ride), and the hold is page-local `remember`: nothing is written to storage.
- **Verified.** **903 unit tests, 0 failures, 2 skipped** (2 new: `theFuelLevelTookTheInputCellsPlaceAndPowerRidesTheFuelRailsShape`, `stoppingADriveFreezesTheReadingsUntilTheNextStart`; the existing shelf, gauge and strip guards untouched). Debug APK `versionCode 189` / `versionName 2.1.1` (12,416,666 B) built, installed and launched on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` linked in demo mode. `uiautomator` read the new bottom shelf as `SPEED … BATT 12.73 V / TEMP 85.2 °C / FUEL 5.43 L / INST … / PCT 77 %` with **no `INPUT` node**; STOP left `BATT 12.73 V`, `TEMP 85.2 °C`, `PCT 77 %` and `DIST 41.14 km` identical across two dumps six seconds apart while the map kept following, and START moved them again (`12.30 → 12.56 V`, `77 → 78 %`). Logcat stayed free of FATAL/ANR, and `pio run` stayed green with **no firmware source touched** (RAM 73,404 B / 22.4 %, flash 1,576,127 B / 82.9 %, `DPPVER=2.0.9`).

### V2.0.9 - the glass slides **under the bar**, the traces leave the dial, and the blue line gets **a dial of its own** (`versionCode` 184 → 188, firmware 2.0.8 → 2.0.9, released 2026-11-19)

- **The shelves slide, the rail stands still, the dial scales to the road** (*`versionCode` 185*). The top and bottom shelves now arrive and leave as translations - `AnimatedVisibility` on the page, the glass entering from its own page edge (`shelfEnter` / `shelfExit`), still switched by the rail's eye, still obeying the app's motion switch (`EnterTransition.None` / `ExitTransition.None`). The eye rail hangs off the **page's** vertical middle (`align(Alignment.CenterEnd)`) rather than off the gap between the shelves, so hiding the glass never moves its own handle. The five-minute BATT and TEMP traces are off the page (*"the battery and temp graphs are useless"*) - `LiveTrends` deleted, the two figures, their 11.5 V / 15.0 V / 105 °C thresholds and colours kept, the history window no longer kept for a chart nobody draws. Every shelf section wears a caps word (`GNSS`, `TRIP`, `SPEED`, `FUEL`). And the dial's full scale is now `speedScale(s) = max(s.max, s.spd) + 10.0` - the sweep is measured against the top speed this session has reached, not a fixed band.
- **The slide goes under the 5-icon menu bar** (*"fix the bottom ui panel animation, it should go under the 5 icons menu bar"*). The slide is a `graphicsLayer` translation and nothing between the shelves and the window clipped at the page edge, so on the way out the glass was painted over the tab bar. The Live page's root `Box` is now `clipToBounds()` - the page edge is the clip line, the band drops out of sight behind the bar's hairline and rises back from under it. One line, guarded by name, scoped to the Live page.
- **ROUTE QUALITY - the app's dial for the live blue line** (*"in the app settings add a quality slider for the route, make it go full quality up to 10000km at max quality"*). App Settings → **Trips & Storage** gained a 0-100 slider (5 % steps, default 100, DataStore key `route_quality`, warmed at boot, saved on drag-release). Its ends are `TrackQuality.fromQuality` (186): at 100 the Douglas-Peucker tolerance is 2 m **and never climbs**, with a 1 000 000-position drive budget - the redundancy scheme's full promise, and enough held positions for 10 000 km of driving; at 0 the line thins early (4 m base, ceiling 64 m, budget 30 000). The slider moves the live line only: **recorded trip files are unaffected**, every fix still goes to the CSV, and the recorder reads the setting once when a drive opens. Behaviour-tested at both ends - a zigzag no chord can cover holds every point at full quality while the cheap setting throws the wiggles away.
- **The bottom-band reorganisation shipped at 186 and was reverted at the same day's word** (*"the bottom band is even worse, revert it back to what it was"*): `LiveHud.kt` and its contract test came back byte-for-byte from the 185 build - the readings column and the gauge, the `INPUT OK` cell and all - while the slide clip, the slider and everything else from that build stayed. The history is honest about both halves.
- **Firmware 2.0.8 → 2.0.9** is the rule 3 patch bump, stated plainly: **no firmware source changed since V2.0.8** (`git diff v2.0.8..HEAD` over `src/`, `include/`, `platformio.ini`, `partitions.csv`, `scripts/` is empty), so this image behaves exactly like 2.0.8 and only its identity moved. `pio run` green: RAM **73,404 B of 327,680 B (22.4 %)**, flash **1,576,127 B - 82.9 %** of the app slot, **1,598,400 B** on disk (inside the 1.80 MB gate), tagged **`DPPVER=2.0.9`** at `0x24574`.
- **Artifacts and verification:** `firmware.bin` + `app-debug.apk` (**12,416,666 B**, `versionCode 188` / `versionName 2.1.1`, `config_schema.json` regenerated against the bumped table so its `firmware` field reads 2.0.9), no `.sig` (rule 3). **901 unit tests, 0 failures, 2 skipped** (new: the quality anchors, the never-climbs behaviour test, and `RouteQualitySettingTest`, which walks the whole slider → store → service → track lane because those four files never import each other). Verified over ADB on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` on BLE in demo mode: the full Live readout set renders, the eye's hide/show leaves no glass over the tab bar in any frame, the slider dragged 100 → 30 → 100 % and survived the card's collapse and re-open, and logcat stayed free of FATAL/ANR. The 2.0.9 binaries were **not flashed**: the bench unit still runs 2.0.8, and the maintainer applies images by hand.

### App 2.1.1/184 - the zoom **winds up**, the dial **says nothing**, and one eye **takes the readings off the map** (`versionCode` 183 → 184)

- **An easy ease on the zoom step** (*"add an easy ease effect to the zoom animation"*). The travel that shipped three builds earlier was a one-sided ease-out: it launched at full speed on the frame the button went down and only braked at the end, which reads as a shove rather than as a lens being pushed. The curve is now `easeEase` in `ui/map/LiveRouteMap.kt` - a cubic in two mirror halves: the level leaves the value it is on gently, crosses the middle of the step at its fastest and is **caught** at the value it was asked for - over the same `ZOOM_RAMP_MS` (260 ms), still one `postOnAnimation` frame at a time, still the holder's own animation and never osmdroid's (the `MapController.zoomToFixing` finding that made it so stands unchanged). Re-aiming a travel from its *target* rather than its mid-frame level now matters more, not less: a bounce would hand the next press a wrong number. The easing is also deliberately **not** the telemetry figures' rule - those stay linear on purpose (`ui/components/HudFlow.kt`); a wall of twelve numbers easing in unison is a pulse with dead air after it, a camera is one object the owner just pushed, and a push has a wind-up. It is `internal` rather than `private` for one reason: **`ZoomEaseTest`** (4 new tests) measures the shape instead of trusting that a cubic on a screen is the curve that draws - both ends exact, the halves mirror each other to 1e-9, the travel monotonic and never past `0..1` (a level beyond the target is a bounce), the first tenth of the step under 2 % of the distance while the middle tenth is over 20 %, and against the curve it replaced, the first quarter under a quarter of the ease-out's own `0.578`. Measured table: `0.0040 / 0.0320 / 0.1080 / 0.2560` at t = 0.1/0.2/0.3/0.4, `0.5` at the midpoint, its own mirror on the way out.
- **The dial says no word** (*"remove the word SPEED from the speed gauge"*). `HudGauge` has **no `label` parameter** any more; the three lines inside the circle are the figure, `km/h`, and the measurement source under it, and that is all the dial prints. On a 96 dp dial in a shelf over a map, `SPEED` was a line taken out of the circle the number lives in for a word the page has no use for - **the dial is the page's speed**. Bench-confirmed rather than assumed: the Live page's accessibility text now runs `… USED 0.12 L | INPUT OK | 46 | km/h | HALL`, where the same node sequence printed `SPEED` in 2.1.0/183. `theRoundGaugeSurvivedTheRedesign` fails the build if the word returns to the page *or* the parameter returns to the component, and the gauge itself stays at `GaugeBox` 96 dp because it is the one element on the page that answers "how fast" without being read.
- **The eye: the readings off the map, and back** (*"add a button to show and hide the HUD"*). The page's zoom rail became `HudRail`: one glass pill on the right, three ledger marks deep - `action.hud-visibility` over `action.step-up` over `action.step-down`. The top press flips one `remember { mutableStateOf(true) }` in `LiveTab.kt` and **both shelves go** - top and bottom, and every touch refusal they were making - while the map, the `RE-CENTER` note and the rail itself stay. It is **session-only by the maintainer's call** (asked and answered the same day): nothing is written to storage, so the readings are up whenever the app wakes, because a clean map is something an owner asks for on a particular drive, not a preference; and **the recorder keeps writing the trip file behind hidden glass**, because hiding the numbers hides the numbers, not the recording. Hiding rather than removing costs two things and both are guarded: the refusal list is rebuilt from `hudVisible` (a shelf that is not composed keeps the last bounds it was measured at, and the map would go on refusing a DOWN over open ground the glass no longer covers), and the `RE-CENTER` inset falls back to the map's own default because there is no shelf left to clear. `theRailOverTheMapCarriesTheEyeAndTheMapLetsItThrough` pins the mark id, the two sentences on the node, the tint that says which way the press goes, and the `takeIf { hudVisible }` pair.
- **One mark, two voices, and the measurement that keeps it an eye.** The ledger gained `action.hud-visibility` → `HudIcons.Eye`: cyan while the glass is up, `TextDim` while the map is clean, with the node's sentence naming the press (`hide the telemetry HUD` / `show the telemetry HUD`) - the same idiom as the pill's tint saying what the recorder is doing. **No slashed twin was drawn**, and `HudIcons` says why: a struck eye is a line crossing a line with a dot behind it, which at a rail's 22 dp is a smudge and not a "hidden". So the lens is one stroked path of two arcs and the pupil one filled disc - the two kinds this set allows at that size - and what keeps them legible is measured, not looked at: `HudGlyphGeometryTest` gained the eye to its `drawn`/`bodies`/`lines` tables, split the old `SignalArcs` exemption into a named `twoPathLines` set (both two-path marks still stroked at the set's own `W` with round ends), and asserts a **2.0-unit floor of daylight** between the drawn lid at the lens's crown and the pupil's edge. That floor is what sized the mark: at the shallow almond the drawing hand would rather cut (18 × 9 units) the pupil left over is a 1.55-unit radius - a hair on the bench phone - so the lens opens to **18 × 11.6** on `R = 9.88` arcs. Rounder than an eye by taste; legible by measurement.
- **Verified.** **899 unit tests, 0 failures, 2 skipped** (5 new: `ZoomEaseTest` × 4, the eye's geometry test × 1; the gauge, rail, shelf-compaction and ledger guards updated). Debug APK `versionCode 184` / `versionName 2.1.1` (12,459,534 B) built, installed and launched on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` linked in demo mode. `uiautomator` read the whole change: the gauge prints `46 | km/h | HALL` and later `65 | km/h | HALL` with **no `SPEED` node**; the rail's three marks sat at `[956,906][1017,967]` (eye), `[956,1041][1017,1102]` (in), `[956,1176][1017,1237]` (out); **one press of the eye took both shelves off** - the Live page's hierarchy went from 24,735 B to 10,966 B and its text nodes to none - and the eye's sentence flipped to `show the telemetry HUD` as the rail re-centred to `[956,948][1017,1009]`, the row the shelves left behind now being the whole page; **with the glass away a drag that started at y = 1950 - inside the rectangle the bottom shelf had been occupying - panned the map and raised `RE-CENTER`** (the stale-refusal bug, hunted on purpose, absent), and one tap on open ground gave the follow back; a second press brought every readout back and the rail back to `[956,906]`. **4 zoom presses with the glass away and 8 rapid `+` presses after it: zero `Choreographer` frame skips in the buffer** and no `FATAL` / `ANR` / tombstone anywhere in the run. Unchanged-path regression on the same build: the recorder pill at `[139,153][291,187]` went `RECORDING → PAUSED → RECORDING` on two taps, and a horizontal swipe that started on the **top shelf** still pages Live → Trips → Live, which is the touch door doing its job with the new control in the middle of it. `pio run` green and unchanged - RAM 73,404 B / 22.4 %, flash 1,576,127 B / 82.9 %, `DPPVER=2.0.8`, the upload-layout post-script ran; no firmware source was touched, and no update backend with it (rule 32).

### App 2.1.0/183 - the Live page **is** the map: two glass shelves, a touch door, a zoom rail that travels (`versionCode` 182 → 183)

- **The map is the page** (plan `LIVE-MAP-HUD-2026-11-19`, approved; maintainer's words: *the live page must be a full screen map with all telemetry shown as HUD over it*). `ui/screens/LiveTab.kt` became a map stage: the 52 dp `LIVE` heading, the four card headers, the card gaps and the page scroll are gone, and every readout they carried moved onto one of two translucent shelves in the new `ui/screens/LiveHud.kt`. Nothing was dropped — `LivePageReadoutsTest` still guards all 22 `Snapshot` fields the page reads, and still holds the old `UNIT` card's three readings out, naming where each went. A flat wash and an edge vignette are drawn over the normal MAPNIK tiles (two static rects — no shader, no new tile provider, no new dependency) so the tiles read as ground rather than as a second bright surface.
- **The map arrives at the first position, not the first recorded one.** The display-only frame lane was widened for this: `TripLogService.ACTION_WATCH` takes an optional `EXTRA_DEVICE_KEY` and **no longer requires `hasTrack`**, `watch(context, deviceKey = null)` opens the lane for the resolved owner, and `shutdown(keepDisplay)` re-watches without the route check — so `MainActivity.onStart` and `ConnectedTabs` can run the frame before a drive has ever been started, and the map, the traces and the figures follow the unit's 1 Hz stream with no file on disk.
- **The touch door** (the finding the recording thumbnail taught in 2.0.7, now the page's keystone): a Compose control painted over an osmdroid `AndroidView` receives nothing, because the platform view answers Compose's dispatch itself and never consults `onTouchEvent`. So the shelves measure `boundsInRoot`, the page re-bases them into the map's pixels as `touchRefusals`, and the map refuses exactly one event — an `ACTION_DOWN` inside one, after the show-only door. A pill press lands, a swipe that starts on a shelf pages the tabs, and a pan that started on open map survives crossing a shelf's edge.
- **Compacted the same day** (*"compact the ui more to make more of the map visible"*): the bottom shelf's three stacked rows became **one row** — traces, `AVG`/`MAX`/`TIMER` and the fuel rail in a column with the gauge beside them — the GNSS capsule's 2×2 became one row of four, shelf padding came down to 10/6 dp from a card's 12, strip figures to 14 sp from 17 (`StripFigure`), the traces to 16 dp (`TraceHeight`) and the gauge to 96 dp (`GaugeBox`) from 132. `SideRow`/`SideNum`/`SideFigure` are deleted; `AVG`/`MAX`/`TIMER` are a `Strip`. On the bench phone (1080×2340, density 2.75) the top shelf measures ≈ 87 dp and the bottom ≈ 118 dp, and the untouched band of map between them is ≈ 1461 px of the 2060 px content column — about **71 %** of it, against roughly half before. `theShelvesStayCompensatedForTheMapTheyCover` fails the page if the row stacks up again, the padding creeps back, or the deleted vocabulary returns.
- **A zoom rail, on the right of the open band** (*"+ and - buttons on the right side to zoom the map"*): `ZoomRail` in `LiveHud.kt` is a glass pill carrying the ledger's `action.step-up` / `action.step-down` marks — zooming a map one level is a stepper press, and a typed `+`/`−` is banned by `TypedPseudoGlyphTest` anyway — drawn only when there is a map to zoom, reporting its bounds into the same `touchRefusals` list, and handing the map two counters (`zoomInTicks` / `zoomOutTicks`) that the map consumes as a **difference**, so the figures' frame-rate recompositions ask for no zoom.
- **The zoom travels; it does not jump** (*"make the zoom smooth"*). `LiveMapHolder` ramps the level across `ZOOM_RAMP_MS` (260 ms), one `postOnAnimation` frame at a time, ease-out, and the ramp is **the holder's own** rather than osmdroid's: `MapController.zoomToFixing` returns `false` and does nothing at all while its animator is running (read off the 6.1.20 source), so the library's animated `zoomTo` would silently swallow the second and third press of a run and give the camera a second authority. A press during a travel **re-aims** it from the level the travel is heading to, never from the mid-frame level, so three fast presses are worth three levels; the drive's one zoom at the first fix outranks and cancels a travel; `stopTicker` cancels one on a parked page and keeps the level it reached. Guard-tested in `theMapHasAZoomRailTheMapLetsThrough`, including the ban on `animateTo` and on the animated `zoomTo`.
- **Verified.** **894 unit tests, 0 failures, 2 skipped.** Debug APK `versionCode 183` / `versionName 2.1.0` (12,459,428 B) built, installed and launched on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` linked in demo mode. `uiautomator` read the compacted HUD live — `RECORDING`, `FIX 3D / SATS / HDOP 1.2 / ALT 181 m` over `45.62859, 9.28285`, `DIST 296.93 km / TIME / ODO`, `BATT 12.35 V`, `TEMP 82.5 °C`, `AVG`/`MAX`/`TIMER`, `FUEL 77 % … 5.45 L` with `INST`/`AVG`/`USED`/`INPUT OK`, and the gauge reading `SPEED 42 km/h HALL` — with the rail's two buttons at `[956,974][1017,1035]` and `[956,1109][1017,1170]`. Touch: the pill at `[139,153][291,187]` went `RECORDING → PAUSED → RECORDING` on two taps; a swipe across the bottom shelf paged to **Trips** and one across the top shelf paged back; a drag on the open map raised `RE-CENTER` at `[893,1743][1041,1772]` — clear of the shelf — and tapping it restored the follow. Zoom (checked against a temporary per-frame probe, then removed): one press travelled 15 → 14 across 9 frames and another 14 → 15 across 16, monotonic ease-out landing exactly on `15.0000`; **three simultaneous presses** re-aimed twice mid-flight (`t` reset at 15.54 and again near 15.99) and arrived at `17.0000` from 14 — three levels, no reversal, nothing dropped. 25 s of idle map plus 8 rail presses: **zero `Choreographer` frame skips**, and logcat free of FATAL/ANR. `pio run` green and unchanged (RAM 73,404 B / 22.4 %, flash 1,576,127 B / 82.9 %, `DPPVER=2.0.8`) — no firmware source touched.

### App 2.0.8/182 - the Live page is four cards: LIVE wears the app's `h2`, the speed column shares one right edge, BATTERY · TEMPERATURE says what it prints, and GNSS moves under the trip map (`versionCode` 181 → 182)

- **`LIVE` is a page title like the other four.** It was the app's one 13 sp caps label where Vehicles, Trips and App Settings draw the 26 sp `h2` — a band shorter than every neighbour (owner, 2026-11-19). It now uses `HudeHeading().copy(brush = HudBrushes.title)`, the same size, weight and white→cyan brush as those pages, inside the same 52 dp row: none of the old 85 dp `HudPageHeader` height comes back, and `HudPageHeader` itself stays off this page (the bench-measured header removal is why).
- **AVG, MAX and TIMER finally line up.** The unit used to ride inside each figure's string (`"12.5 km/h"`, `"3.42 s"`), so the *string* right-aligned: the average's digits stopped a whole `km/h` short of the card's edge while the timer's stopped one `s` short, and the three numbers the owner compares down that column never sat under each other. `SideRow` now gives the figures one right edge and the units one left edge in a fixed 30 dp gutter (with a 4 dp `HudSpace.Hair` before it — without that gap the row read `62.9km/h` on the bench), and reserves the gutter even when the unit is empty so READY's timer stays in the timer's place. Read back off the device: digits end at the same x (914), units start at the same x (925).
- **The speed source moved out of the unit.** `HudGauge` takes a `note` that draws under `unit`, so the gauge reads `km/h` on one line and `HALL` under it instead of `km/h · HALL` reading as one five-word unit. The gauge's box is untouched at 132 dp.
- **`POWER · COOLANT` is `BATTERY · TEMPERATURE`** (owner, 2026-11-19): the old title paired a system with a fluid, and the two rows under it print volts and degrees. `PowerCard` became `BatteryCard`; the rows, traces and the 11.5 V / 105 °C rules are unchanged.
- **GNSS is part of THIS TRIP.** The fifth card was one strip of four figures wearing a header of its own, and a fix is a fact about the drive that card is already counting (owner). The strip (`FIX`/`SATS`/`HDOP`/`ALT`) now sits **under the live map**, with a hairline over it, and the position line (`45.62750, 9.28224`, or `NO FIX` in amber with the stale mark) closes the card. The standalone `GnssCard` and its `metaMark` plumbing are gone; the same `Strip`/`Figure` composables draw the merged strip, so the declined `HDOP`/`ALT` still show an em dash instead of a confident `0.0`.
- **Verified.** **888 unit tests, 0 failures** (unchanged — the four changes are layout, one rename and a merge, and `LivePageReadoutsTest` still holds every readout and the five-`LiveCard` ceiling, now four). Debug APK `versionCode 182` (12,400,282 B) built, installed and launched on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` on BLE in demo mode: `uiautomator` read the 26 sp `LIVE` at its new bounds, the aligned `AVG`/`MAX`/`TIMER` columns, `km/h` over `HALL` under the gauge, `BATTERY · TEMPERATURE` with its 5 min window, and `FIX 3D / SATS / HDOP / ALT` plus `45.6xxxx, 9.28xxx` inside THIS TRIP under the map — all visible in the captured screenshot. Logcat free of FATAL/ANR. `pio run` green and unchanged (RAM 22.4 %, flash 82.9 %) — no firmware source touched.

### App 2.0.7/180 - STOP leaves the auto-start switch alone, `LOGGING IDLE` is red all the way, and the live map no longer blanks at START (`versionCode` 179 → 180)

- **Ending a drive stopped switching off the next one.** Since 2.0.7/176 a STOP turned **AUTO-START ON CONNECT** off — the pill's, the card's and the shade's alike — which meant the drive that ended at 18:40 also cancelled the ride tomorrow morning. The switch is a decision about the *next* connection; the press answers a question about *this* drive, and the maintainer asked for them to stop being the same decision (2026-11-18). So `ConnectedTabs`' stop writes no preference, the notification's `EXTRA_DISABLE_AUTO` and the service's `stopAndDisableAuto` are **deleted** (a stop from any surface is now one action with one meaning), and the App Settings row's note says what is true now: *START on the Live and Trips pages sets this switch. STOP only ends the drive.* START still turns it on, so the only thing that turns it off is the owner. Guard-tested: no `setRecordingEnabled(false)` anywhere near a stop, and `setRecordingEnabled(true)` still there.
- **`LOGGING IDLE` wears the red all the way through.** The word and its link mark followed the hairline and wash into the warning's red (they were the link's cyan since 179). A pill that offers START in a healthy-link colour reads as a readout, which is what the maintainer pointed at. `NOT RECORDING` deliberately keeps its dim word — that one makes no claim about the radio at all.
- **Pressing START no longer blanks the map.** The finished drive's shape left the maps the moment the press landed, and the new drive has no position for a whole sample period, so the page had nothing to draw for a second: *"when the recording is stopped and you press to start it the live map disappears for a moment"*. `routeToShow(current, incoming)` in `trips/LiveRoute.kt` is the handover now — a route that cannot be drawn yet never erases a route that can, and the incoming `driveId` is what makes the map drop its overlays on the exact frame the new drive gets its first fix. The follow map's tail gained a `!route.closed` gate with it: while the leftover shape is still on screen, holding its newest point back to the moving arrow would have drawn one line across a drive that is over — the very link the pause rule forbids.
- **Verified.** **888 unit tests, 0 failures** (was 883): three `routeToShow` cases (a drive with nothing drawn never erases the one before it, the handover happens on the new drive's first position, and the `driveId` key stops the rule stranding an old route), plus two guards — `stoppingADriveLeavesTheAutoStartSwitchAlone` and `pressingStartNeverBlanksTheLiveMap` — and the red-ink assertion for `LOGGING IDLE`. `codeOnly` in `LivePageReadoutsTest` grew a package argument, since the recorder's shell has friends in `service/`. Debug APK `versionCode 180` built and installed on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` on BLE in demo mode: a fresh launch and a relaunch **both began a drive with nobody touching the pill** (which is the switch surviving a STOP, read as behaviour rather than as a preference file); the `LOGGING IDLE` pill was read off the rendered pixels as red hairline, red wash, red mark, red word; and the press was captured **in the same adb round trip as the tap**, tens of milliseconds after it, still carrying the finished drive's cyan line and its red `END` dot. Logcat free of FATAL/ANR. `pio run` unchanged and green — no firmware source touched.
- **What did not change:** nothing on the unit — no BLE field, frame or RPC change; the notification's PAUSE/STOP and RESUME/STOP actions themselves; the update backend (rule 32); the hold-to-stop gesture, still three seconds and still the one control that ends a drive.

### App 2.0.7/179 - the recorder's route survives its own ends: persistent pause and start dots, a map that keeps living after STOP, a smooth full-quality line (`versionCode` 178 → 179)

- **A pause now has a shape.** The live shape became a route (`trips/LiveRoute.kt` - `driveId`, **segments**, `pauses`, `endAt`) instead of one polyline, because one polyline can only tell one lie about a pause: it draws a line across ground the file never saw recorded. A paused drive now freezes at a **permanent orange `PAUSE` dot**, the resumed piece starts at its own **green `START`** beside it with **no line between them**, and every cycle leaves its own pair — `TripRecorder.pauseMarks` is written on resume and cleared only by a new drive. Stopping **while paused** turns that position into the red **`END`** instead of leaving a `PAUSE` on a map nobody is looking at, and the finished drive's shape stays on the Live map and the Trips thumbnail **until the next START replaces it**, not until the service ends.
- **The map keeps working after STOP.** While the app is open the frame lane goes on reading the unit with no recorder behind it — no foreground promotion, no notification, no wake lock (`TripLogService.watch()` / `ACTION_WATCH`, raised by `MainActivity.onStart()`, put down by `onStop()`, re-armed after an owner STOP) — so the arrow, the heading and the readouts keep moving over the shape the drive left. The pill words that state **`LOGGING IDLE`**.
- **…and it is not a dead end.** `RecordingControlState.of` gained the lane's own `watching` flag, because read as plain `WAITING` the pill's one press was STOP — and the app that owns the lane puts that stop straight back up, so the pill answered nothing, ever (found on the bench the same day this shipped). A lane kept alive for the display is **idle, not waiting**: its press is **START**, and only when a drive is actually possible (`canRecord`), or it stays `UNAVAILABLE` and the pages say why. A real drive still outranks the lane.
- **Every idle word wears the warning.** `NOT RECORDING` and `LOGGING IDLE` both draw a red hairline at 55 % over a 12 % red wash (`edge` / `borderAlpha` / `washAlpha` on `HudStateChip`, the same recipe on the Trips card); the `LOGGING IDLE` word and its link mark stay cyan, because that half of the sentence is about the radio.
- **The fill is a countdown that starts when it can mean something.** The red sweep now begins **0.5 s into the press** and travels the remaining **2.5 s**, reaching the right edge exactly when STOP fires at 3 s — inside the tap window a moving edge would promise a stop the press cannot yet cause. `HoldRules.FILL_DELAY_MS = TAP_MS = 500`, so the two halves of the grammar cannot drift apart; release between 0.5 s and 3 s still does nothing, and the fill drains.
- **The line grows under the arrow, not ahead of it.** While a piece is being written its newest fix is held back from the polyline and drawn as a two-point **tail** ending at the gliding dot, so the cyan always arrives exactly under the arrow and the segment the dot is still travelling is never drawn twice; a thumbnail is a picture of a finished thing and passes `writing = false`. The arrow left the route entirely: it is steered by `CursorTrail`, the last 64 fixes the frame lane accepted (`TripRuntimeState.liveTrail`), which is why it moves and turns during a pause and after a stop while the recorded line stays put.
- **Full quality for a long drive.** Thinning became **geometry, not counting** (`trips/LiveRoute.kt`): a point is dropped only while it stays within `TOLERANCE_M` = 2 m of the chord between its neighbours, examined from the 4,096th point and re-examined at doubling intervals, tolerance doubling to a 64 m ceiling, with a `TOTAL_THIN_AT` = 60,000 backstop. The old model started halving at a fixed cap, which is why a few hundred kilometres of open road were already soft; a 1,000 km run now keeps its fidelity because nothing on it deviates from the chord.
- **Verified.** **883 unit tests, 0 failures** (was 864): the new `LiveRouteTest` pins the geometry thinning (straight line collapses, a corner survives, the tolerance ceiling holds, the backstop fires) and the trail's 64-point cap; `RecordingControlsTest` pins the display-only lane as `START`, its refusal to invent a drive without a link, a real drive outranking it, and the whole matrix over all 32 combinations; `LivePageReadoutsTest` holds that both idle words wear the red recipe and that the chip reads the lane. Debug APK `versionCode 179` built and installed on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` on BLE in demo mode: two pause/resume cycles left two orange `PAUSE` and two green `START` discs with their labels and a visible **unrecorded gap** where the line refuses to cross, read off the rendered pixels in a 2× crop of the map box; a hold-to-stop while paused put the red **`END`** exactly on the pause position; the arrow stayed live and kept turning through the pause, the stop and the display-only lane afterwards; a press on `LOGGING IDLE` started a new drive (`RECORDING`) instead of refusing. Logcat free of FATAL/ANR.
- **What did not change:** nothing on the unit — no BLE field, frame or RPC change, no firmware source touched, `pio run` green unchanged; the notification's PAUSE/STOP and RESUME/STOP actions; the update backend (rule 32); auto-start semantics, still turned off by STOP.

### App 2.0.7/178 - the pill and the recording card become the controls: press to play/pause, hold three seconds to stop (`versionCode` 177 → 178)


- **The controls are the things that already name the state.** 2.0.7/176 spent a line of captioned buttons under THIS TRIP and another above the Trips list, saying a second time what the pill and the live row already said. That line is gone. The recorder is now driven from the two surfaces that carry its state: the run-state pill at the right of the Live page's header (`HudStateChip`) and the recording card at the top of the Trips list. A press does what the state says - **NOT RECORDING** starts a drive, **RECORDING** pauses it, **PAUSED** resumes it, **STARTING** (the service is alive, no file open) backs out - and a **three-second press** fills the control red from its left edge and **stops** the drive. The pill turns green while it records, amber while paused (unchanged); the card keeps the same `#msg` language: emerald while recording, amber while paused, dim when idle.
- **Why a hold for STOP.** STOP is the one press in the recorder that cannot be taken back by pressing again: it seals the drive and turns **AUTO-START ON CONNECT** off, and the next press opens a *new* file. A thumb that lands on a status pill on a bumpy bike must not be able to end a drive, so the destructive action is the one that costs three seconds and shows them passing. A press between the tap window and the hold does **nothing at all** - not a pause, not a stop - because a half-finished gesture should not split a drive either way; anything released under **450 ms** is a tap. The fill drains when the press ends, and a scroll or a drag that starts as a press cancels silently.
- **The wait is visible and cheap.** `ui/components/HoldToAct.kt` draws the sweep with a linear 3 s animation (an eased bar either looks finished early or stalls at the end), fires the stop on the deadline itself - not on the release that follows it - and gives a `LONG_PRESS` haptic as it fires, so the owner knows the drive was sealed without looking at the screen. The fill is a `DrawScope` read (`hold.progress()` inside the draw lambda), so a frame of the sweep invalidates one layer and never recomposes the pill, the header, or the 72 dp map beside the card. TalkBack gets `onClick`/`onLongClick` actions with their own labels, so the long action is reachable without a three-second finger.
- **One rule, both pages, still.** `trips/RecordingControls.kt` gained `tap()` and `canHold()` beside `of()`: the state decides the single-press meaning and whether a hold exists at all, so the pill and the card cannot drift apart, and only `RECORDING`/`PAUSED` - the two states with a file to seal - have a hold. `LivePageReadoutsTest` now guards both halves: the pill must keep its press grammar and the card must keep its own.
- **The Trips page shows the recorder even when it is idle.** `LiveTripRow` became `RecordingCard`: always present, the live drive while one is being written and the page's START when none is, with `Tap to start a drive.` under the title. The separate "No trips recorded yet" card is absorbed into it (one card instead of two), including the filtered-empty wording. Where the control cannot act - no link, or a firmware with no trip store - the card prints the reason and the Live page prints it under the header, which is where the old button row used to explain itself.
- **What did not change:** the notification's PAUSE/STOP and RESUME/STOP actions, the service and file semantics (a pause is still a timestamp gap, a manual START still opens a new file, STOP still writes `recording_enabled = false`), and nothing on the unit - no BLE field, no frame, no firmware change.
- **Verified.** 864 unit tests, 0 failures (was 856; the new `HoldToActTest` pins the 450 ms / 3000 ms boundaries and the cancelled-press rule, `RecordingControlsTest` pins the press grammar and the hold's two states). Debug APK `versionCode 178` built and installed on the Mi 9 Lite over ADB; `pio run` unchanged and green.


### App 2.0.7/177 — the live position marker becomes an arrow that points where the vehicle is going (`versionCode` 176 → 177)

- **What changed.** The live position on the maps used to be a dot, which said *where* the vehicle is and nothing about *which way it is facing* — on a circuit replay of the demo track that is the one thing the eye wants. The dot is now a dart that rotates with the direction of travel: a filled green arrowhead (`HudColors.Green`, the same ink as the `LIVE` text) ringed in black so it survives any tile, with the `LIVE` caption kept upright beside it so a vehicle heading north is not a sideways word. It replaces the dot in both places that showed it — **THIS TRIP** on the Live page and the live recording row on the Trips page. The **START** and **END** marks on recorded trips are still labelled discs: they are fixed points, and only the live marker turns.
- **Where the heading comes from.** The unit computes a GNSS course and never puts it on the wire, and a new telemetry field would have meant changing the frame, the snapshot, the protocol on both ends and the README table for one glyph (rule 17). So the app derives it from what it already holds: `ui/map/LiveHeading.kt` takes the recorded trail and answers with the bearing from the newest fix to the newest one at least **6 m** behind it (`LiveHeading.BASELINE_M`). A 6 m baseline is what keeps a 20 m/s vehicle crisp and a parked one still — at walking pace the jitter of a phone-grade fix over 2 m turns a bearing into noise, and a parked vehicle genuinely has no direction.
- **The two cases that are not bearings.** *No trail yet*: the arrow sits at **north** until the first qualifying pair exists — pointing straight up is a claim the owner can read, whereas a random angle is a lie. *Too short a trail, or the vehicle stopped moving*: the arrow **holds its last heading**, which is the same thing a real dash does and beats snapping to north every time the car halts at a light. `newDrive()` clears it back to north so a new trip never opens wearing the old trip's angle.
- **The arrow glides with the vehicle, and turns the short way.** The map already interpolates the position between the unit's 1 Hz frames, so the heading is interpolated the same way (`shortestArcDeg`) — from 350° to 10° the marker sweeps the 20° across north rather than spinning the 340° the other way, which is what made the previous experiments look broken at the top of the screen.
- **Why rotation lives in a `Drawable` and not in osmdroid's marker.** `Marker.setRotation` was the obvious call and is a trap in 6.1.20: the class feeds `-mBearing` and `-orientation - mBearing` into its own maths, so a marker given the vehicle's course ends up mirrored, with the sign depending on which of the two internal paths it took. The dart is therefore drawn by `HeadingArrowDrawable` in `ui/map/RouteMap.kt`, which rotates the canvas about the arrow's own centre and keeps a fixed anchor point, and `MapMarkers.heading(...)` builds it while `MapMarkers.labelled(...)` still builds the START/END discs.
- **Verified on the bench.** 856 unit tests pass (the 8 new `LiveHeadingTest` cases pin the baseline, the north-until-first-pair rule, the hold-when-short rule, the shortest-arc turn and the reset). The debug APK builds (`versionCode 177`, 12,367,514 B) and is installed on the Mi 9 Lite, which reconnects to `Motosbu` and records with the arrow visible; `pio run` still passes. On the phone the arrow was read off the rendered pixels at the map centre, since a map tile cannot be read any other way here: as the demo circuit ran, the dart's ink took a different silhouette on each leg (the circuit cycles roughly 186°, 5°, 85° and 230°, so a frozen marker would have left one shape all the way down), and on the leg caught mid-frame the head was up with the notch cut out of the tail below it — a north-pointing dart — at the moment the same trip file's 6 m baseline put the vehicle at **5.7°**. Arrow and trail agree.
- **What did not change:** no BLE field, no frame change, nothing on the unit, no new permission, no new setting. The recorder, the route line and the follow camera behave exactly as in 2.0.7/176.


### App 2.0.7/176 — the recorder gets real Start, Pause and Stop, and STOP is what turns auto-start off (`versionCode` 175 → 176)

- **The controls.** Recording used to be something that happened to the owner: AUTO-START ON CONNECT was the only intent, and the only way to stop a drive was the notification's Stop action. Both the Trips page and THIS TRIP on the Live page now carry the same one-line bar (`ui/screens/TripRecordingBar.kt`) - **START** when idle, **PAUSE / STOP** while a drive is being written, **RESUME / STOP** while it is paused, and **STOP** alone in the window between START and the first sample - drawn with the app's captioned glyphs (the new `Pause` mark, `action.pause` in the ledger) because no button in this app is word-only. The line is never hidden: with no link it is a disabled START and the reason underneath. The notification carries PAUSE/STOP, or RESUME/STOP while paused, and reads `Paused · 0:00:52 · 1.1 km` with `Not logging samples` under it.
- **What each control means.** START turns **AUTO-START ON CONNECT** on and opens a **new** trip file (`initialSession = null`), because a manual start is a statement that the next drive begins now. PAUSE stops appending but keeps the file open, so RESUME continues the same drive and a pause is a timestamp gap, not a second file; the recorder keeps refreshing `lastSampleMs`/`lastSnapshot` from arriving frames so a long pause on a live unit does not trip the 120 s silence seal, while a truly silent paused recorder still seals. STOP seals the drive, stops the service and **turns the preference off** (`EXTRA_DISABLE_AUTO`), so nothing records again until START is pressed or the owner turns the switch back on; the shell's own stop, when a link is lost, does not write the preference. The paused branch sits before the file-open branch, so a paused recorder never creates a header-only file; reboot and size-cap checks still run above it. The wake lock is released while paused and re-acquired on resume.
- **One rule, both pages.** `trips/RecordingControls.kt` turns the four facts the pages already have (`recording`, `paused`, `polling`, `canRecord`) into the five states, with the running drive outranking the link: a drive can still be stopped after the unit goes out of range, and a live service with no file yet is never "unavailable". The shell builds one `TripRecordingActions` and hands it to both pages, so a PAUSE that exists on one page cannot be missing on the other. The Live page's pill gained the sixth state - `PAUSED`, amber and not breathing, because the file is open but nothing is being logged - and its THIS TRIP clock freezes at `pausedAtMs` and jumps forward by the pause on RESUME, so the figure keeps agreeing with the sealed drive's `end - start` duration. The App Settings note under AUTO-START names the pages' controls as the same switch.
- **Testing and bench.** `gradlew testDebugUnitTest`: **848 unit tests, 0 failures** (was 832) - the new `RecordingControlsTest` (all 16 combinations and the state precedence), nine pause/resume cases in `TripRecorderTest` (no appends while paused, same-file resume, long pause on a live unit does not seal, a silent pause does seal, resume after a seal opens a new file, pause before the first sample, stop clears the pause, reboot while paused seals, paused odometer movement still counts), and the pause glyph's geometry in `HudGlyphGeometryTest`. `gradlew assembleDebug` green at `versionCode 176` (`app-debug.apk`, 12,367,514 B). Verified over ADB on the bench Mi 9 Lite (`4a8bd532`) with the real unit `Motosbu` connected over BLE: the Trips bar's PAUSE paused the drive, RESUME from the notification shade resumed it, a second PAUSE froze THIS TRIP's clock at `0:03:07` while speed and battery kept updating, and STOP left `NOT RECORDING`, `TIME -` and a single green START; the sealed drive appeared in the Trips list (`1 gaps`), AUTO-START read off in App Settings, and START began a fresh `13:46` file and turned the switch back on. Logcat stayed free of FATAL/ANR. `pio run` unchanged and green (no firmware source touched).

### V2.0.8 — the recorder owns the map: Start, Pause and Stop on the pill, an arrow that points, and a route that survives its own ends (`versionCode` 175 → 181, `versionName` 2.0.7 → 2.0.8, firmware 2.0.7 → 2.0.8, released 2026-11-18)

This release ships everything that landed after V2.0.7, which is the trip recorder rebuilt around one question — *what is the owner pressing?* — and every surface that answers it (the app batches **App 2.0.7/176** through **App 2.0.7/180** above).

- **The recorder has real controls, and they live in the places already on screen.** START, PAUSE/RESUME and STOP went from a bar (`176`) to the Live page's state pill and the Trips page's recording card being the controls themselves (`178`): a quick tap plays or pauses, a **press that fills for 2.5 s starting 0.5 s in** stops the drive, a tap under 0.5 s is a tap, and a release in between does nothing. STOP asks for the held press because it is the one action that cannot be undone. The notification keeps its own PAUSE/STOP and RESUME/STOP actions.
- **The live marker is an arrow that points where the vehicle is going** (`177`), and it keeps pointing through a pause: its bearing comes from `CursorTrail`, the phone's own last-minute position history, never from the recorded route the pause froze.
- **A pause now has a shape, and so does a stop** (`179`): the live shape is a route of **segments** with **persistent orange `PAUSE` and green `START` dots** and no line across the gap; stopping while paused puts the red **`END`** on the pause position; the finished drive stays on the Live map and the Trips thumbnail until the next drive replaces it; and after STOP a **display-only lane** keeps reading the unit — no recorder, no notification, no wake lock — so the arrow and the readouts go on living. The blue line grew under the arrow smoothly (the newest fix is drawn by a two-point tail, not snapped into a polyline) and stays full quality: thinning is by geometry, 2 m of deviation, not by halving every few hundred points.
- **Three corrections on top** (`180`): STOP **no longer turns AUTO-START ON CONNECT off** — ending this drive is not a decision about the next ride, and the switch now goes off only when the owner turns it off; `LOGGING IDLE` wears the warning's red all the way through, word and mark included; and pressing START **no longer blanks the map** — the finished shape is handed over by `routeToShow` on the new drive's first position instead of being cleared on the way in.
- **Firmware 2.0.7 → 2.0.8** is the rule 3 patch bump, stated plainly: **no firmware source changed since V2.0.7** (`git diff v2.0.7..HEAD` over `src/`, `include/`, `platformio.ini`, `scripts/`, `partitions.csv` is empty), so this image behaves exactly like 2.0.7 and only its identity moved — which is what keeps the app's firmware dropdown, `DPPVER` and the release list all agreeing. `pio run` green: RAM **73,404 B of 327,680 B (22.4 %)**, flash **1,576,127 B — 82.9 %** of the app slot, **1,598,400 B** on disk (inside the 1.80 MB gate), tagged **`DPPVER=2.0.8`** at `0x24574`.
- **Artifacts and verification:** `firmware.bin` + `app-debug.apk` (**12,408,125 B**, `versionCode 181`, `config_schema.json` regenerated against the bumped table so its `firmware` field reads 2.0.8), no `.sig` (rule 3 — nothing on a device can verify one). **888 unit tests, 0 failures.** The app work was verified over ADB on the bench Mi 9 Lite (`4a8bd532`) with `Motosbu` on BLE in demo mode, and logcat stayed free of FATAL/ANR. The 2.0.8 binaries themselves were **not flashed**: the maintainer is applying them by hand (the bench phone still runs the 180 build it was verified on).

### V2.0.7 — the fallback city is chosen, not guessed, and place names speak the owner's language (`versionCode` 174 → 175, `versionName` 2.0.6 → 2.0.7, firmware 2.0.6 → 2.0.7, released 2026-11-16)

This release ships everything that landed after V2.0.6 (the app batches up through **App 2.0.6/173** and the firmware work listed below); its headline is the weather card learning to ask.

- **`SAVE CITY` asks before it stores.** It used to store `results[0]`, and for the query `Roma` the gazetteer's first answer is **Romania** — a country — so the owner typed Rome and the dashboard reported Bucharest. `PlaceNames.searchCandidates` now returns up to five candidates, `PlaceNames.settlementFirst` puts settlements ahead of countries and regions before a row is shown, and nothing is written to NVS until the owner picks: an ambiguous query prints `"Roma" is 4 places — tap the one you mean.` and a **PICK THE ONE YOU MEAN** dropdown lists the candidates with region, country and population. The chosen place's **gazetteer id** is stored beside its coordinates (`weather:city_id`), which is what lets a language change rename it later; a query that returns one candidate still stores straight away. The card's save/pick/language logic sits behind a narrow `WeatherWriter` seam so it is testable without a `Context`.
- **`PLACE LANGUAGE`** asks both providers for names in the owner's language — `language=` on Open-Meteo, `accept-language=` on Nominatim, kept in `weather:lang`, defaulted from the phone's locale and stored as the code the providers actually answer (`no`→`nb`, `tl`→`fil`, `mo`→`ro`). It is not cosmetic: Open-Meteo prefix-matches the name **as indexed in the requested language**, so `language=en` searching `Roma` answers Romania and `language=it` answers Rome first. Changing the row **re-names the saved city** through `v1/get?id=` (`Roma, Lazio, Italia` → `Rom, Latium, Italien`) instead of leaving a name in a language the owner no longer asked for. The offered set is **the main languages only** — 23 rows, trimmed from the 44 that first passed the probe at the maintainer's request — and every one of them is still measured rather than assumed: both panel fonts carry exactly 95 glyphs (U+0020–U+007E), so a language is offered only when its answers fold into that range. Cyrillic, Greek, Arabic, Hebrew, Thai and CJK languages stay off the list, because offering them would promise a name and deliver a coordinate pair.
- **Firmware 2.0.6 → 2.0.7** (patch bump, rule 3). The image carries the work that landed since v2.0.6: the sidebar's two bars each get their own geometry (`SIDEBAR_LEFT_BAR_*` / `SIDEBAR_RIGHT_BAR_*`, with the one shared `SBAR_W` / `SBAR_H` values **carried into both** by `cfgCarryRenamedKeys` so no owner loses a setting), the UI Layout rows are stamped with the screen element they belong to, the dashboard's BLE mark now reads **off / blinking / solid** by link state, and demo mode's synthetic GPS traces the Monza circuit instead of drifting. `pio run` green: RAM **73,404 B of 327,680 B (22.4 %)**, flash **1,576,127 B — 82.9 %** of the app slot (the file is **1,598,400 B** on disk), inside the 1.80 MB gate, tagged **`DPPVER=2.0.7`** at `0x24574`. `config_schema.json` regenerated against the new table (`gen_config_schema.py --check` green — the only delta over the V2.0.6 asset is the `firmware` field).
- **Testing and bench.** `gradlew testDebugUnitTest`: **832 unit tests, 0 failures** (was 798) — new `PlaceLanguagesTest` (the pinned offered set, the excluded scripts, the alias folding, the locale default) and `WeatherCityPickerTest` (save → refuse → pick → store, language change re-naming, `WeatherWriter` fakes), with `PlaceNamesTest` and `WeatherCoordinatorTest` extended for the candidate search, the id lookup and the language parameter on both URLs. `assembleDebug` green at `versionCode 175`, `versionName 2.0.7`. Verified over ADB on the bench Mi 9 Lite with `Motosbu` connected over BLE: the **PLACE LANGUAGE** row defaults to `Italiano` on the `it-IT` phone; `SAVE CITY` on `Roma` refused to guess — `"Roma" is 4 places — tap the one you mean.`, rows carrying their populations, **the country `Romania` absent from the list**, nothing stored; picking `Roma, Lazio, Italia · 2,318,895 people` stored `Fallback: Roma, Lazio, Italia` and `PUSH NOW` reported `fed Roma | typed city`; PLACE LANGUAGE → Deutsch re-named the stored place to `Rom, Latium, Italien` — the provider's own German answer — and pushed `fed Rom`; back to Italiano restored `Roma, Lazio, Italia`; the language dropdown renders the trimmed list; logcat free of FATAL/ANR. The `versionCode 175` APK itself is installed by the maintainer by hand (rule 31 waived for this release by explicit order). **Upgrading:** the BLE protocol, frame types and NVS keys are untouched — a 2.0.6 unit keeps its settings and pairing, and a 2.0.6 phone updates in place.

### App 2.0.6/173 — the weather card's two forced pushes each name their position (`versionCode` 172 → 173)

- **Two buttons, two positions.** The **Weather Feed** card had one forced push (`PUSH NOW`), and it obeyed the position ladder — so on the bench it pushed whatever the ladder preferred, not what the owner was pointing at. It now has two, split by position: **REFRESH**, new, sits directly under the `PUSH WEATHER` switch and fetches for **the unit's own GNSS position**; `PUSH NOW`, beside `SAVE CITY`, fetches for **the saved fallback city**. Both skip the 5 min / 2 km schedule; neither falls back to the other's position (`WeatherPolicy.positionFor` takes one named rung and returns null when that rung is empty, with the card saying which: `No fallback city saved — type one above and press SAVE CITY.` / `The unit has no GPS fix to ask about — PUSH NOW uses the fallback city instead.`). A forced pass also skips the three shortcuts a scheduled pass takes — the pending frame, the held-frame handover to a unit that just woke, and the staleness goodbye — because "here is the weather I was already holding" is the one answer that ignores what was asked for. After the fetch it is the ordinary path: same cache row (so a forced push does reset the timer and records its position for the move rule), same `weather.set`, same back-offs, same status line reporting the source it used.
- **Bench behaviour worth knowing** (it is the agreed design, not a defect): because the forced push records what it fetched, a forced **city** push while the car is elsewhere leaves the cache pointing at that city, and the next scheduled wake measures the distance from it, sees `MOVED`, and re-fetches for the unit's fix — the panel self-corrects within one wake. Observed on the Mi 9 Lite with `Motosbu` connected: `PUSH NOW` → `fed … | typed city`, next wake → `fed Monza | unit GNSS`.
- **Testing and bench.** `gradlew testDebugUnitTest`: **798 unit tests, 0 failures** — five new coordinator cases (city push with a fix in hand, city push with no city saved, fix push, fix push refusing instead of using the city, forced push not stopping at the held frame) and two `WeatherPolicy` cases on the named rung. `assembleDebug` green at `versionCode 173`. Installed and verified over ADB on the bench Mi 9 Lite with `Motosbu` connected over BLE (`CONNECTED · V2.0.6`): the card shows the new `REFRESH` button under the switch, `REFRESH` re-fetched and pushed without leaving the ladder (`fed Monza | unit GNSS | 0 min ago`), `PUSH NOW` moved the source to `typed city`, and logcat stayed free of FATAL/ANR. `pio run` unchanged and green (no firmware source touched).

### V2.0.6 — the install path gets its field fixes (`versionCode` 142 → 143, `versionName` 2.0.5 → 2.0.6, firmware 2.0.5 → 2.0.6, released 2026-11-13)

This release ships everything that landed after V2.0.5 — the four unreleased app batches it lists above (the search/action-line changes 137–139, the wheel mark 140, the wide progress bars 141, and the install fixes 142) — and its headline is why the phone stopped dying mid-install:

- **Installs survive the phone and the unit.** The two failure modes behind the field report "the Bluetooth updates start, then fail or stall mid-transfer" are fixed at their roots and were each reproduced and then closed on the bench: the phone no longer runs 32 KiB un-ACKed against the unit's 8-slot ring (it paces at 6 negotiated chunks, `RING_PACE_FRAMES`, so the unit's `bad_frame ring full` abort cannot fire — see the App 2.0.5/142 entry), and a backgrounded install now survives MIUI's process trimming (the `OtaGuardService` foreground service + wake lock + battery-exemption row, same entry). Bench evidence from 2026-11-13: installs completing with the app backgrounded and the screen off, `ring high-water 3/7` through a 45 ms drain stall, ~46 s per full image.
- **Firmware 2.0.6** carries no behavioural change over 2.0.5 — since v2.0.5 the firmware sources gained one comment correction (the ACK-window note in `src/bt_ota.cpp` now names the phone's pacing instead of the dead 32 KiB ceiling) plus this version bump. The release exists to align the compiled identity with the app that finally paces correctly against it. `pio run` green: RAM **73,388 B of 327,680 B (22.4 %)**, image **1,596,224 B — 84.0 %** of the 1.80 MB app slot, inside the build gate, tagged **`DPPVER=2.0.6`** at `0x244a4`.
- **App 2.0.6/143**: `gradlew test` green, `assembleDebug` green; `config_schema.json` regenerated against firmware 2.0.6 (`gen_config_schema.py --check` green — the only delta is the `firmware` field). Verified on the bench Mi 9 Lite over ADB: installed with `adb install -r`, launched, garage renders with `Motosbu`, logcat free of FATAL/ANR. **Upgrading:** the BLE protocol, frame format and NVS keys are untouched — a 2.0.5 unit keeps its settings and pairing; a 2.0.5 phone updates in place.

### V2.0.5 — the settings page is rebuilt around glyphs, the app learns one icon vocabulary, and the dial loses its extras (`versionCode` 101 → 136, `versionName` 2.0.4 → 2.0.5, firmware 2.0.4 → 2.0.5)

The largest app line since the BLE move: ~35 app commits and one icon-grammar program land on both products.

- **Firmware: what the dial stopped doing.** **Night mode is gone** — the firmware feature, its `CFG_TABLE` rows, the schema entries and the app's switch all came out together, so the setting can no longer be half-present anywhere. The **debug overlay switch** that drew four cyan rings over the dial is deleted, and `FUEL_ADC_VREF` — a parameter the firmware still applies but no phone may move — is now hidden from the app's page while every backup still carries it. `pio run` green; the image labels itself **`DPPVER=2.0.5`** at `0x244a4` and is 1,596,144 B, **84.0 %** of the 1.80 MB app slot.
- **The unit settings page became the page it is today.** The five actions that belong to no row moved into one sticky icon line under the search box — flush / power / export / import / bin, each 22 dp glyph over its one 11 px caption in the slot's own ink — with `FACTORY RESET` behind a confirm box; the version pill, the two note lines and the standing `SYNC` button came out of the header (the read already re-runs on its own; `RETRY` now draws only for a failed read); the Performance Monitor became a card inside the accordion with `activity` badge and no toolbar of its own, and its five diagnostics tiles went out — `perf` plus `health` is what a tick costs now; the UNIT card left the Live page, its FPS and heap to the Performance Monitor and the light ADC to the Auto Brightness card, which now draws the reading above the two buttons that store it. Trip recording, recorded drives and storage merged into one **Trips & Storage** card; the firmware and app update cards merged into one **Updates** card.
- **The icon grammar (app, `versionCode` 125–135).** The whole app now speaks one hand-drawn vocabulary: `HudGlyphLedger` records which mark owns which meaning, screens ask it for meanings (`mark("file.out")`), and `GlyphLedgerTest` + `TypedPseudoGlyphTest` enforce one-drawing-per-meaning, the three sizes, mandatory a11y sentences, no typed glyph characters, and a word-only-`HudButton` ratchet that closed at **zero** — every button wears its mark. Destructive verbs go Red + Bin + confirm dialog whose confirm wears the Bin; the risky verbs and the system-screen labels keep glyph **and** word. The Live page's pill became the shared `HudStateChip` (state said by tint *and* mark), the dropdown/stepper/crop-bar characters became drawn marks, and the docs (`DESIGN.md`, README) now describe the grammar instead of contradicting it. The program's phases and bench evidence: `Implementation plans/`'s `UNIFIED-ICON-GRAMMAR-2026-11-12.md` §10.
- **Smaller, real.** The vehicle editor was restyled around the app's cards and its type field became a broad dropdown with a custom `OTHER`; text fields let go of focus when the keyboard closes or a tap lands outside the value box; the release and type menus draw as HUD rows.
- **Testing.** `gradlew test`: **748 unit tests, 0 failures** — including the new grammar guards (`GlyphLedgerTest`, `TypedPseudoGlyphTest`, the armed-press and viewport pins the phases added as they went). `gradlew assembleDebug`: green, `versionCode 136`, `versionName 2.0.5`. `gen_config_schema.py --check` green with the asset generated against firmware `2.0.5`. Every phase was installed and verified on the bench Mi 9 Lite over ADB (screenshots in the plan's `bench-captures/`); the last pass saw the Live page's marks and pill, the settings page's action line, the trip action block, the editor and crop marks, and the not-linked cover's wheel. **Upgrading:** nothing here changes the BLE protocol or the frame format; NVS keys carry, so a 2.0.4 unit keeps its settings and a 2.0.4 phone its pairing, garage and trip logs. The night-mode keys are simply ignored by the new firmware on the way through — the settings that mattered by name carry unchanged.

### App 2.0.5/137–139 — the ADD VEHICLE search stays on its own card, and the settings page's action line moves into its top bar

- **The search no longer rewrites a vehicle card.** SEARCH FOR DASHBOARD++ used to start a connection attempt under the hood: it dialed the selected card first, which tore down a healthy session, made that card's status change, and made a connected unit fall to LAST SEEN for the length of the sweep. It is now a **pure radio sweep** (`ConnectionViewModel.rescan` → `sweep()`, published to `addSearch`, never to `uiState`), so every vehicle card keeps reporting what it last knew — a connected one stays green and says `CONNECTED · V2.0.4` — while the spinner and the result (`Scanning for dashboards…`, `No dashboard found.`) are drawn under the button that asked. `ConnectMode.DISCOVER` is the new mode for the ADD VEHICLE card's own work: `cardStatusLine` ignores it, `addVehicleSearchLine` renders it, and `showScanRing` keeps the garage still. Tapping a listed row still reaches for it (`pairWith`), because that is a real choice, and its pairing/typing stages stay in that card too. `Failed` carries the mode it came from for the same reason.
- **The Dashboard++ settings page is titled `Dashboard++ Settings`, with its five action glyphs above the search box.** The action line (`SAVE` / `RESTART` / `BACKUP` / `RESTORE` / `WIPE`) moved out of the space under the box and into the top bar on 2026-11-13, spread across the header's full width as five equal slots, with the search box below it. The header's total height is unchanged — on the bench the first group's label stays at y 523 — and the action glyphs now hold y 211–272 with their words at y 278–307. The page's top inset also went back to **10 dp** that day: the 6 dp it was compacted to on 2026-11-08 put its title 11 px above the other pages' titles on the bench, and the maintainer had the page's name start where every other page's name starts (title y 103–171, the same as Vehicles). `SettingsPageBenchFindingsTest.thePageDrawsItsFiveActionIconsAboveTheSearchBox` and `PhoneViewportTest` pin the new order; the search still filters the groups and the list still owns the scroll.
- **Verified on the bench Mi 9 Lite** (`gradlew test` green, `assembleDebug` green): with `Motosbu` connected over BLE, pressing SEARCH on the Vehicles page during 137 showed the spinner and `Scanning for dashboards…` under the button while the card stayed `CONNECTED · V2.0.4`; twelve seconds later the add-vehicle card read `No dashboard found.` and logcat showed no attempt start and no crash. On 138 the settings page showed the new title and action line, the search box filtered to `gps` (`Sensors Tuning`, `8 of 39`), a group opened and scrolled with the header fixed, and logcat stayed free of crashes and ANRs. On 139 the page's title measured y 103–171, the same band as Vehicles, and the rest of the header was unchanged. `pio run` unchanged and green (no firmware source touched).

### App 2.0.5/140 — the Vehicles mark is an Ultraleggera wheel, and one wheel owns every vehicle place

- **One mark, four places.** `HudIcons.SportWheel` replaces the chunky five-spoke `Wheel`, and it is the only vehicle mark the app draws: the bar's centre slot, a card cover with no photo, the editor's empty photo well, and the `OPEN VEHICLE PAGE` button all wear it, so "vehicle" is one shape at four sizes. `HudGlyphLedger` gives it both `nav.vehicles` and `vehicle.placeholder`, and `SHARED["SportWheel"]` records why those are one noun rather than a collision — the tab and "this card has no photo yet" are both the app's subject.
- **The drawing is OZ's Ultraleggera geometry, redrawn.** A 1.6-unit low-profile tyre over a 0.8-unit band of daylight, a 0.8-unit rim lip, and **six double spokes**: 40° of daylight between the pairs, a 7° wedge inside each pair that starts at r 4.0 so the two branches keep one shared root and only fork as they reach the lip, hub solid to r 2.2 and bored to r 0.8. Twelve openings per revolution, every one a contour wound against the wheel face so NonZero opens it and the glass sheet shows through — the set's one rule, no strokes. It is an original drawing of that geometry on the set's 24-unit grid: no OZ lettering, no trace of a product image.
- **A garage with an open door and a car inside it was drawn for the centre slot on 2026-11-13 and deleted the same day** at the maintainer's verdict; the wheel is the vehicle mark again, and the bar and the card share it as they did before that attempt. The floors `BarLayoutTest` pins are stated at the bar's 30 dp (one unit ~3.4 px on the bench phone): ≥ 4.5 px of tyre, ≥ 2.2 px of groove, ≥ 2.2 px of lip, ≥ 2.6 px per branch with ≥ 2.2 px of daylight between a pair's two branches at the lip — measured 5.5 / 2.7 / 2.7 / 3.0 / 3.3 px.
- **Verified on the bench Mi 9 Lite** (`gradlew test`: 751 tests, 0 failures; `assembleDebug` green, `versionCode` 140): the bar's centre slot was read back at native pixels and shows tyre, groove, lip, the six doubles and the bored hub separately; the same drawing was photographed at 38 dp in the editor's empty photo well (draft-scoped REMOVE, then BACK, so the card's own photo was never touched), and a draft discard was confirmed by screenshot. On launch the app re-linked over BLE (`linked name=Motosbu … mtu=517`, `clock pushed ok`) and logcat stayed free of FATAL/ANR. The `OPEN VEHICLE PAGE` button's 18 dp was **not** photographed — that cover only draws when no unit is linked, and the bench phone holds its pairing — so what happens there is stated as arithmetic in `HudIcons`: ~2.0 px of window and ~1.8 px of branch, i.e. the twelve openings stop resolving one by one. `pio run` unchanged and green (no firmware source touched).

### App 2.0.5/141 — the update actions became wide progress bars (`versionCode` 140 → 141, shipped in V2.0.6)

- The fetch and install controls on the Updates card fill with their own bytes as wide progress
  bars instead of sitting next to a separate percent line (`79a1f395`).

### App 2.0.5/142 — installs stop dying mid-transfer: the phone paces to the unit's ring, and survives being backgrounded (`versionCode` 141 → 142, shipped in V2.0.6)

- **The pacing fix, from the bench.** The complaint was "the Bluetooth updates are not working again —
  they start, then fail or stall mid-transfer", and the bench caught one red-handed: the phone was
  allowed to run **32 KiB** un-ACKed (`OUTSTANDING_BYTES`), which is 65 frames against the unit's
  8-slot handoff ring (`OTA_RING_SLOTS` in `src/bt_ota.cpp`, 7 usable). Steady state hid it — the ring
  ran at 2 frames deep — but any stall of `btTask`'s drain pass (one refused `snapshot` RPC was
  enough, 55 ms) let the queued writes burst in faster than flash could eat, and the unit said
  `install stopped (bad_frame) ... ring full (8 slots, high-water 7)` at 1.3 % of the image. The
  window is now `RING_PACE_FRAMES = 6` chunks computed from the negotiated chunk size — always
  under the ring's capacity, so the overflow abort is unreachable rather than lucky. Re-measured
  after the change: `ring high-water 3/7` with a 45 ms drain stall absorbed, `2/7` clean; full
  install ~46 s (~33 KB/s), same as before the change. `OtaCoreTest.resumeWindowAndPacingMatchTheFirmware`
  now reads `OTA_RING_SLOTS` out of the firmware source and pins both invariants: the phone paces
  under the ring, and above its ACK cadence (half the ring), so neither side can deadlock.
- **The other way an install died: the phone killed the app.** At 19:56:22 the bench logged
  `ActivityTaskManager: Force finishing activity com.alefinot.dashboardpp/.MainActivity` →
  `Process com.alefinot.dashboardpp (pid 9263) has died: prev LAST` — MIUI trimming the process
  ~60 s after the app went to the background mid-install (crash buffer empty; the unit then sat its
  120 s silence window shut). TripLogService's own FGS was up at the time and did not help. Three
  changes, app-side only: **`service/OtaGuardService.kt`**, a short-lived connectedDevice foreground
  service (channel `firmware_install`, notification 4202, a 10-minute-capped partial wake lock for
  the locked-screen case) armed by `OtaController.start()` — the one door every install and RESUME
  goes through — and standing itself down when the controller's job is no longer running; a
  **battery-exemption row** on the firmware card (amber warning + `ALLOW` →
  `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, re-checked on resume) while
  `isIgnoringBatteryOptimizations()` says no — the manifest has declared the permission for ages
  but nothing ever asked; and **honest prose** during a running install ("the phone is being kept
  awake for the install — do not close the app until the unit restarts"). No firmware behaviour
  changed — `src/bt_ota.cpp` gained a comment correction only, and the 2b resume contract is
  untouched.
- **Verified on the bench Mi 9 Lite + DPP-B594** (`gradlew test` green, `assembleDebug` green,
  `pio run` green, tag `DPPVER=2.0.5` intact): the ALLOW flow landed the app in the doze whitelist
  (`dumpsys deviceidle whitelist` → `user,com.alefinot.dashboardpp,10236`) and the row disappeared
  on resume; an install started, backgrounded after 8 s and left with the **screen off** ran to
  completion — unchanged pid across the whole transfer, guard notification up during it, guard gone
  after it, `image verified` → `image accepted` → `reset=SW lastRebootTag='ota'` on the unit's serial;
  the same install in the foreground stayed clean (`ring high-water 2/7`, guard self-stopped). The
  old 32 KiB behaviour was reproduced first, on the same bench, as the `bad_frame ring full` abort
  quoted above — that is the failure this entry fixes, and it is now the one that cannot happen.

### App 2.0.4/101 — the app updates itself, photo edits wait for SAVE, and a second card press cannot hang up the first (`versionCode` 92 → 101, released)

- **App Update card** (App Settings, under Firmware Update) — the phone updating the phone.
  `update/AppUpdate.kt` reads the **same** GitHub release list the firmware card reads
  (`FirmwareReleases.parseReleases(body, APK_ASSET_NAME)` — one endpoint, one client, one
  repository string for the repo switch, `AGENTS.md` rule 23), keeps only the **newest** release,
  and only when it is newer than the running `versionName` by the same `versionKey` comparator —
  so no downgrades, and a tag the comparator does not understand is never offered. The check runs
  silently at startup (`DashboardRoot`) and the card's own first composition is free with it:
  the freshness gate makes the two one GitHub call. DOWNLOAD streams `app-debug.apk` into
  `cacheDir/apk/` — capped at 64 MB, length-checked against the size GitHub advertised, cache
  reused when the file already matches, exactly one APK kept. INSTALL hands a FileProvider URI
  to the system package installer; `REQUEST_INSTALL_PACKAGES` is a special access no dialog can
  request, so the card shows **ALLOW INSTALLS** (jump to the system page) until the owner has
  granted it, re-checked on resume. Nothing installs by itself: Android does not let an app
  replace itself without the installer's own confirmation, and the debug-signing rule is said
  on the card — an APK built on another machine installs only after an uninstall. A separate
  `StateFlow` drives an amber dot on the Settings bar slot, cleared when that page settles into
  view. `AppUpdateGateTest` holds the gate; `AppXmlWiringTest` pins `AppUpdate.APK_DIR` to the
  `apk/` root in `files_path.xml` and the permission in the manifest, and the okhttp3 lane guard
  needed no change because the HTTP stays inside `FirmwareReleases.kt`.
- **The first self-update measured the release asset against the bench** (2026-11-10, Mi 9 Lite).
  With a temporary 2.0.1 build installed, the card offered real V2.0.3, fetched its 11.5 MB asset,
  the ALLOW INSTALLS jump reached the system grant page (MIUI's scary-dialog included), INSTALL
  opened the system installer, and the app came back **2.0.3 in place** through the Play Protect
  scan. The one refusal was correct and instructive: the V2.0.3 release asset is `versionCode 71`,
  so installing it over a bench build (vc 98–100) died as `Downgrade detected: Update version code
  71 is older than current 98`. Android vetoed what the card had honestly offered — which is why
  this release's APK is **`versionCode 101`**, above every shared build: a release asset under the
  installed version is an offer the installer will refuse.
- **Vehicle photo edits wait for SAVE** (`versionCode` 96–99): pick, crop and RE-FRAME PHOTO stage
  in the editor and only reach the store on SAVE — walking away leaves the old photo; the original
  JPEG is kept so re-framing starts from the uncropped frame; and the crop preview now draws in
  the crop window's own pixel frame, at the geometry the crop maths actually assume.
- **Re-tapping a connecting card cannot hang up the dial** (`versionCode` 93): a card press is a
  reach in `ConnectionCore`, idempotent while the dial is in flight, so the second press that used
  to toggle off a connection still being made now does nothing instead.
- **Tab changes land at once** (`versionCode` 94–95): pages stopped being rebuilt to animate them,
  distant tab changes fade through, and every tappable control takes the page's own press.

### Unit 2.0.4 — a link the stack never reported losing now closes itself

Bench, 2026-11-09: a pairing died mid-handshake
about five seconds after boot, the disconnect event died with it, and for the next **two hours** the
unit sat at `peers 1` — advertising never resumed, so no phone could find it, and the 1 Hz snapshot
pump pushed ~40 refused notifications a second into a link the controller had dropped, printing
`notify(): rc=-1 Unknown ESP_ERR error` at ~47 lines/s forever. Only a power cycle ended it. See
*A link the stack never reported losing* under **Pairing and bonds** for the cause and the four
changes: `BtTelemCallbacks` (the telemetry characteristic had no callbacks at all), `btNoteNotify()`
counting refusals on both characteristics, `BT_PUMP_PAUSE_AFTER`/`BT_LINK_DEAD_MS` closing the dead
link through `btCloseLink()` so advertising comes back, and the heartbeat's new **`ntf=`** field so
an install run leaves its link refusals behind without a serial capture.

The same bench pass corrected the bond-forget whitelist: `reason 85` (`ESP_AUTH_SMP_UNKNOWN_ERR` —
where an abandoned or mistyped pairing code lands) was *kept* because the list's own comment had
numbered it as `DHKEY_CHK_FAIL`, so the unit held four bonds against a phone holding none and the
pair stayed broken until cleared by hand. The whitelist now drops the auth errors that name keys
(the two previously unclassified codes plus `ENC_FAIL`, `NUM_COMP_FAIL`, `CONFIRM_FAIL`), keeps dead
links (`99`, `102`) out of evidence about keys, and a bond drop now also closes the link it was
needed for — from the pump, never from the Bluedroid callback — so pairing is open again at
`BT_PAIR_DELAY_MS` instead of the phone waiting out its own 180 s bond request on a link that can
never encrypt (`FailedAuthDropsTheBondItBlames`).

### App 2.0.3/92 — the garage is read from both roots, and no write may carry a garage the read never produced (`versionCode` 91 → 92, not released)

The vehicle page went from **`1 vehicle · Motosbu`** to **`0 vehicles / No dashboards paired yet`**
between two screen reads three minutes apart, with no crash, no `pm clear`, no `FORGET`, and the same
`userId` and `firstInstallTime`. One card — and every field its owner had typed into it — had been
**overwritten by the app itself**, in one atomic write, at 15:06:18.804 local.

- **What wrote it.** The adoption form (`adoptDraft`, opened by tapping `PAIR` on a discovered
  dashboard) reserves its card id up front, and `VehicleStore.nextId()` is the only mutation that
  does **not** route through `mutate()` — the one that checks whether the last read forbade writing.
  It encoded whatever the store was holding and renamed it over `vehicles.json`. What it was holding
  was the untouched default: `{"nextSeq":1,"selectedId":null,"vehicles":[]}` is a garage no read ever
  produced, and that byte pattern is what the post-mortem read out of the file.
- **Why the store was holding a default.** The garage follows `AppRoot.base()`, which follows the
  storage grant and a volume that unmounts — but only the *trips* had a dual-root read
  (`privateTripsDir`) so a root change never read as lost data. The garage asked one folder where
  the garage was, got "nothing here", and `Absent` is precisely the answer the store is entitled to
  write over. Two roots, no rescue: a card deleted by looking in the wrong folder.
- **The fix is a rule, not a patch on one caller.** `GarageFile.readBoth(writeTarget, fallback)`
  holds the new decision (write target wins when it reads clean; the other root rescues it when the
  target is empty; an unreadable target *blocks* rather than falling back, because falling back
  would let the next write overwrite a file that could not be read). `GarageState.write()` is now the
  only door to the file and its first line refuses unless the read actually permitted a write — so
  the next mutation that forgets to check is covered too. `AppRoot.privateGarageFile()` is the second
  path, `AppRoot.garageLabel()` puts the right one in the refusal sentence.
- **The card came back.** The trips (`#vehicle=v1|…|Motosbu`, 34 CSVs + `trip_index`) and a
  15:03 screen dump carried every field; `v1` was rebuilt with them and `v7` — a stale pre-storage-move
  duplicate from the private root, which is what a naive restore would have resurrected — was dropped.
  `GarageSurvivesAStorageRootMoveTest` (8 tests) pins both halves: six on the two-root decision, two
  textual guards so a second write door or a single-folder question fails the build.

### App 2.0.3/91 — pairing is dialled before the radio negotiates, and the unit keeps bonds it has no reason to distrust (`versionCode` 90 → 91, not released)

The passkey loop: every reconnect asked for the six digits again. Two causes, both measured on the
bench — the app called `createBond()` only after the MTU exchange (past the unit's 3 s grace window,
where Bluedroid never answers), and the unit deleted its bond on *any* auth failure, including
`reason 102`, a dead link that says nothing about the keys. Plus a new `bond.clear` RPC for the
one-sided bond neither side can repair alone, and `kickSecurity()` so the app settles a link before
crying `security_stalled`. The full account — with the verification runs, including a reconnect after
power-cycling the phone's radio — is the **Pairing and bonds** section above.

### App 2.0.3/90 — the firmware card leaves the unit's settings page and starts fetching its own image (`versionCode` 89 → 90, not released)

The card that installs firmware sat on the *unit's* settings page — a form of 158 rows it did not
belong to — and it could only ever push a `.bin` the phone already happened to hold. Both changed,
and the transport did not: **BLE is still the only road to a unit, the unit still serves no HTTP,
and there is still no signing anywhere** (`AGENTS.md` rules 3 and 5).

- **The card now lives on App Settings**, under the identity row, because it is the one control
  that *changes* the unit rather than adjusting it — and because it now earns its keep offline: the
  dropdown and the download need only the phone's network. It kept the sentence that makes START
  safe to press ("Writes to the spare flash slot…") and gained a link-state line, so the same card
  explains what it cannot do while no dashboard is linked. `SettingsScreen` took a `connected`
  parameter to feed it.
- **The version dropdown** (`update/FirmwareReleases.kt`, the app's second and last HTTP client)
  reads `api.github.com/repos/alefinot/Dashboard-V2/releases`, offers only releases that carry an
  uploaded `firmware.bin` in state `uploaded` (drafts, assetless releases and a rate-limit notice
  are never offered as versions), sorts by the numbers in the version rather than its characters —
  so `2.0.10` outranks `2.0.3` — and marks the entry that matches `build_version` as
  `· on the unit`. Downloaded assets land in the app's cache as `dpp-<version>.bin` and are reused
  without a second fetch when the length matches what GitHub advertises. Parsing runs on the
  existing `BleJson`, so nothing new joined `build.gradle.kts`.
- **Two doors, one pipeline**: the cached file enters through `OtaController.pickFile()`, the
  hand-picked one through `pickFile()`'s SAF sibling, and from there the install is what it was —
  size / CRC-32 / `DPPVER=` read, `ota.begin` … `ota.end` over the OTA characteristic, the
  controller's `StateFlow` as the only progress source. The card still starts no timer, and now
  provably holds no network either: `OtaStatusPollStaysQuietTest` fails on an `https://` or an
  `okhttp3` import inside it.
- **The card is guarded against its own file**. The fetch lives in `FirmwareReleases`, not in the
  composable, because a card that fetches is a card that refetches on every recomposition;
  `FirmwareReleasesTest` (6 cases) holds the selection and ordering rules — the ones that decide
  which 1.5 MB image a rider ends up pushing — against canned GitHub payloads, with no network and
  no `Context`.
- **The settings schema shed the card with it**: `scripts/gen_config_schema.py` no longer maps
  `Firmware Update` to a live widget, `config_schema_presentation.json` lost the card header and
  the two decorative `status` rows (`build_version`, `core_version`), and `SettingsWidgets.kt`
  lost the `firmwareUpdate` branch. Those two values did not disappear — the generator skips the
  `status` type, and the unit-reported accordion still lists them, measured on the bench as
  *Values the unit reports · 3*.
- **Guards re-aimed rather than deleted**: `SettingsTabReplacesTheWebPageTest` went from "exactly
  one file may hold an HTTP client" to "exactly two named files, and neither may point at a unit",
  with `api.github.com` added to the named-URL allowlist; `SettingsLayoutTest`'s firmware-card
  assertions became `noWidgetCardClaimsALineOfItsOwn` (`cardHint` kept as plumbing, empty, asserted
  empty); and the spare-slot promise guard in `SettingsPageBenchFindingsTest` follows the sentence
  to `SettingsScreen.kt` instead of asserting it in a file that no longer holds it.

Bench, Mi 9 Lite (wireless adb) against the unit on the same table, MTU 517: the dropdown opened on
`V2.0.3 / V2.0.2 · on the unit / V2.0.1 / V2.0.0`; DOWNLOAD fetched in ~3 s and probed the file as
`1595248 bytes · CRC-32 2ECAFCF4 · says it is 2.0.3`, which is GitHub's own V2.0.3 asset byte for
byte; pressing START against a unit already running that version armed `CONFIRM FLASH` and said so
("that file says it is 2.0.3 and the unit is already running 2.0.3") instead of transferring; the
confirmed install ran **1.52 MB in 43.3 s, 3217 writes, 36.9 KB/s, 100%**, the unit flipped slots,
rebooted and the link came back on its own reporting `V2.0.3`. Re-downloading the same release
handed off instantly (cache hit, no second fetch). Leaving the page mid-transfer — the card on
Trips, screen lit — did not disturb it: it finished at 100% while off-screen. Dashboard settings,
searched for `firmware`, now answers `no setting matches "firmware"` and `0 of 158 settings`, which
is the move, verified from the unit's own page. No FATAL, ANR or restart in logcat.

Built from this commit: `gradlew testDebugUnitTest` → 653 tests, 0 failures, 2 skipped;
`assembleDebug` → `versionCode 90`; `python scripts/gen_config_schema.py --check` → green;
`pio run` → 1,573,063 B flash (82.8%), RAM 22.4%. **No firmware change and no version bump**: the
unit's side of the contract is untouched, and `FW_VERSION` stays 2.0.3 (`AGENTS.md` rule 3 bumps on
request, not on proximity).

### App 2.0.3/80 — the phone layout pass (`versionCode` 71 → 80, not released)

The app was laid out for the 1920 px web page it was ported from. Measured against its actual
target — a Mi 9 Lite, app window **393 × 776 dp**, 361 dp content box, 748 dp scroll viewport —
the type ramp was already right and the spacing was not. Portrait is now locked
(`screenOrientation="portrait"`), only one system bar is padded (the gesture bar was counted twice,
costing 15 dp of every page), and the ladder `HudSpace` / `HudTouch` replaced the ad-hoc paddings.

Four things came out of it:

- **Live rebuilt** as a card stack styled like Dashboard++ Setup's cards, with 5 min / 5 s traces
  (60 samples) on altitude, speed, voltage and coolant, each drawn on a pinned domain so a 2500
  Ω drive and a 105 °C engine are marked on a scale that does not lie. The round speed gauge
  stayed; all 19 figures are still there.
- **A settings row's value box sits on its setting's name.** Only `SELECT`, `SLIDER`, `PAIR` and
  `FUEL_TABLE` take a line of their own; the ± steppers stayed the page's 30 dp squares, both
  pinned by `PhoneViewportTest.aSettingsRowKeepsItsValueBoxBesideItsName`.
- **The ESP setup header gave back 83 dp** (254 dp → 171 dp above the first group): the Advanced
  Mode card is gone, the identity pill carries the link state, and the paddings came in. All five
  groups plus *Values the unit reports* and *Performance Monitor* are on screen without scrolling.
- **Row reset is an icon** (`HudIcons.Reset`), 18 dp in the same touch box, with a
  `contentDescription` that names the setting — `reset Display Width to its default`.

`ADV_MODE` follows from the header change: the app has no advanced switch any more, so it shows all
158 rows and no longer writes that key (see the `ADV_MODE` entry above). Nothing in the firmware
reads it, and a config backup still restores it.

Built and measured from this commit: `gradlew testDebugUnitTest` → 641 tests, 0 failures;
`assembleDebug` → `versionCode 80`; `pio run` → 1,573,063 B flash (82.8%), RAM 22.4%, firmware
unchanged at `FW_VERSION` 2.0.3. Full evidence, phase by phase, in
`Implementation plans/PHONE-LAYOUT-OPTIMIZATION-2026-11-08.md` (local-only).

### V2.0.3 — released 2026-11-07 (firmware 2.0.3, app `versionName` 2.0.3 / `versionCode` 71)

What this release carries.

**Firmware 2.0.3** — a settings read that silently lost every full-MTU frame, so Dashboard settings
opened with *138 keys missing* on a phone that negotiated MTU 517 while the unit's own log looked
clean. That fix sat unversioned in this tree since it landed; it is in a release now, and the entry
below is its write-up. `FW_VERSION` 2.0.2 → 2.0.3 with no other firmware change, so the image tag and
the release title agree - which is the whole reason the tag exists.

**App 2.0.3 / 71** — the Settings ▸ Storage card now counts only the folder it names, and admits what
is elsewhere (`+ 5 trip files in the app's own folder`); and it asks the Trips index to look at the
volume again when the page opens, so returning from a file manager where a drive was deleted - or from
the system grant page - no longer leaves it quoting a number from before the owner left the app. Both
are written up in the two `App 2.0.2/…` entries underneath, which describe code that was merged before
this release was cut.

Built and measured from this commit: `pio run` → *1,573,063 B flash, 82.8% of the app slot*,
`[image tag] firmware.bin declares itself 2.0.3 (marker at 0x24488)`; `gradlew test` green; `assembleDebug`
→ `versionCode 71`, `versionName 2.0.3`. On the SM-T590 (Android 10) that has drives only in its own
folder, the card reads *Documents/Dashboard++ · 0 trip files · 0 cars · + 5 trip files in the app's own
folder · 16506.8 MB free*, and it follows the truth when a drive file is added and then deleted by hand
while the app is backgrounded: *+ 6*, then back to *+ 5*.

### App 2.0.3/71 — the Storage card looks at the volume again when the page opens (`versionCode` 70 → 71; `versionName` 2.0.2 → 2.0.3)

The card counts with the Trips index, and nothing in the app ever asked that index to re-walk the
volume: the count on screen was whatever the last index pass had published, which on a cold start
happens to be fresh (the Trips tab pre-composes), and otherwise is as old as the last time something
called `refresh()`. Delete a drive in a file manager, come back, and the card - and the Trips header
underneath it - keep quoting the number from before the owner left the app.

Opening the page (or resuming to it, which is what returning from a file manager or the system grant
page is) now runs the index pass, and the card is rebuilt from what it publishes rather than latching
the first answer: two `LaunchedEffect`s, one to ask, one to redraw when the answer arrives. Kept
separate on purpose - a single effect that both asked and keyed on the published counts would re-ask
every time the answer changed. Source-pinned in `viewmodel/DrivesFromBothFoldersTest` alongside the
rest of the card's wiring.

Measured on the SM-T590 with drives in the app's own folder: copy a drive CSV into the folder while
the app is backgrounded and resume → *+ 6 trip files*; delete it and resume → *+ 5*.

### Firmware 2.0.3 — a settings read lost every full-MTU frame (released in V2.0.3)

A Xiaomi 15 paired to 2.0.2 opened **Dashboard settings** with an amber line in the header:
*138 keys the schema knows are missing from the read*. The unit was innocent — it logged
`RPC: config.get streamed 6 chunk(s), 183 key(s)` — and so was the bundled schema asset. The
frames were the problem. `btMaxPayload()` spent the whole ATT budget (`MTU − 3 − 8` = **506 B**
of payload, so a **514 B** notification at the negotiated MTU 517), and a notification of exactly
`MTU − 3` is accepted by this BLE stack and then never leaves the antenna. The stack is emphatically
not silent about it in the direction that matters: `onStatus` returns `status 1 rc 0`, which is
exactly why the unit's own log looked clean while the phone starved.

Both ends were logged against a single read. The unit sent seven 514 B fragments and the phone
received **none** of them; every fragment of 453 B or less arrived. Four of the six config chunks
therefore died, and their `LAST` fragments reached the app as orphans with no `FIRST` behind them,
which `FrameAssembler` was right to discard — the missing-keys line was an accurate report of a
transport loss, not a schema drift. `btMaxPayload()` now keeps **8 B** of headroom (498 B payload,
506 B frame): the same read on the same phone merges **183 of 183 keys**, the group cards fill
(`Sensors Tuning 39 of 39`, `UI Layout 78 of 78`, `More settings 2 of 2`) and the amber line is
gone. A central that settles at a smaller MTU (251 is common) never lands on the boundary, which
is why one phone in the field showed it and the bench Mi 9 Lite never did. The OTA chunk size comes
from a different calculation (`otaChunkForLink()` rounds down to a multiple of 16 → 496 B), so it
never touched the ceiling — which is why BLE installs were never affected by this.

### App 2.0.2/70 — the Storage card counts only the folder it names (`versionCode` 68 → 70; firmware unchanged at 2.0.2, released as part of V2.0.3)

A Galaxy Tab A 10.1 that had just been granted storage read **`Documents/Dashboard++ · 5 trip files`**
over a folder holding nothing. Label and number came from different places: the label is the folder in
use, the number was `trips.rows.value.size` — the size of the Trips list, which has read *both* roots
ever since the entry below made it do so. Five drives sat in the app's own folder, none sat in
`Documents`, and the card claimed otherwise, contradicting its own next sentence (*… the same files
stay in the app's own folder, which the Storage card above says is happening*).

`TripsViewModel.countsFor(files, writingTo)` now splits one walk's findings into `here` and the
remainder, and publishes the pair, so the Trips header and the card read the same two numbers off the
same pass instead of each deriving its own. The card prints the named folder's count and, when the
rest is not empty, a tail: **`+ 5 trip files in the app's own folder`**, or **`+ N trip files in
another folder`** when the remainder is *not* the app's own (revoke the access and the recorder moves,
leaving drives behind in Documents — there, only a path describes it, and the Trips header is where a
path is given). Whether the remainder is the app's own folder is decided by `AppRoot.sameFolder`,
which canonicalises both sides first: comparing raw strings would call one folder by two spellings and
tell the owner their drives are somewhere they are not. The sentence itself lives in
`StorageCopy.cardCounts`, like every other storage sentence. Tests: `countsFor` and a source pin that
the card is fed the split rather than `rows` in `viewmodel/DrivesFromBothFoldersTest`, `cardCounts` in
`storage/StorageCopyTest`, `sameFolder` in `storage/AppRootTest`. (`69` was the same fix with a vaguer
tail; it went on the bench tablet and nowhere else.)

Verified on the unit that had the mixed state — SM-T590, Android 10, `Documents/Dashboard++/trips`
empty, five drives in `Android/data/…/files/trips` — which now reads *Documents/Dashboard++ ·
0 trip files · 0 cars · + 5 trip files in the app's own folder · 16498.0 MB free*.

### App 2.0.2/68 — Android 10 can open the folder after all (`versionCode` 67 → 68; firmware unchanged at 2.0.2)

The entry below ended with Android 10 having "nothing to grant", and the app stopped offering those
owners anything. That was wrong, and the way it went wrong is worth writing down: the claim came from
a true general sentence — `requestLegacyExternalStorage` does not apply to apps that *target* 30 and
newer — applied to the wrong question. Scoped storage is decided by the **device's** Android version
as well as the app's target, and an Android 10 device honours the flag whatever an app targets. Nobody
looked at a device; the test suite asserted the conclusion, which is what a confident wrong answer
sounds like from inside a JVM test.

Measured on the bench, on the two devices this conversation is about, with an otherwise identical
targetSdk-35 build carrying `android:requestLegacyExternalStorage="true"`:

| Device | `appops get … LEGACY_STORAGE` | After the launch dialog was allowed |
| --- | --- | --- |
| Mi 9 Lite, Android 10 / MIUI 12 | `allow` | wrote `Documents/Dashboard++/trips/` |
| Galaxy Tab A (SM-T590), Android 10 / One UI | `allow` | `Documents/` did not exist; the app created it, then wrote the folder |

What changed:

- **Manifest:** `WRITE_EXTERNAL_STORAGE` capped at `maxSdkVersion="29"` instead of 28, and
  `android:requestLegacyExternalStorage="true"` added to `<application>`. Both are asserted by
  `AppXmlWiringTest` — the cap, the flag, and the reason for each.
- **`AppRoot.isGranted()`:** below API 30 it is the runtime permission **and**
  `Environment.isExternalStorageLegacy()`. The legacy check is read, not assumed: an install can
  inherit a scoped state (an upgrade from a build without the flag, or an OEM policy), and holding the
  permission in that state buys nothing — the probe would turn into a `SecurityException` on the
  recorder's path instead of the private folder the UI explains.
- **`AppRoot.grantPath()`:** `GrantPath.NONE` is gone. The enum is `ALL_FILES` / `RUNTIME_PERMISSION`
  and the line between them is API 30, which is where the platform draws both of its switches.
- **`MainActivity`:** the launch ask runs through `Q`, so an Android 10 owner is asked once, on the
  first launch, the same way an Android 8.1 owner is.
- **The Storage card:** the button came back, and it is there on *every* version now. It had been
  hidden below API 30, which also took away the control on Android 8.1 and 9 — where the runtime
  permission always was the answer. Below API 30 it is labelled `ALLOW STORAGE` and raises the
  system's dialog; `AppRoot.grantPath` decides the label and `StorageCopy` the sentences under it.
- **`StorageCopy`:** the Android 10 sentences that described a dead end describe the ask instead
  (*allow storage when the app asks*, *ALLOW STORAGE on the Storage card*), and the guard test that
  used to forbid an Android 10 owner from ever seeing the words *grant* or *App Settings* now forbids
  something true: promising an **All files** switch to a device that does not have one.

The reading path showed up on the tablet for free: with the shared folder populated, the Trips header
read `4 drives · 258 kB` over *CSV in Documents/Dashboard++/trips*, with
*+ 3 drives from another folder: /storage/emulated/0/Android/data/…/files/trips* beneath it, and the
one CSV that existed in both was counted once — the both-roots listing from 2.0.2/67 doing its job on
a device that finally has two roots.

**The trade, stated.** `WRITE_EXTERNAL_STORAGE` and `requestLegacyExternalStorage` are both
Play-restricted for an app targeting 30+, and this app targets 35. That is the same trade already
recorded for `MANAGE_EXTERNAL_STORAGE`: the app is built and sideloaded by its maintainer to the
devices that run it, not published. If that changes, these three things — the attribute, the cap, and
the Android 10 branch of `AppRoot.isGranted` — are one decision, not three.

### App 2.0.2/67 — the app stops promising a switch Android 10 does not have (Android app only, `versionCode` 66 → 67; firmware unchanged at 2.0.2)

On a bench Mi 9 Lite (Android 10, MIUI 12) the **Storage** card offered `GRANT STORAGE ACCESS`, the
Trips header said *grant storage access in App Settings*, and nothing on the phone could satisfy
either. Android 10 has no All files access — `MANAGE_EXTERNAL_STORAGE` arrived in API 30 — and
`requestLegacyExternalStorage` does nothing for an app that targets 35, so the owner who tapped the
button landed on an app-info page whose only entries were AUTO-START, Displays and Manage Space.
The copy was not a hint that had failed to land; it was a control that could not exist, written for
the half of the fleet that has it. Same sentence, three devices, two of them true.

> **Corrected by 2.0.2/68 below.** One claim in this entry was read off documentation and never measured: `requestLegacyExternalStorage` does *not* "do nothing for an app that targets 35" - it is inert only from Android 11 up, and on an Android 10 device it makes the storage permission enough. The button taken away from Android 10 is back (as `ALLOW STORAGE`, and on 8.1/9, where it had also been hidden), and the folder these owners were told they could not have is one tap away.

The version cannot be changed from inside the app, so it became a parameter: `AppRoot.grantPath(
sdkInt)` answers `ALL_FILES` (API 30+), `RUNTIME_PERMISSION` (API ≤ 28, where a dialog can ask) or
`NONE` (**API 29 — neither way works**), and every storage sentence the app speaks is now a pure
function of it in `storage/StorageCopy.kt`, which also owns the counting (`1 car`, `1 drive`,
`12 trip files` — the pages that used to interpolate `$n drives` said *1 drives*). The button is
`STORAGE ACCESS GRANTED` when held, `GRANT STORAGE ACCESS` when there is a page to open, and absent
on 29, where the card instead says the files are in the app's own folder, that no file manager shows
it and no USB copy sees it, that this Android version gives no way in and nothing to grant, and that
the way out is the app's own **Share** buttons. `StorageCopyTest` runs the honesty check over every
sentence an Android 10 owner can reach and fails on the words *grant storage*, *App Settings*, *App
info* or *All files* — and keeps them on the API 30+ sentences, so fixing 29 does not talk the real
grant out of the app. Bench, after the change: the Storage card reads *app-private folder · 0 trip
files · 1 car · 3902.1 MB free* with no button, and the Trips header *0 drives · 0 B* over *in the
app's own folder; this Android version has no storage switch to grant*.

Two other lies the same walk exposed, both fixed on the unit's side of the screen. A garage file
that will not parse was drawn as an empty garage and captioned *Nothing has been met yet: this app
has not paired with a dashboard yet* — true of a phone that never paired, false of a phone whose
`vehicles.json` is sitting there unreadable; the vehicle page now asks `VehicleStore.damageNote()`
and says, in amber, that a file exists, why it could not be read, and that the app will not write
over it. And a `version` newer than this build reported itself as `the file declares version
com.alefinot.dashboardpp.vehicles.VehicleCodec$Num@47e2e487`, because the codec keeps numbers as
unparsed text and that wrapper has no `toString()`: `VehicleCodec.textOf()` now quotes the digits
the file wrote, which is the whole point of the sentence (update the app, do not delete the file).
Bench proof, both directions: a hand-written 50-byte `vehicles.json` produced *There is a garage file
on disk, but this build cannot read it (the file is not a JSON object), so no card is shown…* on the
phone, and pushing the pulled original back (md5 `8a6b6a34…`, matching before and after) restored
the one card.

The Trips list also stopped losing drives. It read only the folder in use, so the moment storage
access was granted, every drive recorded before it vanished from the app while staying on disk —
and the 2.0.2/66 entry documented that as intended. It was not survivable: a list that hides files
is a list that gets blamed for deleting them. `TripStore.dirs()` now reads the folder in use *and*
the private one (deduplicated by canonical path, because with no grant both names resolve to the
same directory), the recorder still writes to one folder, and the Trips header gains a line naming
the folder whose drives it is showing but not writing to. Nothing is copied, moved or migrated.

`versionCode` 66 → 67 for the shared debug APK. Tests: 601 in each variant, 2 skipped (the
replace-on-rename assertion POSIX gives Android and Windows does not), 0 failed — new
`storage/StorageCopyTest`, `vehicles/GarageWritesAreSaidOutLoudTest` (every `vehicles.put(`/`delete(`
must check the `false` that means the file did not change, and the vehicle page must explain a garage
that is empty only because the file is damaged) and `viewmodel/DrivesFromBothFoldersTest`; an
`AppRootTest` assertion pins `privateTripsDir()` to the private root, because if it resolved through
`base()` the second shelf would silently be the first one again.

### App 2.0.2/66 — the app's files moved into the folder the owner can open (Android app only, `versionCode` 65 → 66; firmware unchanged at 2.0.2)

A drive log the owner cannot find is a drive log they cannot back up. Everything the app writes used
to live under `Android/data/com.alefinot.dashboardpp/files/`: invisible in a file manager, invisible
to a USB copy, and deleted by the system the moment the app was uninstalled. It is now
`Documents/Dashboard++/` — `trips/`, `vehicles/`, and one `vehicles.json` holding the garage — on the
same All-files-access grant the deleted Wi-Fi-era code had once dropped.

`storage/AppRoot.kt` answers the where, once: `Environment.getExternalStoragePublicDirectory(
DIRECTORY_DOCUMENTS)/Dashboard++/` when the access is granted *and* the folder can be created, and
`getExternalFilesDir(null)` when it is not, with the three child names identical in both roots so
that degrading is a choice of root and nothing else. The private path appears nowhere else in the
app, and a trip path containing `Android/data` fails `AppRootTest`. Both facts are decided behind
pure functions (`sharedRootFor`, `baseFor`) because the Android parts of the answer are unmockable
off-device: `isExternalStorageManager()` throws in the unit-test `android.jar` stubs rather than
returning false, so the testable question is "which root do the pieces pick, given the answers", and
`base(context)` is private so no caller can hold a stale root across a grant.

The garage stopped being a preferences DataStore — `vehicle:<id>` rows, `vehicle:last`,
`vehicle:nextseq`, all of it now `vehicles.json`, one atomic document written `.tmp` + rename by
`vehicles/GarageFile.kt` and read by a `VehicleCodec` reused unchanged per record. The rule that
shapes the format: **a file it cannot parse is never overwritten.** A truncated file, an unknown
`version`, a duplicate card id or one undecodable record reads as damage — the UI shows an empty
garage, every write refuses, and the editor says which file it will not touch, because the alternative
is writing an empty garage over someone's cards to fix a typo. `nextSeq` and `selectedId` are treated
as bookkeeping rather than cards and fall back rather than damaging the file. Reads and writes moved
to `Dispatchers.IO` behind one process-wide `Mutex`, since the store is built by two ViewModels and
two in-memory garages would be two writers overwriting each other's cards.

Sharing got shorter instead of longer: `TripExport.csv()` — the copy into `cacheDir/exports` whose
entire job was to rename the file to `document-1.csv` for some receivers — is gone. `FileProvider`
hands out the recorded file where it lies (`Documents/Dashboard++/trips/`, or `trips/` in the private
root, both declared in `files_path.xml` and cross-checked against `AppRoot`'s constants by a test),
so the CSV arrives under the name it has on disk; only the generated GPX is still built into the
cache. A drive still being written is shareable — the grant is read-only and the recorder keeps its
own open `RandomAccessFile`.

Nothing migrates, and that was decided rather than omitted: the app cannot tell an upgrade from a
deliberate clearing, and copying an old private garage into the shared one would overwrite cards the
owner removed on purpose. The upgrade step is to clear the app's data once, or to move
`vehicles.json` in by hand. Both states are said out loud instead of being left to be discovered:
App Settings gained a **Storage** card (folder in use, counts, free space, and a button that reads
`STORAGE ACCESS GRANTED` rather than offering a grant the app already has), the Trips header adds a
line when the folder is not the shared one, and since V2.1.3 the Trip detail page names the root a
drive lives in on one line above **DELETE THIS TRIP** — because one install can hold drives from both. Recording,
sharing, photos and the garage all keep working in the private folder; only the visibility changes.
`MANAGE_EXTERNAL_STORAGE` is the grant and no dialog can ask for it, so the card routes the owner to
the system page (all-files page and app-details page as fallbacks, because some devices route the
first action nowhere); `WRITE_EXTERNAL_STORAGE` comes back capped at API 28 for a 9.0 tablet, and the
Wi-Fi-era permissions stay out, pinned by `AppXmlWiringTest`. One consequence of reading the folder
currently in use: a drive recorded before the grant stays in the folder it was written to and is not
listed while the shared root is active — the files do not move, and the app does not move them for
you.

Tests: new `storage/AppRootTest` (root choice, degraded fallback, name parity, the folder name in
exactly one constant) and `vehicles/GarageFileTest` (round-trip, damage rules, the atomic writer
against a real temporary folder — including that a write which cannot land leaves the old file
byte-for-byte alone); `AppXmlWiringTest` extended to the new roots, the new permissions and the
`Android/data` ban. One assertion — that a rename replaces an existing file — is skipped on a Windows
host rather than weakened, because replace-on-rename is the POSIX behaviour Android gives the code.

### App 2.0.2/65 — a unit that comes back gets its clock and its weather again (Android app only, `versionCode` 64 → 65; firmware unchanged at 2.0.2)



Both of the panel's RAM-only facts went missing in the same way: the app had decided, for the
lifetime of the process, that it had already supplied them.

- **The clock was pushed once per process, not once per link.** `clockPushedFor` was cleared
  by nothing — not by `Failed`, not by `Disconnected` — so after a reboot in the same app
  session the reconnect skipped `time.set` and the panel sat at 01:00 Jan 1 2024, or at
  whatever it had been before the unit lost power, until the app was force-stopped (what
  looked like "a bug that a restart fixes"). `watchLink()` now clears the key with every
  non-`Ready` state, next to the weather key that already worked that way, and every push is
  logged under `DPP-CONN` (`clock pushed ok address=…`) so the claim is on the capture.
- **A woken unit was not handed the weather it was owed.** The feed's `due` check answers
  "is a fetch due", and for a unit that rebooted five minutes into an interval the honest
  answer is no — which is exactly the case where the unit has nothing to show, because
  `g_weatherData` is RAM (bench, 2026-11-06: *the phone knows the weather, the unit does
  not*). `WeatherCoordinator.unitWoke(unitKey)` is the other question: deliver the frame the
  process is holding (no network, no `snapshot` RPC, one `weather.set`), and fetch only when
  there is nothing fit to hand — nothing sent yet, an app restart, or a held frame older than
  the interval. `ConnectionViewModel` calls it at link-up, and the 60 s tick no longer
  starts with the link and stops with it: it runs from `boot()`, keyed to the connected unit
  or, with no link, to the selected card's MAC, so the fetch is the phone's own schedule.
- **Fetch interval 15 min → 5 min** (`WeatherPolicy.INTERVAL_MS`), the owner's call: a feed
  that only runs while a link is up costs the panel a quarter of an hour of weather after
  every power cycle; a feed on its own clock can afford to be current. Cache cap (24 h),
  staleness (3 h), the 2 km move trigger and every back-off are unchanged — including the
  **+5 min** provider failure back-off, which a failed fetch now sits out *of* the interval
  instead of inside it, because the two are the same number.

Protocol, schema and firmware untouched — 549 unit tests, four of them new.

### App 2.0.2/63 — the phone fetches the weather and the unit displays it (Android app only, `versionCode` 61 → 63; firmware unchanged at 2.0.2)

The unit's weather card had no source: the Wi-Fi stack that used to fill it is gone, and the
BLE `weather.set` endpoint had nothing on the phone calling it. This closes that gap on the
app side only — no firmware change, no new NVS parameter, no schema row, no protocol field.

- **New package `weather/`**: `WeatherHttp` (the app's one HTTP client, OkHttp 4.12.0, confined
  to that file by `SettingsTabReplacesTheWebPageTest`), `OpenMeteo` (URL builder + parser, the
  firmware's units — °C, km/h, %, epoch seconds), `PlaceNames` (Open-Meteo geocoding forward,
  Nominatim reverse with its one-per-second rule enforced locally, ASCII folding to the panel's
  95-glyph font set), `WeatherPolicy` (5 min / 2 km / 24 h cache / 3 h staleness), and
  `WeatherCoordinator` (one schedule per process, woken by the ViewModel at link-up, by a 60 s
  tick and by the trip service on handled frames).
- **BigDataCloud dropped from the reverse ladder** (ledger `D0.2`): its free client-side endpoint
  requires a browser origin, which a native app cannot present; Nominatim leads instead and the
  ladder shape is unchanged.
- **`valid = false` is a frame, not a silence**: one goodbye per transition past 3 h, remembered
  in the cache row so a restart cannot send a second one.
- **`time.set` re-pushes every 6 h**, on the same timer.
- OkHttp enters `build.gradle.kts` for the first time; the comment there and the guard test now
  say what is true — the unit is reached over GATT, and the phone's only outbound calls are the
  two place-name services, Open-Meteo, and osmdroid's tiles.
- **Every pass runs off the UI thread, on purpose.** `PUSH NOW` is pressed on Main, and the
  ViewModel and the recorder are both Main-scope wake hosts; Android answers a blocking
  socket there with `NetworkOnMainThreadException` — invisible in a JVM test, and on the bench
  it surfaced as the internal note below. So `OkHttpWeatherHttp.exchange` hops to `Dispatchers.IO`
  itself (a call site never has to remember) and the coordinator runs a whole pass — fetch,
  geocode, BLE write — on an injected io dispatcher. Tests in both files pin the thread.
- **An unexpected failure names itself.** The card's internal note carries the exception class,
  its message and the first line inside this app, e.g.
  `... did not expect (NetworkOnMainThreadException) at exchange(WeatherHttp.kt:94) ...`,
  because the app logs nothing and the card is the only window onto a feed that stopped.
- **Bench acceptance, `DPP-B594` (moto s bu, FW 2.0.2, demo mode, Wi-Fi on):** the first
  `weather.set` was accepted (`BLE rpc -> weather: updated from phone`, the panel repainted),
  29 writes at ~16 min spacing, `time.set` 41 writes at ~120 s spacing, `weather.get`
  round-tripping the payload. The 2 km rule showed up as the simulated position drifted:
  the card moved from `fed Munich` to `fed Neubiberg`, which also proves the place-name
  ladder on a live unit. With HTTP killed (a dead system proxy) the card showed
  `Open-Meteo did not answer for Neubiberg. The unit keeps showing the last frame it was
  sent.` and the panel kept its frame. **Not observed on hardware:** the 3 h offline cap
  (needs an offline cache aged past 3 h) and an install under way during a pass.
- Unit tests: 106 across nine new files (`WeatherHttpTest`, `OpenMeteoUrlTest`,
  `OpenMeteoParseTest`, `PlaceNamesTest`, `WeatherPolicyTest`, `WeatherPushShapeTest`,
  `WeatherCacheCodecTest`, `WeatherCoordinatorTest`, `WeatherFeedCardLineTest`) plus
  `TripLogWeatherWakeTest` for the recorder wiring; the app's suite is 542 and the existing
  guard suites stay green.

### V2.0.2 — pairing shows its code and keeps it (firmware `src/bt.cpp`, `src/bt_ota.cpp`, `src/bt_rpc.cpp` + app; firmware **2.0.1 → 2.0.2**, app **2.0.1/60 → 2.0.2/61**)

Bench, two phones and one unit (`DPP-B594`, FW 2.0.1, COM7): pairing a second phone used to
need a reboot, because the first phone kept the link it had already stopped using.

- **The unit re-offers pairing on a timer** (`src/bt.cpp`): `onDisconnect` no longer calls
  `startAdvertising()` from the GAP callback; it stops advertising and arms
  `BT_PAIR_DELAY_MS = 10000`, which `btTask` pays off with `BT: pairing mode on, 10000 ms
  after the link dropped`. Measured on the bench: disconnect `07:31:51.703` → pairing on
  `07:32:01.618` = **9.92 s**. Blocking inside the callback is not an option; a timer in the
  polling task is.
- **A failed search releases the link the app made on the way** (`ConnectionViewModel.kt`):
  a `SEARCH` that lands on `NextAction.Failed` now calls `link.disconnect()` when the link is
  up. That was the orphan: a dialled link, never adopted, never closed - and the unit serves
  exactly one peer, so every other phone was locked out for as long as that link lived.
- **A failed handshake deletes the unit's half of the bond** (`7d6d6664`, `src/bt.cpp`): the question
  above is answered, and the answer is *the unit forgets first*. `onAuthComplete` with a non-zero
  reason walks the stored list and calls `esp_ble_remove_bond_device()` for the address that just
  failed — `BT: bond with 4d:a0:8e:dd:7c:24 dropped - the next attempt pairs from scratch`, then
  `BT: after auth, N bonded device(s)`. Without that the unit keeps a key for a peer that has none:
  the connect is accepted, the demand for encryption is answered by nothing, and 30 s later the
  attempt dies as `BT: auth FAILED (reason 99)` with no code ever shown — a deadlock an owner cannot
  leave without a reboot.
- **The unit waits 3 s before it asks for security** (`55cb8282`, `BT_PAIR_GRACE_MS`): on connect it
  no longer demands an encrypted link from its own side. Android ignores a peripheral's security
  request when it holds no bond, so that demand is what kept SMP pairing from ever starting. The
  connect handler arms `s_secAskAt = millis() + BT_PAIR_GRACE_MS` instead and prints `BT: 3 bond(s)
  stored; giving the peer 3000 ms to start pairing`; only a peer that has not moved by then gets
  asked for. Bench trace (`10:44:35.007` → `10:44:36.070 BT: the peer asked for a secured link`): the
  phone leads about 1 s in, the unit replies `BT: pairing already under way - the peer started it`,
  stands down, and the ladder runs on the phone's own `createBond()`.
- **The passkey panel is no longer destroyed 47 ms after it appears** (`5d2a2318`, `src/bt.cpp` and
  `src/bt_ota.cpp`): the window check read `now - s_pairingSince > 60000`, with `now` stamped at the
  top of the `btTask` pass and `s_pairingSince` stamped by `onPassKeyNotify` on the Bluedroid task. A
  code handed out mid-pass is dated *ahead* of `now`, so the unsigned subtraction wrapped to ~4.29e9
  and the window was always past: `BT: pairing passkey 014864` at `10:32:40.553`, digits on the panel
  at `.711`, `BT: pairing window expired` at `.758`, dashboard back at `.760`. Both comparisons are
  signed now. The identical wrap sat in `btOtaClocks()`, where a write landing in the hairline
  between `millis()` and the read would report ~49 days of silence and kill a running install as
  `stalled`.
- **The unit's MAC rides in the one answer the pairing ladder always reads** (`d952d1da`,
  `src/bt_rpc.cpp` + app): the snapshot reply carries `"mac":"94:B5:55:F8:B8:58"` taken from
  `ESP.getEfuseMac()`, and the app keys the vehicle on that rather than on the address seen over the
  air — the two differ by design (`…58` identity, `…5A` on air), and a card built on the on-air
  address cannot be redialled once the radio rotates. If the field would not fit the reply the unit
  says so (`RPC: snapshot+mac did not fit - answering without it`) instead of truncating JSON.
- **A clamped RPC answer is refused, not sent** (`fecd23ca`): `btCatf` clamps at the end of the shared
  buffer, so the tail of an oversized reply is a sentence cut in half, not JSON. `bt_rpc.cpp` detects
  that and answers `too_large` while logging `RPC: body clamped at N B (seq N) - not JSON any more`;
  `bt.cpp` logs what every answer cost (`BT: RESP seq 1: 382 B over 1 frame(s), payload cap 498 B`).

End to end on the device that was failing — a Samsung SM-T590 paired through **SEARCH FOR
DASHBOARD++**, which found `DPP-B594` at −69 dBm (the same route is used on the Xiaomi phone, because
MIUI's own Bluetooth list does not list LE-only devices at all): `BT: phone connected` `10:44:35.000`
→ `the peer asked for a secured link` `.070` → `pairing passkey 887776` `.307` → digits on the panel
`.460` → **they stayed 13.8 s** while the PIN was typed on the tablet → `BT: auth ok (reason 0, key
type 0, auth req 0x0d)` `10:44:50.268` → `BT: after auth, 4 bonded device(s)` → `request 1, 23 B →
RESP 382 B`, `request 2, 52 B → RESP 38 B`. That hold is the whole difference: at 2.0.1 the digits sat
on the panel for 47 ms and the attempt closed as `auth FAILED (reason 85)`.

**Release assets** (rule 27): `firmware.bin` (**1,595,248 B**, image tag `DPPVER=2.0.2` at `0x24488`,
RAM 73,396 B / 22.4 %) and `app-debug.apk` (**11,650,128 B**, `versionCode 61`, `versionName 2.0.2`,
built by `gradlew.bat assembleDebug`). **No `.sig` asset** — no device can verify one. App unit tests
green: **436 tests, 0 failures, 0 errors** over 43 suites.

### V2.0.1 — a firmware push takes 76 s, not 145 s (firmware `src/` + app; firmware **2.0.0 → 2.0.1**, app **2.0.0/57 → 2.0.1/58**)

One number moved: the bench install of this build's image (**1,594,112 B**, pushed as
`dpp-a53.bin` = 1,593,664 B payload) went from **2:23–2:26** at 2.0.0 to **75.4 s / 76.8 s /
79.0 s** — three clean runs, no stall, no retry, the app reporting 100 % and the unit booting
into the other slot. One phone-side change carries that gain; the rest of the release is heap,
reliability and measurement discipline.

- **The phone asks for the fast connection interval while the image is flowing** (`a7e9f6bb`,
  `ble/OtaController.kt`): `requestConnectionPriority(CONNECTION_PRIORITY_HIGH)` for the duration
  of the chunk phase, released when it ends. Matched runs on the same build: **132.8 s → 76.5 s**
  mean, ~1.7×. The air round trip was the wall, not the unit.
- **Install meters, on both ends.** The firmware card now prints elapsed seconds, KB/s and the
  unit's write count (`33899a8d`), so an install change is judged on the card rather than on a
  stopwatch. On the unit, `OTA: open+erase …` fires when the slot opens, `OTA: flash N writes mean
  … max … total …; open+erase …; longest … between arrivals` when it closes (`26eb1d64`), and the
  handoff ring reports into the `perf` reply as `ring_high` / `ring_gap_ms` (`be25b86a`) so a soak
  run leaves its numbers behind without an install failing.
- **Heap given back on the unit**: the handoff ring is trimmed from 15 slots to 8 with the ACK
  window trimmed to match, printed at `begin` (`0f443c0a`), `config.set` reads its JSON body in
  place instead of copying it, and the display assets are handed back for the install window
  (`7154fccb`) — heap gate phases 0–2 (`be25b86a`, `34cfc6d7`, `c39958ed`, `483ee032`). Static
  RAM for the build falls with it: **79,436 B (24.2 %) at 2.0.0 → 73,380 B (22.4 %)**, 6 KB back
  where the install window needs it.
- **A stalled install resumes where the unit really is** (`d4ed258d`): the app reseats on the
  offset the unit last confirmed on flash, which is what makes a re-stated `ota.begin` the resume
  handshake the manual claims it is. `2b488b3b` stops the install-status query from growing its
  own repeating timer, and `209878cd` restyles the Performance Monitor into cards and bars.
- **Two speedups measured and thrown away.** Phone-side write pipelining (several ATT writes
  outstanding at once) gave **140.6 s** on one run and 0-byte sessions on another — reverted
  (`850c9ae2` → `f7274ad3`). A unit-side 4 KB byte FIFO with batched flash writes halved the
  `esp_ota_write` count (3,214 → 1,781) and the flash total (9.99 → 9.33 s) and changed the wall
  clock not at all (**76.2 / 78.7 s**, inside the baseline spread), while running the FIFO at 81 %
  of depth with a 26.7 ms worst-case cache-off window — reverted (`17f95096` → `5d890308`).
- **Why this is not below 60 s yet**: at MTU 517 the chunk is 496 B and the measured air rate is
  **42–44 writes/s ≈ 20–21 KB/s**, so 60 s carries 1.23 MB — less than a 1.59 MB image. The flash
  side is at its floor: `esp_ota_write` costs ~5.9 µs per byte (page programming) with only ~230 µs
  of per-call overhead, and `esp_ota_begin` erases 390 sectors (**5.94–5.99 s**) before a byte
  moves. The remaining candidates are air-side, or taking that erase off the critical path
  (arm the slot when the file is picked) — both are protocol/phone work, not this release.
- **Release assets** (rule 27): `firmware.bin` (**1,594,112 B**, image marker `DPPVER=2.0.1`
  present at `0x24240`; build footprint **1,571,891 B of the 1,900,544 B app slot (82.7 %)**, RAM
  **73,380 B of 327,680 B (22.4 %)**; the build gate stays 1.80 MB) and `app-debug.apk`
  (**11,650,128 B**, `versionCode 58`, `versionName 2.0.1`, built by `gradlew.bat assembleDebug`). **No `.sig` asset** — no device can verify one. Unit tests green:
  **436 tests, 0 failures**; `python scripts/gen_config_schema.py --check` green (the bundled
  schema carried `firmware: 1.5.1` while the firmware said 2.0.0 — regenerated, now 2.0.1). Bench
  unit flashed over USB (COM7, layout repaired by `scripts/fix_upload_layout.py`, otadata at
  `0x1D000`, no write at `0xE000`) and driven through installs on the bench.

Not in this release, deliberately: no signing anywhere (rule 3), no HTTP updater, no cloud pull on
the unit, no `ota.arm`-style erase-ahead, no NVS layout change (`CFG_VER` unchanged — a 2.0.0
backup restores into a 2.0.1 unit), and no change to the frame types or method names in
`src/bt_proto.h` / `BleProtocol.kt`.

### V2.0.0 — the unit has exactly one door: a phone, over Bluetooth (firmware `src/` + app; firmware **1.5.1 → 2.0.0**, app **1.6.0/49 → 2.0.0/50**)

A major number because the product changed shape, not because a feature was added. A unit cut
from this tree has **no Wi-Fi stack at all** — no SoftAP, no IP, no Web Portal, no HTTP API, no
`POST /api/ota`, no weather it fetched by itself — and it can only be updated by **a phone
pushing the image over Bluetooth LE**. A unit running 1.5.1 or older has all of the Wi-Fi
door and no Bluetooth. The two are different products, and this manual now says so up front
(*How to read this manual*). Everything between this entry and **V1.5.1** below is what ships
in it; the six entries underneath carry the details as they were written, now headed *Shipped in
V2.0.0*.

What a 2.0.0 unit is, in one pass:

- **One transport.** GATT service `d9a1f000-…` (`src/bt.cpp`, `src/bt_proto.h`, `src/bt_rpc.cpp`):
  RPC request/response on one characteristic, telemetry pushed at 1 Hz, a pairing passkey shown
  on the panel. `src/web.cpp`, `src/webui.html` and `scripts/gzip_webui.py` are deleted (2026-11-02)
  and no build flag compiles any of them back.
- **One update path, and it is the phone's.** `ota.begin` → `begin_ok` with the MTU-capped chunk
  size → raw `offset(4, LE) + payload` writes on the OTA characteristic → `ack` on the RPC plane
  every **4 KiB** (one flash sector: an ACK is a claim about flash, so the unit never ACKs further
  ahead than it has drained) → `ota.end`, which **drains the 16-frame handoff ring before it counts
  a byte**, then CRC-32 + `esp_ota_end()` verify, flip to the spare slot, tagged reboot
  (`lastRebootTag='ota'`). The card that drives it is `ui/screens/FirmwareOtaControl.kt`; the unit's
  side is `src/bt_ota.cpp`. Spelled out under *Firmware over the link*.
- **No signing, and no version gate on the unit** (`AGENTS.md` rule 3). CRC-32 is the only
  integrity check on the wire. A unit will take an older image, or the identical one, without
  arguing — the app is what refuses to send a file whose `DPPVER=` tag matches the running version
  unless the operator presses twice, because the unit itself cannot say no.
- **An install parks the dashboard.** `otaQuietActive` holds `loop()` and the sensor task at their
  loop tops for the whole session, frees the panel's flash-resident sprite and 120 px font, and
  the update screen ticks at ~120 ms; the RPC plane answers **only `ping` and `ota.*`
  (`ota_in_progress` for everything else)**, hold-to-restart is refused while flash is being
  written, and a refused install puts all of it back. 120 s of silence on either end abandons the
  install and the old image stays.
- **Numbers from the bench, this build** (COM7, tablet `192.168.1.119:5555`, MTU 517, chunk 496 B,
  1,590,912 B image): install **2:23 and 2:26** wall clock — the plan's gate was 1.6 MB in ≤ 5 min,
  met; handoff ring high-water **2 of 15** slots, longest drain gap **56 ms**; CRC-32 plus
  `esp_ota_end()` verify **441 ms**; failure drill (app force-stopped mid-transfer) reports
  `stalled` at 120 s, releases the slot, draws the failure frame and restores the dashboard 15 s
  later. Build as shipped: flash **1,569,615 B** (82.6 % of the 1,900,544 B app slot — the gate is
  1.80 MB, and an image has to fit the slot for this path to accept it), RAM **79,436 B** (24.2 %),
  image marker `DPPVER=2.0.0` present in the `.bin`. Bench unit flashed over USB and verified
  booting as `FW 2.0.0, image marker DPPVER=2.0.0` at ~62 fps, `heap≈40.6 KB`, sprite up.
- **Release assets** (rule 27): `firmware.bin` (1,591,952 B) and `app-debug.apk` (11,633,740 B,
  `versionCode 50`, `versionName 2.0.0`, built by `gradlew.bat assembleDebug`). **No `.sig`
  asset** — no device can verify one. Unit tests green (`gradlew.bat testDebugUnitTest`).

Not in this release, deliberately: no signature verification anywhere, no HTTP updater, no cloud
pull on the unit, no Web Portal, no re-pairing of existing units' GATT revision, and no NVS layout
change (`CFG_VER` unchanged — a 1.5.1 backup restores into a 2.0.0 unit, and its Wi-Fi keys are
simply never read again).

### Shipped in V2.0.0 — a phone can put firmware on a unit over Bluetooth, end to end (firmware `src/` + app, `versionCode` 44 → 49)

**No version stamp while this was landing** (`AGENTS.md` rule 3): `FW_VERSION` stayed **1.5.1**
until the batch was approved, and the bump to **2.0.0** is the entry above. The bench unit was
running a 1.5.1 image it had installed over BLE.

**The unit side** (`c4435951` → `0d1f46f6`, `src/bt_ota.cpp` + the routing in `src/bt.cpp` + the
methods in `src/bt_rpc.cpp`): the OTA characteristic stopped being a socket with nobody behind it.
An install is `ota.begin {size, crc32}` → `begin_ok` (offset + the chunk the link can carry) → raw
`offset + payload` writes copied into a 16-slot ring on the Bluedroid callback task and flashed from
`BtTask` — the callback task must never wait on flash, or the whole GATT stack including the link
stalls with it — `ack` every 4 KiB, `ota.status` to ask where it stands, `ota.end` to close (after
draining the ring). The
CRC-32 loop is written out in `bt_ota.cpp` rather than borrowed from ROM, because `esp_crc32_le()`'s
seeding convention is not documented in this core and a mismatch would show up as every install
dying in the last metre. Bytes go to the **inactive** app slot; `esp_ota_end()` verifies the image
(magic, checksum, its own SHA) and the CRC matches what the phone declared **before** `otadata`
flips, so an aborted, stalled or truncated install leaves the unit booting what it booted before.
Windows: **120 s** of silence (`stalled`), **15 min** ceiling, **4 KiB ≤ size ≤ the slot**. Mid-install
the RPC plane answers only `ping` and `ota.*` — everything else is `ota_in_progress` — the display
task takes the panel, and `otaMemReleaseRequested` stops the display task from building the speed
sprite for the window. It suppresses the **build**; it does not free what is already allocated, and
the bench install never moved the heap off ≈53 KB (`otaReq=1 memAct=0` in the heartbeat line). What did *not* come back from the Wi-Fi design: the producers keep running (the 1 Hz telemetry
push, the sensor tasks) — the bench install ran with them live, so the flow control is the phone's
per-write wait, not a parked dashboard. On success the panel holds UPDATE COMPLETE / REBOOTING for **3 s** — long
enough for the `done` event to leave over BLE and for a driver to read the screen — then tags the
reboot (`lastRebootTag='ota'`) and restarts. **No signature and no version gate here**, by rule 3:
the unit checks that the image is an image, fits, and matches the declared CRC; the version judgement
belongs to the client that can show both versions.

**The phone side** (`c4435951`, `e77133b2`, `e925775a`, `fa6c8f52`; `versionCode` 44 → 49):
`ble/OtaCore.kt` is the transfer state machine with no Android in it (chunking, ACK tracking, resume,
the error reasons the unit can answer with, the resume window), `ble/OtaController.kt` drives it on a
live link, and `ui/screens/FirmwareOtaControl.kt` is the card in the unit's settings: pick a file with
the Storage Access Framework, see its real name (`pickedName()` reads `DISPLAY_NAME` through every
provider that will give it — a `file://` URI is not one of them), its size, its CRC-32 and the
`DPPVER=x.y.z` marker lifted out of the bytes; a second press `CONFIRM FLASH` before sending what the
unit is already running; progress in bytes, per-cent, KB/s and the last ACKed offset. The card says
what the unit is for: "written to the unit's spare flash slot, verified, and only then does the unit
flip to it and restart".

**Surviving the reboot, which is where an install actually fails.** The unit restarts into the new
slot, so the link dies on purpose, and the phone has to come back by itself. `ConnectionViewModel`
no longer swallows the ladder's own retry: the guard used to be *a dial is still in flight*, which ate
the retry reported by the very dial that failed — on the bench the app dialed once, dropped its own
retry, and stayed silent for four minutes while the unit advertised happily. The guard is now *a link
that is actually progressing* (`Ready` / `Connecting` / `Pairing`), which is what the guard was for;
`adoptLiveLink` turns a link that came up on its own (Android reconnecting a bond after the reboot)
into a session without dialing a second time, and the ladder's backoff is `ReconnectLadder.BACKOFF_MS`
= 2 s → 5 s → 15 s. `BleLink.discover()` retries with a settling pause instead of throwing when
`discoverServices()` returns false — measured on the bench, it comes back false ~150 ms after a
status-0 connection on a link that came up through the stack's auto-connect path, and the app was
dropping the link it had just won back. `connect()` adds one patient retry with
`autoConnect = true` after a direct connect answers GATT_ERROR (133), which is what a unit that has
just restarted looks like. On the unit, the post-install hold is 3 s so the `done` event actually
leaves before the restart. A duplicate `begin_ok` can no longer rewind a running transfer: once bytes
have gone, `adoptBeginOkOffset` refuses a smaller offset — that race cost an install at 10%
(162,192 of 1,590,912 B) before it was fixed.

**Measured on the bench (2026-11-02, tablet over adb at `192.168.1.119:5555`, unit on COM7):** the
app pushed a 1.52 MB image and the card read `installed — the unit is restarting · 100% · 1.52 MB of
1.52 MB · 12.6 KB/s`; BluetoothMap's own log shows `DISCONNECTED … reason=8` at 18:09:01.574 and
`CONNECTED` at 18:09:05.962 — **4.4 s, no user action** — and the version row then read unit FW
`1.5.1` with the app image `DPPVER 1.5.1`. A second, unsolicited reset — the serial port vanishing
and reopening at 18:12:00.024 — had the link back up at 18:12:10.776, **≈10.8 s** after the unit came
back, again with no one touching the phone. The unit's boot banner carries
`lastRebootTag='ota'`, `FW 1.5.1, image marker DPPVER=1.5.1` — the proof that it booted the slot the
phone wrote. `./gradlew.bat testDebugUnitTest` is 421 tests; `pio run` is green
at `RAM 22.3%` (73,196 B) / `Flash 82.5%` (1,568,695 B of the 1,900,544 B slot), inside the 1.80 MB
install gate.

**What is still not proven on hardware:** a **resume** on a live link — a mid-transfer drop, then
`RESUME` continuing from the unit's offset. The unit really did close an install at 60 s silence and
the frames, the resume paths and the window are unit-tested on both ends, but no one has pressed
`RESUME` against a real unit yet. Also unproven: installing twice in a row (slot flip back), and
`ota.abort` mid-transfer. The app still cannot obtain a `.bin` by itself — no GitHub client, no
release list, no SHA-256 — so the file has to reach the phone some other way.

### Shipped in V2.0.0 — the unit keeps one door open and closes all the others (firmware, `src/` + `scripts/`)

**No version stamp while this was landing.** `FW_VERSION` in `src/config.cpp` was still **1.5.1**:
these
firmware commits were unreleased work-in-progress, and the bump happens when a
batch is approved for release (`AGENTS.md` rule 3), not before — it landed as **2.0.0** (entry
above). Everything below is
true of a build cut from `main` today, and a board running a released image (≤ 1.5.1)
still behaves the Wi-Fi way until it is reflashed.

**The BLE link is the transport now** (`cef3c998`, `34a508c7`, `e1a13cae`).
`src/bt.cpp` runs a GATT server — service `d9a1f000-6c1e-4b8a-9f2d-3e7c1a5b9d40`
with telemetry (notify), RPC (write + notify + CCCD) and OTA (write-nr)
characteristics, each gated on `ESP_GATT_PERM_WRITE_ENC_MITM` /
`ReadEnc` — advertising as `DPP-####` from the last two MAC bytes with the service
UUID in the advertisement so a client can filter without a name match. Pairing is
LE Secure Connections with a 6-digit passkey drawn full-screen on the panel
(`btPairingActive()` / `btPairingPasskey()`), bonds survive a reflash of the same
unit, and `factory.reset` clears them (`btClearBonds()`) because an old bond would
lock the new owner out for good. Messages are 8-byte-framed (`src/bt_proto.h`:
version, type, FIRST/LAST, seq, length) and reassembled per `seq`, with one open
message per direction and an 8 KiB ceiling; MTU is negotiated to 517, so a fragment
carries 506 payload bytes. Over that framing sit: the 1 Hz `BT_F_TELEM` snapshot,
the 24 RPC methods that replaced every REST endpoint (`snapshot live sensors fuel
ambient noise perf health boot odo.get odo.set trip.reset config.get config.set
config.reset factory.reset reboot sleep cal.ambient bench.run log.get
weather.set time.set ping`), `BT_F_CHUNK` carrying the streamed `config.get`, and
the `time.set` / `weather.set` ingest — the unit has no radio of its own, so the phone
supplies the clock once per link-up and the weather widget on demand.
`BT_F_OTA` and the OTA characteristic are on the profile, and so is their state machine:
`src/bt_ota.cpp` answers `ota.begin` / `ota.end` / `ota.status` / `ota.abort`, takes the raw
chunk writes off the OTA characteristic, and the panel shows the install the phone is pushing
(*Firmware over the link* above).

**Verified with a PC central, not by eye** (`d2406a10`, `928a7995`):
`scripts/ble_bench_central.py` (WinRT) drives pairing (passkey read off the unit's
own log), 1 Hz telemetry, every RPC method, and a `config.get` → `config.set` →
restore round-trip with the client's key set compared against the unit's — 24/24
checks green on unit `DPP-B594`. It holds DTR/RTS low while mirroring the serial
log, because the default pulse hits the auto-reset circuit and rebooted the unit
mid-run (that was the "the ESP keeps rebooting" mystery, not a firmware fault).
The defects that verification found and fixed are tabulated in
*The BLE Link* chapter.

**The Wi-Fi stack and the Web Portal are deleted** (`7104bf96`). Out went
`src/web.cpp`, `src/webui.html`, the generated `src/webui_html_gz.h`,
`scripts/gzip_webui.py` and the WebUI-only build/verify scripts, with no
`build_src_filter` left to mention and no flag that compiles any of it back. A unit
flashed from this tree has no SoftAP, no `192.168.4.1`, no HTTP API, no page on the
panel and no weather it fetched by itself. Deleted with them: the station
credentials (`WIFI_SSID`, `WIFI_PASSWORD`), the hotspot passphrase (`AP_PASSWORD`),
the join window (`WIFI_ATTEMPT_SECONDS`), the SNTP pair (`NTP_ENABLED`,
`NTP_SERVER`) and the unit's own forecast settings (`WEATHER_CITY`, `WEATHER_LAT`,
`WEATHER_LON`, `WEATHER_REFRESH_MIN`, `WEATHER_LOCALE`). `CFG_TABLE` is **179 rows**,
down from 198 — 19 keys went, five of them `CK_SECRET`, and no row was replaced by a
Bluetooth equivalent; the `CK_SECRET` kind survives in the struct with no row using it,
so a config export carries no credential of any kind. The backup JSON template lost
those keys too, and `CFG_VER` was
deliberately **not** bumped — bumping it would have wiped every other setting on
units that already exist. A restore into an unknown key ignores it, so an old
`dashboard_backup.json` still loads.

**The icon slot was renamed, not removed.** The Wi-Fi status icon became the
**Bluetooth** icon: `SHOW_ELEMENT_WIFI` → `SHOW_ELEMENT_BLE` (`SH_WIFI` → `SH_BLE`),
`OFFSET_WIFI_ICON_X/Y` → `OFFSET_BLE_ICON_X/Y` (`O_WIFI_X`/`O_WIFI_Y` →
`O_BLE_X`/`O_BLE_Y`), so an existing unit keeps the icon exactly where its owner put
it. `cfgCarryRenamedKeys()` (`src/config.cpp`) copies the old values across once at
boot, and only when the new key is absent (`getType()` answering `PT_INVALID`) while
the old one is present — so it never overwrites real values and never runs twice.

**The generators no longer read the deleted page.** The labels, groups, cards,
hints and icon paths that used to be scraped out of `src/webui.html` moved to
`scripts/config_schema_presentation.json`, which `scripts/gen_config_schema.py` and
`scripts/icons_to_drawables.py` both read. `android/app/src/main/assets/config_schema.json`
and the five `res/drawable/ic_grp_*.xml` badges were regenerated from it (asset now
carries `rows: 179`, `groups: 5`, an empty `hidden` list — the 14 dead V2 keys it
used to hide were deleted rather than hidden). Also cleaned up while in there:
`TripRecorder.onNetworkLost()` (dead since the HTTP transport went),
`scripts/scan_lan.ps1` (subnet sweep for a network the product no longer joins),
and `scripts/ota_sign.py`, which keeps `keygen` / `sign` / `verify` but lost its
public-key-header emitter (`pubkey`, and `include/ota_pubkey.h` with it) — nothing on a
device verifies its output (rule 3: no signing anywhere) and a release must not ship a
`.sig` asset (rule 27), so the script now says so in its own output. Deleting the dead
keys also broke one app test, and it is fixed with this entry:
`ConfigSchemaTest.noHiddenKeyReachesAGroup` asserted the asset's `hidden` list was
non-empty as a guard that the fixture meant something; with the keys deleted the list is
correctly empty, so the assertion is gone and the real invariant (no hidden key is ever
rendered) stays as the guard for the next retirement.

**Size and tooling at this point** — `pio run` green, 0 warnings:
`RAM 21.6 %` (70,844 B of 327,680 B), `Flash 81.2 %` (1,543,971 B of the 1,900,544 B
OTA slot), `firmware.bin` **1,565,776 B** (the ≤ 1.80 MB gate of the BLE-only plan,
~235 KB of slot headroom), and the image tag survives the link:
`[image tag] firmware.bin declares itself 1.5.1 (marker at 0x1fda8)`.
`scripts/size_report.py` writes the per-symbol delta to
`Implementation plans/size-7104bf96.txt`. The app half: `gradlew testDebugUnitTest
assembleDebug` green, **395** plain-JVM tests, debug APK **11,585,328 B**.
The one gate this tree misses is the plan's heap floor (phase 0b asked for ≥ 50 KB
free; the BLE build idles around 40 KB and dipped to 33.8 KB during a `config.get`
stream) — accepted knowingly, because the fix that buys heap back is a smaller
reassembly ceiling and the plan's own contingency order applies.

### Shipped in V2.0.0 — the app finally looks like the unit it drives (Android app, `versionCode` 42 → 43, `versionName` 1.6.0)

**No firmware line moved**: this is composition inside `android/`, and the ESP
behaves exactly as before it. Plan: *Implementation plans/APP-WEBUI-RESTYLE-2026-11-02.md*
(local-only), four commits — `eb3e003e` scaffold, `15847d52` dashboard settings,
`203f6960` the rest of the pages, `90c4d1ed` version.

The verdict that started it was "the interface is garbage", with the unit's own
settings page as the target, and four named defects found in photographs of the app
on the SM-T590 (1920×1200):

- **No content column.** Every page spanned the full 1920 px, so a 13 sp label sat at
  the far left of a 1900 px line with its switch 1800 px away. New
  `ui/components/HudPage.kt`: `Width = 920.dp`, `Modifier.hudContentColumn()`,
  `HudPageFrame(...)` — the same cap the unit's page used (`max-width: 920px`,
  centred), applied to Vehicles, Trips, Live, Dashboard settings and App settings.
- **No page header.** `HudPageHeader(title, pill, subtitle, trailing)` centres a
  gradient heading over an `.ip-banner`-shaped pill, replacing a left-aligned title
  with `unit V1.5.1 · schema V1.5.1` crammed beside it.
- **Accordion rows were wrong.** 11 sp uppercase, a bare 18 dp icon with no badge,
  4 dp corners, and `"▾"` / `"▸"` as *text* — which Android 9 drew as tofu (`�-`).
  Now: 32 dp cyan icon badges (from the generated `ic_grp_*` vectors), 14 sp/700
  normal-case titles, 12 dp corners, card shadow, and a real circular chevron that
  rotates 90° (`HudIcons.kt`).
- **The settings action bar was off screen** — a functional bug, not a style note.
  `LazyColumn(fillMaxSize)` above `BottomBar` in a `Column` consumed the whole
  height, so `SAVE` / `RESTART` / `BACKUP` / `RESTORE` / `FACTORY RESET` were
  unreachable on the tablet. `15847d52` rebuilt `DashboardSettingsScreen.kt` around
  the scaffold so the bar is sticky and the list scrolls inside the column.

The palette was already the unit's (colours, type tokens, radii, `hudCard`,
`hudGlass`, `HudButton`) — what changed is layout, spacing, header treatment and the
glyphs. Verified on the tablet (`192.168.1.119:5555`) with screenshots of every
page, plus the JVM suite: **395 tests green**, `assembleDebug` producing
`app-debug.apk` at 11,585,328 B.

### Shipped in V2.0.0 — the image keeps its version tag, and the manual says which firmware it describes (firmware + docs)

**The `DPPVER=` marker survives the build again.** `kImageVersionTag` is a `static` array whose only reader lived in `web.cpp`; once that file left the build nothing referenced the literal, so the linker's `--gc-sections` removed it from every image — the build said so (`[image tag] WARNING: no DPPVER= marker in firmware.bin`) and every consumer that identifies a `.bin` by reading the file was reading nothing. `setup()` now prints it once at boot, which is a reference that cannot be optimised away. Verified after the change: the build prints `[image tag] firmware.bin declares itself 1.5.1 (marker at 0x202e4)` and the bytes `DPPVER=1.5.1` are present in `.pio/build/esp32dev/firmware.bin`. The panel that shows the pairing number (the entry below, "the pairing number is on the panel") is the other half of making a unit legible without a cable.

**The manual now says which firmware it is talking about** — see *How to read this manual*: the Wi-Fi / REST chapter is qualified as Wi-Fi firmwares ≤ 1.4.x, the file map marks `web.cpp` as not compiled (which also means the current build fetches no weather — that task lives in `web.cpp`), Demo Mode gained the app path, the NVS-slot readout names the app's card (and its real BLE method, `perf`, not
`perf.stream`), and the `image_tag` claim about the OTA check endpoint is qualified — as is
the older changelog line that said the Android app checks a downloaded `.bin` for the
`DPPVER=` marker: no app source has ever read that string. `AGENTS.md` rule 5 was wrong in the other direction: it described the app's update card as a push path that downloads a release and verifies it; **the app has no updater at all** (no GitHub client, no download, no checksum in the current sources) — fixed to say the app is not an update path. The app's own manual (`android/README.md`) is missing from the tree, was never tracked by git, and has no copy in the Recycle Bin snapshot of the project — an open question for the maintainer, not reconstructed here.

### Shipped in V2.0.0 — the Android app has one way to a unit: Bluetooth (Android app, `versionCode` 39 → 42)

**No firmware line moved by those four commits.** `src/` was untouched by them, `FW_VERSION`
is unchanged, and the ESP's HTTP API, Web Portal, SoftAP and mDNS behaved exactly as before —
a browser on the unit's Wi-Fi address still got the settings page. What changed is that the
**phone** no longer has that second way in. One firmware change lands after them in the same
unreleased window — the pairing panel, because pairing was the one flow in this story nobody
could finish from the driver's seat (see the firmware entries below). Plan:
`Implementation plans/ONE-CONNECTION-STORY-2026-11-01.md` (local-only), with P1→P6 in one
commit each (`1a10c71` identity, `6a15b33` transport and pairing, `7c34220` settings,
`352429b` deletions).

- **The transport is GATT and nothing else.** Gone: `api/EspApi.kt` (the HTTP client, its
cookie jar and its `JVM_OPEN_PORTS` gate), `discovery/` (NSD browse, subnet sweep, LAN
probe and verifier), the `MANUAL ENTRY` dialog and the `NoWifi` / `ManualEntryNeeded` /
`ConnectionLost` screens, the `WebView` slot and the BLE bench panel, the one-lane
request arbitration that `TripLogService` had to carry when two pages shared a socket, and
OkHttp itself — the debug APK drops from 11.99 MB to 11.57 MB. `AndroidManifest.xml`
drops `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` and `ACCESS_NETWORK_STATE` (kept:
the BLE block with `neverForLocation`, and `ACCESS_FINE_LOCATION` capped at
`maxSdkVersion="30"` for the Android 11 scan rule); `INTERNET` stays for the trip map's
OSM tiles.
- **Pairing is on the vehicle page and nowhere else.** `ConnectionCore` (pure, JVM-tested)
owns the ladder: dial the stored BLE address, or scan filtered by our service UUID and
claim what appears; a unit reporting a MAC another card owns is refused, not silently
adopted; a link that drops retries at 2 s / 5 s / 15 s and then says why under that card.
LE Secure Connections needs a random six-digit passkey entered on the phone (Android's
pairing dialog does the asking; the app draws no key pad), and the **unit now shows that
code on its own LCD** while the window is open — six digits in the big 7-segment font, what
to do with them, and the name it advertises — so a pairing no longer needs a USB cable and a
serial terminal. (Until that panel landed the number existed only in the serial log, with
`btPairingPasskey()` sitting there for an overlay nobody had drawn; the panel and the two
fixes around it are the firmware entries below.)
Everywhere else the covers offer `OPEN VEHICLE PAGE` and nothing else, and App Settings
cannot run a connection. A card stores `bleAddress` **as Android reported it** plus the
`mac` the unit reports on `perf.mac`; the address is never derived from the MAC, because
the ESP32's Bluetooth address is not its base MAC and inventing one can point at somebody
else's device. The old `ips` list is gone (records written earlier still decode, and the
list is dropped on the next write).
- **Firmware, landing after those commits (the first `src/` change of this plan): the
  pairing number is on the panel.** The unit is the side that displays the passkey
  (`ESP_IO_CAP_OUT` in `src/bt.cpp` — "we display, the phone types"), but the number was
  only ever written to the serial log (`BT: pairing passkey 428561 - type it on the phone`),
  so pairing a dashboard that is already wired into a car needed a USB cable and a PC: a
  bench feature dressed up as an in-car one. While `btPairingActive()` is true the display
  loop hands the glass to `showPairingScreen()` (`src/gfx.cpp`): the six digits in the
  7-segment font — measured, and falling back to the 28 px face rather than running off the
  edge — what to do with them, and the name this unit advertises. That name comes from
  `btAdvertisedName()`, which reads the string `btInit()` built from the eFuse MAC and gave
  to `BLEDevice::init()` — the string that went on the radio, not a second copy that can
  drift. The panel is drawn
  by the display loop and never from the BLE security callback (the panel belongs to the
  display task), it repaints when the stack issues a new code, and it steps out of the way
  with a full redraw when the pairing lands or the window closes — the stack's own 30 s
  entry window, and the 60 s backstop the telemetry pump already kept. The code is
  deliberately not readable over the air: no RPC returns it, and handing the number to the
  side that is supposed to be typing it over an unencrypted link would empty the pairing of
  meaning. `btPairingPasskey()` is now consumed by something.
- **Settings is the unit's page, drawn natively.** The `WEB` slot's WebView and the
six-pill group strip are replaced by the accordion: the same five groups, in the page's
own titles, under the page's own badge icons (`scripts/icons_to_drawables.py` converts
the WebUI's `iconSVG` paths to `VectorDrawable`s), with the same word-prefix search that
opens the groups it finds and hides the ones it does not, and the same write model
(600 ms debounce → `config.set` applies live and to flash, `nvsErrors` marks the row *in
RAM only*, `SAVE` flushes what is still waiting and counts rows written separately from
rows that never arrived). Row data comes from `assets/config_schema.json`, generated by
`scripts/gen_config_schema.py` from `CFG_TABLE` and the WebUI's labels; `--check` re-derives
it and reports drift, and since nothing in Gradle calls the generator that check is run by
hand. The old `ConfigEditor` hand-maintained
tree, the REST backup screen and the hand-drawn `PerfScreen` are deleted.
- **What this deliberately loses, stated where it is met:** firmware older than the BLE
server (1.4.x and older) cannot be reached from the app at all — the vehicle card says so
and points at the wired flash / Web Portal path; at that point there was no firmware update over
Bluetooth (`ota.begin` / `ota.abort` answered `not_implemented` in `src/bt_rpc.cpp`) and the
firmware card said so — superseded later in this same unreleased batch, see the install entry at the
top of this changelog; weather is still fetched by the unit itself, because the
app has no Open-Meteo client and pushing a forecast over the RPC is a feature of its own; and
`FORGET THIS UNIT` clears the app's binding but Android's bond stays, so the dialog says
so and offers the system Bluetooth settings.
- **Trip files are unaffected on disk.** The `#vehicle=id|mac|name` tag keeps its format,
with the recorder's key now `UnitIdentity.key(mac, bleAddress)` — `mac:XX:…` when the unit
reported one, `ble:XX:…` when only the pairing is known, `unknown` when neither — replacing
the device IP that used to be the key, because a Bluetooth address names *this phone's*
pairing with a radio and not the unit. Drives recorded over Wi-Fi still list, filter and
export; their tags carry the IP that was written at the time, and nothing rewrites them.
- **How this is enforced without a Compose test harness:** `ConnectActionsOnOnePageTest`
allowlists `VehicleScreen.kt` as the only caller of a connection action, and fails if a
cover carries connect vocabulary or an address in either transport's spelling; and
`SettingsTabReplacesTheWebPageTest` walks the whole `app/src/main` tree and fails if any
Kotlin file names `EspApi`, `HttpURLConnection`, `OkHttpClient`/`okhttp3`, `WebView`/
`android.webkit`, `Nsd`/`NsdManager`, `SubnetScanner`, `DeviceVerifier`, `BleScreen`,
`GroupStrip`, `ToolsPage`, `WifiManager`, `ConnectivityManager`, `MulticastLock` or
`V1Routes`, or if `api/EspApi.kt`, `api/EspApiLane.kt`, `discovery/` or
`ui/screens/BleScreen.kt` exist, or if OkHttp is back in `build.gradle.kts`. URLs are
checked in raw text (stripping comments eats the half of a URL that would be the
evidence) and are allowed in exactly two files, named: `trips/GpxWriter.kt` (the XML
namespace it writes into a GPX root element) and `ui/map/RouteMap.kt` (the contact URL in
the user agent sent with OSM tile requests). `AppXmlWiringTest` holds the manifest half:
the BLE permission block in, the Wi-Fi and network-state block out.
- **Not yet walked on hardware in this pass:** the six acceptance steps that need a phone
and a unit — scan → passkey → `Ready`, a cold app reconnecting without a scan, 1 Hz on
LIVE, a trip tagged to the card, and the accordion end to end (search, group open,
edit → toast → `SAVE` → reload, `RESTART`, `BACKUP`/`RESTORE`) — are listed at the end of
the plan. What was verified here is the build and the 395 plain-JVM tests.

---

### Shipped in V2.0.0 — the unit can no longer update itself, and the version label is gone (firmware + Web UI + Android app)

- **Issue #72 fixed: `VERSION_OVERRIDE` is a label, nothing more.** Every version
  decision now reads `FW_VERSION` through `buildVersion()` (renamed from
  `effectiveVersion()`): the cloud pull's "already up-to-date" test, the LAN
  install's same-version and downgrade gates, and the `current_version` field of
  `GET /api/ota/check`. Before this, a stale label steered all of them: the bench
  unit labelled itself `1.4.6` while running 1.5.x, so an installed release looked
  like an upgrade (a pull that would re-install the same image indefinitely) and a
  genuinely newer image could be judged a downgrade. `/api/ota/check` keeps
  reporting `version_override` when one is set, and `build_version` alongside it.
- **`allow_older=1` existed for two commits and is gone** (2026-10-31): the unit now
  accepts an image claiming an **older** version with no permission flag at all. The
  flag and the update card's *Install an Older Version* checkbox were never in a
  released build, so nothing written against them breaks. Rationale: the client — the
  phone app, or the Web UI's confirm dialog — is the place that can show "this is
  older than what is running" and make a person agree to it; a checkbox on the unit's
  own page asks the wrong party. `force=1` still guards the one case that is never
  useful by accident: reflashing the exact build already running, which answers
  `same_version` without it. Every older install is logged by name
  (`OTA web: installing an OLDER image (1.4.0) over 1.5.1 - accepted, the pushing
  client is expected to have warned the user`), so a rollback is visible after the
  fact from the serial log and from the boot record.
- **Wired (USB) flashing fixed at the root** — see *Compiling & Flashing via
  USB*: `scripts/fix_upload_layout.py` writes `otadata` at this table's real offset
  (`0x1D000`) instead of PlatformIO's fixed `0xe000`, which sits inside `nvs`. A
  wired flash now boots what it wrote, and stops destroying two settings pages per
  flash. The bench unit lost `WEATH_LOCALE`, `WIFI_S2..S4` and `WIFI_P1..P4` to that
  bug over its life; a Web UI config backup (if one exists) restores what a backup
  captured.

- **The cloud OTA pull path is deleted outright**, on the maintainer's instruction
  (2026-10-31): firmware now reaches the unit **only** through `POST /api/ota`,
  pushed by the Android app or the Web UI file picker. Gone: `otaPullTask`,
  `startOtaPull`, `checkForFirmwareUpdate`, `performFirmwareUpdate`, `pullFailure`,
  `parseFirmwareManifest`, `extractFirstBinUrl`, `matchesFirmwareHost`,
  `followsFirmwareHost`, `otaPullPostHandler`, the `otaPullBootCheckDone` flag, the
  whole pull state block (`otaPullDownloading` / `otaPullStatus` / `otaPullError` /
  `otaPullTargetVersion` / `otaPullAttempts` / `otaPullNextAtMs` / …), the `OTA_*`
  tuning constants, the **`POST /api/ota/pull` endpoint** (it now answers 404), the
  pull branch of the web loop's serving gate, and the pull half of
  `/api/ota/check`. The ESP-side update code in `src/web.cpp` shrank by roughly a
  thousand lines and the binary lost about **95 KB of flash** (91.2 % → 86.0 % of the
  app partition), because nothing in the firmware opens an outbound TLS connection
  any more.
- **`OTA_PULL_URL` is retired** as a parameter: gone from the parameter table, the
  WebUI and the backup template. The NVS key is never read again and `CFG_VER` is
  deliberately **not** bumped over it — the same treatment as `OTA_PULL_EN` and the
  retired Wi-Fi keys — because bumping it would wipe every other setting on units that
  already exist.
- **`VERSION_OVERRIDE` is removed outright** (not merely ignored): the variable, its
  config-table entry, its Settings row, and every read of it. The NVS key `VER_OVR`
  may still sit on a flashed unit and is simply never read; `CFG_VER` stays 5. Issue
  #72's follow-up: a hand-typed label next to the compiled-in identity is how the
  update gates got steered wrong in the first place.
- **Every firmware image now describes itself.** `src/config.cpp` embeds
  `kImageVersionTag` — the literal `DPPVER=` followed by the version string — so a
  `.bin` on disk carries its own version. `scripts/fix_upload_layout.py` prints it
  after every build, and a Wi-Fi firmware reports it at `GET /api/ota/check` as
  `image_tag`.
  *(As shipped, this entry also claimed "the Android app checks a downloaded file for it
  before offering to install it" — that was never true of a shipped app, and the update
  card it describes has since been deleted: no Kotlin source mentions `DPPVER=` or
  `image_tag`. The marker's live consumers are the build script, the boot line on COM7
  (`FW x.y.z, image marker DPPVER=x.y.z`), and whoever reads the bytes of a `.bin`.)*
- **`/api/ota/check` loses the pull-era fields** `enabled`, `url`, `ca_bundle`,
  `ca_mode` and `version_override`, and keeps/gains the identity trio
  `current_version`, `build_version`, `image_tag`. Checked against both consumers:
  the WebUI never read `enabled`/`url`, and the Android app only reads
  `current_version` and `status`, so no consumer broke.
- **Weather is unaffected:** the shipped Open-Meteo endpoints are plain HTTP
  (`http://api.open-meteo.com/...`), which is why deleting the pull path's TLS
  clients changed nothing there. The defensive `https://` branch in the weather and
  geocoding fetchers stays (inert, costs nothing) so the code does not read as if
  HTTPS were forgotten — but re-enabling it would need a CA story, which is now
  entirely absent from the firmware.
- **Two update-screen bugs fixed.** (a) The bar on the panel never reached its end
  while the image was fully uploaded: the web upload handler scaled it by
  `240 * written / (written + 300000)` — a guess that ignored the real size — so a
  1.66 MB push stalled at ~78 % and only jumped after the flash finished. It now maps
  the bytes actually written onto the width the client declared (`total_bytes`), so the
  bar is full at the same moment the last byte lands. 254 px stays the streaming
  ceiling on purpose: 258 is the reboot point in the display loop, and only the fill
  set after `Update.end(true)` may paint those last 4 px, which is what keeps a
  truncated image from being activated. With no `total_bytes` declared the bar holds
  position rather than inventing a percentage, matching `percent: -1` in
  `/api/ota/check`. (b) `previous_version` reported **`9.9.9`**: the boot record read
  the app-descriptor placeholder into NVS before the version record moved onto
  `FW_VERSION`, and nothing ever cleared it, because the clearing only runs when the
  version *changes*. The legacy value is now sanitised on read and never carried
  forward, and the bench unit reads `previous_version: ""` instead of a firmware nobody
  ran; the next real version change records a true predecessor.
- **Still open:** **#69** (no physical trip button on the bench board, so the 3 s hold
  has never been done by a finger). **#71** and **#70** are closed by this removal
  rather than repaired — both were TLS/heap failures that existed only on the path
  that is now deleted.

---

### V1.5.1 — **signing is out of every update path** (firmware + Web UI)

**This is a deliberate reduction in protection, requested by the maintainer on
2026-10-30, not an oversight.** Until now the product verified images; the user
asked for signatures to come out of the update paths, and they are gone from all
of them. This is the +0.0.1 patch release the change deserved (`AGENTS.md`
rule 3): `1.5.0` → `1.5.1`.

**What was removed:**

- **Cloud pull:** the `.sig` sibling fetch (`fetchSignatureAsset()`) is deleted, as are the `no_key` and `sig_missing` refusals. A pull now installs an image that passes the version, size and completeness gates. Byte-range resume after a stalled connection is **enabled again** — it had been switched off so no byte could bypass the signature hash — so a flaky link now resumes where it stopped instead of restarting the whole 1.75 MB.
- **LAN install (`POST /api/ota`):** the signature gate, the staged-signature bookkeeping (`g_otaUpSig*`), the `sig_missing` / `sig_invalid` / `sig_bad` / `no_key` / `hash_failed` refusals, and `-DOTA_REQUIRE_SIG`. A part named `signature` is still **accepted, counted, logged and ignored**, so an older client or a cached page does not start failing.
- **The verification code itself:** `src/otasign.cpp` / `src/otasign.h` are deleted and their streaming-hash half survives as `src/otahash.cpp` / `src/otahash.h`; `include/ota_pubkey.h` (the compiled-in public key) is deleted. The SHA-256 digest taken while streaming is kept — it gates nothing, it is the log line (`OTA web: image accepted (1754704 bytes, sha256 32178d87…)`, `OTA Pull: image complete, sha256 …`) that lets a person compare what a unit wrote against `sha256sum firmware.bin`. A hash failure now costs the log its digest instead of refusing an otherwise fine install. *(Post-V2.1.4 cleanup, 2026-11-27: `src/otahash.cpp` / `src/otahash.h` were then deleted as well — issue #64 — because no code in the BLE-only tree called them; the digests described here were a log line of the Web UI install path, which left with the HTTP server.)*
- **Build flags:** `-DOTA_ALLOW_UNSIGNED` (pull) and `-DOTA_REQUIRE_SIG` (LAN) are deleted from `platformio.ini` with no replacement.
- **API:** `GET /api/ota/check` no longer reports `signature_required` or `signing_key_present`. Nothing in the Web UI or the app read them; a client that still asks gets nothing.
- **Web UI:** the firmware card's copy no longer describes a signature step; the push progress hint reads — *"the unit writes the image to flash as it arrives and takes a SHA-256 of what lands, for the log"*.

**Unchanged on purpose:** the version policy (same-version needs `force=1`, downgrade always refused), size/`magic`/segment gates, the one-writer and poisoned-session locks, the quiet window, the panel-only-during-update behaviour, the trip-button recovery, and `scripts/ota_sign.py`, which stays in the repo as an out-of-band tool — releases are no longer required to carry a `.sig`, and anyone can still sign a file and check it by hand.

**Verified on hardware (bench unit, COM7 / 192.168.1.116):** LAN push of the freshly built `firmware.bin` (1,754,704 bytes) without a signature — `Update OK` in 24.1 s; the same file pushed **with** a 70-byte garbage `signature` part — accepted, serial log `OTA web: 'signature' part ignored (70 bytes, nothing to verify it against)` then `OTA web: image accepted (1754704 bytes, sha256 32178d87b6044e57…)` and `success 1754704 bytes`; a push claiming `1.4.5` — `reason":"downgrade"` and `upload discarded (0 bytes)`; a push with an unexpected `blob` part — `bad_field`. `GET /api/ota/check` now returns neither signature field. Build size as shipped: flash **1,723,823 B** (90.7 % of the app slot) — 2,520 B smaller than V1.5.0; RAM **84,732 B** (25.9 %). Release assets: `firmware.bin` (1,754,688 B) and `app-debug.apk` (11,680,488 B, `versionCode` 32) — **no `.sig` asset**, per `AGENTS.md` rule 27 as rewritten for this release.

**After the release (2026-10-30) — three findings, all fixed on `main`, none of them in the `v1.5.1` tag yet.**

1. **USB flashing was writing over NVS.** `pio run -t upload --upload-port COM7` passed a `boot_app0.bin` at `0xe000`; on core 3.3.12 that file is 24 KiB (otadata pair + `empty_blk` + a dev-mode EC key + null padding — not the 10 KiB it was when this line was written in 2020), so it covered `0xe000–0xE9FF`, and that range is inside NVS (`nvs@0x9000`, 28 KiB). The `Write 0x10000 bytes from e000 to e000 … Hash of data verified` line in the flashing log was the visible sign. Proof on a bench unit: a `VERSION_OVERRIDE` written on 2026-10-18 and cleared on 2026-10-19 was back after the first USB flash of this session — the damage was restoring an older NVS image from the still-intact copy at `0xE900`, not erasing it. Fixed by `scripts/fix_upload_layout.py` (a post-build step, so it re-applies after every `pio run` and cannot be undone by cleaning the build directory): the flash arguments now carry otadata at `0x1D000`, the NVS region is left untouched, and the layout check runs on every build, printing where every written range lands relative to the partition table. Flashing then completes normally (`Hard resetting via RTS pin…`, `Hash of data verified` for each region written, `SUCCESS`; measured 55 s end to end, 12.6 s for the 1.7 MB app region). **Consequence to act on: every unit flashed over USB between 2026-08-26 (`d34e18e6`, the move to 4 MB flash layouts) and this fix may hold stale NVS contents, and none of the OTA paths has ever erased NVS.** Treat config, IMU calibration, odometer/session/trip counters as suspect on such a unit — re-calibrate and re-zero them rather than trusting what came back after a USB flash.
2. **#72, the version anchor is the build, not the label.** Every version decision now goes through `buildVersion()` (`FW_VERSION`); `VERSION_OVERRIDE` is a display label and no longer reaches a decision. Bench proof, with the stale label still in NVS: `/api/ota/check` reported `current_version: 1.5.1` while `version_override` was `1.4.6` (before this fix it reported `1.4.6`), and a push claiming `1.4.6` moved from `same_version` to `downgrade` — which is the gate comparing against the label rather than the firmware, caught red-handed. After the label was cleared on the bench unit, `POST /api/ota/pull` answered `up-to-date (v1.5.1)` instead of treating the installed release as new: that is the update loop this issue described. The update card's old “Allow Reflashing the Same Version” checkbox is now **“Install an Older Version”**, which sends `allow_older=1`; `force=1` still means the identical version, so clients written against V1.5.0 and V1.5.1 keep working. Verified both ways: `1.4.0` with no flag is refused with the reason and the full sentence visible to the client, `1.4.0` with `allow_older=1` installs and reboots, and the unit still reports its own build identity afterwards (`last_target_version` records the claim that was sent — a label, not an identity).
3. **An ordering bug in the LAN upload handler, found while re-running the refusal matrix.** The core delivers `UPLOAD_FILE_END` for a refused part *before* the next part’s `START`, and the image part’s `START` reset the per-request failure flag — so the version gates ran anyway and replaced the recorded reason: a request carrying a file part this protocol does not describe answered `same_version` instead of `bad_field`. The refusal is now kept at file scope (cleared by the POST completion and by the quiet-window stall watchdog, the two paths that end a request), and the image part is skipped once any part has been refused. Re-running the matrix on the fixed build: `same_version`, `downgrade`, `bad_field`, `version_missing` all answer with the right reason, and `allow_older=1` accepts.

**Still open:** **#71** — the cloud pull can read the manifest but still cannot download the release asset: the CDN chain fails TLS (`Certificate matched but signature verification failed`) and Arduino's `HTTPClient` reports it as `connection refused`. Chain captured from a PC on 2026-10-30: `objects.githubusercontent.com` now presents `*.github.io` ← Let's Encrypt `YR1` ← ISRG `Root YR`, cross-signed by `ISRG Root X1`, while `api.github.com` presents a **Sectigo** chain (`*.github.com` ← `Sectigo Public Server Authentication CA DV E36` ← `Sectigo Public Server Authentication Root E46`) — which is why the manifest leg succeeds and the asset leg does not: the two hosts need different roots, and the IDF CA bundle compiled into this build matches one of them but mis-verifies the Let's Encrypt pair. With signature verification gone, that TLS check is the only thing standing between the pull path and an attacker-supplied image, so it gets fixed rather than loosened: the plan is a curated CA list compiled into flash (`include/ota_ca_bundle.h`, regenerated by a script from the publishers' own root certificates, not from what a connection hands us) used by the pull path's HTTPS clients, with the failure reported as “the CA list built into this firmware does not validate the server's chain” instead of `connection refused`. Heap is the constraint (#70): every root added to that list costs parsing memory on a path that already needs ~33 KB contiguous, so the list stays short.

---

### V1.5.0 — updates are manual now: a person starts them, the phone pushes, the unit installs (firmware + Web UI)

> [!WARNING]
> **Superseded on 2026-10-30 by the entry above.** The signing described throughout
> this entry — `otaVerifyImage()`, `include/ota_pubkey.h`, the `signature` file
> part, `signature_required` / `signing_key_present` and the `.sig` release asset
> — no longer exists in the product. Read this entry as history.

Everything merged since V1.4.6 ships here, and the shape of updating changed with it. **Nothing looks for an update by itself any more** — the once-per-boot automatic check is deleted, not parked behind a switch that could be turned back on by accident. There are two ways firmware moves and both are started by a person: a phone (or a PC) downloads a release and **pushes** it to the unit over the LAN (`POST /api/ota`), or the unit is asked to **fetch** the manifest URL it has been given (*Check Updates*). Around an install the unit now parks itself — dashboard endpoints gated to an allow-list of three, sprite and UI memory freed for the handshake-free write, GNSS and CPU probes waiting at their loop tops, the chip pinned to 240 MHz, a 120 s watchdog that unwinds the whole thing if a sender dies mid-transfer — the update owns the display and the trip button (hold **3 s** to force a restart, never honoured while bytes are being written to flash), and it ends on an `UPDATE COMPLETE` or `UPDATE FAILED` frame with the reason printed where the driver is looking. `GET /api/ota/check` grew the state fields (`state`, `percent`, `bytes`, `quiet`, `quiet_silent_ms`, `screen`, `hold_to_restart_ms`, `error`, `last_target_version`) so a client mirrors that panel instead of guessing from a reply that only arrives at the end. On the Web UI side the firmware card now has a live update-state line and sits on the settings form's own grid.

**Signature policy as shipped:** the cloud pull still requires its `.sig` sibling — this release carries one, tag `v1.5.0` signed as `1.5.0` — and the LAN install treats a signature as optional, verifying one that is sent and logging the SHA-256 of an image it accepts without one. See *LAN install (`POST /api/ota`)* for the trade that decision accepts.

**Open when this shipped:** **#69** — no trip-reset button is fitted on the bench board, so the physical 3 s hold-to-restart gesture has never been performed by a finger, only modelled in code and verified remotely. **#70** — the pull path's TLS handshake fails when it cannot get a large enough contiguous block of heap (33–35 KB where a working run had 39–45 KB), and Arduino `HTTPClient` reports every connect failure as `connection refused`, which points the reader at their Wi-Fi and their GitHub URL instead of at the heap. **#71** — even when the manifest leg succeeds, the pull path cannot download the release asset: the CDN chain fails TLS (`Certificate matched but signature verification failed`) and the same `connection refused` wording hides it; the LAN push of the identical bytes installs fine. **#72** — `VERSION_OVERRIDE` is being used as the install-policy anchor, so with a stale label set the same-version and downgrade gates compare against a version the unit is not running, and the cloud pull can loop on "update available" forever; discovered the day of release, because the update card prints `running 1.4.6 (build 1.5.0)` and that disagreement is exactly what it exists to catch.

The detail blocks below are the working notes from that cycle, kept as written — including the paragraph about making the LAN signature *mandatory*, which was later reversed deliberately (see the block that follows it).

The cloud pull has verified an ECDSA signature since 1.4, but the LAN upload never did: `POST /api/ota` flashed anything that began with `0xE9` and had a plausible segment count and byte count. Anything reachable on the network could therefore replace the firmware, and the two install paths made different promises. Since the intended way to update is now "the phone downloads the release and pushes it over the LAN", the upload path got the check the pull path already had.

**Signature on the LAN path made optional again (2026-10-30, maintainer's decision)** — the paragraph above and the *Breaking* bullet below describe the rule as it was written then; the LAN half of it has since been relaxed on purpose, and this paragraph is the current state. `POST /api/ota` accepts an image that arrives with **no** `signature` part. What still guards it: `target_version` present and version-shaped, the same-version and downgrade rules, declared size against the real OTA partition, the ESP image magic byte and a plausible segment count, the bytes accepted matching the bytes claimed, one writer on the slot, and the image SHA-256'd as it streams. A `signature` part that *is* sent is still verified by the pull path's own `otaVerifyImage()` and a mismatch is still a refusal — sending one is now a choice rather than a requirement. An accepted unsigned image logs its digest (`OTA web: accepted WITHOUT signature (1757424 bytes, sha256 2fc18cdc1190ef31...) - -DOTA_REQUIRE_SIG refuses these`), which is what makes the acceptance checkable after the fact against `sha256sum firmware.bin`. `-DOTA_REQUIRE_SIG` compiles the requirement back in; `-DOTA_ALLOW_UNSIGNED` now belongs to the pull path alone. Releases keep getting signed (`scripts/ota_sign.py`, and the release-asset rule in `AGENTS.md` are unchanged) because the pull path still needs the `.sig`. What changed is the exposure: **anything reachable on the LAN can now flash this unit without the signing key**, which is precisely what the original change closed, accepted here knowingly because that is the bench and garage path the product actually uses.

**Firmware (`src/web.cpp`, `src/otasign.cpp/.h`)**
- `POST /api/ota` is a signed install. The request carries `target_version`, the signature as its own `signature` file part and the image as `firmware`; the image is SHA-256'd as it streams into the OTA slot and `otaVerifyImage()` — the pull path's own function, not a second implementation — has to accept that digest and that version before `Update.end(true)` runs. A refusal aborts the slot, so the running firmware stays in place and the unit does not reboot.
- The signature has to be sent **before** the image part, because that is how the core parses a multipart body: `_parseForm()` hands each part to the handler as it arrives and reads a text part line by line, so the version must already be parsed and DER cannot travel as a text part at all. Documented in the README with the rest of the request shape (rule 17).
- The version is canonicalised the way the pull path canonicalises it and no further: one leading `v`/`V` is dropped, because `scripts/ota_sign.py` signs the release tag less its leading `v`, and the tag is what a client naturally sends. Everything else reaches the verifier untouched, since the rest of the string is inside the signed payload — `otaVerifyImage()` rebuilds `sha256(image) + 0x0A + version` byte-exactly, so any other rewrite only produces `sig_invalid`.
- Refusals now carry a machine-readable `reason` (`sig_missing`, `sig_invalid`, `sig_bad`, `version_missing`, `version_bad`, `downgrade`, `same_version`, `slot_busy`, `slot_open_failed`, `too_big`, `image_rejected`, `write_failed`, `hash_failed`, `no_key`, `bad_field`, `no_upload`) and a sentence of `msg`. Every failure used to answer `{"status":"error","msg":"Update failed"}`, which is why a refused update and a dropped connection looked identical to a client. A refused install also releases the panel from the update screen, the way every pull failure path already did.
- Downgrades are refused on the strength of the signature, and reflashing the *identical* version needs `force=1` — the bench-repair case, and now a checkbox in the Web UI instead of a recompile.
- The two install paths exclude each other before either opens the flash slot: `otasign.cpp` holds **one** streaming SHA-256 context, so an upload arriving during a pull is refused rather than hashing over the top of it.
- `otaImageHashOpen()` is new so a caller can ask whether hashing actually started. `otaImageHashBegin()` returns `void`, and "this image could not be hashed" must never be silently read as "this image was verified".
- `GET /api/ota/check` gained read-only install state — `state` (`idle|staging|receiving|verifying|writing|done|error`; it tracks the LAN install, whose progress a pushing client mirrors, while cloud-pull outcomes keep reporting through `status`), `percent` (`-1` when the client sent no `total_bytes`, rather than a made-up figure), `bytes`, `bytes_total`, `signature_required`, `signing_key_present`, `quiet` / `quiet_silent_ms`, `screen`, `hold_to_restart_ms`, `error`, `last_target_version`. All additive; the app's existing reader of `current_version`/`status` is untouched.

**Firmware-update quiet window (`src/web.cpp`, `src/main.cpp`, `src/sensors.cpp`)**
- An install now parks the unit around itself. On the way in: the clock stops counting sensor frames (so the watchdog and the frame-stall reporter stop describing a unit that is deliberately doing one thing), the UI sprites are freed by the display task, the GNSS task waits at its loop top instead of being suspended, the CPU probes park, an in-flight weather fetch is dropped, and the chip is pinned to 240 MHz so the frequency governor cannot downshift mid-write. Out of the window every one of those is undone. The REST API is gated by a `WebServer` middleware to an allow-list of three (`/api/ota*`, `/api/health`, `/`); everything else answers `503`. Rule 14 is what decided the list — a route added next month is closed until proven essential.
- The window cannot be left open by a client that dies. A dropped TCP connection produces no `UPLOAD_FILE_END` and no completing `POST`, so the web loop watches the gap since the last *accepted byte* and unwinds the whole thing after **120 s**, reporting `upload_stalled`. Measured against a healthy push, whose longest natural gap is the few seconds of SHA-256 plus ECDSA verification at the end of 1.75 MB.
- Odometer saves and the CPU-frequency governor are both switched off for the window: an NVS write suspends flash-resident code on both cores, and the OTA slot is the only writer that matters while it is open.

**The update owns the panel and the trip button (`src/main.cpp`, `src/gfx.cpp`, `src/sensors.cpp`, `src/web.cpp`)**
- `otaScreenStage` says who owns the panel (`off / claimed / updating / done / failed`), and everything that would draw the dashboard or reset the trip asks `otaPanelTaken()` instead of one flag — there is a real gap between "the install was accepted" and "the display task has drawn the screen", and the dashboard has to lose the panel inside it.
- Two frames an install ends on, next to the existing `showUpdatingScreen()`: `UPDATE COMPLETE / REBOOTING` before the restart (the reboot used to land ~100 ms after the HTTP reply, which cut the progress bar off mid-screen and left the driver unable to tell "updated" from "switched off"), and `UPDATE FAILED` with the reason sentence, `bytes x/y`, heap, RSSI, the reason code and the recovery line. Both use only the compiled-in font arrays and neither fades the backlight — the panel is already lit and already showing an update frame.
- **GPIO25 belongs to the update.** `processTripResetButton()` returns before both of its jobs while the panel is taken, so a press cannot zero a trip behind the screen that says not to turn the device off, and a remote reset that arrives in that window is **dropped, not queued**. Its one gesture there is `processOtaScreenButton()`: hold **3 s** (`OTA_HOLD_RESTART_MS`, twice the trip-reset hold) and the unit restarts — the only recovery with no phone in range. It is polled from the display loop (that is where the screen lifecycle lives), owns its own debounce, and is **ignored while `otaFlashWriteActive()`** — restarting between two flash writes is the exact failure this flow exists to remove. The interlock behind that stays file-static in `web.cpp`; the panel is only told the question's answer.
- A failure frame releases itself after 15 s (`OTA panel: failure frame drawn / released` in the log). A refused image never touched the slot the unit boots from, so a dashboard that hid itself for the rest of the drive would be a second problem invented to report the first. The cloud pull now reports the same way: its five failure exits go through one `pullFailure()` helper that writes the status sentence it already logged into the panel's failure record, so the log, the Web UI and the dashboard cannot disagree about the same attempt.
- `/api/ota/check` gained `quiet`, `quiet_silent_ms`, `screen` and `hold_to_restart_ms` — a client mirrors the panel instead of guessing at it, and knows what the trip button will do before it tells the driver to press it.

**Verified on hardware since that paragraph was written** (bench: COM7 serial + `192.168.1.116`, 1.75 MB push of this build). A signed install went through and into the new slot: `OTA web: signature VALID for v1.4.6 (1753840 bytes)` → `OTA web: success` → `rst:0xc (SW_CPU_RESET)` with `lastRebootTag='ota'` and `boot#2`, and `/api/ota/check` answered normally after the boot with all the new fields. A signature made over the same image for a *different* version was refused at the end of the transfer — `sig_invalid` (mbedTLS `-0x4e00`) — the quiet window closed on the refusal (`OTA quiet: closed (sig_invalid) after 21254ms`), the panel drew the failure frame (`OTA panel: failure frame drawn (reason=sig_invalid bytes=1753840/1753840)`), `screen` read `failed` and then `off` 15 s later (`OTA panel: failure frame released after 15000ms, dashboard restored`). A remote trip reset fired inside that window was dropped (`Trip reset: dropped - firmware update owns the panel`) while `trp_km` kept accumulating; the same request with the panel free logged `Trip stats reset (webui)` and zeroed it. Two things this changed about how the unit is driven, learned the hard way: `pio run -t upload` writes `app0` while `otadata` may still select the slot an OTA push chose, so a green upload can leave the older build running (now documented with how to tell), and mid-transfer an HTTP client gets neither `503` nor an answer but a timeout — `GET /api/ota/check` timed out on a 6 s budget twice during a healthy push, then answered in 150 ms after the window closed. **Still not exercised on hardware:** the 3 s hold itself (needs a hand on GPIO25 — next bench session), the 120 s stall watchdog, the `same_version` / `downgrade` / `sig_missing` refusals, and the cloud pull path (this build has no automatic check any more, and the pull
path itself was not exercised: it needs a reachable manifest URL). **Update:** the
pull path has since been driven on the bench — `triggered from web UI` →
`manifest GET 200 in 7489ms` → `latest=1.4.6 current=1.4.6` → `already up-to-date`,
nothing flashed — and the second-press floor was seen doing its job
(`throttled, auto-retry in 51s`, status `waiting 48s before retry`). The button rows
are tracked as **#69** (GPIO25 has no button fitted on the bench board). What is
still open: the physical hold rows, the 120 s stall watchdog, and the
`same_version` / `downgrade` refusals (`sig_missing` only exists in an
`OTA_REQUIRE_SIG` build now).

**Verified on hardware for the signature policy reversal** (same bench, four pushes
of this build, 1.75 MB each): a signed install still works
(`OTA web: signature staged (72 bytes)` → `signature VALID for v1.4.6 (1757424
bytes)` → `success` → `rst:0xc (SW_CPU_RESET)`, `boot#2`); the new build reports its
own policy as `"signature_required":false` with `"signing_key_present":true`; an
**unsigned** push of the same image is now accepted
(`accepted WITHOUT signature (1757424 bytes, sha256 2fc18cdc1190ef31...)`) and the
logged digest matches `sha256sum` of the file that was pushed, to the 16 hex
characters printed; a `.sig` that did not cover the claimed version was still
refused at the end of the transfer (`sig_invalid`, mbedTLS `-0x4e00`, `state:
error`, `screen: failed`) with the unit alive on 1.4.6 and `/api/live` answering
`200` again two seconds later; and a push with no `target_version` was refused
(`version_missing`) without rebooting (uptime went 38 s → 49 s across it).

**Updates are manual now — the automatic check is deleted, not disabled (`src/web.cpp`, `src/config.cpp`, `src/dashboard.h`)**
- The once-per-boot automatic check is gone, together with its `otaPullBootCheckDone` flag. `startOtaPull()` and `checkForFirmwareUpdate()` lost their `manual` / `skipThrottle` parameters, because the only thing those two flags ever encoded was *who fired this check* — and nobody fires it automatically any more. `POST /api/ota/pull` is now the single way in, documented as the owner-triggered fallback for when no phone with internet is around.
- Why deleting rather than leaving it switched off: the automatic check fired a multi-second mbedTLS handshake burst immediately after every Wi-Fi join — it is the reason the pull task has to sit at `tskIDLE_PRIORITY` so the IDF watchdog does not abort the chip, and the reason the web loop pauses HTTP serving while it runs — and its outcome was invisible unless somebody already had the Web UI open. A background check that costs the radio at the worst moment and reports to nobody is not a feature, and a flag that silently decides whether it happens is the kind of setting that gets left on by accident and then blamed on the update path.
- `OTA_PULL_ENABLED` is retired from the parameter table, the WebUI and the backup template. A backup that still carries `OTA_PULL_EN` restores without it and `CFG_VER` is deliberately not bumped over it — the same convention already used for the fuel table's retired `TCH_n` keys and the old `OTA_VER`. `OTA_PULL_URL` is now the whole configuration of the pull path: set it and the unit can pull when asked, clear it and the endpoint refuses with a message that says so.
- `enabled` in `GET /api/ota/check` is kept and redefined as *“a manifest URL is configured, so the pull path is reachable on demand”*. Grepping both consumers found no reader of that field in the Android app or the Web UI, so the redefinition costs nothing at either end; a third-party reader keeps getting a boolean with a name that still means what it says.
- The pull endpoint now answers a readable `msg` when no manifest URL is configured, in the reply the requester is already looking at, instead of starting a task whose only trace would be a status string three polls later. The 60 s re-check floor stays (button spam, an app retrying on a timer) and still waits with a live countdown rather than refusing — it always ran on the pull task, so the web loop was never blocked by it.

**Web UI (`src/webui.html`)**
- The firmware card asks for the file and the version: **Choose** opens the picker, the chosen file's name and size appear on its own row, and the version is prefilled from a name like `firmware-1.4.7.bin` and remembered between visits. The button names what is still missing — `Install` (disabled, no file), `Enter version`, `Install 1.4.7` — so an incomplete install is caught before 1.75 MB crosses the Wi-Fi rather than after.
- A refusal prints the device's own reason instead of only offering `Retry`, and the card explains what the signature is for.
- The *Enable Automatic OTA Pull* toggle is gone from the Firmware Update card, and the card now says out loud what replaced it: nothing looks for an update by itself, these buttons are the only ways firmware gets in, and not pressing them is a perfectly good answer. The manifest URL field is labelled as what it is — “used by Check Updates”.
- **A live update-state line** now sits under those buttons and mirrors what the unit itself knows — `state`, `screen`, `quiet` / `quiet_silent_ms`, `percent` / `bytes`, `error`, `hold_to_restart_ms`, and the pull's own status sentence — in five colours. It is written to survive the two things that used to make an update look mysterious from the browser: the unit being unreachable while the image streams (normal, and shown as progress rather than failure), and a window that a dead sender left open (amber, with the 120 s deadline in the sentence). The hold-to-restart hint is read from `hold_to_restart_ms` instead of typed into the page. Full wording table in *The update card in the Web UI* above.
- The upload switched from `fetch` to `XMLHttpRequest` for one reason: `fetch` cannot report upload progress at all, and while an image body streams the unit cannot answer `/api/ota/check` either — the web task is inside that request. Bench measurement: a mid-transfer check times out on a 6 s budget, and answers in 150 ms after the transfer ends. So the pushing page counts its own bytes, and takes the device's numbers only once they arrive.
- *Check Updates* lost its private 1.5 s poll loop; the state line above already polls the same endpoint, faster when something is happening and slower when nothing is. Two poll loops answering the same question differently is how a UI ends up showing “Checking…” next to “up-to-date”.
- New `scripts/verify_ota_state_line.js` — 13 cases over that decision chain, sliced out of `src/webui.html` at run time (no duplicated logic to drift), and able to check the page a running unit serves: `node scripts/verify_ota_state_line.js http://192.168.1.116/`.
- **The Firmware Update card was rebuilt on the form's own grid** (2026-10-30), because its controls had drifted away from the rest of the settings page: one free-floating `.cfg-toolbar` carrying six controls of two different flows at widths of their own choosing, plus three stacked prose blocks. It is now four ordinary `.cfg-row` rows — *Firmware File* (name + **Choose**), *Version to Install* (field + **Install**), *Allow Reflashing the Same Version* (a bare checkbox, like every other boolean here), *Check for a New Build* (**Check Updates**) — with the state line moved to the top of the card and one short note under it. `signature_required` now reads `false`, so the `.sig` picker, its hidden file input, the “Pick the .sig” step and its 293-character explainer are gone; a version is still required, because that is what the same-version and downgrade gates compare against.
- New `wide: true` row option in the settings renderer, and it is applied to `OTA_PULL_URL`: the manifest URL box was 85 px around a 73-character value, so the only field you might need to correct was unreadable. Measured on the tablet's own WebView, through `adb` + the Chrome DevTools Protocol rather than by eye: every row of this card reports `labelX 219` / `ctlRight 1061`, identical to the reference card (*General*), and the URL control is a 660 px box holding 659 px of content.

**Verified in a real browser this time** (the tablet: SM-T590 over wireless `adb`, the WebView's debug socket forwarded to CDP, pointed at the page the app is showing; unit at `192.168.1.116`):
- The card answers a real file selection (`DOM.setFileInputFiles` into `#otaFile`): its row shows `firmware-1.4.6.bin`, the version field prefills `1.4.6` from the file name, **Install** becomes `Install 1.4.6` and enables, and the confirm dialog reads *“Upload firmware-1.4.6.bin as v1.4.6 and reboot the device? The screen shows only the update progress until it restarts. Reflashing the version already installed is allowed by that checkbox.”*
- What did **not** complete is the upload itself. The file I injected came from `/sdcard/Download`, which the app process cannot read, so the `File` arrived with size 0 and nothing left the phone. The firmware handles a 0-byte `firmware` part safely — `"reason":"image_rejected"`, `"0 bytes are not a usable image (magic 0x00, segments 0) - not activated"` — and did not reboot (uptime 139 s → 141 s across it). A browser-driven install therefore still needs a file the app can actually read (a real Android picker grants that); it has not yet been run end to end from the WebView.
- The earlier “logic harness only, never rendered” gap is closed for the state line: its **rendered** text was read off the live page — `is-idle` before, then `is-good` / `pull: up-to-date (v1.4.6)` after pressing the card's own **Check Updates**. Two traps for anyone automating this: inside a closed `<details>` Chromium reports `innerText === ""` for the whole subtree (`content-visibility: hidden`), and off-screen elements read empty too — use `textContent`, or open the accordion first.
- Something the app slices have to design around: when the unit goes away (an OTA reboot did it mid-session), the app **tears its WebView down** — the CDP page target vanished and the screen showed *“NO DEVICE CONNECTED … This slot becomes its Web UI once the vehicle page has connected one.”* Anything the app shows during an update cannot assume its WebView is alive when the unit comes back.
- A data point for **#70**: on this run the same unit's cloud pull **succeeded** while the WebView was polling (`status: up-to-date (v1.4.6)`), so that TLS/heap failure is intermittent rather than constant.

**Breaking** — an unsigned upload that used to install is now refused, which is the point of the change. The pull path has refused to behave that way since 1.4, so this makes one rule for the product instead of two. `-DOTA_ALLOW_UNSIGNED` relaxes both paths for bench work as before; a release build compiles the requirement in and nothing sent over the network can lift it. **Superseded on 2026-10-30**: the LAN half of this rule was relaxed deliberately, so in a normal build `signature_required` reads `false` and the sentence above describes the pull path and an `OTA_REQUIRE_SIG` build only — see the paragraph at the top of this entry.

**Verified** — the signature contract was tested against the real release key rather than assumed: signing this build as `1.4.7` produced a 70-byte DER signature that verifies; verifying the same file as `v1.4.7` **failed**; flipping one byte of the image **failed**. The middle result is the bug this pass caught — the signature is defined over the tag less its leading `v`, and the upload path as first written passed `target_version` straight through, so a client sending the tag it read on GitHub would have been told `sig_invalid` about a perfectly good release. The pull path has always dropped that `v`, so the install paths now agree (`src/web.cpp`, README).

`pio run` green (`RAM 25.9 %` 85,012 B; `Flash 90.3 %` 1,716,807 B of the 1,900,544 B slot, ~180 KB headroom — `+280 B` RAM and `+5,556 B` flash against V1.4.6, split between refusal strings on a path that used to carry one message and a slightly larger gzipped Web UI). The bench variant too: `pio run` with `-DOTA_ALLOW_UNSIGNED` enabled compiled green (`84,820 B` / `1,714,251 B`) and `platformio.ini` was restored, then the shipping config was rebuilt so the build directory holds the signed-install image and not the bench one — an unsigned `firmware.bin` had been left in `.pio/` by that check and must not be what a release later signs. The Web UI script passes `node --check`, and the firmware was rebuilt with the new UI gzipped in (rule 9). Every `reason` code the firmware can emit was diffed against the README table, which is where the documentation gap for `upload_aborted` and `slot_open_failed` was found and closed. The endpoint contract is documented in the same commit as the code and both consumers (rule 17): the Web UI upload form was rebuilt, and the Android app reads only `current_version`/`status`, which are unchanged. **Not yet run on hardware when this was written** — the refusal cases and a signed install end to end were bench items for the flashing session that follows; that session has now happened, and the paragraph below names what ran, what the bench measured, and what is still outstanding.

**Size and tooling at release** — `pio run` green: `RAM 26.0 %` (85,052 B of 327,680 B) and `Flash 90.8 %` (1,726,343 B of the 1,900,544 B OTA slot, ~174 KB headroom). Web UI 218,993 B gzipped to 58,324 B. `scripts/verify_ota_state_line.js` green (13/13), including against the page a running unit serves. Firmware `1.5.0` signed with `scripts/ota_sign.py` (payload `1.5.0`, matching the tag `v1.5.0` less its leading `v`); the release carries `firmware.bin`, `firmware.bin.sig` and the debug `app-debug.apk` (11,680,492 B, app `versionName 1.1.0` / `versionCode 31` — the app's own versioning is unchanged by this release, the code bump is rule 24 for a freshly shared APK).

### V1.4.6 — The dashboard says who it is, and the app grew a garage (firmware + Android app)

Everything merged since V1.4.5 ships together: two additions and one fix on the ESP, and on the phone an entire generation of the companion app - the trip recorder, then the refactor that reorganised it around vehicles. The two ends are now talking about the same thing: a *vehicle*, not an address.

**Firmware (`src/web.cpp`, `src/gfx.cpp`, `src/main.cpp`, `src/sensors.cpp`)**
- New `GET /api/snapshot`: the full 1 Hz vehicle + GNSS set (`up`, `spd`, `src`, `avg`, `max`, trip/odometer/fuel fields, `volts`, `temp`, `amb`, `sats`, `hdop`, `alt`, `lat`, `lon`, `fix`, timer, `fps`, `heap`), read-only and allocation-free like `/api/live`. It is what the app's trip recorder polls once a second; the field-by-field row is in the endpoint table.
- **A unit that had been put to deep sleep came back with a dark screen.** The sleep path parks the panel in reset and kills the backlight with RTC pad holds and enables the digital-pad auto-hold for the whole sleep; those latches live in the RTC domain and survive the wake-up reset, so on the next boot every digital write to `BL_DISPLAY`, `SPI_RST`, `CS_DISPLAY`, `SPI_DC` and `POWER_SENSE` was simply ignored while Wi-Fi and the web UI ran normally. `releaseSleepPinHolds()` now runs before anything touches those pins: `rtc_gpio_hold_dis` + `rtc_gpio_deinit` on each, then `gpio_deep_sleep_hold_dis()`.
- `/api/perf` reports `mac`: the **base eFuse MAC**, uppercase and colon-separated (`A4:CF:12:3B:9E:07`). It is burnt in at the factory, so it is valid with Wi-Fi off and is untouched by the STA/SoftAP MAC offsets or by DHCP - which is exactly why `WiFi.macAddress()` could not be used for this. `ESP.getEfuseMac()` returns the value with octet 0 in the low byte, so the print shifts run 0..40 to get the conventional order. Stack buffer, no heap (rule 14); one JSON field on a handler that was already running.
- The companion app keys its vehicle records on that value; the README endpoint row documents it (rule 17).

**Android app (`android/`, `versionName 1.0.0`/`versionCode 8` at V1.4.5, now `1.1.0`/`versionCode 30`)**
- **Trip recording.** One append-only CSV per ESP power session in app storage, written by a foreground service polling `/api/snapshot` at 1 Hz in a 25-column fixed-width format; a session is sealed when `up_s` goes backwards or a different address answers, and the next sample opens the next file. The Trips list shows what each drive did; the detail page adds the route map, the speed/fuel charts, and CSV/GPX export.
- The connected screen split into **Live**, the dashboard's own configuration (its Web UI, in a WebView), and **Trips**; live gauges are drawn by the app from the polled snapshot rather than by showing the ESP's page.
- Three fixes on the way: opening a trip detail **no longer ANRs** (the map is fitted only once it has been measured, not during composition), trips are labelled by when the drive *started* rather than when the file was written, and the Live tab's light-sensor unit was wrong.

**Android app: the vehicle garage (this release's refactor)**
- **The garage is the app's home.** The bar and the pager are now driven by one list (`BarLayout.pages`: LIVE, TRIPS, VEHICLES, WEB, SETTINGS), the vehicle page sits in the centre slot and opens at launch. There are no dead slots and no "coming soon" hole.
- **A card is a vehicle plus the unit that belongs to it.** `Vehicle` holds the user's words (name, type, plate, maker, model, year, notes, photo) and the app's evidence (`mac`, up to three remembered addresses, last connect, firmware) in one record. A card whose unit reported a MAC is matched by MAC wherever it answers; a card made from an address is matched by address and upgraded to the MAC at the next connect. Renaming a card never moves its id (`v1`, `v2`, ...), which is what the trip files are filed under.
- **Every way of connecting lives on the vehicle page**: `CONNECT`, `SEARCH FOR DASHBOARD++`, `ENTER IP MANUALLY`, `WI-FI SETTINGS`, `DISCONNECT`. The offline and "no device" covers elsewhere offer one button, `OPEN VEHICLE PAGE`, and hold no connect vocabulary at all (guarded by a test that reads the source of every other page).
- **At launch the app reconnects quietly** to the selected card's remembered addresses and nothing else; the full ladder, including the subnet sweep and NSD discovery, is one press away. A successful silent reconnect still starts the trip recorder when the recording switch is on.
- **Trip files now name the vehicle they belong to.** Line 1 of a new file can be `#vehicle=v1|94:B5:55:F8:B8:58|Motosbu` - card id, the MAC the dashboard reported at that moment, the name the card had then. It is written once, when the file is created, and never rewritten: renaming a card cannot relabel drives that already happened. It is a `#` comment because the 25 data columns are a fixed-width table every reader demands at that width, so the only way to add anything without breaking the files already on phones is a line that is not a data line. Files with no tag (older, or recorded with no card selected) are kept and shown as `UNKNOWN` rather than guessed at. The Trips page gained per-card badges and an `ALL` / per-vehicle / `UNKNOWN` chip row; deleting a card never deletes its drives.
- **Two defects found by running the app rather than by building it**, both on the Trips page, both fixed here:
  - a remembered filter could hide every row while the chip row judged itself decoration and disappeared - the page showed `0 of 3` with no control anywhere to get back to `ALL`. The rule "a control with one choice is decoration" now yields to "a filter that hides rows must be escapable": the chip that is on stays on screen while it hides something.
  - the list's staggered entrance ramp latched to alpha 0 when the visit happened before the index pass had finished, so a page could count four files and display none. An animation may delay content; it may not decide whether content exists.
- **Photos: pick, crop, one JPEG per vehicle**, written into the shared `vehicles/` folder through a staged `.tmp` and a rename, with the camera capture staged in the app's cache and handed over through `FileProvider` on declared roots that a test keeps in step with the directory the code actually writes.
- **Documentation**: the README gained a full `Android Companion App` reference section (shell, garage record, identity rules, connection states, trip format and filter, photos, build commands).

**Verified** - 237 Android unit tests, plain JVM, 0 failures. Read back on an SM-T590 (Android 9): every file recorded since the card was bound starts `#vehicle=v1|94:B5:55:F8:B8:58|Motosbu`, and the recorder bound itself to the card on a *silent* reconnect at launch with no user action - which is the launch behaviour described above, proven on hardware. The filter path was exercised end to end (`5 · 287 kB` -> `1 of 5` under a card's chip -> detail line `Vehicle: Motosbu · dashboard 94:B5:55:F8:B8:58` -> `ALL`), and both fixes above were reproduced on the tablet and then confirmed by screenshot: the chip row `ALL · Motosbu · UNKNOWN` where it used to vanish, and five drive cards under the live recording row where the list used to be black. Cold start, both covers, and the vehicle-page-only rule were checked on the same tablet at the previous step.

**Size and tooling** - `RAM 25.9 %` (84,732 B of 327,680 B), `Flash 90.0 %` (1,711,251 B of the 1,900,544 B OTA slot, ~189 KB headroom). Firmware `1.4.6` signed for the cloud pull (`firmware.bin.sig`); the release carries `firmware.bin`, `firmware.bin.sig` and the debug `app-debug.apk` (rule 27).

### V1.4.5 — Cloud pull survives a mid-download stall (firmware)

A unit on a weak link hit `error: update.begin failed` after the download stalled and the pull tried to restart. The restart's `Update.begin()` could not allocate its 4 KB flash buffer, even though the log reported ~43 KB free.

**Root cause** — the failure was masked by the diagnostic: `ESP.getMaxAllocHeap()` reports the largest block across `MALLOC_CAP_INTERNAL`, which includes IRAM, so it showed 32,756 B while the 8-bit heap had no contiguous 4 KB. A probe `malloc(4096)` returned `NULL` at the failure point. The first `Update.begin()` succeeded (681 KB written); after the stall, the abandoned TLS context left the 8-bit heap fragmented and the restart could not begin. `HTTPClient::end()` also only stops the socket when it still looks connected, so a dropped TLS session leaked its mbedTLS contexts and kept ~10 KB of the largest block unavailable for the retry's certificate verification (RSA `-0x4290`, MPI allocation failure).

**The fix**
- The manifest's firmware asset `size` (or `firmware_size`/`size` field) is captured and passed to `performFirmwareUpdate()`, so `totalSize` is known before the first GET instead of only after it.
- The flash session is opened **before** the firmware TLS connection, and `totalSize` is kept across a signed restart, so the 4 KB `Update` buffer is allocated while the heap is still compact. This also restarts cleanly if the server ignores a `Range` request.
- The TLS client is stopped unconditionally before deletion (download, signature and manifest paths), releasing mbedTLS contexts even after a mid-body drop.
- The `Update.begin()` retry log now includes `err`, `running` and session state; setup has no test hooks.

**Verified** — forced stall at 681 KB: signed restart, full 1,738,416-byte re-download, `signature VALID`, reboot into the new image. Transient certificate-verification failures during the retry backoff are absorbed by the existing five-attempt loop.

**Size and tooling** — `RAM 25.7 %` (84,220 B of 327,680 B), `Flash 89.9 %` (1,709,043 B of the 1,900,544 B OTA slot, ~191 KB headroom). Firmware `1.4.5` signed for the cloud pull (`firmware.bin.sig`).

### V1.4.4 — WiFi slot rotation, calibration boundaries and cross-core fixes (firmware)

Nine findings from a full code audit, fixed together. The two most user-visible: joining a network from the picker could rotate the wrong stored slot when the five slots had a gap, and a unit with `DISPLAY_INVERT_COLORS` enabled booted non-inverted until the next config save.

**Fixes**
- **WiFi slot rotation (#60)** — `wifiNets[]` is compacted (empty slots removed), but `wifiRotateToTop()` was called with the compacted index as if it were the raw NVS slot, so a gap in the five slots made it rotate the wrong network. Each entry now carries its raw slot, and both the manual search request and the successful-join rotation map through it.
- **Trip distance (#61)** — `tripDistanceKm` was updated from the GNSS task (core 0) and the sensor task (core 1) and read unlocked for the averages. All accesses now go through a spinlock-backed accessor, and each average samples the distance once per pass instead of reading it mid-update.
- **Display inversion (#62)** — `DISPLAY_INVERT_COLORS` was captured by the display constructor before `processConfig()` loaded NVS, so the stored value only took effect after the next config save. `setup()` now applies it right after `display.init()`.
- **Weather mutex (#63)** — `weatherFetchMutex` was created without checking the allocation and used unconditionally. Creation failure is now logged, `startWeatherFetch()` refuses to run, and the task/loop takes are guarded.
- **Ambient calibration (#64)** — the dark/bright calibration endpoints wrote the measured value straight to NVS, bypassing the `dark < bright` rule enforced on config save. Each endpoint now repairs the counterpart and persists both when clamped, so the pair is valid immediately.
- **Odometer snapshot (#65)** — `setOdometerKm()` took `g_stateMutex` with a 50 ms timeout but wrote the snapshot even when the take failed. The write now happens only under a successful take; the sensor task refreshes the snapshot from the locked odometer on its next tick.
- **Fuel sender range (#66)** — `fillFuelTableFromOhms()` repaired a degenerate empty/full ohm range only in a local, so the ramp was right but `FUEL_OHM_FULL` stayed bad. The repair is written back to the config, and `sanitizeConfigPairs()` repairs the pair on load/save so it persists.
- **WiFi passphrases (#67)** — `/api/wifi/join` accepted 1–7 character passphrases that the WiFi stack refuses, leaving a stored network that could never connect. They are now rejected with the 400/error path the WebUI already displays; an empty passphrase (open network / keep stored) is still accepted.
- **Reboot storm latch (#68)** — the fast-reboot counter reset to 1 once it passed 10, so a long storm periodically dropped below the four-boot threshold and disarmed the latch. It now saturates at 10; only a long-surviving boot clears it.

**Size and tooling** — `RAM 25.7 %` (84,220 B of 327,680 B), `Flash 89.9 %` (1,707,983 B of the 1,900,544 B OTA slot, ~192 KB headroom). Firmware `1.4.4` signed for the cloud pull (`firmware.bin.sig`, verified with `scripts/ota_sign.py`).

### V1.4.3 — TLS handshakes can no longer starve IDLE0: the cloud-OTA check stops boot-looping the board (firmware)

A networked unit rebooted forever: every boot joined Wi-Fi, started the once-per-boot cloud update check, and ~5 s later the task watchdog aborted the chip. This release fixes the starvation, and the anti-boot-loop latch that should have caught it.

**What the serial log showed** — `OTA Pull: checking …` → DNS ok → ~5.07 s later `task_wdt: IDLE0 (CPU 0)` → `Aborting` → `rst:0xc (SW_CPU_RESET)` → the same cycle again. The abort backtrace, decoded with `xtensa-esp32-elf-addr2line`, sat in the mbedTLS client handshake (`ssl_write_client_key_exchange` → `ecdh_calc_secret_internal` → `mbedtls_ecp_mul_restartable` → `ecp_modp` → `mbedtls_mpi_cmp_mpi`): P-256 ECDH runs as one CPU-bound burst with no yield points of its own.

**Root cause** — `OtaPullTask` was created at priority 1 on core 0, above IDLE0, which is the watchdog feeder for that core. A multi-second EC burst with no blocking calls starves IDLE0 past the 5 s task-watchdog limit, and the IDF aborts by design. The check fires once per boot on Wi-Fi connect (`startOtaPull(false, true)` in `src/web.cpp`), so the unit could never finish a boot.

**The fix**
- `OtaPullTask` now runs at `tskIDLE_PRIORITY` (0): FreeRTOS time-slices it against IDLE0, the watchdog stays fed, and the handshake simply takes longer. On the bench the same manifest GET completed in 8,635 ms — `OTA Pull: manifest GET 200 in 8635ms (heap=50012)`, the new timing line — with the dashboard at 60 fps and no watchdog hits.
- `WeatherFetchTask` gets the same priority: `WEATHER_*` may point at an https URL, which is the identical multi-second TLS burst on the same core.
- The manifest GET now logs its duration and free heap, so a slow pull is visible in the serial log instead of looking like a hang.
- **The manifest read itself** — with the starvation gone, the pull then failed with `error: invalid manifest JSON`. `HTTPClient::getString()` reserves the whole body *after* the TLS handshake, where the largest free block is only a few KB; a failed `reserve()` silently returns an empty `String`. GitHub's ~8 KB release JSON sat on that boundary (a 12 KB test body reproduced the empty read exactly, 8 KB fit). The manifest is now parsed incrementally off the TLS stream (`LimitedStream` bounds it to `Content-Length`) through an ArduinoJson filter that keeps only `version`, `firmware_url`, `tag_name` and the first asset's `name`/`browser_download_url`, so no body-sized allocation is needed. Retries now key off the parse result rather than the HTTP code, the timeout is 20 s (the handshake alone can take ~9 s), and the log line reports `size/parse/heap/maxAlloc`.

**Boot/reboot forensics: the storm latch finally latches** — the RTC-persistent fast-reboot counter could never rise above `boot#1`: it subtracted `esp_timer_get_time()` stamps across a reboot, but that clock restarts at 0 on every boot, so the subtraction underflowed into the "clean boot" branch every time (`boot#1 storm=0` on every banner — exactly the case where the anti-boot-loop latch was supposed to help). The stamps are replaced by an RTC mark that `bootinfo_tick()` sets once the running boot survives 120 s, and the next boot reads it to tell a clean session from a fast reboot. Verified on hardware: three quick reboots climbed `boot#1` → `#2` → `#3` → `#4` with `storm=1` latching at the fourth, and a reboot after 130 s of healthy uptime came back as `boot#1 storm=0`.

**Also shipped since V1.4.2**
- **Sensor noise bench** — `GET/POST /api/noisematrix`: four background runs (`idle`, `tft`, `bl10`, `bl90`), 4000 samples at 1 kS/s per channel, mean / sigma / peak-to-peak in mV and ADC codes (see *Noise Bench*). The WebUI card runs it and shows the table on the device — no PC or serial needed.
- **`BL_PWM_HZ`** — backlight LEDC frequency knob (1–40 kHz, default 12 kHz, above the audible range), retuned live on save without blinking the panel.
- **`TFT_DRIVE`** — display-ribbon pad drive strength (0–3, default 0 = chip default; 5/10/20 mA drivers as an emissions tool, bench-gated).
- **`WEATHER_WIDTH` / `WEATHER_HEIGHT`** — resizable weather card; stats wrap onto extra rows instead of dropping.

**Size and tooling** — `RAM 25.7 %` (84,204 B of 327,680 B), `Flash 89.8 %` (1,707,163 B of the 1,900,544 B OTA slot, ~193 KB headroom). Firmware `1.4.3` signed for the cloud pull (`firmware.bin.sig`, verified with `scripts/ota_sign.py`).

### V1.4.2 — live readings that never skip a second (firmware + Web UI)

The settings page's live cells (ambient light, odometer, fuel ohms/state, coolant temp, battery volts) used to advance every 1 s on a good moment and every 2 s on a tired one. They now come from one request per second and cannot miss a tick.

**The mechanism** — the core's `WebServer` serves **one client at a time** (`WebServer.cpp`: "Supports only one simultaneous client"; `NetworkServer` listens with a backlog of 4; every reply is `Connection: close`, so each poll costs a fresh TCP handshake), and the web task calls `handleClient()` once per ~10 ms. The page was firing **four simultaneous fetches every 1000 ms** (`/api/ambient`, `/api/odo`, `/api/fuel`, `/api/sensors`). When a batch outlived the tick, the next batch met a full backlog and its sockets were refused — and every poller swallowed the failure with `.catch(() => {})`, so the symptom was "that cell didn't change", not an error. `scripts/verify_live_poll.py` re-creates those server constraints on the host and measures both patterns: at a 300 ms per-request cost the four-parallel pattern misses 11-14 of 12 ticks with the worst median interval at 1235-1399 ms (at 400 ms it is 2031 ms — the reported "every 2 seconds"), while the single-lane pattern is 0 missed ticks at exactly 1000 ms.

- **`GET /api/live`** — one atomic snapshot of all five live readings, allocation-free like `/api/health` (fixed `char[176]`, one `snprintf`, one `g_stateMutex` take). The four single-value endpoints stay registered and unchanged for other consumers.
- **One request lane in the page** — `laneFetch()` keeps at most one request in flight for every periodic read (live values, Performance Monitor, serial monitor) and aborts it at `LIVE_ABORT_MS = 900`, under the 1000 ms tick and far under the server's `HTTP_MAX_DATA_WAIT` = 5 s. A slow device loses that sample instead of stacking sockets on top of itself; returning to a foregrounded tab polls straight away instead of waiting for the next tick.
- **Both ends are measurable now** — `/api/perf` gained `web_serve_ms_last`, `web_serve_ms_max` and `web_slow_iters` from the web task's own loop, and the Performance Monitor gained a **Live Poll** row showing the browser round trip with `N ok / N missed` beside the device's serve time. Polls stopped being invisible, which is what made this bug last.
- `scripts/verify_live_poll.py` is the regression gate: `python scripts/verify_live_poll.py --serve-ms 300 --ticks 12` must stay green (lane clean, parallel demonstrably degraded), with `--shape-only` pinning the endpoint contract and the four legacy GETs still registered, `--counters-only` pinning the perf fields, and `--webui-only` pinning the page structure (one `setInterval(liveTick, 1000)`, no fan-out, no periodic read of the single-value endpoints).
- **Measured on the device too:** `python scripts/verify_live_poll.py --device http://<ESP_IP> --ticks 20 --load 2` runs both patterns against real hardware while two extra clients pull the 51 KB UI page (an idle dashboard on a bench hides this bug — the old pattern is clean until something else is served). On a 1.4.1 board: old four-fetch pattern **7 missed ticks and 2 refused requests of 20**, fixed lane **0 and 0** with a 1016 ms median interval, while the firmware's own `web_serve_ms_max` stayed at 212 ms. Driven from a real browser, the page counted **21 ok / 0 missed** in 20 s at a 123 ms round trip, with the five cells changing on the same 1000 ms beat.

---

#### Android app — the launcher icon redrawn around one bold dial

Nothing in the firmware: the app's icon, the script that generates it, and a debug APK with `versionCode` 6 → 7 (1e85ea5).

**The mark**
- **One bold dial, not a decorated gauge** — a 260° arc in a single 8.5 dp weight, open at the bottom-left where a real speedo's zero sits. The old mark's ticks, inner rim and hairline needle are gone; at launcher size they were noise (1e85ea5).
- **The redline is part of the dial, not a patch on it** — the last 26° of the same arc is painted `hud_red` and joins the cyan at one shared endpoint, so the two strokes meet with no seam and no overlap (1e85ea5).
- **The needle is held by the hub** — a solid amber wedge with parallel 5.5 dp shoulders and a tail inside the hub circle, pivot at the dial centre, tip at r 20 dp against a dial at r 25.5 dp. The hub is a 7 dp amber disc with a 2.5 dp dark pivot hole (1e85ea5).
- **The mark sits 2.5 dp low on purpose** — an arc open at the bottom carries all its ink high, so a canvas-centred dial reads high inside the launcher mask; the gauge centre is at y 56.5 of 108 and the ink lands 4.1 dp below centre (1e85ea5).
- **The background is no longer flat** — `@drawable/ic_launcher_background` lifts `hud_bg` with a radial cyan glow (`hud_icon_glow` → `hud_icon_mid` → `hud_bg`) behind the dial, so the black tile has depth instead of looking like a dead screen (1e85ea5).
- **Themed icons still work** — `ic_launcher_monochrome.xml` carries the same path data in one colour, and `ic_splash.xml` (the in-app splash glyph) is the same mark scaled 1.55×, pivoting on the gauge centre rather than the canvas centre (1e85ea5).

**Why the old mark could not be saved** — measured, not judged: its 1.5–2.5 dp strokes are under one physical pixel on a 48 dp launcher tile, so at 28 px the ticks smear into a fringe and the needle disappears entirely. A gauge that only reads at 512 px is a poster, not an icon.

**How the design is kept honest** — `scripts/preview_icon.py` is now the single source of the icon: one spec entry generates all four vectors (`--write`), and the geometry is checked (`--check`) rather than eyeballed — nothing outside the 66 dp guaranteed-visible circle, 1.25 dp of air inside it, no stroke thinner than 3 dp, the air above and below the mark within a factor of two, one dominant weight and one secondary, the needle symmetric about its own axis with its tail inside the hub, and the redline meeting the dial at a shared endpoint. `--xml FILE` fails when a shipped vector drifts from the design, and `--write` refuses to emit a design that fails its own check. The four `drawable/ic_launcher_*.xml` / `ic_splash.xml` files are generated output — change the spec in the script, never the XML.

### V1.4.1 — The settings page on a phone: option lists that really open in the Android WebView

Everything in this release is on the config page and in the Android app: how settings are grouped, read and saved, and the dropdown lists that were invisible in the app on some phones. No firmware behaviour, no pins, no endpoints, no NVS parameters changed.

**Config dropdowns (issues #50, #58, #59, #60)**
- **The native `<select>` popup is gone** — every option list on the settings page is drawn by the page itself (`#sel-panel`), so the list keeps the dashboard's look instead of the phone's system picker, and the same markup behaves the same in a desktop browser (6c65d30, e86d1cc).
- **A list opens on its control, at its width** — the panel is anchored to the value box it belongs to and sized to it, flips above when there is no room below, and is clamped so it always ends up inside the visible area (fee85a0, e417ffc). Long option labels no longer push a settings card wider than the page (#60 follow-up).
- **Touch scrolling works and a dismissed list does not eat the next tap (#58, #59)** — the list scrolls with a finger, the panel closes on an outside tap, and the ghost click that used to land on whatever sat under the closing panel is swallowed (5571533). Picking an option fires the `input` event, so the choice reaches the autosave instead of sitting unapplied until the next field was touched (a22e08d).
- **Why the lists never appeared in the app (#60)** — measured on the reporting phone (Xiaomi, WebView 153) with the page laid out correctly at 380 × 801 CSS px: `1svh`, `1vh`, `1lvh`, `1dvh` and `1vmin` **all resolve to 0 px**, while `innerHeight` reports 801 and `100vw` reports 380. The panel's `max-height: min(280px, 60svh)` therefore computed to **0 px** and the box measured 120 × 2 px — a strip nobody could see, with the three options still in the DOM, which is why a blind tap on empty space still changed the value. Nothing else about the page was wrong, which is why it looked like an overlay or font problem for two rounds.
- **So the list is sized in px, from numbers the engine reports** — `--panel-max` is a plain `280px`, and `positionSelPanel()` writes `max-height`, `width`, `top` and `left` in px from `visualViewport`/`innerHeight`, with floors (120 px minimum height, 120 px minimum width) so a viewport reported as 0 can never collapse the box. `body { min-height }` uses a `--vp-h` property written in px at boot and on resize, because `100vh` is 0 there too — the pull-to-refresh distance used the same broken unit. No height-based viewport unit remains anywhere the option list depends on.
- **The box is read back instead of trusted** — after anchoring, the panel's real `offsetHeight`/`getBoundingClientRect()` are checked; if it came back under 40 px or off-screen it switches to a centred sheet layout and is placed again. The failure mode stops being "tapping does nothing", which is what this bug was. `?dbg=1` on the config URL logs the panel geometry on every open (`window.__selDbg(tag)` on demand) — the missing piece in the two earlier blind attempts.
- **No frosted glass on the list** — `backdrop-filter: blur(12px)` over a 75 %-opaque panel is replaced by a solid background. It was the standing suspect for #60 (a blurred translucent overlay can render empty in this WebView class), it costs nothing to remove, and it is one failure mode fewer.

**Settings page readability**
- **Cards regrouped, prose trimmed** — the settings cards are re-grouped, paragraph text cut, and card titles, notes and buttons unified in one style (ca971e5, eb1e1b7). Scrollbars are themed to the dashboard palette instead of the browser default (094e9a8). The page polls telemetry at 1 Hz rather than per-panel timers, and the power-off countdown is shown in seconds (eb1e1b7).
- **Small consistency fixes** — `WEATHER_LOCALE` is stored as text and the `(default)` marker is dropped from the *Italiano* option, "Connected" is no longer forced to caps, the Wi-Fi badge and the hidden-network add row line up with the rest of the card (6c65d30, 3355abb, e417ffc, 68f5e2d).

**Android app**
- **The WebView honours the page's own viewport (#50)** — `useWideViewPort` is now enabled (WebView's default is off, unlike a browser), so the config page is laid out at the device width — 380 CSS px on the reporting phone — instead of a 980 px canvas scaled to fit. Body-level overlays such as the option list were anchored against that phantom geometry (b9e36e0).
- **One abandoned file picker no longer kills the next ones (#49)** — the OTA upload and backup-import inputs share a single chooser callback; an abandoned attempt now resolves the previous callback with an empty result instead of leaving it pending, which used to make Chromium refuse every later chooser on the page (b9e36e0).
- **New launcher icon** — a stylized speed gauge replaces the placeholder mark (1d22469). `versionCode` 5 → 6 for the shipped debug APK.

**Reverted, and therefore not in this release** — the VLW font loader rewrite (25d9ae1), the overlay font-fallback / weather-card-margin / battery-axis changes (ccd062a, reverted in ad6294a) and the first attempt at dropdown anchoring, scrolling and picking (reverted in 8fe7d83) are all out; the symptoms they were aimed at remain open, and #60 is now closed without them.

**Size and tooling** — `RAM 24.3 %` (79,564 B of 327,680 B), `Flash 91.8 %` (1,744,531 B of the 1,900,544 B OTA slot, ~156 KB headroom). Firmware `1.4.1` signed for the cloud pull (`firmware.bin.sig`, verified with `scripts/ota_sign.py`).

### V1.4.0 — Input validation sweep, NVS discipline, receive-only GNSS, marine fuel sender and a trip-reset button

The issue-sweep release: 35 reported defects closed since V1.3.9, plus three user-facing features. No pin changes.

**New features**
- **Marine resistive fuel sender (#18)** — the fuel input is no longer demo-only. GPIO32 (ADC1_CH4) reads a resistive tank sender through the calibration table; `FUEL_OHMS_MIN`/`FUEL_OHMS_MAX` describe the sender's empty/full resistance, the ADC is characterised once at boot (`Fuel: raw … at E/F ohms`) and refuel detection works outside simulation.
- **Trip-reset button on GPIO25 (#17)** — debounced active-low input with internal pull-up resets trip distance, trip time, average speed and session max. The automatic refuel trip-reset is gone: a trip is reset by the button or the Web UI only.
- **DST rule selector (#22)** — `DST_RULE` picks `EU`, `US` or `none`, so zones whose summer offset is not simply base+1 h stop drifting an hour twice a year. `TZ_OFFSET_HOURS` is documented as the winter/base offset and is now bounded (#35).

**Config input validation**
- **Every numeric parameter has a band (#21, #20, #13, #34, #35, #36)** — 131 parameters carry an accepted range checked on read, on write and after an NVS load; out-of-band input keeps the last-good value and logs it. Includes the panel SPI clock (#13 — a 0 or oversized value blanked the ILI9488), backlight clamping through one shared helper (#20), `setCpuFreqMHz()` return checking (#34), `TZ_OFFSET_HOURS` bounds that previously overflowed the local-time maths (#35), and `TARGET_FPS` bounds that also retire a dead branch (#36). `scripts/verify_config_ranges.py` fails when a parameter is missing from the table.
- **Digit counts really are boundaries (#6, #7, #41)** — counts are clamped to the cell arrays that draw them (14 cells max), values are capped to what N integer digits can print, and an over-wide string drops leading characters instead of indexing a cell array at `-1`. `SAT_DIGITS` (1–3) is wired to the satellite readout (#41): value capped, erase box measured from the configured width.
- **WebUI limits are generated, not hand-maintained** — `scripts/make_webui_limits.py` regenerates `FIRMWARE_LIMITS` from `config.cpp` so a web input can never accept a value the firmware misuses.

**Weather city language**
- **City name follows `WEATHER_LOCALE` with no GPS fix** — with the GNSS dark the typed `WEATHER_CITY` is looked up on Open-Meteo's geocoding service (`geocoding-api.open-meteo.com`, keyless, plain HTTP) and the widget shows that place's name in the configured language (`Milan` → **Mailand** in German, `München` → **Monachium** in Polish). Candidates more than 150 km from the configured position are discarded — an un-hinted `Milano` search first hits Milano, Texas, 8,694 km away — a name the service does not know is kept exactly as typed, the lookup needs coordinates to anchor on, and the answer is cached per name+locale, so it is one extra request per change rather than per refresh. `WEATHER_CITY` itself is never rewritten. Spellings the panel font cannot draw (non-Latin locales) keep the typed name, and localized names are now cut on a character boundary instead of through a multi-byte sequence (`copyFixed` is shared with `ui.cpp`).

**Concurrency and shared state**
- **GPS read through a snapshot, not cross-core TinyGPS++ (#9)** — display and odometer paths read the mutex-guarded `g_gpsFix` copy; the TinyGPS++ objects belong to `gpsTask` alone. A weather fetch used to steal the odometer's pending fix mid-ride.
- **Odometer reads locked as well as writes (#14)** — the 8-byte `totalDistanceKm` is copied under `odoMux`, so telemetry can no longer show a torn value.
- **Weather text under `g_stateMutex` (#8)** — the display task copies the fixed-size weather fields under the lock instead of racing the fetch task (the `String` members are gone too).
- **`POST /api/config` no longer reconfigures live from the web task (#10)** — bus and CPU changes raised by a save are applied by the display loop, which owns the panel.
- **Task creation checked (#25)** — a `sensorTask`/`gpsTask`/`webServerTask` that cannot start is logged and retried with a smaller footprint instead of the dashboard silently showing zeros.
- **NTP no longer blocks the web server (#43)** — the post-Wi-Fi wait that froze every endpoint for up to 5 s is now a non-blocking settle poll.

**GNSS**
- **The link is strictly receive-only** — `ubxSend()`, the recovery-command path and the boot reconfiguration are removed. Nothing is ever written to the GNSS UART; the module is left exactly as configured and the dashboard only parses what it receives (the #11/#26/#39 recovery machinery goes with it).
- **UBX parser cannot desync (#33)** — a zero-length payload frame advanced the state machine wrongly and cost frame sync until the next NMEA line; the parser now consumes exactly one frame. `scripts/verify_ubx_parser.py` replays the 11 malformed cases, including the two that hung the parser.
- **Fix validity read correctly (#12)** — NAV-PVT fix state comes from the fix-validity flag, not the time-validity bit.
- **Boot RESET capture bounded (#39)** — the pre-reset serial capture buffer can no longer saturate before the command arrives.

**Power and uptime**
- **Power-sense blips don't park the GPS task (#26)** — `POWER_SENSE` LOW is debounced, and a real power loss sleeps 10 s instead of halting forever.
- **Stacks measured and sized (#27)** — `gpsTask`'s 1 KB buffer inside its 4 KB stack plus the snapshot path came within ~100 bytes of overflow; high-water marks are reported (`TASKS: gps high-water … bytes`) and re-sized on a half stack.
- **Overlay redraw actually gated (#15)** — the GPS debug overlay compared values that could never match and repainted every 500 ms; caching restores the intended cadence.

**Sensors and rendering**
- **Hall ISR no longer busy-waits (#30)** — the 1 ms width-qualification loop ran with interrupts disabled on the core driving the display; edges are stamped in the ISR and width-filtered on the task.
- **Fuel gauge cannot freeze on a bad table (#19, #4)** — out-of-order (E > F) calibration rows are repaired on load, and a reading outside the table clamps instead of sticking at a stale value.
- **No-data fuel readout (#16)** — a trip with no driving shows `0`, not the placeholder `99.9 km/L`.
- **Temperature marker cleanup (#29)** — the green `TEMP_WARN_GRN` marker (never stored, exported or exposed) is removed; the gauge fades blue → amber → red across the two remaining thresholds.
- **Digit renderers validate their input (#31)** — every digit loop resolves its character through `digitIndex()` before touching the 10-entry per-glyph metric tables; a non-digit skips the cell instead of reading out of bounds.
- **Text bounds contract documented (#44)** — `getTextBounds()` is advance-based by definition (`x1` always 0, `y1 = -baseline`); the `- x1` terms in the layout code are a documented slot, not a live offset.

**WiFi connectivity**
- **The search really walks the saved networks** — since the arduino-esp32 3.3.12 / ESP-IDF 5.5.5 core migration (V1.3.6), `esp_wifi_set_config()` returns `ESP_ERR_WIFI_STATE` while a connect attempt is in flight (`esp_wifi.h`: "ESP_ERR_WIFI_STATE: WiFi still connecting when invoke esp_wifi_set_config"), and the core auto-reconnects on its own by default (`STAClass::_autoReconnect = true`, `WIFI_REASON_NO_AP_FOUND` counts as reconnectable) — so a failed SSID leaves an attempt armed on that SSID forever. Every `WiFi.begin()` for the next saved network was refused: the STA config never changed, `WiFi.status()` never reached `WL_DISCONNECTED`, and the unit stayed pinned to the first network it tried (typically the primary), never reaching `WIFI_SSID_1…4`; a lost link was never re-searched either. The search loop now owns reconnects (`WiFi.setAutoReconnect(false)` plus a `WiFi.onEvent` handler), waits for the driver to report an attempt over before installing the next SSID, gives up on a dead network as soon as its `STA_DISCONNECTED` reason arrives instead of waiting out the 5 s window, and always restarts from slot 0 — which since the network picker landed below is *the network that connected last*, not a hand-picked primary. Verified by build and code review; the ESP-IDF rule is confirmed against the 5.5.5 headers and espressif/esp-idf#17484.
- **The search never expires — and there is nothing left to configure** — `WIFI_RETRY_MODE` and `WIFI_RETRY_SECONDS` are removed as parameters (NVS keys, WebUI controls and backup-template entries all gone): a cycle through the saved networks that ends without a join is followed by the next cycle after a 2 s backoff, indefinitely, and `STA_GIVEUP` is only ever reached when *nothing* is configured to search for. The old “stop after one cycle / search for a fixed time” options were the reason a unit could sit offline for hours after its router rebooted. The heartbeat line gains `sta=<phase>/<net>/<reason>` and `STA link lost (reason=…)` names the driver’s `WIFI_REASON_*` code, so a unit that will not join is diagnosable without reproducing it.
- **TX power was being set 16× lower than the setting claimed — now fixed at the module maximum** — `WIFI_TX_POWER_DBM` (−1…20, default 20) was passed straight into the `wifi_power_t` enum: that enum is **0.25 dBm steps**, not dBm (`WIFI_POWER_5dBm = 20`, `WIFI_POWER_8_5dBm = 34`, `WIFI_POWER_19_5dBm = 78`), so “20 dBm” selected raw value 20 = **5 dBm**, and the log agreed with the setting instead of the radio. The unit has been transmitting at ~3 mW, which also weakens probe and ACK power — a direct candidate for the `WIFI_REASON_NO_AP_FOUND` results on networks that are plainly in range. `WiFi.setTxPower(WIFI_POWER_19_5dBm)` is now compiled in (raw 78: `esp_wifi_set_max_tx_power()` accepts 8–78 on the classic ESP32; ESP32-WROOM-32 datasheet Table 17 quotes 19.5 dBm typ for 802.11b, 18.0 dBm for HT20 MCS0 — the PHY backs the PA off by rate itself), logged truthfully as `WiFi TX power: 19.5 dBm (raw 78, module maximum)`, and the slider is gone.
- **Networks added after boot are found without a reboot** — the search list was built once when the web task started, so a second or third SSID saved through the Web UI stayed invisible to the search until the next reboot (the config globals are pointed at, so editing an *existing* slot did take effect — only the list length was frozen). The list is now rebuilt at every search-cycle boundary, and boot logs the credentials NVS actually returned: `WiFi credentials from NVS: [0]=Home/pw set [1]=Cafe/pw set [2]=(no SSID)/pw empty …`.
- **Wi-Fi setup is now the phone flow: scan, tap, type the password once** — the Network panel no longer has ten SSID/password boxes labelled Primary and Fallback 1–4; it has **Scan Networks**, a signal-strength list of what the radio can hear, and **Forget**. `GET/POST /api/wifi/scan` serve a static 30-entry scan cache (no per-request heap, AGENTS §14) that is refreshed on request and after a failed search cycle; `POST /api/wifi/join` and `POST /api/wifi/forget` write the same five `WIFI_SSID`/`WIFI_PWD`…`WIFI_S4`/`WIFI_P4` slots the firmware has always used, so nothing about storage or the Android consumer changed. A tap on a stored network reconnects with its stored passphrase instead of blanking it, and a fifth network when all slots are full returns `status:"full"` and makes the user name which one may go — credentials are never silently displaced. Hidden networks keep an explicit add-by-name row, since a scan cannot see them — and that SSID box now carries an explicit `type="text"`, because an `<input>` with no `type` attribute never matches the `input[type="text"]` rule and rendered unstyled next to the styled password box.
- **The network that worked is tried first** — when a join succeeds, that SSID/password pair is rotated to slot 0 in RAM and NVS (`WiFi: <ssid> is now the first network tried`), and a lost link restarts at slot 0. “Primary” is therefore whatever this vehicle can actually reach, decided by the device instead of by whoever filled the form last. Joins are a handful per day, so the rewrite stays inside the NVS wear rule (AGENTS §12), and pairs that already match are not rewritten.
- **Longer, better-targeted connect attempts** — a per-network window of `WIFI_ATTEMPT_SECONDS` (default 12 s, was a hard 5 s) now covers the driver scan, association, handshake *and* DHCP, which is what a cold scan plus a slow lease actually needs; the attempt is still abandoned early when the driver reports a definite reason. The channel from the last scan of that SSID (if younger than 30 s) is passed to `WiFi.begin()`, so the driver starts on the right channel instead of sweeping 1–13 first — roughly 1 s instead of ~4 s for a join. When a whole cycle fails, one log line names what the radio could see (`WiFi scan (12s ago): D-Link627F3B -48 dBm ch6 …`), which settles “is it out of range or is it the password?” without a repro.

**OTA and NVS robustness**
- **One NVS session, one lock (#32)** — an RAII `NvsSession` holds `prefsMux` across the whole `begin()/end()` pair at all 13 call sites; every failed write is counted and reported (`Config save: 3 parameter(s) failed to reach NVS … they will revert on reboot`), the ambient-calibration endpoints answer `saved-ram-only`, and a boot that cannot read NVS no longer seeds factory defaults over an unreadable namespace.
- **That write reporting was itself inverted, and is now right** — `Preferences::put*()` returns the number of bytes written (`0` on failure, `1` for numerics, `strlen(value)` for a string), not an `esp_err_t`, and the #32 helper compared that count against `ESP_OK`. A genuine failure (0) therefore read as success — the silent loss #32 was raised to stop — while every successful write logged a bogus failure whose "error name" was the value's length (`NVS: write of WIFI_S1 failed (0xc)` for a 12-character SSID). The helper now takes the byte count (with a separate overload for the `bool`-returning `clear()`/`remove()`, plus an empty-string-aware variant so clearing an SSID is not a false alarm), failures log once with the key name, and a save answers `nvsErrors: N` / `nvsFailedKeys` / `nvsAvailable` so the Web UI names the keys that did not stick instead of showing "Configuration saved successfully".
- **The factory-default seed no longer erases the stored SSIDs** — `FACTORY_DEFAULT_JSON` carried all five SSIDs as empty strings, so any boot that found `CFG_VER < 5` cleared every saved network name in RAM and NVS (passwords were already left out). The `CFG_VER` stamp was written unchecked, so one lost stamp repeated that wipe on every boot: credentials had to be retyped each session and looked unsaved. WiFi credentials are now excluded from the seed — matching a Factory Reset, which deliberately puts them back — and the stamp is checked and logged when it cannot be stored.
- **The NVS budget is visible in the Web UI, not only the log** — boot logs `NVS 'nvs' N bytes: N entries used, N available, N free, N total, N namespace(s)` (and again after a save that failed), plus `WiFi credentials from NVS: [0]=Home/pw set [1]=(no SSID) …`, and `/api/health` now carries `nvs_bytes` / `nvs_entries_used` / `nvs_entries_available` / `nvs_entries_total` so the Performance panel → Memory & Storage shows a permanent `Settings storage (NVS 80 KB): 420 of 2520 entries used, 1974 available` line (amber under 15 % available, red under 3 %). The numbers are entry slots rather than bytes because slots are what runs out, and the read is throttled to one page-walk per 5 s. ESP-IDF tidies NVS inside its own write path and arduino-esp32 3.3.x exposes no public compaction call, so this is deliberately observation only.
- **The real cause of the lost WiFi saves: the NVS partition was full** — with `nvs` at 20 KB (5 pages, one always reserved for garbage collection) a unit reported `NVS has 1 free entries`, and the two writes that could not fit were `WIFI_SSID`/`WIFI_PWD` — **slot 0, the primary network**, which is why it looked hardcoded while a secondary slot saved fine when room happened to be free. Two changes, one layout and one behavioural:
  - **`nvs` is now 80 KB** (20 pages) in `partitions.csv`, taken from LittleFS (320 → 256 KB), which has held nothing since fonts moved into the binary. Offsets shift, so this only reaches a board through a wired re-flash — and OTA-updated boards keep the old table until they get one.
  - **A save now writes only what changed.** Every `CFG_*` parameter, the WiFi passwords and the fuel ramp are read back first and skipped when the value already matches. The old behaviour rewrote all ~200 parameters on every autosave; re-storing a string at a different length strands its old 16-byte items, and those can only be erased once a whole page holds nothing live — with ~200 keys spread over four usable pages that never happened, so stale items grew until the partition was full. This is also the wear rule (AGENTS §12) applied to the save path rather than only the odometer.
- **The BOOT-hold recovery gesture could be fired by a PC, and it took the odometer with it** — the gesture watched GPIO0 for 8 continuous low seconds, but GPIO0 is driven by the USB-serial adapter's DTR line through the auto-reset transistor, so any host holding DTR asserted (a serial monitor left open across a boot is enough) wiped the configuration eight seconds after every power-on, silently, with nobody near the board. Two resets were reproduced on the bench before the cause was found, and the same capture with DTR de-asserted boots clean. It is now a two-stage gesture — hold 4 s, **release**, hold 4 s again, all inside the first 30 s — which a stuck-low line can never satisfy, and every abort path logs its reason (`Factory reset aborted: BOOT was never released …`). A factory reset also no longer clears the `dashboard` namespace: recovering from a forgotten config PIN is no reason to erase the vehicle's lifetime mileage, and unlike the settings, an odometer cannot be re-entered from memory. Applies to all three reset paths (BOOT gesture, serial `RESET`, `POST /api/reset`).
- **Progress bar cannot divide by zero (#38)** — a zero or negative total in `updateOTAProgress()` raised an integer-divide panic in the ArduinoOTA callback mid-update.
- **Boot provenance complete (#42)** — every `esp_reset_reason_t` maps to a label, unmapped ones print their numeric id instead of `UNKNOWN`.
- **`/api/time` range checked (#40)** — only 2020–2100 epochs are accepted, so a typo'd timestamp cannot poison the NTP baseline.

**Size and tooling** — `RAM 22.2 %` (72,884 B of 327,680 B), `Flash 90.3 %` (1,715,375 B of the 1,900,544 B OTA slot, ~185 KB headroom). New checks: `verify_config_ranges.py`, `verify_ubx_parser.py`, `verify_fuel_ohms.py`, `verify_dst_rules.py`, and `make_webui_limits.py` for the WebUI `FIRMWARE_LIMITS` table.

### V1.3.9 — Signed OTA firmware, truthful version identity, hotspot password guard
- **Firmware signing (cloud OTA pull + LAN install)** — every image is verified against an ECDSA P-256 / SHA-256 signature (`firmware.bin.sig`, a sibling release asset) before `Update.end()` marks the new slot bootable, whether it was pulled from the cloud or pushed to `POST /api/ota` over the LAN. The public key is compiled in (`include/ota_pubkey.h`, generated by `scripts/ota_sign.py`); the private key stays on the signing machine (`keys/`, gitignored). Missing signature, wrong version or a tampered binary = update refused, current firmware untouched. See *Cloud OTA Pull & Firmware Signing* and *Signed LAN install*.
- **TLS is actually verified** — the pull used `setInsecure()`, which accepted any certificate. HTTPS pulls now validate the server against the CA bundle built into the core, and a rejected certificate is logged with the mbedTLS reason instead of looking like a dead server.
- **No resume while signing** — a signature covers the whole image, so a byte-range resume would skip bytes the hash never saw. A stalled signed pull discards the partial slot and restarts from byte 0.
- **One flash session at a time (#24)** — the 15-minute pull-overrun guard used to clear the "busy" latch while the first session still held the OTA slot open, letting a second pull write into the same slot. `Update.begin/abort/end` are now behind an interlock shared by the pull task and the Web UI upload; a reset with a session still open locks OTA until reboot.
- **Web OTA upload hardening (#28)** — uploads are bounded by the real OTA partition size, every `Update.write()` is checked, the session aborts on the first error, and a file that is too small or does not start with a plausible ESP image header is discarded instead of being activated and boot-looping the unit.
- **Version identity is the build, not NVS** — `FW_VERSION` in `src/config.cpp` is the compiled-in truth; the WebUI field is now a display/pull-test label (`VERSION_OVERRIDE`). The manifest's claimed version is no longer written to NVS, so a device can no longer report "up to date" with a firmware it never ran.
- **Boot provenance** — the `bootinfo` namespace records what was running before: `BOOTINFO: firmware v1.3.9 running (previous: 1.3.8)` after an update, plus `build_version` / `version_override` / `previous_version` in `/api/ota/check`.
- **Hotspot password guard (#45)** — an `AP_PASSWORD` of 1–7 characters was rejected by the ESP32 radio, so the config hotspot silently never came up (and the old password stayed in NVS). Short values are now refused with a log line and the default is restored; `WiFi.softAP()` failures are checked and logged; the WebUI warns while the default password is in use.
- Flash usage grows from ~84.7 % to ~88.6 % of the OTA slot (mbedTLS ECDSA/SHA-256 verification code); RAM is unchanged.

### V1.3.8 — Odometer accuracy: fusion double-count fix, GPS anchor fix, persistence and sensor hardening
- **Fusion double-count fixed** — in Sensor Fusion mode the distance source is chosen on the **wheel rolling state**, not on whether one 20 ms tick happened to catch a Hall pulse. Previously most 1 Hz GPS-fix ticks contained no pulse and ran the GPS distance branch *on top of* the Hall distance already counted in the other ticks, so the odometer grew up to ~2× at speed.
- **Stale GPS anchor fixed (the stop → big-jump symptom)** — the GPS distance branch consumed TinyGPS++'s one-shot `updated` flag before the anchor update could run, so while accumulating the anchor stayed pinned at the last stop: every fix re-added `distance(current → stale anchor)` (growing bursts) until the span passed the 500 m guard and the odometer froze mid-ride, releasing only with a jump after a stop. Fixes are now captured once per fix and the anchor advances on every fresh valid fix.
- **Odometer persistence hardened** — all writes to the shared `preferences` object (gpsTask 1 km saves, WebUI `POST /api/odo`, sleep/reboot save) are serialized by a dedicated `prefsMux` mutex; the save marker (`lastSavedOdo`) only advances when the NVS write actually succeeds.
- **GPS fix snapshot** — `gpsTask` publishes every fix once to a mutex-guarded snapshot (`g_gpsFix`); the odometer, weather fetch and debug telemetry all read that copy. Cross-task reads can no longer steal the odometer's pending fix (weather fetch used to) or tear 64-bit coordinates mid-write.
- **Standstill phantom-pulse guard** — the first Hall edge after a stop is credited only when a confirming edge arrives within the standstill window (one real revolution later). Parked ignition-EMI blips no longer creep phantom kilometers onto the odometer; real roll starts count exactly as before.
- **New diagnostics (log-only, nothing is auto-corrected)** — `ODO: <n> m fix jump rejected by 500 m guard` (rate-limited to 1/min) surfaces uncounted GPS teleport stretches, and `ODO drift: hall X km vs gps Y km (±N %)` warns when Hall and GPS disagree by more than 5 % over any 60 s window (wrong wheel circumference, tire slip or missed Hall edges).

**V1.3.8 re-release (same version string) — Hall speed stability with the engine running:**

- **Standstill EMI could still move the speedometer** — the Layer 3 purge wipes every trace of a stopped wheel, and that also disarms Layer 2 (which is conditioned on the rolling state) while the median window is left holding a single sample. Two ignition-EMI edges 12 ms…1.5 s apart therefore produced a *plausible* speed on a parked machine — 100 ms → 59 km/h, 300 ms → 20 km/h on a 1650 mm wheel — and the slew limiter then ramped up and back down through that bogus target, which is the "big number oscillates while stopped" symptom. With no hardware filtering between the sensor and GPIO33 this was reachable from ordinary ignition noise.
- **Layer 3b: confirmed-roll speed gate** — the Hall speed output now stays at 0 after a standstill purge until **3 consecutive accepted intervals agree pairwise within 2×**, the same physical bound Layer 2 already applies while rolling. A random EMI pair needs three mutually consistent intervals to get through, and one consistent pair is no longer enough. Cost: a genuine roll start is displayed two revolutions later (≈0.6 s at 12 km/h, ≈0.2 s at 30 km/h). Odometer credits are untouched, and the usable low-speed floor is unchanged — the 1.5 s standstill timeout already reports 0 below ~4 km/h.
- **Layer 1 window is now tunable and wider** — new `HALL_PULSE_MIN_US` (default **150 µs**, was hard-coded 25 µs, clamped to 10…1000 µs in the ISR). A real magnet pass is hundreds of µs wide — one revolution at 200 km/h is still 29.7 ms — while ignition transients ring and collapse in <10 µs, so 150 µs rejects them with an order of magnitude of physical margin. This is the first line of defence for an unfiltered sensor at the pin, and it is now a WebUI knob instead of a recompile.
- **`HALL_PERIOD_GUARD` is finally live** — the parameter, the NVS key and the WebUI control have existed since 1.3.2 but no code ever read them. It now rejects intervals longer than N× the last accepted one (the upper half of the behaviour the docs always described; the lower half remains Layer 2's fixed 1/2 bound). `1` = off.
- **Hall filter-chain counters + `HALL:` telemetry** — per-layer counters (edges, L1 rejects, debounce rejects, L2 rejects, guard rejects, purges, speed-path holds, accepted) with the resulting Hall and displayed speed are logged at 1 Hz for the first 5 minutes after boot and once a minute afterwards, so the whole chain is finally observable over serial.
- **NVS odometer save storm fixed** — the save marker advances only on a successful write, which left a failing `putDouble()` retrying every 20 ms odometer tick; flash writes suspend flash-resident code on both cores, so that stalls the dashboard. Retries are now floored at 30 s and the failure is logged (`ODO: NVS save failed`).
- **Re-release note** — the firmware version string stays `1.3.8`, so a cloud OTA pull manifest cannot distinguish this build from the original 1.3.8; flash it over USB or from the Web UI upload instead. The GitHub release assets were replaced with the re-release binaries.

### V1.3.7 — Hall 5-layer defense pipeline, anti-collapse baseline, slew-rate limiter, pure integer ISR, sensor fusion overhaul
- **Layer 1: ISR pulse-width qualification** — on `FALLING` interrupt, delays 25 µs and directly samples the GPIO33 input register; spark ignition EMI ringing (<10 µs) is dropped immediately before any timestamping or interval logic runs, while genuine wheel magnet pulses (>140 µs) pass through cleanly.
- **Layer 2: Anti-collapse timing baseline** — locks reference interval `hallStableIntervalUs` to verified wheel rotation; unverified spark bursts during deceleration cannot collapse the guard baseline or trigger false >200 km/h readings.
- **Layer 3: Hall standstill deadlock fix & history purge** — resolved the critical bug where starting from a stop rejected pulses and permanently deadlocked the Hall sensor at 0 km/h; implemented a two-stage state machine (`STANDSTILL_TIMEOUT_US = 1.5s`) that cleanly re-syncs timing and purges the history ring buffer upon stopping so no stale cruising speeds linger.
- **Layer 4: Physical slew-rate limiter** — caps speed rate-of-change to physical vehicle dynamics (max 60 km/h/s acceleration, 80 km/h/s braking); mathematically prevents multi-hundred km/h instantaneous speedometer jumps.
- **Layer 5: Sensor fusion outlier rejection** — in Dual Sensor Fusion mode, cross-checks Hall speed against GPS: if Hall exceeds GPS by >30 km/h with a solid fix, Hall reading is rejected as an EMI spike and GPS speed is displayed.
- **Pure integer ISR & hardware debounce** — 100% integer timestamping and period guard in the ISR with zero floating-point math, protecting hardware FPU registers from interrupt corruption; 12 ms ISR debounce (`DEBOUNCE_US = 12000UL`, ~495 km/h) rejects contact bounce.
- **Overdue deceleration decay** — dynamic braking decay engages only when a pulse is truly overdue ($dt > 1.5 \times \text{period}$), ensuring the speedometer glides smoothly to 0 km/h when stopping without oscillating or diving mid-rotation during active driving.
- **Responsive median filter ($W=3$)** — lightweight 3-sample median filter mathematically rejects isolated ignition EMI blips with only a single wheel revolution of lag, tracking brisk throttle roll-on in real time.
- **Dual sensor fusion overhaul** — holds a rock-solid 0.0 km/h at traffic lights (killing stationary GPS drift), displays immediately upon rolling, dynamically blends Hall and GPS confidence when cruising, trusts Hall during rapid throttle acceleration, and seamlessly falls back to GPS if the Hall sensor is disconnected while driving.
- **Speed Source selector & independent modes** — **Hall only** (0), **GPS only** (1), **Sensor Fusion** (2, default). Hall-only mode now correctly records session `maxSpeed` and odometer distance.

### V1.3.6 — arduino-esp32 3.3.12 (ESP-IDF 5.5.5) core migration
- **Core migration** — firmware now builds on arduino-esp32 3.3.12 (ESP-IDF v5.5.5) via the pioarduino community PlatformIO platform, pinned to exact release tag `55.03.312` in `platformio.ini`; the official SCons platform tops out at 2.0.17 (espressif/arduino-esp32#8606, platformio/platform-espressif32#1225).
- **3.x API changes** — LEDC backlight switched to the pin-based `ledcAttach`/`ledcWrite` API (same GPIO12, same 1 kHz 8-bit PWM), and the console is explicitly pinned to UART1 on GPIO1/GPIO3 (`Serial.setPins`) because 3.x moved the default console to GPIO26/27.
- **Capacitive fuel touch sensor removed** — the legacy RTC touch-pad driver cannot coexist with the new-generation touch driver of arduino-esp32 3.x (IDF 5.5 aborts on mixing), so the capacitive fuel sensor is gone. The fuel gauge pipeline (EMA filter, 20-point calibration table, ascending/resistive branch) is unchanged and now reads a neutral 0 — the gauge shows empty until a resistive fuel sender is wired to the reserved GPIO32 and the table re-fitted.
- **Build environment** — first build downloads the pinned platform release (full rebuild + xtensa 13.2 toolchain); pins, `partitions.csv`, NVS layout and library pins are unchanged.

### V1.3.5 — Compass/heading feature removed
- **Compass feature removed** — the dashboard is now screwed to the vehicle and cannot be rotated for auto-calibration, so the magnetometer compass is gone for good: QMC5883L driver, tilt-compensated heading math, heading-tape HUD readout, WebUI calibration workbench, the five `/api/compass/*` endpoints, and all related NVS parameters (`OFFSET_COMPASS_X/Y`, `SHOW_ELEMENT_COMPASS`, `COMPASS_DECLINATION_DEG`, `HEADING_DIGITS`, `COMPASS_CAL_*`, `COMPASS_TILT_COMP`).
- **Freed pins** — GPIO21/22 (former compass I²C bus) are now free.
- **Mobile WebUI fixes** — the Time Zone select no longer overflows the System & General card on narrow screens (it was sized to its longest option and the details box clipped its right edge), and the Advanced Mode toggle no longer overlaps the page title on phones (it now flows below the IP banner, centered).
- **WebUI source cleanup** — removed the browser "saved page" artifact (the `saved from` URL header) and the hardcoded `192.168.1.136` initial state from `webui.html`; the IP banner now starts from the always-true AP address and the live `/api/perf` value remains the source of truth.

### V1.3.4 — Refuel fix, mDNS rebind on reconnect, OTA check auto-retry
- **Refuel trip reset** — the automatic refuel reset (fuel rise ≥ threshold) now also clears `tripDistanceKm`, so the post-refuel average KM/L is no longer diluted against the pre-refuel trip distance.
- **mDNS rebind on reconnect** — the STA finalize latch is cleared on link loss, so a reconnect re-binds mDNS to the new DHCP IP (`dashboard-pp.local` no longer advertises a stale address) and re-arms the weather fetch; NTP stays one-shot.
- **OTA check auto-retry** — a throttled cloud update check now waits out its 1-minute limit and retries by itself, showing a live countdown in the WebUI instead of a frozen "waiting" message; the first check after boot always runs.
- **Configurable AP password** — new `AP_PASSWORD` param (default `12345678`) makes the `Dashboard_Config` SoftAP password user-settable in the WebUI (System & General → Wifi).
- **Thread-safe clock** — the shared local-time computation switched to `gmtime_r` (it is called from two cores).
- **Cleanup** — removed the dead 10px Conthrax VLW font (~10 KB flash; its path shimmed to the 4pt7b font) and a duplicate `otaMemReleased` extern.

### V1.3.3 — Crash forensics, safe-mode loop breaker, bad_alloc guards
- **Boot/reboot forensics** — new `/api/boot` endpoint exposes the reset reason, fast-reboot-storm state, last-reboot tag + heap, and the min-free-heap watermark since boot; every `ESP.restart()` site is now tagged so a crash vs. a clean reboot is diagnosable (a hard crash reads `PANIC`, a clean reboot reads `SW`).
- **Safe-mode loop breaker** — the heap-critical auto-reboot is gone: when memory-saver can't hold heap above ~16KB the device stays UP in its most-frugal state (mem-saver on, weather/TLS suppressed) instead of rebooting; only the OOM floor (`<8KB`) reboots, and never during a fast-reboot storm.
- **bad_alloc guards** — the 120px VLW reload and the speed-sprite build now pre-check the largest free heap block before allocating, so a fragmented heap degrades to the existing fallback instead of tripping the uncaught `new → bad_alloc → abort` crash.

### V1.2.7 — Fuel smoothing alpha + web UI reorganization
- **Fuel smoothing alpha** — fuel-level EMA smoothing alpha is now configurable live in the Fuel Sensor card (tune it without a reflash).
- **Web UI settings reorganization** — settings regrouped into the five card groups (System & General, WiFi and Connectivity, Display & Colors, Sensors Tuning, UI Layout); time, weather, auto-brightness, and fuel-alpha controls each moved to their correct home.
- **Factory-default seeding** — new `CFG_VER 5` factory-default seeding pulls initial values from `dashboard_backup.json` on first boot.
- **Configurable WiFi search policy** — new `WIFI_RETRY_MODE` (one cycle / fixed time / search forever) with auto-reconnect on lost link; the old "AUTO DISABLE WIFI" setting is removed (STA is always on).
- **Web UI cleanup** — removed the dead `buildPerfPanel` JS from the pre-gzipped webui.

### V1.2.6 — Dynamic weather widget layout
- **Weather widget layout** — temp/humidity/wind/sunset stats render with an equal-spaced layout, plus a quadratic city-name fade and an ASCII-safe degree ring.
- **Instant weather refetch** — saving a weather config triggers an instant refetch with a 2 s retry backoff.
- **Hung-fetch guard** — a 30 s guard kills stuck weather-fetch tasks.
- **Fixed-width source badge** — the speed-source badge (HAL / GPS / G+H) is now fixed-width so the layout doesn't shift.
- **Satellite-count badge** — satellite count renders as an icon + Conthrax 10px badge.
- **Budget optimization** — hidden UI elements now skip the frame budget calculation entirely.

### V1.2.5 — PROGMEM fonts + weather geocoding
- **PROGMEM VLW fonts** — all VLW fonts (10/16/28px) streamed from PROGMEM headers (zero DRAM per glyph), generated from the `.vlw` sources by `scripts/vlw_to_header.py`.
- **Ghost-digit time/date** — fixed-slot ghost-digit rendering for the time/date row, with a configurable `SH_GHOST` alpha.
- **NTC temp EMA smoothing** — smooths the sidebar temperature and kills the flicker.
- **Satellite GPS icon** — a satellite-count GPS icon.
- **Configurable weather city language** — new `WEATHER_LOCALE` param.
- **Factory reset** — now preserves WiFi credentials across resets; the hardcoded WiFi password default is removed.
- **GPS-geocoded weather city** — the weather city is geocoded from the GPS position, with a configurable fetch interval.
- **Day/night weather icon** — real sunrise/sunset-based day/night icon.
- **Dropped** — web config PIN auth and legacy pt7b font fallbacks.

### V1.2.1 — Low-RAM overhaul
- **Zero-DRAM 120px font** — the 120px speed digit font is now a PROGMEM header (no DRAM).
- **Pre-gzipped webui** — the webui HTML is pre-gzipped, slashing the config-page transfer by ~75 KB of flash.
- **Fixed char buffers** — all config `String`s converted to fixed char buffers (no per-request heap allocation).
- **8-bit grayscale speed sprite** — the speed sprite is now true 8-bit grayscale, fixing the AA snow-edge artifacts.
- **Web watchdog auto re-arm** — the web watchdog auto re-arms 3 min after a boot-storm disarm.

### V1.2.0 — Cloud OTA pull hardening
- **Resumable TLS downloads** — OTA pulls now resume on TLS failures.
- **Static 32 KB pull task** — the OTA pull runs in a static 32 KB task.
- **Flash-safe reboot** — the streaming bar is capped so only verified flashes reboot; the web loop yields the radio during flash.
- **Manifest phase scoping** — the manifest phase is scoped to compact heap before the handshake; a 1-min recheck throttle.
- **VLW120 font alloc crash-guard** — the 120px font allocation is crash-guarded (mem-saver safe).

### V1.1.6 — Open-Meteo weather widget + task-level CPU isolation
- **Open-Meteo weather widget** — live weather widget (city, lat/lon, refresh interval, locale, day/night icon) fetched by a dedicated Core-0 task.
- **GNSS task quarantine** — GPS parsing quarantined into its own Core-0 task (below the WiFi stack), with bulk `readBytes()` ring drain and a 1024 B/tick cap (the per-byte read cost was ~920 µs).
- **Sensor task** — moved back to Core 1 beside the display.
- **Frame-budget deferral** — frame-budget deferral so the display never blocks on network I/O.

---

## License & Credits

Designed and engineered by **alefinot**.

- Built using [LovyanGFX](https://github.com/lovyan03/LovyanGFX) for high-speed SPI display driving.
- GPS parsing powered by [TinyGPSPlus](https://github.com/mikalhart/TinyGPSPlus).
- Configuration engine powered by [ArduinoJson](https://arduinojson.org/).

*Copyright © alefinot — Dashboard++ for ESP32*
