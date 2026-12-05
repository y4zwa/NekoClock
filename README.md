# NekoClock

Animated clock widget for Android: pixel girls hold the current time.
Sprites come from [Moe-Counter](https://github.com/journey-ad/Moe-Counter) (MIT).

[Русская версия](README.ru.md)

| Settings | Widget |
|:---:|:---:|
| ![settings](docs/app.jpg) | ![widget](docs/widget.jpg) |

## Features

- `HH:MM` or `HH:MM:SS`; every digit is an animated sprite.
- Animation speed 0.5×–3× (0.75× by default), colon on/off, animation on/off.
- Scale: auto-fit to the widget or a fixed 1×–6×; every widget instance scales on its own.
- Material 3 settings screen with a live preview; English/Russian UI (**LANGUAGE** section).
- The clock keeps running in the background; the foreground-service notification is hidden by default.
- Android 8.0+ (API 26). No dependencies, ~250 KB APK.

## Install

1. Download `NekoClock-1.0.0.apk` from [Releases](../../releases/latest).
2. Install it (allow installation from unknown sources).
3. Open NekoClock and tap **Add widget**.
4. Set **Background work → allowed** so Android does not stop the animation.

## Build

Windows, JDK 17, Android SDK (build-tools 36.0.0 + platform android-36), Python 3.

```powershell
$env:ANDROID_SDK_ROOT = 'C:\path\to\android-sdk'
$env:JAVA_HOME = 'C:\path\to\jdk17'
pwsh -File build.ps1
```

`aapt2` on Windows writes asset paths with backslashes, so `tools/inject_assets.py` repacks them.
The signing key is not in the repository; the script creates a local dev key on first run.
Release APKs are signed by the author's key.

## How it works

`RemoteViews` cannot animate images or run a timer, so a foreground service composites the sprite
frames and pushes bitmaps into the widget. Updates are split into small Binder transactions
(~400 KB) so a full six-digit clock never hits the ~1 MB transaction limit; the service pauses
when the screen is off and revives after boot, an app update or a 15-minute watchdog.

## License

MIT — see [LICENSE](LICENSE). The sprite art is from Moe-Counter (MIT).
