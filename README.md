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
