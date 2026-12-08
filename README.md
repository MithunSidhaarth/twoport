# TwoPort

An Android app that shows every link in two parts: the part you see, and the part that stays sealed.

For `https://bagalwale.com/coins/report.php` it shows

```
https://bagalwale.com/ ▒▒▒▒ /report.php
```

The site and the page you're opening stay visible. The folders in between (`coins`), and anything after a `?`, are covered by a security-tint pattern, like the inside of a window envelope. Opening the link still uses the full address.

![TwoPort screens](docs/mockups.png)

## Download

**[release/TwoPort.apk](release/TwoPort.apk)** (165 KB, Android 7.0 and newer, signed)

Project report (PDF): **[docs/TwoPort-Project-Report.pdf](docs/TwoPort-Project-Report.pdf)**

Copy it to a phone, tap it, and allow installs from that app when Android asks. Play Protect may warn because the app isn't from the Play Store; choose *Install anyway*.

SHA-256: `6b4a13a09f09f7223caecbcdd1c129d9d2a2d3276ee74f8374be0a9ab6d92802`

## What it does

- **Splits the link.** Scheme, site and the last page stay visible. Folders between them, the query and fragment, and any `user:pass@` login are sealed.
- **Reveal for 8 seconds.** The tint wipes away to show the full link, then seals itself again. Leaving the app seals it at once.
- **A built-in browser.** Every link opens as a tab inside TwoPort, never in Chrome, so no other app ever displays the full address. The address bar shows the sealed form (`bagalwale.com/•••/report.php`); tapping it shows the full URL for 8 seconds. Up to 12 tabs, a tab switcher, new-window links open as tabs, uploads and downloads work in the app, and Back on a tab's first page closes it.
- **Recently opened.** The last five links, stored only in sealed form. The full link is kept in memory for the current session and never written to storage.
- **Honest errors.** If a page really can't load, the tab says why (for example `net::ERR_NAME_NOT_RESOLVED`). A bad TLS certificate is refused, never bypassed.

## How the split works

| Part | Example | Shown |
| --- | --- | --- |
| Scheme and site | `https://bagalwale.com` | Visible |
| Folders in between | `coins` | Sealed |
| Last layer (the page) | `report.php` | Visible |
| Query and fragment | `?user=42&token=…` | Sealed |
| Login in the URL | `user:pass@` | Sealed |

Only `http` and `https` links are accepted. Parameter names that usually carry secrets (`token`, `key`, `session`, `sig`, `otp`, …) are flagged by name; values are never shown.

## Repository layout

```
web/index.html                         The whole app as one self-contained page (HTML, CSS, JS, fonts)
android/java/.../MainActivity.java     The in-app browser: tabs, sealed address bar, JS bridge
android/AndroidManifest.xml, res/      Manifest, theme, icon
android/build.sh                       Builds release/TwoPort.apk
release/TwoPort.apk                    Signed APK
```

The Android app loads `web/index.html` as its home screen and opens links in native WebView tabs. `web/index.html` also works on its own in any browser; there, links open in a normal browser tab, which shows the full address.

## Build

Open `web/index.html` in a browser to try the screens. To build the APK, see the header of `android/build.sh`: it compiles the Java code against the Android API 30 jar with `javac` and `dx`, packages resources with Apktool and signs with uber-apk-signer. No Gradle or full Android SDK needed.

## Privacy and its limits

The full link lives only in app memory. Storage gets the sealed form only (id, sealed text, site, time). Backups are off and the WebView does not save form data.

Sealing hides the path from **people looking at the screen**. It does not hide it from the network, the server's logs, or someone inspecting the app's traffic. If the files under `/coins/` must stay private, protect them on the server (a login or signed links).

## Design

Light paper background, printing-ink text, a security-tint blue for sealed parts and one ultramarine for actions. Archivo for headings, Martian Mono for addresses. Both fonts are embedded under the SIL Open Font License.

## Status

Tested in headless Chrome at phone and desktop sizes. The Java code compiles against the Android API and the APK is verified (structure, zipalign, v2 and v3 signatures). Not yet run on a physical phone.

The earlier React + Capacitor version is kept at tag [`v1.0.0`](../../tree/v1.0.0).

Built with AI assistance.
