# eDash

[Русский](README.md)

| App | Connection | Features |
| --- | --- | --- |
| E36 eDash for Android | USB OTG and KKL, KW71 | BMW E36 dashboard, GPS speed, G-meter, fault reading, and CSV export |
| eDash OBD2 for Android | ELM327 Bluetooth Classic | RPM, speed, coolant temperature, throttle, oxygen sensor voltage, and fuel level where supported by the ECU |

Both Android apps can be installed side by side. They offer 14 dashboard layouts and Demo and Auto modes. Some Bosch 402 channels still need decoding. An Audi A4 B8 test captured RPM, speed, coolant temperature, and throttle. The recording did not contain fuel level.

## Build for Android

Install a JDK, Android SDK Platform 35, and Build Tools 35.0.0. Clone [usb-serial-for-android v3.9.0](https://github.com/mik3y/usb-serial-for-android/tree/v3.9.0). Set `ANDROID_HOME` to your SDK directory and `USB_SERIAL_SRC` to the library checkout.

```sh
./build.sh       # build/E36-eDash.apk
./build.sh obd2  # build/obd2/eDash-OBD2.apk
```

The minimum version is Android 10. For OBD2, pair the adapter in Android Bluetooth settings and select it in the app. Speed comes from OBD2 with GPS as a fallback. Fuel level is shown as a percentage when the ECU supports PID `01 2F`.

The build defaults to `.build/sdk` and `.build/sdk/usb-serial-for-android-3.9.0`. Environment variables take precedence. Keep `build/debug.keystore` and `build/obd2/debug.keystore` outside Git and preserve them for updates to existing installations.
