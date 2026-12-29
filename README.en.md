# eDash 2.1

[Русский](README.md)

Turn an Android 10+ phone or tablet into a digital dashboard. One APK supports two connection modes and 14 landscape layouts. Try the gauges in Demo without connecting a car.

| Mode | Adapter | Data source |
| --- | --- | --- |
| BMW | VAG KKL over USB OTG | KW71 with experimental Bosch 3.1 Ratio and 3.31 maps |
| OBD2 | ELM327 over Bluetooth Classic | Mode 01 PIDs supported by the vehicle |

## What's new in 2.1

- The top bar keeps **All parameters**, **CHECK ENGINE**, the adapter button and a **settings gear** visible in every layout.
- **Поля** (Fields) lets you choose three or four readouts. eDash saves your choices separately for each layout and BMW map or OBD2 mode. The main gauges keep their original functions.
- **Все параметры** (All parameters) shows live values and smoothed update rates in Hz. In OBD2 mode the list adapts to the ECU's supported PIDs after connection.
- KW71 requests a single RPM byte at 00 CF or 18 8B. If the ECU rejects the request or returns an unexpected format, eDash falls back to block reads. After a timeout it reconnects using block reads. On a Bosch 402, compare intervals between successive `01 01 00 CF` requests with the previous `01 10 00 C0` intervals in your CSV logs. Actual rates depend on the adapter and ECU.
- After an I/O failure, eDash retries the connection up to twice at 2.5-second intervals.

## Getting started

The interface is in Russian. Tap the gear in the upper right to open **Настройки** (Settings).

1. Choose **Дизайн** (Layout) to preview the gauges. The app starts in Demo.
2. Select **Протокол** (Protocol) and choose BMW or OBD2. Changing protocols disconnects the adapter and returns to Demo.
3. For BMW, connect the KKL cable, choose **Карта** (Map), tap **USB KKL** and grant USB access. Start with 3.1 Ratio for Bosch 0 261 200 402.
4. For OBD2, pair the adapter in Android Bluetooth settings, tap **ELM327** and select it by name and address. BLE and Wi-Fi adapters are unsupported.
5. To reconnect with saved settings, select **Демо → Авто** in Settings. Check the connection status and allow location access for GPS speed.

## Available readings

| Source | Examples |
| --- | --- |
| BMW 3.1 Ratio | RPM, coolant and intake temperatures, ignition advance, load in ms |
| BMW 3.31 | RPM, coolant temperature, oxygen sensor voltage, throttle position, system voltage, air flow |
| OBD2 | RPM, speed, coolant, intake and oil temperatures, throttle, oxygen sensor voltage, fuel level, intake and atmospheric pressure, air flow, voltage, load and ignition advance |

OBD2 boost in bar is the difference between intake pressure (PID 0B) and atmospheric pressure (PID 33) in kPa divided by 100. Negative values indicate vacuum. Oil pressure and live misfire counts are unavailable. CHECK ENGINE can read stored P0300–P0308 codes.

BMW uses GPS for the speedometer. OBD2 uses GPS when ECU speed is unavailable. Phone sensors measure acceleration. A dash indicates missing or stale data. Gauge animation can be smoother than the ECU update rate.

BMW maps are experimental. The same byte can mean different things on different ECUs. KW71 uses slow initialization at address 0x10 via USB BREAK followed by 9600 baud communication. The app has no separate L-Line control.

## Layouts

- Sport, Classic, Night, OEM+, Rally and Telemetry
- eDash Classic and Racing
- BMW Live Cockpit, Live with RPM history, M Track and M Sport
- Audi RS Performance and Virtual Cockpit

Changing layouts keeps the selected protocol.

## Faults and logging

**CHECK ENGINE** reads stored faults or shows an example in Demo. Choose **Настройки → Экспорт CSV** to save a copy of the active protocol's log.

Each protocol keeps the latest 10,000 entries in private app storage. New entries are saved every 15 seconds and when the connection stops. Exports can span multiple sessions. Each row contains milliseconds since phone boot, the command and response bytes. The time counter resets after a reboot. Rows marked `#KW71` describe connection and polling events.

## Build and install

Use JDK 21, Android SDK Platform 35, Build Tools 35.0.0 and the [usb-serial-for-android 3.9.0 source](https://github.com/mik3y/usb-serial-for-android/tree/v3.9.0).

```sh
export ANDROID_HOME="/path/to/android-sdk"
export USB_SERIAL_SRC="/path/to/usb-serial-for-android-3.9.0"
./build.sh
adb install -r build/eDash.apk
```

The default SDK location is `.build/sdk`. The library defaults to the `usb-serial-for-android-3.9.0` directory under the SDK. Enable USB debugging and authorize the computer on the phone for ADB installation.

Back up `build/debug.keystore` outside Git before cleaning the build directory. With the original signing key, package `local.e36dash` updates E36 eDash in place. The former `local.e36dash.obd2` app remains separate and its settings are not migrated.

See [Android sources](src/local/e36dash) and the separate [E36Diag macOS project](https://github.com/marschak/E36Diag).
