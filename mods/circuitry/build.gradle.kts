plugins {
    id("infinite.mod")
}

version = "0.1.0"

infiniteMod {
    name = "Circuitry"
    displayName = "Infinite Circuitry"
    description = "Electric power: dynamos, batteries, cables and the machines that run on them."
    mainClass = "com.hytaleinfinite.circuitry.CircuitryPlugin"
    dependencies.putAll(
        mapOf(
            "Infinite:API" to ">=0.1.0",
            "Hytale:BlockModule" to "*",
            "Hytale:EntityModule" to "*",
        )
    )
}

dependencies {
    // Loaded as its own plugin: compile against it, don't bundle it.
    compileOnly(project(":api"))
}
