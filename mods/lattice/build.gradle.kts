plugins {
    id("infinite.mod")
}

version = "0.1.0"

infiniteMod {
    name = "Lattice"
    displayName = "Infinite Lattice"
    description = "Powered storage networks, removable cells, inventory automation and on-demand crafting."
    mainClass = "com.hytaleinfinite.lattice.LatticePlugin"
    optionalDependencies.put("Infinite:Circuitry", "*")
    dependencies.putAll(
        mapOf(
            "Infinite:API" to ">=0.10.0",
            "Hytale:BlockModule" to "*",
            "Hytale:Crafting" to "*",
            "Hytale:InteractionModule" to "*",
        )
    )
}

dependencies {
    compileOnly(project(":api"))
    compileOnly(project(":circuitry"))
}

// The client's UI atlas needs its own paths for the icons on navigation buttons.
tasks.processResources {
    val buttonArt = listOf(
        "Assembler", "Blank_Pattern", "Cell_Workbench", "Controller",
        "Crafting_Card", "Crafting_Monitor", "Crafting_Terminal", "Drive",
        "Encoded_Pattern", "Fluid_Cell_1K", "Glass_Cable", "IO_Port",
        "Import_Bus", "Inscriber", "Interface", "Inverter_Card",
        "Item_Cell_1K", "Level_Emitter", "Memory_Card", "Network_Tool",
        "Pattern_Access_Terminal", "Pattern_Provider", "Portable_Item_Cell_1K", "Processing_Pattern",
        "Smart_Cable", "Smithing_Pattern", "Stonecutting_Pattern", "Terminal",
        "View_Cell",
    )
    from("src/main/resources/Common/Icons/ItemsGenerated") {
        include(buttonArt.map { "Lattice_$it.png" })
        into("Common/UI/Custom/Pages/Infinite/Lattice/Buttons")
    }
}
