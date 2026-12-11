plugins {
    id("infinite.mod")
}

version = "0.3.0"

infiniteMod {
    name = "Kinetic"
    displayName = "Infinite Kinetic"
    description = "Rotational power: shafts, cogwheels, gearboxes, cranks, water wheels and motors, the machines they drive, and the chutes and depots that feed them."
    mainClass = "com.hytaleinfinite.kinetic.KineticPlugin"
    dependencies.putAll(
        mapOf(
            "Infinite:API" to ">=0.3.0",
            "Hytale:BlockModule" to "*",
            "Hytale:Crafting" to "*",
            "Hytale:EntityModule" to "*",
            "Hytale:InteractionModule" to "*",
        )
    )
}

dependencies {
    // Loaded as its own plugin: compile against it, don't bundle it.
    compileOnly(project(":api"))
}
