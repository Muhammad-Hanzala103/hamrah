import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun propertiesOf(file: File): Properties? =
    providers.fileContents(layout.projectDirectory.file(file.path)).asText.orNull?.let { text -> Properties().apply { load(text.reader()) } }

val version = propertiesOf(rootProject.file("version.properties")) ?: error("version.properties is missing")

/** The server of this build, from a local file that is never committed; see hamrah.example.properties. */
val local = propertiesOf(rootProject.file("hamrah.properties")) ?: Properties()

/** The key for releases lies outside the repository; see signing.example.properties. */
val signing = providers.environmentVariable("HAMRAH_SIGNING").orElse(providers.gradleProperty("hamrah.signing")).orNull?.let { propertiesOf(File(it)) }

android {
    namespace = "app.hamrah.prayer"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "app.hamrah.prayer"
        minSdk = 26
        targetSdk = 36
        versionCode = version.getProperty("versionCode").toInt()
        versionName = version.getProperty("versionName")

        fun text(name: String, key: String) = buildConfigField("String", name, "\"${local.getProperty(key).orEmpty().trim().trimEnd('/').replace("\"", "")}\"")
        text("SUPABASE_URL", "supabase.url")
        // Made to be public: what an account may do is decided by the rules on the server.
        text("SUPABASE_KEY", "supabase.publishableKey")
        text("REPOSITORY", "repository")
        buildConfigField("boolean", "SIGN_IN_BY_EMAIL", (local.getProperty("signIn.email").orEmpty().trim() == "true").toString())
    }

    if (signing != null) {
        val release = signingConfigs.create("release") {
            storeFile = File(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
        buildTypes.named("release") { signingConfig = release }
    }

    buildTypes.named("release") {
        // Leaves out the parts of the libraries that nothing here uses: about a third of the package.
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    // Both can be on one phone, with their own records.
    buildTypes.named("debug") { applicationIdSuffix = ".debug" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Without the list of libraries that only the Play Store can read.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

ksp {
    // Exported schemas let migrations be tested, so updates never drop records.
    arg("room.schemaLocation", "$projectDir/schemas")
}

/** Compiles the core in Rust. For [target] null: for this computer, so that the tests can use the very same code. */
@CacheableTask
abstract class BuildCore @Inject constructor(private val exec: ExecOperations, private val files: FileSystemOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Rust's name of the processor, and Android's. */
    @get:Input
    abstract val targets: MapProperty<String, String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Internal
    abstract val crate: DirectoryProperty

    @get:Internal
    abstract val clang: Property<String>

    @get:Internal
    abstract val cache: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        if (targets.get().isEmpty()) {
            cargo(null)
            copy("release", ".")
        }
        targets.get().forEach { (rust, abi) ->
            cargo(rust)
            copy("$rust/release", abi)
        }
    }

    private fun cargo(rust: String?) {
        exec.exec {
            workingDir = crate.get().asFile
            commandLine(buildList {
                addAll(listOf("cargo", "build", "--release", "--locked", "--lib", "--target-dir", cache.get().asFile.path))
                if (rust != null) addAll(listOf("--target", rust))
            })
            if (rust != null) {
                val name = rust.uppercase().replace('-', '_')
                val machine = rust.replace("armv7-", "armv7a-") + minSdk.get()
                environment("CARGO_TARGET_${name}_LINKER", clang.get())
                // 16 KB pages, as newer phones have them.
                environment("CARGO_TARGET_${name}_RUSTFLAGS", "-Clink-arg=--target=$machine -Clink-arg=-Wl,-z,max-page-size=16384 -Clink-arg=-Wl,--build-id=none")
            }
        }
    }

    private fun copy(from: String, to: String) {
        files.copy {
            from(cache.dir(from)) { include("libhamrah_core.so", "libhamrah_core.dylib", "hamrah_core.dll") }
            into(output.dir(to))
        }
    }
}

fun BuildCore.setUp() {
    val core = rootProject.layout.projectDirectory.dir("core")
    crate = core
    sources.from(core.dir("src"), core.file("Cargo.toml"), core.file("Cargo.lock"))
    minSdk = 26
    cache = layout.buildDirectory.dir("cargo")
}

val buildCore = tasks.register<BuildCore>("buildCore") {
    setUp()
    targets = mapOf(
        "aarch64-linux-android" to "arm64-v8a", "armv7-linux-androideabi" to "armeabi-v7a", "x86_64-linux-android" to "x86_64",
    )
    val ndk = providers.environmentVariable("HAMRAH_NDK").orElse(
        androidComponents.sdkComponents.sdkDirectory.map { it.dir("ndk/${android.ndkVersion}").asFile.path },
    )
    val system = System.getProperty("os.name").lowercase()
    val host = when {
        "win" in system && "darwin" !in system -> "windows-x86_64/bin/clang.exe"
        "mac" in system -> "darwin-x86_64/bin/clang"
        else -> "linux-x86_64/bin/clang"
    }
    clang = ndk.map { "$it/toolchains/llvm/prebuilt/$host" }
}

val buildHostCore = tasks.register<BuildCore>("buildHostCore") {
    setUp()
    targets = emptyMap()
    clang = ""
    output = layout.buildDirectory.dir("host-core")
}

androidComponents.onVariants { it.sources.jniLibs?.addGeneratedSourceDirectory(buildCore, BuildCore::output) }

dependencies {
    implementation(libs.androidx.biometric)
    // biometric alone brings 1.2.5, whose activity ends the app when a page asks for a permission or opens a file.
    implementation(libs.androidx.fragment)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Independent implementation used only to cross-check our own calculations.
    testImplementation(libs.adhan)
}

// Two test classes at a time; more would starve the compiler on a four-core machine.
tasks.withType<Test>().configureEach {
    maxParallelForks = 2
    val library = System.mapLibraryName("hamrah_core")
    val folder = layout.buildDirectory.dir("host-core")
    dependsOn(buildHostCore)
    inputs.files(buildHostCore)
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dhamrah.core=${folder.get().file(library).asFile.path}") })
}
