# ETERNAL — Android companion starter

ETERNAL is a private, local-first Android project for the fictional adult character Lina. The supplied portrait is bundled unchanged as the visual identity reference.

## Build automatically on GitHub
1. Create an empty GitHub repository.
2. Upload the contents of this project to its default branch (`main`).
3. The workflow `.github/workflows/build.yml` runs on every push and can also be started from the Actions tab.
4. Open the completed **Build ETERNAL APK** run and download the **ETERNAL-debug-apk** artifact.
5. Extract the artifact ZIP and install `app-debug.apk` on Android.

## Included in this starter
- Android Kotlin + Jetpack Compose app and Lina portrait asset.
- Local conversation history and editable local memory stored in app-private preferences.
- Android text-to-speech output.
- Speech input through the phone's installed speech-recognition service (availability/language support depends on the device and may require connectivity).
- Front-camera preview, activated only after the user grants camera permission and taps the camera control.
- GitHub Actions workflow to build a debug APK and publish it as an artifact.

## Honest feature boundary
This is a working starter/prototype, not the completed advanced AI companion. Chat replies are simple local rules, not an LLM. The portrait has a subtle idle visual pulse, not a rigged 3D/2D animated avatar. There is no lip-sync, persistent long-term semantic memory, live visual understanding, or guaranteed offline speech recognition. No remote AI API is called and no API key is required.

## Build details
The workflow uses JDK 17, Gradle 8.9, Android Gradle Plugin 8.7.3, and builds `:app:assembleDebug` from the `android/` directory. The app's core UI and saved data do not require an external server.
