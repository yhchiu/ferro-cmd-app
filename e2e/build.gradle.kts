// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) Yu-Hsiung Chiu

// Operates the `preview` build from outside. Apart from its signature it is made like a release:
// R8 removes and renames code, and the libraries for the servers look some of theirs up by name.
plugins {
    id("com.android.test")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.ferro.e2e"
    compileSdk = 36
    defaultConfig {
        minSdk = 30
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    targetProjectPath = ":app"
    // In its own process, so that nothing of the app has to be kept for the tests.
    experimentalProperties["android.experimental.self-instrumenting"] = true
    buildTypes {
        create("preview") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
}

androidComponents {
    beforeVariants(selector().all()) { it.enable = it.buildType == "preview" }
}

dependencies {
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test:runner:1.6.2")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
