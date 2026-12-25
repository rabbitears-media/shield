plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.ncorti.ktfmt.gradle")
}

android {
    namespace = "enterprises.legitimate.rabbitears.server"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "enterprises.legitimate.rabbitears.server"
        // Android 11, NVIDIA Shield's; scripts/server.sh links the server against this API.
        minSdk = 30
        // 37 makes accepting LAN connections a runtime permission, which a server cannot wait on.
        targetSdk = 36
        // The commit count of HEAD; a shallow clone builds with a count that is not main's.
        versionCode =
            providers
                .exec { commandLine("git", "rev-list", "--count", "HEAD") }
                .standardOutput
                .asText
                .get()
                .trim()
                .toInt()
        // M.m is the owner's to set, here alone; scripts/cut-release.sh reads it from this line.
        versionName = "0.1.$versionCode"
        val serverVersion =
            providers
                .fileContents(rootProject.layout.projectDirectory.file("server-version"))
                .asText
                .get()
                .trim()
        buildConfigField("String", "SERVER_VERSION", "\"$serverVersion\"")
        // The only ABI scripts/server.sh builds the server for; any other device refuses the
        // install rather than installing an app with no server. On x86_64 Android's seccomp
        // filter kills the server.
        ndk { abiFilters += "arm64-v8a" }
    }

    // The release key reaches the build only through scripts/release.sh in the release job.
    val uploadKeystore = providers.environmentVariable("ANDROID_UPLOAD_KEYSTORE_FILE").orNull
    if (uploadKeystore != null) {
        signingConfigs.create("upload") {
            storeFile = file(uploadKeystore)
            storePassword = providers.environmentVariable("ANDROID_UPLOAD_KEYSTORE_PASSWORD").get()
            keyAlias = "upload"
            // A PKCS12 keystore holds its key under the store's own password.
            keyPassword = storePassword
        }
    }

    buildTypes {
        debug { signingConfig = null }
        release {
            signingConfig = signingConfigs.findByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    packaging {
        jniLibs {
            // The server and ffmpeg are executables, run from nativeLibraryDir: they must be
            // extracted to it at install, and are stripped when built.
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        // Upstream releases must not turn a green tree red overnight.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
        // targetSdk stays below the latest, and x86_64 out, on purpose; defaultConfig says why.
        disable += setOf("OldTargetApi", "ChromeOsAbiSupport")
    }
}

ktfmt { kotlinLangStyle() }

// make writes the executables into build/jniLibs/<abi>; Gradle packs whatever is there.
androidComponents {
    onVariants {
        it.sources.jniLibs?.addStaticSourceDirectory(
            rootProject.layout.projectDirectory.dir("build/jniLibs").asFile.path,
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    testImplementation("junit:junit:4.13.2")
    // The real org.json on the JVM, where android.jar has only stubs.
    testImplementation("org.json:json:20250517")
}
