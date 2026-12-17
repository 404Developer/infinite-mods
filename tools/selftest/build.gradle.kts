// A test-only mod: builds machines in a headless world, checks how they behave, and stops the
// server. Run it with `gradlew selfTest`. It is never deployed or released.
plugins {
    id("infinite.mod")
}

version = "0.5.0"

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
        dependencies.put("Infinite:Signals", "*")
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
    compileOnly(project(":kinetic"))
    compileOnly(project(":circuitry"))
    compileOnly(project(":signals"))
}
