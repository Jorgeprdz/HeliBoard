import com.android.build.api.variant.ApplicationVariant

plugins {
    id("com.android.application")
    kotlin("plugin.serialization") version "2.4.0"
    kotlin("plugin.compose") version "2.4.0"
}

val modernInk = providers.gradleProperty("tacticModernInk").orNull == "true"

android {
    sourceSets.getByName("main").res.srcDir("src/typingOptions/res")
    sourceSets.getByName("main").java.srcDir(if (modernInk) "src/inkModern/java" else "src/inkLegacy/java")
    compileSdk = 37

    defaultConfig {
        applicationId = "com.jorgeprdz.ioskeyboard"
        minSdk = 21
        if (modernInk) minSdk = 23
        targetSdk = 37
        versionCode = providers.environmentVariable("HELIBOARD_VERSION_CODE").map(String::toInt).getOrElse(4141)
        versionName = providers.environmentVariable("HELIBOARD_VERSION_NAME").getOrElse("4.1-iosglass.8-ai-r242-intelligent-writing-preview")
        ndk {
            abiFilters.clear()
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))
        }
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }

    // Opt-in durable owner signing identity; secrets remain outside the repository.
    val ownerSigningDir = providers.environmentVariable("HELIBOARD_SIGNING_DIR").orNull
    val ownerSigning = ownerSigningDir?.let { directory ->
        signingConfigs.create("ownerPersistent") {
            storeFile = File(directory, "heliboard-r2.p12")
            storeType = "PKCS12"
            val privatePassword = File(directory, "signing-password").readText().trim()
            storePassword = privatePassword
            keyPassword = privatePassword
            keyAlias = "heliboard-r2"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
            // Never sign a release with CI's temporary debug identity.
            if (ownerSigning != null) signingConfig = ownerSigning
        }
        create("nouserlib") { // same as release, but does not allow the user to provide a library
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        debug {
            // "normal" debug has minify for smaller APK to fit the GitHub 25 MB limit when zipped
            // and for better performance in case users want to install a debug APK
            isMinifyEnabled = true
            isJniDebuggable = false
            applicationIdSuffix = ".debug"
            if (ownerSigning != null) signingConfig = ownerSigning
        }
        // Experiment-only DEBUG-derived APK with isolated package AND content provider authorities.
        // Does not affect release, normal debug or the protected debugNoMinify variant.
        create("r252cDebug") {
            initWith(getByName("debug"))
            isDebuggable = true
            applicationIdSuffix = ".debug.r252c"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
        }
        create("runTests") { // build variant for running tests on CI that skips tests known to fail
            isMinifyEnabled = false
            isJniDebuggable = false
        }
        create("debugNoMinify") { // for faster builds in IDE
            isDebuggable = true
            isMinifyEnabled = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            if (ownerSigning != null) signingConfig = ownerSigning
        }

        create("frost") {
            initWith(getByName("debugNoMinify"))
            applicationIdSuffix = ".frost"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
        }

        androidComponents.onVariants { variant: ApplicationVariant ->
            if (variant.buildType == "debug" || variant.buildType == "r252cDebug") {
                // got a little too big for GitHub after some dependency upgrades, so we remove the largest dictionary
                variant.androidResources.ignoreAssetsPatterns = listOf("main_ro.dict")
                variant.proguardFiles = emptyList()
                //noinspection ProguardAndroidTxtUsage we intentionally use the "normal" file here
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/dontoptimize.pro"))
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/proguard-rules.pro"))
            }
            variant.outputs.forEach { output ->
                if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                    output.outputFileName = "iOSKeyboard_${defaultConfig.versionName}-${variant.buildType}.apk"
                }
            }
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    // Local ARM build may reuse verified unchanged native libraries from the owner-signed
    // installed APK. CI/default builds always compile the complete corresponding sources.
    val verifiedNativeDirectory = providers.environmentVariable("HELIBOARD_VERIFIED_NATIVE_DIR").orNull
    if (verifiedNativeDirectory == null) {
        externalNativeBuild { ndkBuild { path = File("src/main/jni/Android.mk") } }
    } else {
        sourceSets.getByName("main").jniLibs.srcDir(verifiedNativeDirectory)
    }
    ndkVersion = "28.0.13004108"

    packaging {
        jniLibs {
            // shrinks APK by 3 MB, zipped size unchanged
            useLegacyPackaging = true
            // Retired Qwen experiment; preserve gesture/dictionary/handwriting native libraries.
            excludes += "**/libheliboard_writing.so"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // see https://github.com/HeliBorg/HeliBoard/issues/477
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    namespace = "helium314.keyboard.latin"
    lint {
        abortOnError = true
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-auth:21.4.0")

    // Expressive Views scoped to temporary AI surfaces; alpha04 preserves API 21 support.
    implementation("com.google.android.material:material:1.14.0-alpha04")

    implementation("com.google.mlkit:digital-ink-recognition:" + if (modernInk) "19.0.0" else "18.1.0")
    // Public initialization-failure hook (2.7's version was library-restricted).
    implementation("androidx.work:work-runtime:2.8.1")

    // androidx
    implementation("androidx.core:core-ktx:1.17.0") // 1.18.0 requires minSdk 23
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    // kotlin
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // compose
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.11.01")) // newer requires minSdk 23
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    "frostImplementation"("androidx.compose.ui:ui-tooling")
    "debugNoMinifyImplementation"("androidx.compose.ui:ui-tooling")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("sh.calvin.reorderable:reorderable:3.1.0") // for easier re-ordering
    implementation("com.github.skydoves:colorpicker-compose:1.1.3") // for user-defined colors, newer requires minSdk 23

    // test
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("org.mockito:mockito-core:5.23.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:runner:1.7.0")
    testImplementation("androidx.test:core:1.7.0")
}

