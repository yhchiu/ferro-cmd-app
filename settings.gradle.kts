// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) Yu-Hsiung Chiu

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "FerroCommander"
include(":app")
include(":player")
include(":e2e")
