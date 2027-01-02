// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) Yu-Hsiung Chiu

// A video player for the device tests. It is no part of what is released.
plugins { id("com.android.application") }

android {
    namespace = "dev.ferro.player"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.ferro.player"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
