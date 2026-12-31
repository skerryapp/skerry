# Skerry

**Turn your phone into a simple phone.**

Skerry is an app blocker for Android 12 and later. Tap an NFC tag, or scan a QR code you printed, and only the apps you chose stay open. Tap it again to unlock. It can also lock at set times, by surprise, or when your phone connects to your car.

It has no ads, no accounts and no internet permission. What it saves stays on your phone.

- **Install it:** https://skerryapp.com/
- **Contact:** skerryapp@fastmail.com

## Building

You need JDK 17 or later and Android SDK 36.

- Build: `./gradlew assembleRelease`
- Test: `./gradlew testReleaseUnitTest`
- For Google Play: `./gradlew bundleRelease -Pstore=play`

Without a `signing/` folder the build is unsigned. The key for the published app is not in this repository, so a version you build yourself can't be installed over the published one.

## Good to know

- A tag is recognised by its serial number. Only an empty tag is ever written on, after asking, and only with the name of this app.
- `Core.kt` holds the rules for locking and unlocking, and `CoreTest.kt` tests them.
- `Permissions.kt` explains every permission. A test checks that none is missing.
- `HelpUi.kt` holds the user guide and `News.kt` the "What's changed" window. Both are updated with every version.
- Never change `applicationId`: phones would treat it as a different app.

## License

GNU General Public License, version 3 only: see [LICENSE](LICENSE). The libraries Skerry uses are listed in [NOTICE](NOTICE).
