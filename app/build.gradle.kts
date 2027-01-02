// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) Yu-Hsiung Chiu

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.ferro.commander"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.ferro.commander"
        minSdk = 30
        targetSdk = 36
        versionCode = 6
        versionName = "1.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    androidResources {
        generateLocaleConfig = true
    }
    // What the tests on a device and those without one have in common.
    for (tests in listOf("test", "androidTest")) sourceSets[tests].java.srcDir("src/sharedTest/java")
    lint {
        error += setOf("MissingTranslation", "MissingDefaultResource")
    }
    packaging.resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    packaging.resources.merges += "META-INF/LICENSE.md"
    val releaseStoreFilePath = System.getenv("RELEASE_STORE_FILE")?.takeIf { it.isNotBlank() }
    val releaseStorePassword = System.getenv("RELEASE_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
    val releaseKeyAlias = System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    val releaseKeyPassword = System.getenv("RELEASE_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    val hasReleaseSigning = releaseStoreFilePath != null &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }
    buildTypes {
        debug {
            isPseudoLocalesEnabled = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
            versionNameSuffix = "-preview"
        }
    }
}

// These use the classes of the unit tests, but need more than a JVM: `serverTest` the servers of
// tools/with-test-servers.sh, and `largeFileTest` several GiB, with the little memory that an app has.
val extraTests = mapOf("serverTest" to "servers", "largeFileTest" to "large")
tasks.withType<Test>().configureEach {
    if (name.endsWith("UnitTest")) exclude(extraTests.values.map { "dev/ferro/commander/$it/**" })
}
extraTests.forEach { (task, folder) ->
    tasks.register<Test>(task) {
        group = "verification"
        val unitTest = tasks.named<Test>("testDebugUnitTest").get()
        testClassesDirs = unitTest.testClassesDirs
        classpath = unitTest.classpath
        include("dev/ferro/commander/$folder/**")
        outputs.upToDateWhen { false }
        if (folder == "large") maxHeapSize = "64m"
        // Nobody else puts anything there, so that the tests see what the app adds.
        systemProperty("java.io.tmpdir", temporaryDir)
        testLogging {
            events("passed", "skipped", "failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            showStandardStreams = true
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    androidTestImplementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("com.hierynomus:smbj:0.15.0")
    implementation("commons-net:commons-net:3.13.0")
    implementation("com.hierynomus:sshj:0.50.0")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
    runtimeOnly("org.slf4j:slf4j-nop:2.0.18")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
