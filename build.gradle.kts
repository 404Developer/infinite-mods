// Tasks for the whole family. Each mod's own build lives in its folder (see build-logic/).
//
//   gradlew checkMods   load every mod in the real Hytale server (no world) and fail on any error
//   gradlew selfTest    build test machines in a headless world and check them
//   gradlew deploy      copy every mod into the Hytale: Infinite pack's instance to play-test it
//
// They find Hytale and the launcher's data in their default places; pass -Phytale.home=... or
// -Pinfinite.deployDir=... to change that.

val appData: String = System.getenv("APPDATA") ?: ""
val hytaleHome = providers.gradleProperty("hytale.home")
    .orElse("$appData/Hytale/install/release/package/game/latest")
// The official pack's instance in the Hytale: Infinite launcher, which switches its mods on in all of
// its worlds. Plain Hytale's own Mods folder stays untouched.
val deployDir = providers.gradleProperty("infinite.deployDir")
    .orElse("$appData/HytaleInfinite/instances/hytale-infinite/UserData/Mods")

// What players get: every mod but the test-only self-test.
val releaseProjects = subprojects.filter { it.name != "selftest" }

val modJars = provider {
    releaseProjects.map { it.tasks.named<Jar>("jar").get().archiveFile.get().asFile }
}

tasks.register("deploy") {
    group = "infinite"
    description = "Builds every mod and copies it into the Hytale: Infinite pack's instance, replacing older Infinite jars."
    dependsOn(releaseProjects.map { "${it.path}:jar" })
    doLast {
        val dir = file(deployDir.get())
        dir.mkdirs()
        // Only our own files are touched: everything else in the folder is the player's.
        dir.listFiles { f -> f.name.startsWith("Infinite-") && f.name.endsWith(".jar") }?.forEach { it.delete() }
        modJars.get().forEach { it.copyTo(dir.resolve(it.name), overwrite = true) }
        logger.lifecycle("Deployed ${modJars.get().size} mods to $dir")
    }
}

tasks.register<Exec>("checkMods") {
    group = "infinite"
    description = "Loads every mod in the real Hytale server (bare, no world) and fails on any plugin or asset error."
    dependsOn(releaseProjects.map { "${it.path}:jar" })
    val work = layout.buildDirectory.dir("check-server").get().asFile
    val log = work.resolve("check.log")
    workingDir = work
    executable = File(System.getProperty("java.home"), "bin/java").path
    args(
        "-jar", "${hytaleHome.get()}/Server/HytaleServer.jar",
        "--assets", "${hytaleHome.get()}/Assets.zip",
        "--bare",
        "--validate-assets",
        "--shutdown-after-validate",
        "--disable-sentry",
    )
    isIgnoreExitValue = true
    doFirst {
        // The server loads the mods folder in its working directory.
        val mods = work.resolve("mods")
        mods.deleteRecursively()
        mods.mkdirs()
        modJars.get().forEach { it.copyTo(mods.resolve(it.name), overwrite = true) }
        standardOutput = log.outputStream()
        errorOutput = standardOutput
    }
    doLast {
        // The server reports problems in its log but still exits cleanly, so read the log. A
        // problem is a warning or error, with the lines that follow it, that mentions our mods.
        val ours = Regex("infinite|kinetic|circuitry", RegexOption.IGNORE_CASE)
        val entry = Regex("""^\[\d{4}/\d{2}/\d{2} [\d:]+\s+(\w+)]""")
        val colour = Regex("\u001B\\[[0-9;]*m")
        val problems = mutableListOf<String>()
        var current: MutableList<String>? = null
        fun close() {
            current?.let { if (it.any(ours::containsMatchIn)) problems += it.take(12).joinToString("\n") }
            current = null
        }
        log.readLines().map { it.replace(colour, "") }.forEach { line ->
            val level = entry.find(line)?.groupValues?.get(1)
            when {
                level != null -> {
                    close()
                    if (level == "SEVERE" || level == "WARN") current = mutableListOf(line)
                }
                line.contains("failed to load") -> {
                    close()
                    current = mutableListOf(line)
                }
                else -> current?.add(line)
            }
        }
        close()
        if (problems.isNotEmpty()) {
            problems.forEach { logger.error(it + "\n") }
            throw GradleException("${problems.size} problem(s) with the Infinite mods; full log: $log")
        }
        logger.lifecycle("All Infinite mods loaded cleanly (log: $log)")
    }
}

tasks.register("selfTest") {
    group = "infinite"
    description = "Starts a headless Hytale server with a world, builds test machines with the self-test mod, and fails on any failed check."
    dependsOn(subprojects.map { "${it.path}:jar" })
    doLast {
        val work = layout.buildDirectory.dir("selftest-server").get().asFile
        val mods = work.resolve("mods")
        mods.deleteRecursively()
        mods.mkdirs()
        (modJars.get() + project(":selftest").tasks.named<Jar>("jar").get().archiveFile.get().asFile)
            .forEach { it.copyTo(mods.resolve(it.name), overwrite = true) }
        val log = work.resolve("selftest.log")
        val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-jar", "${hytaleHome.get()}/Server/HytaleServer.jar",
            "--assets", "${hytaleHome.get()}/Assets.zip",
            "--disable-sentry",
            // Loopback only: nothing outside this computer can reach the test server.
            "--bind", "127.0.0.1:55299",
        ).directory(work).redirectErrorStream(true).redirectOutput(log).start()
        process.outputStream.close()
        if (!process.waitFor(10, java.util.concurrent.TimeUnit.MINUTES)) {
            process.destroyForcibly()
            throw GradleException("The self-test did not finish in 10 minutes; log: $log")
        }
        val colour = Regex("\u001B\\[[0-9;]*m")
        val lines = log.readLines().map { it.replace(colour, "") }.filter { "[SelfTest]" in it }
        lines.forEach { logger.lifecycle(it.substringAfter("[SelfTest] ")) }
        val done = lines.lastOrNull { "DONE:" in it }
            ?: throw GradleException("The self-test never finished; log: $log")
        if ("checks failed" in done) {
            throw GradleException("Self-test failed; log: $log")
        }
    }
}
