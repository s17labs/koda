# ❯_ Koda
> Editing made easy

**[Koda](https://s17labs.github.io/koda) is a clean, lightweight text editor for Android.**

Built for focused writing and coding sessions with multi-tab editing, smart file workflows, and a polished dark interface.

## Features

- **Multi-tab editing** — Work with several files at once without breaking your flow. Unsaved tabs are restored on relaunch, even after process death.
- **Find & Replace** — Case-insensitive find next with wrap-around and match count, replace current match or all.
- **Undo & redo** — Grouped history that undoes like you type, from the edit menu.
- **Line numbers & status bar** — Optional gutter plus line, word and character counts. Hidden on the start screen.
- **Recent files** — Reopen the last 10 opened or saved files from the menu.
- **File management** — Create, open, save, and save-as with smart auto-naming.
- **Unsaved changes detection** — Get prompted before closing or switching away from modified files.
- **Customize editor** — Choose font family, size, line wrap, auto-save, and default save folder.
- **Editor scrolling** — Scroll vertically through documents and horizontally through long lines when line wrap is off.
- **WakeLock support** — Keep your screen on while writing or reviewing long documents.
- **Language support** — Available in English and Slovak (Slovenčina).

## Screenshots

| Start | Editor | Settings |
|---|---|---|
| <img width="270" alt="Koda start screen" src="website/assets/start.png" /> | <img width="270" alt="Koda editor with line numbers and status bar" src="website/assets/editor.png" /> | <img width="270" alt="Koda settings" src="website/assets/settings.png" /> |

Dark theme designed for clarity.

## Download

Get the latest APK from [GitHub Releases](https://github.com/s17labs/koda/releases): `arm64-v8a` for most current devices, `armeabi-v7a` for older 32-bit devices. Requires Android 8.0 or newer.

Release APKs are signed with the public key committed in this repository, so anyone can produce a build Android accepts as a Koda update. Only install Koda from this repository's releases.

## Getting Started

```bash
git clone https://github.com/s17labs/koda.git
```

Open the project in Android Studio with JDK 17 and Android SDK 33, then build and run on an Android 8.0 (API 26) or newer device or emulator.

```bash
./gradlew assembleDebug testDebugUnitTest
```

See [editor and settings](docs/editor-and-settings.md) for the current controls and [CONTRIBUTING.md](CONTRIBUTING.md) for build and device-test instructions.

## Tech

Kotlin · Android SDK 33 (minSdk 26) · Gradle with Kotlin DSL

## Contributing

Want to contribute? See [CONTRIBUTING.md](CONTRIBUTING.md) for details, including translation guidelines.

## License

Koda is open source under the [MIT License](LICENSE).
