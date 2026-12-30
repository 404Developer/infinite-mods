pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        maven("https://maven.squiddev.cc") {
            content { includeModule("cc.tweaked", "cobalt") }
        }
        // Hypixel's own repository, for the server library the mods compile against. It is never bundled.
        maven("https://maven.hytale.com/release") {
            name = "Hytale"
            content { includeGroup("com.hypixel.hytale") }
        }
    }
}

rootProject.name = "infinite-mods"

// The shared library every mod in the family builds on, and that other modders can build on too.
include(":api")

// In-world tests, run by `gradlew selfTest`; never released.
include(":selftest")
project(":selftest").projectDir = rootDir.resolve("tools/selftest")
include(":interop")
project(":interop").projectDir = rootDir.resolve("tools/interop")

// Every folder in mods/ with a build file is a mod: adding one needs no change here.
rootDir.resolve("mods").listFiles()
    ?.filter { it.resolve("build.gradle.kts").isFile }
    ?.sortedBy { it.name }
    ?.forEach { dir ->
        include(":${dir.name}")
        project(":${dir.name}").projectDir = dir
    }
