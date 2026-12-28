# Catima Plus

Catima Plus is a fork of [Catima](https://github.com/CatimaLoyalty/Android) with additional card types and settings.

## Differences from Catima

- **Web cards**: open a website in an embedded WebView with login support, element picking and element blocking.
- **API cards**: send an HTTPS request, extract a value (JSON path, regex or raw response) and render it as a barcode; request secrets are encrypted with Android Keystore.
- **App cards**: shortcut to an installed application with an editable Intent URI.
- **Backup**: export and import include WEB/API/APP card configurations and WebView authorization (cookies and localStorage/sessionStorage).
- **Card icons**: built-in icon templates, app icons for APP cards, and custom icon images.
- **Sorting**: manual card ordering with drag and drop; starred and archived cards stay in their own groups.
- **Brightness**: optional increased screen brightness for cards and barcodes without lowering an already-brighter system setting.
- **Floating icon**: quick access to Catima Plus over selected applications.
- **Design**: card colors use the Material Design 3 palette.

## Build

```sh
./gradlew assembleFossDebug
```

## License

Catima Plus is licensed under GPLv3+. Original Catima copyright © Sylvia van Os and contributors.
