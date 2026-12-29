// A test-only mod: builds machines in a headless world, checks how they behave, and stops the
// server. Run it with `gradlew selfTest`. It is never deployed or released.
plugins {
    id("infinite.mod")
}

version = "0.9.0"

infiniteMod {
    name = "SelfTest"
    displayName = "Infinite Self-Test"
    description = "Automated in-world tests for the Infinite mods. Not for play: it builds in the world and stops the server."
    mainClass = "com.hytaleinfinite.selftest.SelfTestPlugin"
    dependencies.putAll(
        mapOf(
            "Infinite:API" to "*",
            "Infinite:Kinetic" to "*",
        )
    )
    if (providers.gradleProperty("kineticTest").orNull != "direct") {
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
if (providers.gradleProperty("kineticTest").orNull == "direct") {
    tasks.named<ProcessResources>("processResources") {
        exclude("Server/Item/Items/SelfTest/SelfTest_*.json")
    }
}

dependencies {
    compileOnly(project(":api"))
    compileOnly(project(":rootstock"))
    compileOnly(project(":glyph"))
    compileOnly(project(":kinetic"))
    compileOnly(project(":circuitry"))
    compileOnly(project(":signals"))
    compileOnly(project(":lattice"))
}
