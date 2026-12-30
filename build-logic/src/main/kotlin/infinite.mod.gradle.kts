// Convention plugin for every mod in the family: Java 25, the Hytale server as a compile-only
// library, a generated manifest.json, and a jar named Infinite-<Name>-<version>.jar.

import infinite.gradle.GenerateManifest
import infinite.gradle.InfiniteModExtension
import infinite.gradle.PackMenuTextures

plugins {
    `java-library`
}

val mod = extensions.create<InfiniteModExtension>("infiniteMod")
mod.group.convention("Infinite")
mod.includesAssetPack.convention(true)

val hytaleVersion = providers.gradleProperty("hytaleVersion")
val serverRange = providers.gradleProperty("hytaleServerRange")

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

dependencies {
    // Provided by the game at run time: compile against it, never ship it (EULA §3.3).
    compileOnly(hytaleVersion.map { "com.hypixel.hytale:Server:$it" })
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial,-classfile", "-parameters"))
}

val generateManifest = tasks.register<GenerateManifest>("generateManifest") {
    manifestGroup = mod.group
    manifestName = mod.name
    manifestVersion = provider { project.version.toString() }
    manifestDescription = mod.description
    website = "https://github.com/404Developer/infinite-mods"
    serverVersion = serverRange
    mainClass = mod.mainClass
    includesAssetPack = mod.includesAssetPack
    dependencies = mod.dependencies
    optionalDependencies = mod.optionalDependencies
    outputDir = layout.buildDirectory.dir("generated/manifest")
}

// All mods and native controls share a client atlas. Keep high detail @2x sprites
// at their original density and ship pixel-doubled panels at their logical size.
val menuDir = "Common/UI/Custom/Pages/Infinite"
val packMenuTextures = tasks.register<PackMenuTextures>("packMenuTextures") {
    images.from(fileTree("src/main/resources") { include("$menuDir/**/*.png") })
    outputDir.set(layout.buildDirectory.dir("generated/menuTextures"))
}

sourceSets.named("main") {
    resources.srcDir(generateManifest.map { it.outputDir })
    resources.exclude("$menuDir/**/*@2x.png")
}

tasks.processResources {
    from(packMenuTextures) { duplicatesStrategy = DuplicatesStrategy.FAIL }
}

tasks.named<Jar>("jar") {
    archiveBaseName = mod.name.map { "Infinite-$it" }
    // The licences travel with every jar: MIT for the code, CC BY 4.0 for the art.
    from(rootProject.file("LICENSE")) { into("META-INF") }
    from(rootProject.file("LICENSE-ASSETS.md")) { into("META-INF") }
}
