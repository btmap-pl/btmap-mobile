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
 * Compiles the programs of src/main/native, which are run as root and are no libraries, for every kind of
 * processor. Android unpacks only files named lib*.so, hence the names of the results.
 */
abstract class CompilePrograms @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val source: DirectoryProperty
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
        val programs = source.get().asFile.listFiles()!!.filter { it.extension == "c" }.sorted()
        for ((abi, target) in targets) for (program in programs) {
            val file = output.get().asFile.resolve("$abi/lib${program.nameWithoutExtension}.so").apply { parentFile.mkdirs() }
            exec.exec {
                commandLine(clang.path, "--target=${target}28", "-std=c11", "-D_GNU_SOURCE", "-Wall", "-Wextra", "-Werror", "-O2", "-fPIE", "-pie", "-s", "-Wl,-z,max-page-size=16384", "-o", file.path, program.path)
            }
        }
    }
}

androidComponents {
    onVariants { variant ->
        val compile = tasks.register<CompilePrograms>("compile${variant.name.replaceFirstChar(Char::uppercase)}Programs") {
            source.set(layout.projectDirectory.dir("src/main/native"))
            ndk.set(sdkComponents.sdkDirectory.map { it.dir("ndk/${android.ndkVersion}") })
            ndkVersion.set(android.ndkVersion)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(compile, CompilePrograms::output)
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation(libs.junit)
}
