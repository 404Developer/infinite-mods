plugins {
    id("infinite.mod")
}

version = "0.9.0"

infiniteMod {
    name = "Rootstock"
    displayName = "Infinite Rootstock"
    description = "Grow materials, harvest essence and graft living equipment."
    mainClass = "com.hytaleinfinite.rootstock.RootstockPlugin"
    dependencies.putAll(mapOf(
        "Infinite:API" to ">=0.10.0",
        "Hytale:BlockModule" to "*",
        "Hytale:Beam" to "*",
        "Hytale:Crafting" to "*",
        "Hytale:InteractionModule" to "*",
        "Hytale:Farming" to "*"
    ))
}

dependencies {
    compileOnly(project(":api"))
}

// Prebuilt resources keep a normal pack build independent of Python. Keep this fast filter in
// step with rootstock_catalog.discover so a new mineral triggers extension generation.
val stock = file("src/main/resources/Rootstock/Crops.tsv")
val stockRows = stock.readLines().map { it.split('\t') }
val supported = stockRows.map { it[2] }.toSet()
val families = stockRows.map { it[0] }.toSet()
val forms = listOf("Ingot", "Bar", "Crystal", "Shard", "Gem", "Dust")
val formPattern = forms.joinToString("|")
val candidate = Regex("[A-Za-z0-9]+_(?:($formPattern)_(.+)|(.+)_($formPattern))")
val materialNames = rootProject.file("tools/art/rootstock_materials.tsv")
val aliases = materialNames.readLines().map { it.substringBefore('\t') }.toSet()
val additions = rootProject.fileTree("mods") {
    for (suffix in aliases) include("*/src/main/resources/Server/Item/Items/**/*_$suffix.json")
    include("*/src/main/resources/Rootstock/Crops/*.json")
    for (form in forms) {
        include("*/src/main/resources/Server/Item/Items/**/*_${form}_*.json",
                "*/src/main/resources/Server/Item/Items/**/*_${form}.json")
    }
    exclude("rootstock/**")
}.files.filter {
    if (it.parentFile.name == "Crops" && it.parentFile.parentFile.name == "Rootstock") return@filter true
    val id = it.nameWithoutExtension
    if (id in supported || id == "Kinetic_Crystal_Board" || id == "Lattice_Sky_Dust") return@filter false
    if (id.substringAfter('_') in aliases) return@filter true
    val match = candidate.matchEntire(id)?.groupValues ?: return@filter false
    val form = match[1] + match[4]
    val raw = match[2] + match[3]
    if (raw.startsWith("Small_")) return@filter false
    val item = groovy.json.JsonSlurper().parse(it) as Map<*, *>
    if (item["Variant"] == true || item["Consumable"] == true) return@filter false
    if (form == "Ingot" || form == "Bar") return@filter true
    if (raw in families || item["MaxStack"] == 1 ||
        listOf("BlockType","Weapon","Tool","Armor","Utility").any(item::containsKey)) return@filter false
    val category = item["Categories"] as? List<*>
    category.isNullOrEmpty() || category.any { it.toString().substringAfterLast('.') in setOf("Materials","Ingredients","Resources") }
}.sortedBy { it.path }

if (additions.isNotEmpty()) {
    // Adding or removing an ore can change the bills even when its ingot is unchanged.
    val companions = rootProject.fileTree("mods") {
        for (pattern in listOf("*_Ore", "*_Ore_*", "Ore_*", "*_Aquamarine_Shale", "*_Menril_Log", "*_Menril_Sapling", "*_Marble_Raw")) {
            include("*/src/main/resources/Server/Item/Items/**/$pattern.json")
        }
        exclude("rootstock/**")
    }.files.sortedBy { it.path }
    val signature = (additions + companions).map { it.relativeTo(rootProject.projectDir).invariantSeparatorsPath + it.readText() }.hashCode().toUInt().toString(16)
    val output = layout.buildDirectory.dir("generated/rootstock/$signature")
    val extend = tasks.register<Exec>("generateRootstockExtensions") {
        inputs.files(additions, companions, materialNames)
        inputs.file(stock)
        inputs.files(rootProject.fileTree("tools/art") { include("rootstock*.py", "infinite_art/*.py") })
        outputs.dir(output)
        workingDir(rootProject.projectDir)
        commandLine(providers.gradleProperty("python").getOrElse("python"),
            "tools/art/rootstock_extensions.py", output.get().asFile.absolutePath)
    }
    tasks.named<ProcessResources>("processResources") { from(extend) }
}
