package com.catenarymaps.build;

import java.io.File;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.LocalState;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

/**
 * Compile Rust against the same NDK that AGP resolves for the application.
 * Execution is independent of Project and build-script instances so Gradle can
 * serialize and reuse the configuration cache.
 */
@DisableCachingByDefault(because = "Cargo maintains its own incremental compilation cache")
public abstract class BuildRustRealtime extends DefaultTask {
    @Internal
    public abstract DirectoryProperty getCrateDirectory();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getRustSources();

    @Internal
    public abstract DirectoryProperty getNdkDirectory();

    // Track the installed NDK's metadata rather than hashing the multi-GB toolchain.
    @InputFile
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract RegularFileProperty getNdkMetadata();

    @Input
    public abstract Property<String> getCargoExecutable();

    @Input
    public abstract Property<Integer> getAndroidApi();

    @LocalState
    public abstract DirectoryProperty getCargoTargetDirectory();

    @OutputDirectory
    public abstract DirectoryProperty getJniOutputDirectory();

    @Inject
    protected abstract ExecOperations getExecOperations();

    @TaskAction
    public void compileRust() {
        File ndk = getNdkDirectory().get().getAsFile();
        File output = getJniOutputDirectory().get().getAsFile();
        File cargoTarget = getCargoTargetDirectory().get().getAsFile();
        getExecOperations().exec(spec -> {
            spec.setWorkingDir(getCrateDirectory().get().getAsFile());
            spec.environment("ANDROID_NDK_HOME", ndk.getAbsolutePath());
            spec.environment("ANDROID_NDK_ROOT", ndk.getAbsolutePath());
            spec.environment("CARGO_TARGET_DIR", cargoTarget.getAbsolutePath());
            spec.commandLine(getCargoExecutable().get(), "ndk",
                    "-t", "arm64-v8a", "-t", "armeabi-v7a", "-t", "x86_64", "-t", "x86",
                    "--platform", getAndroidApi().get().toString(),
                    "-o", output.getAbsolutePath(), "build", "--release");
        }).assertNormalExitValue();
    }

    /** Configure the task once for any of the three application build scripts. */
    public static void register(Project project, Provider<Directory> agpNdkDirectory) {
        Directory crate = project.getRootProject().getLayout().getProjectDirectory()
                .dir("native/realtime");

        TaskProvider<BuildRustRealtime> rust = project.getTasks().register(
                "buildRustRealtime", BuildRustRealtime.class, task -> {
                    task.setGroup("build");
                    task.setDescription("Build the Rust realtime map engine for Android");
                    task.getCrateDirectory().set(crate);
                    task.getRustSources().from(crate.file("Cargo.toml"), crate.dir("src"));
                    task.getRustSources().from(project.fileTree(crate.getAsFile(), tree ->
                            tree.include("Cargo.lock")));
                    task.getNdkDirectory().set(agpNdkDirectory);
                    task.getNdkMetadata().set(agpNdkDirectory.map(dir -> dir.file("source.properties")));
                    task.getCargoExecutable().set(project.getProviders().environmentVariable("CARGO").orElse("cargo"));
                    task.getAndroidApi().set(27);
                    task.getCargoTargetDirectory().set(project.getLayout().getBuildDirectory().dir("rustTarget"));
                    task.getJniOutputDirectory().set(project.getLayout().getBuildDirectory().dir("generated/rustJniLibs"));
                });

        project.getTasks().matching(task ->
                task.getName().startsWith("merge") && task.getName().endsWith("JniLibFolders"))
                .configureEach(task -> task.dependsOn(rust));

        // Compatibility with JVM-oriented IDE actions; APK packaging uses assemble.
        project.getTasks().register("compileJava", task -> {
            task.setGroup("build");
            task.setDescription("Compatibility alias for Android debug Java compilation");
            task.dependsOn("compileDebugJavaWithJavac");
        });
    }
}
