# Shopping List

> [!IMPORTANT]
> **This entire repository, including the application, design, tests, documentation, and deployment setup was made with AI.**

Shopping List is a private companion for planning groceries, scanning products, and keeping a
useful record of each shop. It is a native app for iPhone and Mac (Swift 6, SwiftUI) and for
Android (Kotlin, Jetpack Compose). Lists can stay on the device, or sync through Shopping List Cloud,
Bring, Mealie, or your own Shopping List Server.

## Repository layout

- `apple/`: the iPhone and Mac app, its tests, Maestro flows, App Store listing, screenshots and
  scripts.
- `android/`: the Android app, its tests and Maestro flows.
- `assets/`: the grocery icons both apps ship with.
- `mocks/`: the local provider server both apps' end-to-end tests use.
- `.env` (not committed, see `.env.example`) stays at the repository root for both apps.

## Features

Both apps have the same screens and features:

- Multiple shopping lists, shown as rows or tiles, grouped by aisle with category colours; items
  glide into their category when it arrives
- Fast manual entry and EAN-8, EAN-13, UPC-A and UPC-E barcode scanning
- Multilingual grocery categorization with typo-tolerant matching, and grocery icons with an
  initial-letter fallback
- Product data from Open Food Facts and its sister databases (brand, quantity, stores, type), in the
  product language you choose, plus custom labels for barcodes no database knows
- One-Tap Shopping: tap an item to check it off, with Undo
- Stores, multi-list shopping trips, reversible purchases and a deletable history
- Offline or online, chosen on first launch. Offline keeps lists on the device. Online moves them to
  Shopping List Cloud, a free hosted Shopping List Server, with Share with Family (households and
  invite links), backup, and MCP for AI assistants
- Live updates from Cloud and Shopping List Server while the app is open
- Sync of individual lists with Bring, Mealie, or a self-hosted
  [Shopping List Server](https://git.benn0r.cloud/benn0r/shopping-list-server); the server's icons
  and categories replace the app's own matching
- 15 languages: English, German, French, Italian, Spanish, Portuguese (Portugal and Brazil), Dutch,
  Danish, Swedish, Norwegian, Finnish, Polish, Japanese and Croatian

Cloud accounts use Sign in with Apple on iPhone and Mac, and Google sign-in on Android.

## Screenshots

| Shopping list | Barcode scanner |
| --- | --- |
| <img src="apple/screenshots/ios-shopping-list.png" alt="A grocery list displayed as category-coloured tiles" width="320"> | <img src="apple/screenshots/ios-scanner.png" alt="Barcode scanner with a fictional product and barcode in the camera frame" width="320"> |
| <img src="apple/screenshots/ios-product.png" alt="Scanned fictional product with its photo, barcode, source, and store" width="320"> | |
| **Shopping** | **Settings** |
| <img src="apple/screenshots/ios-shopping.png" alt="New shopping setup with a fictional store" width="320"> | <img src="apple/screenshots/ios-settings.png" alt="Native appearance, list, store, and product settings" width="320"> |

## iPhone and Mac

One SwiftUI target for iPhone (iOS 17 or newer) and Mac (macOS 14 or newer), sharing one App Store
record. The Mac has its own interface in `apple/ShoppingListApp/Mac`. Siri and Shortcuts actions
add, check off, change and remove items, read a list, and create, rename, open and delete lists
(Android doesn't have these yet).

### Requirements

- macOS with Xcode 26 or newer
- Node.js 22 and npm (command runner only; there are no npm dependencies)
- [XcodeGen](https://github.com/yonaskolb/XcodeGen): `brew install xcodegen`
- [Maestro](https://maestro.mobile.dev/) for end-to-end tests: `brew install maestro`

### Commands

Copy `.env.example` to the ignored `.env` file and set `IOS_DEVELOPMENT_TEAM` to your Apple
Developer Team ID. Project generation then applies automatic signing every time, so regenerating
`ShoppingList.xcodeproj` does not lose the selected team. `CLOUD_SERVER_URL` sets the hosted
Shopping List Server used by Shopping List Cloud (default `https://shopping-list.tueftli.com`), and
`BRING_API_KEY` is embedded at build time for Bring sync.

Run these from `apple/`:

```bash
npm run ios          # Generate and open the Xcode project
npm test             # XCTest with code coverage on an iPhone simulator
npm run test:e2e     # Build once, start mock providers, and run every Maestro flow
npm run build        # Unsigned Release build
npm run deploy       # Signed Release build installed on IOS_DEVICE_ID
npm run upload       # Archive and upload to App Store Connect
```

`ShoppingList.xcodeproj` is generated from `apple/project.yml`: change settings there and
regenerate instead of editing the project. `scripts/appstore-upload.sh` manages the App Store
listing, screenshots and versions; `scripts/screenshots.sh` takes the localized screenshots.

### Testing

The XCTest suite covers persistence, list/item/store/custom-barcode changes, categorization and
typo matching, barcode metadata and caching, provider sync, live updates, Cloud and households,
One-Tap Shopping, shopping trips, and the Siri actions. Maestro drives the app on dedicated
simulators through every tab and primary flow, against the mock providers.

### Code

- `apple/ShoppingListApp/Models.swift`: the data the app stores
- `apple/ShoppingListApp/AppStore.swift`: lists, sync, Cloud, households and shopping trips
- `apple/ShoppingListApp/Providers.swift`: Bring, Mealie and Shopping List Server
- `apple/ShoppingListApp/*Screen.swift`, `CloudViews.swift`, `ItemViews.swift`: the iPhone interface
- `apple/ShoppingListApp/Mac/`: the Mac interface
- `apple/ShoppingListApp/ShoppingIntents.swift`: Siri and Shortcuts
- `apple/ShoppingListTests/`, `apple/maestro/`: unit tests and end-to-end flows

## Android

A Kotlin and Jetpack Compose port of the iPhone app with Material 3, for Android 10 or newer.
Barcodes are read with CameraX and ML Kit; Cloud accounts use Google sign-in through Credential
Manager. Translations, grocery catalogs and demo data are generated from the Apple app, so both
apps share one source of truth.

### Requirements

- A JDK: `brew install openjdk`
- The Android SDK: `brew install --cask android-commandlinetools`, then
  `sdkmanager "platforms;android-37.2" "build-tools;36.0.0" "platform-tools" "emulator"`
- An Android 17 emulator named `ShoppingList37` (the end-to-end script's default; `ANDROID_AVD`
  picks another): `sdkmanager "system-images;android-37.2;google_apis_ps16k;arm64-v8a"`, then
  `avdmanager create avd -n ShoppingList37 -k "system-images;android-37.2;google_apis_ps16k;arm64-v8a" -d pixel_8`
- [Maestro](https://maestro.mobile.dev/) for end-to-end tests: `brew install maestro`

`GOOGLE_WEB_CLIENT_ID` in `.env` is the OAuth client the Cloud server accepts Google ID tokens for;
without it, the app says Google sign-in is not set up. `CLOUD_SERVER_URL` and `BRING_API_KEY` work
as for the Apple app.

### Commands

Run these from `android/`:

```bash
./gradlew testDebugUnitTest   # Unit tests
./gradlew installDebug        # Build and install on a connected device or emulator
bash scripts/run-e2e.sh       # Mock providers, emulator and every Maestro flow
python3 scripts/generate.py   # Regenerate translations, catalogs and demo data from apple/
```

Android-only texts (Google sign-in, camera permission) live in `android/l10n/android.json`; CI
fails when the generated files are out of date.

### Testing

JUnit tests cover categorization, live-update parsing, sync and merging, Cloud and households,
One-Tap Shopping, shopping trips and the Shopping List Server provider (against a mock HTTP server).
Maestro flows on an emulator cover offline mode with undo, online mode against the mock Cloud, and
Settings with a shopping trip.

### Code

- `android/app/src/main/java/ch/benn0r/shoppinglist/model/`: the data the app stores
- `.../data/AppStore.kt`: lists, sync, Cloud, households and shopping trips
- `.../data/Providers.kt`, `Cloud.kt`, `LiveUpdates.kt`, `ProductLookup.kt`: network
- `.../ui/`: the Compose interface
- `.../catalog/`: categories and icons (word lists generated from the Apple app)
- `android/app/src/test/`, `android/maestro/`: unit tests and end-to-end flows

## Mock providers

`node mocks/provider-server.mjs --port 8787` (or `npm run mock:providers` in `apple/`) starts a
dependency-free local server. It implements the Bring authentication, list and item endpoints, the
Mealie shopping-list endpoints, and the Shopping List Server `/api/v1` endpoints (API key
`slt_mock`), including Cloud sign-in (`auth/apple` and `auth/google`), households, invitations and
the event stream. Debug builds accept a mock sign-in and a `cloudServerURL` launch option, so
end-to-end tests never contact real accounts. The mock data is fictional.

Provider URLs and credentials are entered at runtime and must never be committed. Shopping List is
independent and is not affiliated with Bring! Labs AG or the Mealie project.

See [PRIVACY.md](PRIVACY.md) for privacy details.

## License

MIT — see [LICENSE](LICENSE).
