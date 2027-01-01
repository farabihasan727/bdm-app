import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// The scripts in src/main/scripts are packed with a check value while the app is built, so a damaged one is noticed.
// ProtectedAssetLoader opens them with the same word. It is no secret: the scripts themselves are in this repository.
val scriptKey = "bdm-open-source"

// tools/build-apk.sh turns this off for a second try when the smaller build fails.
val shrinkCode = providers.gradleProperty("shrinkCode").orNull != "false"

// Where the source code of this build lives. A copy of the project on another account points to itself.
val repository = System.getenv("GITHUB_REPOSITORY") ?: "farabihasan727/bdm-app"

// The signing key is not part of the source code. tools/build-apk.sh gets it from the repository's secrets.
val signingFile = System.getenv("BDM_KEY_FILE")?.let { file(it) }

android {
    namespace = "app.bulls.downloadmanager"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.bulls.downloadmanager"
        minSdk = 26
        targetSdk = 35
        // Every cloud build gets a higher number, so a new APK installs over the old one. It starts at 1000, above the
        // builds of the earlier private repository.
        versionCode = 1000 + (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
        versionName = "3.5.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        buildConfigField("String", "SCRIPT_KEY", "\"$scriptKey\"")
        buildConfigField("String", "REPOSITORY", "\"$repository\"")
    }

    signingConfigs {
        if (signingFile != null) {
            create("official") {
                storeFile = signingFile
                storePassword = System.getenv("BDM_KEY_PASSWORD")
                keyAlias = System.getenv("BDM_KEY_ALIAS")
                keyPassword = System.getenv("BDM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            // Both are on. They are off only in the second try of tools/build-apk.sh, after the first one has failed.
            isMinifyEnabled = shrinkCode
            isShrinkResources = shrinkCode
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the official key it is signed with your own test key. Such an APK does not install over an official one.
            signingConfig = signingConfigs.findByName("official") ?: signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
            // An app of its own, "BDM Dev". It sits beside the official one and never touches its vault or passwords.
            applicationIdSuffix = ".dev"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // One APK per phone type keeps the size down.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    packaging {
        // yt-dlp's Python and FFmpeg run as programs, so Android has to unpack them.
        jniLibs.useLegacyPackaging = true
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

/** Writes every script as a .dat file. The format is described in ProtectedAssetLoader.kt. */
@CacheableTask
abstract class ProtectScripts : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scripts: DirectoryProperty

    @get:Input
    abstract val key: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun protect() {
        val folder = output.get().asFile
        folder.deleteRecursively()
        folder.mkdirs()
        val secret = sha256(key.get().toByteArray())
        val files = scripts.get().asFile.listFiles().orEmpty().filter { it.extension == "js" }
        check(files.isNotEmpty()) { "No scripts were found in ${scripts.get().asFile}." }
        files.forEach { file ->
            val text = file.readBytes()
            // Made from the content, so the same script always gives the same file and two scripts never share a nonce.
            val nonce = sha256(secret + file.name.toByteArray() + text).copyOf(12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(file.name.toByteArray())
            File(folder, "${file.nameWithoutExtension}.dat").writeBytes(byteArrayOf(1) + nonce + cipher.doFinal(text))
        }
    }

    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
}

androidComponents {
    onVariants { variant ->
        val protectScripts = tasks.register<ProtectScripts>("${variant.name}ProtectScripts") {
            scripts.set(layout.projectDirectory.dir("src/main/scripts"))
            key.set(scriptKey)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(protectScripts, ProtectScripts::output)
    }
}

file("src/main/assets/readability.js").let {
    check(it.exists() && "function Readability" in it.readText()) { "app/src/main/assets/readability.js is missing or empty. It is Readability.js from https://github.com/mozilla/readability, unchanged." }
}
check(file("libs/sherpa-onnx.aar").exists()) { "Run tools/get-sherpa.sh once before the first build." }

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.webkit)
    implementation(libs.coroutines)
    implementation(libs.json)
    implementation(libs.okhttp)
    implementation(libs.okhttp.doh)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.coil.video)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.ytdlp)
    implementation(libs.ytdlp.ffmpeg)
    implementation(libs.ytdlp.aria2c)
    // Speech to text. It is on no Maven server, so tools/build-apk.sh downloads it and checks it before the build.
    implementation(files("libs/sherpa-onnx.aar"))
    testImplementation(libs.junit)
    // On the phone it is a part of Android. On a computer that part is empty.
    testImplementation(libs.org.json)
}
