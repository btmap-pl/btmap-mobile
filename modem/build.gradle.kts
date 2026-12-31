import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "pl.btmap.modem"
    compileSdk = 35
    ndkVersion = "30.0.16248370"

    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

/**
 * Compiles src/main/native/celllock.c, a program run as root and not a library, for every kind of
 * processor. Android unpacks only files named lib*.so, hence the name of the result.
 */
abstract class CompileCellLock @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val source: RegularFileProperty
    @get:Internal abstract val ndk: DirectoryProperty
    @get:Input abstract val ndkVersion: Property<String>
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun compile() {
        require(ndk.get().asFile.isDirectory) { "Android NDK ${ndkVersion.get()} is missing, install it with: sdkmanager \"ndk;${ndkVersion.get()}\"" }
        val clang = ndk.get().asFile.resolve("toolchains/llvm/prebuilt").listFiles()!!.first { it.isDirectory }.resolve("bin/clang")
        val targets = mapOf(
            "arm64-v8a" to "aarch64-linux-android", "armeabi-v7a" to "armv7a-linux-androideabi",
            "x86_64" to "x86_64-linux-android", "x86" to "i686-linux-android",
        )
        for ((abi, target) in targets) {
            val file = output.get().asFile.resolve("$abi/libcelllock.so").apply { parentFile.mkdirs() }
            exec.exec {
                commandLine(clang.path, "--target=${target}28", "-std=c11", "-D_GNU_SOURCE", "-Wall", "-Wextra", "-Werror", "-O2", "-fPIE", "-pie", "-s", "-Wl,-z,max-page-size=16384", "-o", file.path, source.get().asFile.path)
            }
        }
    }
}

androidComponents {
    onVariants { variant ->
        val compile = tasks.register<CompileCellLock>("compile${variant.name.replaceFirstChar(Char::uppercase)}CellLock") {
            source.set(layout.projectDirectory.file("src/main/native/celllock.c"))
            ndk.set(sdkComponents.sdkDirectory.map { it.dir("ndk/${android.ndkVersion}") })
            ndkVersion.set(android.ndkVersion)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(compile, CompileCellLock::output)
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation(libs.junit)
}
