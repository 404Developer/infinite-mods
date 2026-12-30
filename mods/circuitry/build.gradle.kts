plugins {
    id("infinite.mod")
}

version = "0.9.0"

infiniteMod {
    name = "Circuitry"
    displayName = "Infinite Circuitry"
    description = "Electric power: generators, batteries, cables and the machines that run on them, some of them built from parts."
    mainClass = "com.hytaleinfinite.circuitry.CircuitryPlugin"
    dependencies.putAll(
        mapOf(
            "Infinite:API" to ">=0.10.0",
            "Hytale:BlockModule" to "*",
            "Hytale:EntityModule" to "*",
        )
    )
}

dependencies {
    // Loaded as its own plugin: compile against it, don't bundle it.
    compileOnly(project(":api"))
}
