import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

plugins {
    id("infinite.mod")
}

version = "0.9.0"

infiniteMod {
    name = "Glyph"
    displayName = "Infinite Glyph"
    description = "Program Lua terminals, build tracked rovers and connect your workshop."
    mainClass = "com.hytaleinfinite.glyph.GlyphPlugin"
    dependencies.putAll(mapOf(
        "Infinite:API" to ">=0.10.0",
        "Hytale:BlockModule" to "*",
        "Hytale:Crafting" to "*",
        "Hytale:InteractionModule" to "*",
    ))
}

val interpreter = configurations.create("interpreter")
val vorbis = configurations.create("vorbis")
// The server supplies Netty 4.2, except for the optional proxy and SOCKS modules.
val proxy = configurations.create("proxy")
configurations.compileOnly { extendsFrom(interpreter, vorbis, proxy) }

dependencies {
    compileOnly(project(":api"))
    interpreter("cc.tweaked:cobalt:0.9.10") { isTransitive = false }
    vorbis("io.github.jseproject:jse-spi-vorbis:1.1.0") { isTransitive = false }
    proxy("io.netty:netty-handler-proxy:4.2.15.Final") { isTransitive = false }
    proxy("io.netty:netty-codec-socks:4.2.15.Final") { isTransitive = false }
}

tasks.named<Jar>("jar") {
    manifest.attributes["Implementation-Version"] = project.version.toString()
    from(provider { zipTree(interpreter.singleFile) }) {
        include("org/squiddev/**", "cc/tweaked/cobalt/**")
    }
    from(provider { zipTree(vorbis.singleFile) }) {
        include("org/xiph/vorbis/**")
    }
    from(provider { proxy.files.map { zipTree(it) } }) {
        include("io/netty/handler/proxy/**", "io/netty/handler/codec/socks*/**")
    }
}

// Check the same index the interpreter reads, including programs for optional devices.
tasks.processResources {
    doLast {
        // Assemble the held models from the same 63 interchangeable parts as the
        // frame. Keep the hundreds of derived combinations out of source control.
        val parts = destinationDir.resolve("Common/Characters/Infinite/Glyph/Rigs")
        val models = destinationDir.resolve("Common/Items/Infinite/Glyph/Rigs")
        models.mkdirs()
        // The held rig shares its block UVs, but its item atlas requires whole
        // 32-pixel tiles. Extend only the transparent right and bottom margins.
        destinationDir.resolve("Common/Blocks/Infinite/Glyph/Equipment").listFiles()
            .orEmpty().filter { it.extension == "png" }.forEach { source ->
                val enamel = requireNotNull(ImageIO.read(source)) { "Invalid rig texture $source" }
                val w = enamel.width
                val h = enamel.height
                val tile = BufferedImage((w + 31) / 32 * 32, (h + 31) / 32 * 32, BufferedImage.TYPE_INT_ARGB)
                tile.setRGB(0, 0, w, h, enamel.getRGB(0, 0, w, h, null, 0, w), 0, w)
                check(ImageIO.write(tile, "png", models.resolve(source.name))) { "Could not pad $source" }
            }
        for (kind in listOf("Rover", "Orchard_Rover", "Gilded_Rover")) {
            fun children(part: String): String {
                val doc = JsonSlurper().parse(parts.resolve("${kind}_$part.blockymodel")) as Map<*, *>
                val root = (doc["nodes"] as List<*>).single() as Map<*, *>
                return JsonOutput.toJson(root["children"]).removeSurrounding("[", "]")
            }
            val body = children("Body")
            val port = (1..10).map { children("Left$it") }
            val starboard = (1..10).map { children("Right$it") }
            for (roll in 0..1) for (l in 0..10) for (r in 0..10) {
                val index = 1 + 121 * roll + 11 * l + r
                val boxes = listOfNotNull(body, port.getOrNull(l - 1), starboard.getOrNull(r - 1)).joinToString(",")
                val pose = """{"id":"1","name":"Carriage","position":{"x":0,"y":${32*roll},"z":0},"orientation":{"x":0,"y":0,"z":$roll,"w":${1-roll}}"""
                val group = """"shape":{"type":"none","offset":{"x":0,"y":0,"z":0},"stretch":{"x":1,"y":1,"z":1},"settings":{"isPiece":false},"textureLayout":{},"unwrapMode":"custom","visible":true,"doubleSided":false,"shadingMode":"flat"}"""
                models.resolve("${kind}_$index.blockymodel")
                    .writeText("""{"nodes":[$pose,$group,"children":[$boxes]}],"format":"prop","lod":"auto"}""")
            }
        }
        // The client chooses a single appearance. A second texture-only rule
        // can suppress the model, so give each finish and pose one condition.
        for (kind in listOf("Rover", "Quarry_Rover", "Orchard_Rover", "Gilded_Rover")) {
            val chassis = if (kind == "Quarry_Rover") "Rover" else kind
            val path = "Items/Infinite/Glyph/Rigs/${chassis}"
            val file = destinationDir.resolve("Server/Item/Items/Infinite/Glyph_$kind.json")
            val item = JsonSlurper().parse(file) as Map<*, *>
            // Seventeen paint options for each of plain, rainbow and trans pride trim.
            val variants = (0 until 17 * 3).flatMap { enamel ->
                val texture = path + (if (enamel > 0) "_$enamel" else "") + ".png"
                (1..242).map { rig ->
                    val key = enamel * 242 + rig
                    mapOf("Condition" to listOf(key, key), "Model" to "${path}_$rig.blockymodel", "Texture" to texture)
                }
            }
            file.writeText(JsonOutput.toJson(item + ("ItemAppearanceConditions" to mapOf("Glyph_Rig" to variants))))
        }
        val root = destinationDir.resolve("glyph/rom")
        val expected = root.resolve("files.lst").readLines().filter { it.isNotBlank() }
        val actual = root.walkTopDown().filter { it.isFile && it.extension == "lua" }
            .map { it.relativeTo(root).invariantSeparatorsPath }.toSet()
        check(expected.size == expected.distinct().size) { "Duplicate entry in Glyph ROM index" }
        check(expected.toSet() == actual) {
            "Glyph ROM missing ${expected - actual}, unlisted ${actual - expected.toSet()}"
        }
        check(root.resolve("help.txt").isFile) { "Glyph handbook missing" }
        val archive = destinationDir.resolve("glyph/archive")
        check(archive.list()?.toSet() == setOf("README", "firefly.lua", "survey.lua")) { "Incomplete Archive Disk" }
        // The server accepts these documents as assets. The client parses template
        // arguments only before the first property or child in each instance.
        val lateArgument = Regex("""\b\w+\s*:[^{};]+;\s*@\w+\s*=""")
        destinationDir.resolve("Common/UI/Custom/Pages/Infinite").listFiles()
            .orEmpty().filter { it.name.startsWith("Glyph_") && it.extension == "ui" }.forEach { page ->
                val contents = page.readText()
                val bad = lateArgument.find(contents)
                if (bad != null) {
                    val line = 1 + contents.take(bad.range.first).count { it == '\n' }
                    error("${page.name}:$line: template arguments must precede UI properties")
                }
            }
    }
}
