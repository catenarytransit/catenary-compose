import org.gradle.api.tasks.Exec
import java.util.Properties

// Keep this script shared by the default, dev and prod app configurations.
val crate = rootProject.layout.projectDirectory.dir("native/realtime")
val output = layout.buildDirectory.dir("generated/rustJniLibs")
val rustTarget = layout.buildDirectory.dir("rustTarget")
val ndkVersion = "28.2.13676358"
val local = Properties().also { props ->
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { props.load(it) }
}
val sdk = providers.environmentVariable("ANDROID_HOME")
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
    .orElse(providers.provider { local.getProperty("sdk.dir") ?: "" })
// Resolve script/project-backed values during configuration. The Exec task stores
// only concrete paths and arguments; no execution-time closure captures the script.
val ndk = file(sdk.get()).resolve("ndk").resolve(ndkVersion)
val cargo = providers.environmentVariable("CARGO").orElse("cargo").get()
val outputDirectory = output.get().asFile
val targetDirectory = rustTarget.get().asFile

val buildRustRealtime = tasks.register<Exec>("buildRustRealtime") {
    group = "build"
    description = "Build the Rust realtime map engine for Android"
    inputs.files(crate.file("Cargo.toml"), crate.dir("src"))
    inputs.files(crate.asFileTree.matching { include("Cargo.lock") })
    inputs.property("ndkVersion", ndkVersion)
    inputs.property("androidApi", 27)
    outputs.dir(output)
    workingDir(crate.asFile)
    inputs.property("ndkPath", ndk.absolutePath)
    inputs.property("cargoExecutable", cargo)
    environment("ANDROID_NDK_HOME", ndk.absolutePath)
    environment("CARGO_TARGET_DIR", targetDirectory.absolutePath)
    commandLine(cargo, "ndk", "-t", "arm64-v8a", "-t", "armeabi-v7a",
        "-t", "x86_64", "-t", "x86", "-p", "27", "-o", outputDirectory.absolutePath,
        "build", "--release")
}

// Both APK and AAB packaging consume the generated jniLibs directory.
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }
    .configureEach { dependsOn(buildRustRealtime) }

// Some JVM-oriented IDE actions request :app:compileJava. Android has no
// unqualified Java compilation task, so provide an explicit debug-only alias.
// APK builds must still use assembleDebug / assembleRelease (including JNI).
tasks.register("compileJava") {
    group = "build"
    description = "Compatibility alias for Android debug Java compilation; use assembleDebug to build an APK."
    dependsOn("compileDebugJavaWithJavac")
}
