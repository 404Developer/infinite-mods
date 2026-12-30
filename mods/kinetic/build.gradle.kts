plugins {
    id("infinite.mod")
}

version = "0.9.0"

infiniteMod {
    name = "Kinetic"
    displayName = "Infinite Kinetic"
    description = "Rotational power: shafts, cogwheels, gearboxes, cranks, water wheels, windmills and motors, the machines they drive, and the belts, chutes and depots that feed them."
    mainClass = "com.hytaleinfinite.kinetic.KineticPlugin"
    optionalDependencies.put("Hytale:Objectives", "*")
    dependencies.putAll(
        mapOf(
            "Infinite:API" to ">=0.10.0",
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
