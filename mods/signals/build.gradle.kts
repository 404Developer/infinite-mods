plugins {
    id("infinite.mod")
}

version = "0.4.0"

infiniteMod {
    name = "Signals"
    displayName = "Infinite Signals"
    description = "Switches, signal wire and predictable control of machines across the Infinite mods."
    mainClass = "com.hytaleinfinite.signals.SignalsPlugin"
    dependencies.putAll(
        mapOf(
            "Infinite:API" to ">=0.4.0",
            "Hytale:BlockModule" to "*",
            "Hytale:Crafting" to "*",
            "Hytale:InteractionModule" to "*",
        )
    )
}

dependencies {
    compileOnly(project(":api"))
}
