# Rabbit Ears for Android TV
The [Rabbit Ears](https://github.com/rabbitears-media/server) server as an
Android TV app, for NVIDIA Shield TV and other Android TV devices, the way
Plex Media Server runs on Shield.

------------------------------------------------------------------------
## How It Works
- The app packs the server release `server-version` names, cross-compiled for
  Android by `scripts/server.sh` with the NDK, as `librabbitears.so` for
  arm64-v8a and x86_64 (emulators). Android runs an app's executables only
  from its native library folder and under `lib*.so` names.
- A foreground service runs the server as a child process on port 8477 for as
  long as the service runs, and restarts it when it exits on its own, leaving
  it stopped after five quick exits in a row. It holds a wake lock, so the
  server answers with the screen off, and a Wi-Fi multicast lock, and
  advertises the server as `_rabbit-ears._tcp` through Android's DNS-SD, in
  place of the `dns-sd` or Avahi the server uses elsewhere.
- The server keeps its database and data in the app's private files folder,
  and its temporary files in the app's cache.
- The screen shows the server's address, state and log, Start or Stop, Start
  when the device starts (on by default), and Allow access to all files: the
  server reads libraries by path, which needs All files access. Where Settings
  has no screen for it, `adb shell appops set
  enterprises.legitimate.rabbitears.server MANAGE_EXTERNAL_STORAGE allow`
  grants it.
- The server runs `ffmpeg` and `ffprobe` by name: the service links the
  `libffmpeg.so` and `libffprobe.so` a build packs into a folder first on the
  server's `PATH`.
- `make smoke` installs the debug APK on the one running emulator or device,
  starts the server from adb and waits for its health, then reboots it and
  waits again. CI runs it on an Android 11 x86_64 emulator, Shield's Android.
- `make deploy` tags `main` `v<M.m.N>` once CI is green there. The tag's
  release job publishes the APK, signed with the upload key, and the
  changelog's new entries as a GitHub release.

Limitations: no build packs ffmpeg yet, so the server cannot probe, scan or
transcode. The server does not build for 32-bit ARM, so devices with a 32-bit
userspace, such as the 2019 Shield TV (not Pro), cannot install the app. The app is not on Google Play, which allows All files access for
no media app.

------------------------------------------------------------------------
## Requirements
- macOS with Homebrew, `make` and `git`.
- JDK 21, the Android SDK and NDK, Go, Node and shellcheck, which `make deps`
  installs.

------------------------------------------------------------------------
*End of README*
