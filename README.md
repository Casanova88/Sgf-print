# SGF Kifu Printer (Android)

Native Kotlin + Jetpack Compose app that deterministically parses `.sgf` files and renders a single 19x19 kifu diagram PNG with:
- Player names above the board
- Half-size star points (hoshi)
- Exact move numbers on stones with proper liberty/capture tracking
- Ko recaptures listed and word-wrapped below the board
- High-res PNG export to `Pictures/SgfKifu/`

## How to build the APK
1. Unzip `SgfKifuPrinter.zip`.
2. Open the `SgfKifuPrinter` folder in **Android Studio**.
3. Wait for Gradle Sync to finish (it will download the Android Gradle Plugin and dependencies automatically).
4. Go to **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
