// A test-only mod: builds machines in a headless world, checks how they behave, and stops the
// server. Run it with `gradlew selfTest`. It is never deployed or released.
plugins {
    id("infinite.mod")
}

version = "0.9.0"

val external = providers.gradleProperty("kineticTest").orNull == "stowageLatticeInterop"
val dual = external || providers.gradleProperty("kineticTest").orNull == "stowageLattice"
val migration = providers.gradleProperty("kineticTest").orNull == "stowageMigration"
val stowage = providers.gradleProperty("kineticTest").orNull?.startsWith("stowage") == true

infiniteMod {
    name = "SelfTest"
    displayName = "Infinite Self-Test"
    description = "Automated in-world tests for the Infinite mods. Not for play: it builds in the world and stops the server."
    mainClass = when {
        external -> "com.hytaleinfinite.selftest.LatticePartnerTests"
        dual -> "com.hytaleinfinite.selftest.StowageLatticeTests"
        migration -> "com.hytaleinfinite.selftest.StowageMigration"
        providers.gradleProperty("kineticTest").orNull == "stowageLogin" -> "com.hytaleinfinite.selftest.StowageLogin"
        providers.gradleProperty("kineticTest").orNull in setOf("stowageRecovery", "stowageFileFaults") -> "com.hytaleinfinite.selftest.StowageRecovery"
        providers.gradleProperty("kineticTest").orNull == "stowageRoutes" -> "com.hytaleinfinite.selftest.StowageRoutes"
        providers.gradleProperty("kineticTest").orNull == "stowageSurvey" -> "com.hytaleinfinite.selftest.StowageSurvey"
        providers.gradleProperty("kineticTest").orNull == "stowageCarriers" -> "com.hytaleinfinite.selftest.StowageCarriers"
        stowage -> "com.hytaleinfinite.selftest.StowageTests"
        else -> "com.hytaleinfinite.selftest.SelfTestPlugin"
    }
    // One migration probe also runs against the original pack before upgrade and after rollback.
    dependencies.put("Infinite:API", if (migration) ">=0.9.0" else ">=0.10.0")
    if (migration) {
        optionalDependencies.put("Infinite:Stowage", "*")
        optionalDependencies.put("Infinite:Rootstock", "*")
    } else if (stowage) dependencies.put("Infinite:Stowage", "*")
    else dependencies.put("Infinite:Kinetic", "*")
    if (dual || providers.gradleProperty("kineticTest").orNull == "stowageLogin") dependencies.put("Infinite:Lattice", "*")
    if (dual || providers.gradleProperty("kineticTest").orNull in setOf("stowageFamily", "stowageLogin")) {
        dependencies.put("Infinite:Kinetic", "*")
        dependencies.put("Infinite:Glyph", "*")
        dependencies.put("Infinite:Circuitry", "*")
        dependencies.put("Infinite:Signals", "*")
        dependencies.put("Infinite:Rootstock", "*")
    }
    if (external || providers.gradleProperty("kineticTest").orNull in setOf("stowageInterop", "stowageCarriers")) dependencies.put("Trial:Interop", "*")
    for (partner in listOf("Glyph", "Rootstock", "Kinetic", "Circuitry", "Signals")) {
        if (providers.gradleProperty("kineticTest").orNull?.removeSuffix("Restricted") == "stowage$partner") dependencies.put("Infinite:$partner", "*")
    }
    if (!stowage && providers.gradleProperty("kineticTest").orNull != "direct") {
        dependencies.put("Infinite:Circuitry", "*")
        if (providers.gradleProperty("kineticTest").orNull == "glyph") dependencies.put("Infinite:Glyph", "*")
        if (providers.gradleProperty("kineticTest").orNull == "rootstock") dependencies.put("Infinite:Rootstock", "*")
        // Optional, though the wiring suites need it: the server stops a mod's dependents when it
        // reloads that mod, and the reload suite has to outlive Signals.
        optionalDependencies.put("Infinite:Signals", "*")
        dependencies.put("Infinite:Lattice", "*")
    }
}

// Cable and energy fixtures inherit items from an intentionally absent plugin.
if (stowage) {
    // Compare the actual registered recipes to the files shipped with this build, even when
    // a recipe failed to decode. Keep the test index out of both asset packs.
    val definitions = rootProject.fileTree("mods/stowage/src/main/resources/Server/Item/Items/Infinite") {
        include("Stowage_*.json")
    }
    val outputsFile = layout.buildDirectory.file("workshop/stowage-workbench.txt")
    val index = tasks.register("indexStowageRecipes") {
        inputs.files(definitions).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.file(outputsFile)
        doLast {
            val outputs = definitions.files.mapNotNull { file ->
                val definition = groovy.json.JsonSlurper().parse(file) as Map<*, *>
                val recipe = definition["Recipe"] as? Map<*, *> ?: return@mapNotNull null
                val stations = recipe["BenchRequirement"] as List<*>
                if (stations.any { (it as? Map<*, *>)?.get("Id") == "Workbench" }) file.nameWithoutExtension else null
            }.sorted()
            check(outputs.size >= 73) { "Incomplete Stowage recipe catalogue" }
            outputsFile.get().asFile.writeText(outputs.joinToString("\n", postfix = "\n"))
        }
    }
    tasks.named<ProcessResources>("processResources") {
        exclude("Server/**")
        from(index)
    }
} else if (providers.gradleProperty("kineticTest").orNull == "direct") {
    tasks.named<ProcessResources>("processResources") {
        exclude("Server/Item/Items/SelfTest/SelfTest_*.json")
    }
}

dependencies {
    compileOnly(project(":api"))
    compileOnly(project(":stowage"))
    compileOnly(project(":rootstock"))
    compileOnly(project(":glyph"))
    compileOnly(project(":kinetic"))
    compileOnly(project(":circuitry"))
    compileOnly(project(":signals"))
    compileOnly(project(":lattice"))
}
