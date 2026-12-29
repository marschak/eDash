# eDash

[Русский](README.md)

One Android 10+ dashboard app with 14 landscape layouts. Start in Demo, choose a design and select **BMW** or **OBD2**. Switching protocols disconnects the adapter and returns to Demo.

- **BMW** uses KW71 over USB OTG and VAG KKL. For Bosch 402 start with the experimental 3.1 Ratio map. Tap USB KKL and grant USB access. Speed comes from GPS.
- **OBD2** uses Bluetooth Classic. Pair the ELM327 in Android settings and select it in the app. Available readings depend on supported PIDs. GPS provides fallback speed.

Use CHECK ENGINE to read faults. Export CSV before closing the app. Each protocol keeps up to 10,000 records in memory.

## Build

Use JDK 21, Android SDK Platform 35, Build Tools 35.0.0 and [usb-serial-for-android v3.9.0](https://github.com/mik3y/usb-serial-for-android/tree/v3.9.0). Set ANDROID_HOME and USB_SERIAL_SRC to the SDK and library roots.

```sh
./build.sh
adb install -r build/eDash.apk
```

Keep a backup of `build/debug.keystore` outside Git. With the original signing key this updates E36 eDash. The former OBD2 package remains separate.
