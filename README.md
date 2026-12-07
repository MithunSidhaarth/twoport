# TwoPort

A small Android app (React + Capacitor). You enter a URL in two parts: a visible one and a hidden one. Each has its own Open button and opens its own page.

- **01 Visible**: a plain field.
- **02 Hidden**: masked as dots. REVEAL fades the real text in, MASK hides it again.
- Nothing is saved. There is no history, no storage, and no logging of either URL.

## Run it

Needs Node 18+.

    cd app
    npm install
    npm run dev                 # web preview, opens pages in an in-app frame

Some sites block being shown in a frame, so the web preview can show an error for them. On Android the real browser view is used.

## Build the Android APK

Needs JDK 17 and the Android SDK.

    cd app
    npm install
    npm run build
    npx cap add android         # first time only
    npx cap sync android
    cd android && ./gradlew assembleDebug

The APK is at `app/android/app/build/outputs/apk/debug/app-debug.apk`. A prebuilt debug APK is attached to the latest release.

## Notes

The hidden field hides the link on screen only. It is not encryption.

Built with AI assistance.
