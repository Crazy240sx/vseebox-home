# vSeeHome

A simple dark home screen for Android TV boxes, meant for the vSeeBox V6 Plus and V5 Pro.
Status: 1.5.2. Tested on a V6 Plus (Android 14) and a V5 Pro (Android 12).

- Shows only the apps listed in `config.json`, plus any you add on the box.
- Everything else is under **All apps**. Hold OK on an app to add it to the home screen or take it off.
- **Original home screen** opens the one that came with the box. Nothing is removed or disabled.
- It only opens apps that are already installed. It contains no streaming apps or sources.

- **Settings** opens a page with the box's own settings, light or dark mode, dimming, **Set as home** and **Box info**.
- On the V6 Plus the Home button always opens the original screen. To start on this one, use
  Launcher settings > Startup App there; Hot Keys can give a color button the same job.
- **Start** (on the Settings page) opens any app you pick, or the last one used, on top of this screen when the box
  powers on, once it is online. Leaving that app lands here. Needs Startup App set to vSeeHome.
- **Setup help** shows the steps for Startup App. It appears by itself on a first install.
- **Box info** lists the model, Android version and app package names, for writing `config.json`.
- **Memory cleanup** closes background apps on Android 13 and older. Android 14 blocks that, so there it
  opens the original home screen instead. If `memoryShortcuts` in `config.json` lists a cleanup screen
  (`package/class`) that the box openly offers, the tile opens that directly.
- **Dim loading** (off by default) lays a see-through dark sheet over the screen while an
  app starts. You choose how dark and for how long. The apps themselves are not changed.

## First install

Simple steps to share: https://crazy240sx.github.io/vseebox-home/ (Downloader code 9295748)

Copy the APK from the latest release to a USB stick and open it in the box's file manager. For a KVM that
can mount disk images, the 1.0 release also has `vSeeBoxHome-usb.img`, a USB stick image holding the APK.

## Updating boxes

- **Layout:** edit `config.json` on `main`. Boxes check when the home screen opens, at most every hour, or when you press **Update**.
  `home` takes app names as shown on the box, or package names.
- After each power-on the app looks for a new version once the box is online, and shows a message only if there is one.
- **App:** build with a higher `-VersionCode`, attach the APK to a GitHub release, then set
  `versionCode`, `apk` (the release download address) and `sha256` in `version.json` on `main`.
  Pressing **Update** on a box then checks, downloads and installs in one go. Android checks the
  signature and may still ask for confirmation. The app reopens by itself if it is the home screen
  or may display over other apps.

## Building

The icon and tile images are drawn from the SVG files in `art`.

Windows, JDK 17, and Android SDK platform 35 with build-tools 35.0.0:

    .\build.ps1 -VersionCode 1 -VersionName 0.1 -Sdk <sdk folder> -KeyDir <signing folder>

The signing folder holds `release.jks` and `password.txt`. Never commit it. Android only accepts
updates signed with the same key.
