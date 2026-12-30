plugins {
    id("infinite.mod")
}

version = "0.10.0"

infiniteMod {
    name = "API"
    displayName = "Infinite API"
    description = "The shared standard behind the Infinite mods: rotational power, energy, items, machine recipes, and the tools to inspect them. Any mod can use it."
    mainClass = "com.hytaleinfinite.api.InfiniteApiPlugin"
    dependencies.putAll(
        mapOf(
            "Hytale:AssetModule" to "*",
            "Hytale:BlockAnimationModule" to "*",
            "Hytale:BlockModule" to "*",
            "Hytale:Crafting" to "*",
            "Hytale:EntityModule" to "*",
            "Hytale:InteractionModule" to "*",
        )
    )
}
