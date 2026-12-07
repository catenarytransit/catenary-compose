# Catenary Compose

## Android builds

Use Android variant tasks rather than the JVM-style `compileJava` task:

- `./gradlew :app:assembleDebug` builds the debug APK, including the Rust JNI library.
- `./gradlew :app:assembleRelease` builds the release APK.
- `./gradlew :app:buildRustRealtime` builds only the native Rust libraries.
- `./gradlew :app:compileDebugJavaWithJavac` compiles debug Java sources.

On Windows, substitute `gradlew.bat` for `./gradlew`. The legacy
`:app:compileJava` task is an explicit alias for debug Java compilation only;
it does not build an APK. In Android Studio, use an **Android App** run
configuration for the `app` module instead of a JVM Gradle run configuration.

### Rust prerequisites

The Gradle build requests the NDK selected by Android Gradle Plugin (currently
28.2.13676358). Android Gradle Plugin can install missing SDK packages when the
corresponding licenses are accepted. If installation is unavailable, install
NDK (Side by side) version 28.2.13676358 in Android Studio's SDK Manager or run
`sdkmanager "ndk;28.2.13676358"`.

Install stable Rust and the cross-compilation targets once:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
cargo install cargo-ndk --locked
```

The native build uses AGP's NDK directory provider and a configuration-cache-safe
typed Gradle task. No hard-coded SDK path or machine-specific NDK environment
variable is required.
