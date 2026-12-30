plugins {
    id("infinite.mod")
}

version = "0.9.0"

infiniteMod {
    name = "Stowage"
    displayName = "Infinite Stowage"
    description = "Carry a field pack, label drawers and restock at the workshop with a Return Tag."
    mainClass = "com.hytaleinfinite.stowage.StowagePlugin"
    optionalDependencies.put("Infinite:Glyph", "*")
    dependencies.putAll(mapOf(
        "Infinite:API" to ">=0.10.0",
        "Hytale:BlockModule" to "*",
        "Hytale:Crafting" to "*",
        "Hytale:InteractionModule" to "*",
    ))
}

dependencies {
    compileOnly(project(":api"))
    compileOnly(project(":glyph"))
}

// Check real inventory codecs and routing without installing or launching the game.
// Keep the synthetic items and server classes out of the release jar.
val inventoryChecks = sourceSets.create("inventoryChecks") {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += compileClasspath
}

val checkInventory = tasks.register<JavaExec>("checkInventory") {
    group = "verification"
    description = "Checks Stowage inventory saves and transfers with an in-memory item catalogue."
    classpath = inventoryChecks.runtimeClasspath
    mainClass.set("com.hytaleinfinite.stowage.InventoryChecks")
}

tasks.check { dependsOn(checkInventory) }
