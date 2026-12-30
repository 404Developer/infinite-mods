// Tasks for the whole family. Each mod's own build lives in its folder (see build-logic/).
//
//   gradlew checkMods   load every mod in the real Hytale server (no world) and fail on any error;
//                       first, check item visuals, particles and UI translations
//   gradlew selfTest    build test machines in a headless world and check them
//   gradlew stowagePlaytest   build a Hytale: Infinite .infpack and server ZIP
//   gradlew deploy      copy every mod into the Hytale: Infinite pack's instance to play-test it
//
// They find Hytale and the launcher's data in their default places; pass -Phytale.home=... or
// -Pinfinite.deployDir=... to change that.

import groovy.json.JsonOutput
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.jar.JarFile
import javax.imageio.ImageIO

val appData: String = System.getenv("APPDATA") ?: ""
val hytaleHome = providers.gradleProperty("hytale.home")
    .orElse("$appData/Hytale/install/release/package/game/latest")
// The official pack's instance in the Hytale: Infinite launcher, which switches its mods on in all of
// its worlds. Plain Hytale's own Mods folder stays untouched.
val deployDir = providers.gradleProperty("infinite.deployDir")
    .orElse("$appData/HytaleInfinite/instances/hytale-infinite/UserData/Mods")

// Keep both server test plugins out of all deployment and playtest paths.
val releaseProjects = subprojects.filter { it.name != "selftest" && it.name != "interop" }

val modJars = provider {
    releaseProjects.map { it.tasks.named<Jar>("jar").get().archiveFile.get().asFile }
}

// Check packaged manifests and actual call sites, including lambdas. An older API
// may have the same file name or version as a locally built development jar.
val checkApiLinkage = tasks.register<JavaExec>("checkApiLinkage") {
    group = "verification"
    description = "Links each finished mod against its declared minimum Infinite API."
    dependsOn(releaseProjects.map { "${it.path}:jar" })
    val checker = file("tools/verify/CheckApiLinks.java")
    val jars = files(modJars)
    val candidate = providers.gradleProperty("verifyApiJar").map { file(it) }
    inputs.files(jars, checker)
    if (candidate.isPresent) inputs.file(candidate)
    mainClass.set(checker.absolutePath)
    classpath = files(provider { project(":api").configurations.getByName("compileClasspath") })
    doFirst {
        fun manifest(jar: File) = JarFile(jar).use { pack ->
            pack.getInputStream(requireNotNull(pack.getJarEntry("manifest.json")) { "No manifest in $jar" }).use {
                groovy.json.JsonSlurper().parse(it) as Map<*, *>
            }
        }
        val bundled = jars.single { it.name.startsWith("Infinite-API-") }
        val api = candidate.getOrElse(bundled)
        val apiManifest = manifest(api)
        require(apiManifest["Group"] == "Infinite" && apiManifest["Name"] == "API") { "Wrong API jar $api" }
        val minimum = apiManifest["Version"]
        require(minimum is String && minimum == manifest(bundled)["Version"]) {
            "Cannot substitute Infinite API $minimum for ${bundled.name}"
        }
        val clients = jars.filter { it != bundled }.sortedBy { it.name }
        for (mod in clients) {
            val floor = (manifest(mod)["Dependencies"] as Map<*, *>)["Infinite:API"]
            require(floor == ">=$minimum") { "${mod.name} declares Infinite:API $floor, expected >=$minimum" }
        }
        args(api.absolutePath)
        args(clients.map { it.absolutePath })
    }
}

tasks.register("check") { dependsOn(checkApiLinkage) }

// Two stable preview identities let friends update either instance from a file without
// attaching it to the published pack's update feed or overriding the other preview.
val previewLattice = releaseProjects.any { it.name == "lattice" }
val previewBase = if (previewLattice) "Infinite-Stowage-Lattice-playtest" else "Infinite-Stowage-playtest"
val previewFile = layout.buildDirectory.file("stowage-test/manifest/pack.json")
val previewSums = layout.buildDirectory.file("stowage-test/checksums/SHA256SUMS.txt")

val playtestChecksums = tasks.register("stowagePlaytestChecksums") {
    dependsOn(checkApiLinkage)
    dependsOn(releaseProjects.map { "${it.path}:jar" })
    val jars = files(modJars)
    inputs.files(jars).withPathSensitivity(PathSensitivity.NAME_ONLY)
    inputs.property("withLattice", previewLattice)
    outputs.files(previewSums, previewFile)
    doLast {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashes = jars.sortedBy { it.name }.associateWith {
            HexFormat.of().formatHex(digest.digest(it.readBytes()))
        }
        val expected = setOf("API", "Circuitry", "Glyph", "Kinetic", "Rootstock", "Signals", "Stowage") +
            if (previewLattice) setOf("Lattice") else emptySet()
        val mods = hashes.map { (jar, hash) ->
            val name = jar.name.removePrefix("Infinite-").substringBefore('-')
            check(name in expected && jar.name.startsWith("Infinite-$name-")) { "Unexpected playtest jar: $jar" }
            mapOf(
                "id" to if (name == "API") "infinite-api" else name.lowercase(),
                "name" to if (name == "API") "Infinite API" else name,
                "category" to "Infinite",
                "source" to mapOf("type" to "file", "path" to "mods/${jar.name}"),
                "hashes" to mapOf("sha256" to hash),
                "size" to jar.length()
            )
        }
        check(mods.map { it["id"] }.toSet().size == expected.size && mods.size == expected.size) {
            "A playtest requires one jar for each of $expected"
        }
        val manifest = mapOf(
            "formatVersion" to 1,
            "id" to if (previewLattice) "hytale-infinite-stowage-lattice" else "hytale-infinite-stowage",
            "name" to if (previewLattice) "Hytale: Infinite - Stowage + Lattice" else "Hytale: Infinite - Stowage",
            "version" to "0.0.10-stowage.5-dev",
            "summary" to "Unreleased workshop preview. Start a fresh world in this instance.",
            "authors" to listOf("Hytale: Infinite team"),
            "branding" to mapOf("icon" to "branding/icon.png", "accent" to "#36d6cb", "accentAlt" to "#f0bb5c"),
            "game" to mapOf("patchline" to "release", "minVersion" to "0.8.3"),
            "mods" to mods
        )
        previewFile.get().asFile.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)) + "\n")
        val lines = hashes.map { (jar, hash) -> "$hash  Mods/${jar.name}" }
        previewSums.get().asFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}

fun Zip.playtestFiles() {
    dependsOn(playtestChecksums, ":stowage:checkInventory", "checkItemVisuals", "checkUiTranslations",
        "checkUiAtlas", "checkParticles")
    destinationDirectory.set(rootProject.layout.buildDirectory.dir("stowage-test"))
    entryCompression = ZipEntryCompression.STORED
    duplicatesStrategy = DuplicatesStrategy.FAIL
    isReproducibleFileOrder = true
    isPreserveFileTimestamps = false
    from("LICENSE", "LICENSE-ASSETS.md")
    from("mods/stowage/PLAYTEST.txt") { rename { "README.txt" } }
    if (previewLattice) from("mods/lattice/STOWAGE-TEST.md")
}

val playtestServer = tasks.register<Zip>("stowageServerZip") {
    playtestFiles()
    archiveFileName.set("$previewBase.zip")
    from(previewSums)
    from(modJars) { into("Mods") }
}

tasks.register<Zip>("stowagePlaytest") {
    group = "infinite"
    description = "Builds a Hytale: Infinite .infpack for an isolated workshop and the matching server ZIP."
    playtestFiles()
    dependsOn(playtestServer)
    archiveFileName.set("$previewBase.infpack")
    entryCompression = ZipEntryCompression.DEFLATED
    val icon = if (previewLattice) "lattice/src/main/resources/Common/Icons/ItemsGenerated/Lattice_Crafting_Terminal.png"
        else "stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Pack.png"
    from("mods/$icon") { into("branding"); rename { "icon.png" } }
    from(previewFile)
    from(modJars) { into("mods") }
    doLast { logger.lifecycle("Install in Hytale: Infinite with From a .infpack file…  ${archiveFile.get().asFile}") }
}

tasks.register("deploy") {
    dependsOn(checkApiLinkage)
    group = "infinite"
    description = "Builds every mod and copies it into the Hytale: Infinite pack's instance, replacing older Infinite jars."
    dependsOn("checkItemVisuals", "checkUiTranslations", "checkUiAtlas")
    dependsOn(releaseProjects.map { "${it.path}:jar" })
    doLast {
        val dir = file(deployDir.get())
        dir.mkdirs()
        // Only our own files are touched: everything else in the folder is the player's.
        dir.listFiles { f -> f.name.startsWith("Infinite-") && f.name.endsWith(".jar") }?.forEach { it.delete() }
        modJars.get().forEach { it.copyTo(dir.resolve(it.name), overwrite = true) }
        logger.lifecycle("Deployed ${modJars.get().size} mods to $dir")
    }
}

// The client parses every UI file on join. An underscore is valid in an item ID, but ends
// a bare %translation reference even when that full key exists in the language file.
tasks.register("checkUiTranslations") {
    group = "infinite"
    description = "Checks bare UI translation keys for invalid underscores and missing English text."
    val layouts = releaseProjects.map { it.fileTree("src/main/resources/Common/UI/Custom") { include("**/*.ui") } }
    val languages = releaseProjects.map { it.fileTree("src/main/resources/Server/Languages/en-US") { include("*.lang") } }
    inputs.files(layouts, languages)
    doLast {
        // Only check definitions we ship. Other namespaces can belong to the game.
        val dictionaries = languages.flatMap { it.files }
        val namespaces = dictionaries.map { it.nameWithoutExtension }.toSet()
        val translated = mutableSetOf<String>()
        dictionaries.forEach { file ->
            file.forEachLine { line ->
                if (line.substringAfter('=', "").isNotBlank()) {
                    translated += "${file.nameWithoutExtension}.${line.substringBefore('=').trim()}"
                }
            }
        }
        val token = Regex("""//.*|"(?:\\.|[^"\\])*"|%([\w.]+)""")
        val problems = mutableListOf<String>()
        layouts.forEach { files ->
            files.forEach { file ->
                file.readLines().forEachIndexed { index, line ->
                    token.findAll(line).forEach { match ->
                        val key = match.groupValues[1]
                        if ('_' in key) {
                            problems += "${file.relativeTo(rootDir)}:${index + 1}  Use a UI key without underscores for %$key"
                        } else if (key.substringBefore('.') in namespaces && key !in translated) {
                            problems += "${file.relativeTo(rootDir)}:${index + 1}  Missing English text for %$key"
                        }
                    }
                }
            }
        }
        if (problems.isNotEmpty()) throw GradleException(problems.joinToString("\n"))
    }
}

// A placed block can look fine while its carried item has a missing texture. Check the
// item and block paths separately, with the same case-sensitive names as the packaged files.
tasks.register("checkItemVisuals") {
    group = "infinite"
    description = "Checks carried models, textures and icons for every item."
    dependsOn(releaseProjects.map { "${it.path}:processResources" })
    val heldImages = releaseProjects.map { project ->
        project.fileTree(project.layout.buildDirectory.dir("resources/main/Common/Items")) { include("**/*.png") }
    }
    val roots = releaseProjects.map { it.file("src/main/resources") }
    doLast {
        val problems = mutableListOf<String>()
        var count = 0
        // Item textures occupy whole 32-pixel tiles in the client atlas. A miniature
        // can have transparent padding to the right and below the original pixels.
        fun sameArtwork(placed: File, held: File): Boolean {
            val original = ImageIO.read(placed) ?: return false
            val item = ImageIO.read(held) ?: return false
            if (item.width != (original.width + 31) / 32 * 32 ||
                item.height != (original.height + 31) / 32 * 32) return false
            for (y in 0 until item.height) {
                for (x in 0 until item.width) {
                    val expected = if (x < original.width && y < original.height) original.getRGB(x, y) else 0
                    if (item.getRGB(x, y) != expected) return false
                }
            }
            return true
        }
        roots.forEach { root ->
            val common = root.resolve("Common")
            val paths = fileTree(common).files.map { it.relativeTo(common).invariantSeparatorsPath }.toSet()
            // A miniature can move the root nodes to centre a machine whose controller sits
            // at one edge. All of its parts and their texture coordinates must still match.
            fun pieces(path: String, carried: Boolean = false): List<Any> {
                val mesh = groovy.json.JsonSlurper().parse(common.resolve(path)) as Map<*, *>
                val nodes = mesh["nodes"] as List<*>
                // A flat assembly can tilt as one piece in the hand. Verify every part inside
                // the empty pivot against its assembled counterpart, including all child poses.
                val pivot = nodes.singleOrNull() as? Map<*, *>
                val shape = pivot?.get("shape") as? Map<*, *>
                val parts = if (carried && pivot != null && pivot["name"] == "Carry"
                    && shape?.get("type") == "none" && shape["visible"] == true) {
                    pivot["children"] as List<*>
                } else nodes
                return parts.map { (it as Map<*, *>).filterKeys { k -> k != "position" } }
            }
            fun showsAssembly(item: Map<*, *>, block: Map<*, *>): Boolean {
                val model = item["Model"] as? String ?: return false
                val texture = item["Texture"] as? String ?: return false
                val scale = (item["Scale"] as? Number)?.toDouble() ?: return false
                if (model !in paths || texture !in paths || scale <= 0 || scale > 1 || "Animation" in item) return false
                val states = (block["State"] as Map<*, *>)["Definitions"] as Map<*, *>
                val held = pieces(model, carried = true)
                return listOf("Built", "On").any { name ->
                    val state = states[name] as? Map<*, *> ?: return@any false
                    val complete = state["CustomModel"] as? String ?: return@any false
                    val skins = state["CustomModelTexture"] as? List<*> ?: return@any false
                    complete in paths && held == pieces(complete) && skins.any { skin ->
                        val path = (skin as Map<*, *>)["Texture"] as String
                        path in paths && sameArtwork(common.resolve(path), common.resolve(texture))
                    }
                }
            }
            fun checkAtlasTexture(file: File, texture: String) {
                val image = ImageIO.read(common.resolve(texture))
                if (image == null || image.width % 32 != 0 || image.height % 32 != 0) {
                    problems += "${file.name} needs a texture in whole 32-pixel tiles ($texture)"
                }
            }
            // Model props share the item texture atlas.
            fileTree(root) { include("Server/Models/Infinite/**/*.json") }.forEach { file ->
                val definition = groovy.json.JsonSlurper().parse(file) as Map<*, *>
                val texture = definition["Texture"] as? String
                if (texture != null && texture in paths) checkAtlasTexture(file, texture)
            }
            fileTree(root) { include("Server/Item/Items/**/*.json") }.forEach { file ->
                val item = groovy.json.JsonSlurper().parse(file) as Map<*, *>
                val block = item["BlockType"] as? Map<*, *>
                fun asset(label: String, path: Any?, directory: String) {
                    if (path !is String || !path.startsWith(directory) || path !in paths) {
                        problems += "${file.name} needs $label in $directory (found $path)"
                    }
                }
                asset("an icon", item["Icon"], "Icons/")
                if (block == null || "Model" in item || "Texture" in item) {
                    asset("a carried model", item["Model"], "Items/")
                    asset("a carried texture", item["Texture"], "Items/")
                    val texture = item["Texture"] as? String
                    if (texture != null && texture in paths) checkAtlasTexture(file, texture)
                }
                if (block != null && block["DrawType"] == "Model") {
                    asset("a block model", block["CustomModel"], "Blocks/")
                    val textures = block["CustomModelTexture"] as? List<*>
                    if (textures.isNullOrEmpty()) problems += "${file.name} needs a block texture"
                    textures?.forEach { asset("a block texture", (it as? Map<*, *>)?.get("Texture"), "Blocks/") }
                    val components = (block["BlockEntity"] as? Map<*, *>)?.get("Components") as? Map<*, *>
                    if (components?.containsKey("InfiniteAssembly") == true && !showsAssembly(item, block)) {
                        problems += "${file.name} needs a still miniature of the assembled machine in hand"
                    }
                }
                count++
            }
        }
        // Include generated item appearances, even if the base item uses a different texture.
        heldImages.forEach { images ->
            images.forEach { png ->
                val (w, h) = pngSize(png)
                if (w < 32 || h < 32 || w % 32 != 0 || h % 32 != 0) {
                    problems += "${png.relativeTo(rootDir)} is ${w}x$h and needs whole 32-pixel tiles"
                }
            }
        }
        check(count > 0) { "No item definitions found" }
        check(problems.isEmpty()) { problems.joinToString("\n") }
        logger.lifecycle("Checked carried visuals for $count items")
    }
}

fun pngSize(png: File): Pair<Int, Int> {
    val head = png.inputStream().use { it.readNBytes(24) }
    fun int(at: Int) = (0 until 4).fold(0) { n, i -> (n shl 8) or (head[at + i].toInt() and 0xFF) }
    return int(16) to int(20)
}

// The client packs the whole family's UI together with its own, including hidden frames.
// 0.8.3 rejected 1,616 images at 66.8M mod pixels, including native controls
// and every Lattice button. Allow for native art, packing gaps and other mods.
// This is a family budget. Only a client log can establish a successful upload.
tasks.register("checkUiAtlas") {
    group = "infinite"
    description = "Checks the combined pixel area of the mods' menu images."
    // Count the actual client resources, including icons copied to UI paths at build time.
    dependsOn(releaseProjects.map { "${it.path}:processResources" })
    val images = releaseProjects.map { project ->
        project.fileTree(project.layout.buildDirectory.dir("resources/main/Common/UI/Custom")) { include("**/*.png") }
    }
    inputs.files(images)
    doLast {
        val budget = 24L * 1024 * 1024
        val files = images.flatMap { it.files }
        val pixels = files.sumOf { file ->
            val (width, height) = pngSize(file)
            width.toLong() * height
        }
        check(pixels <= budget) { "Menu images use $pixels pixels of $budget. Reduce repeated backgrounds or animation frames." }
        logger.lifecycle("Checked ${files.size} menu images using $pixels of $budget pixels")
    }
}

// What the game's client wants of particles that the server doesn't check when it loads them.
tasks.register("checkParticles") {
    group = "infinite"
    description = "Fails on particle pictures the game won't show, and on particles that never show."
    val roots = releaseProjects.map { it.file("src/main/resources") }
    doLast {
        val problems = mutableListOf<String>()
        roots.forEach { root ->
            // The client shows no particle picture whose sides aren't a multiple of 32 pixels.
            fileTree(root) { include("Common/Particles/**/*.png") }.forEach { png ->
                val (w, h) = pngSize(png)
                if (w < 32 || h < 32 || w % 32 != 0 || h % 32 != 0) {
                    problems += "${png.relativeTo(rootDir)} is ${w}x$h: the game shows particle pictures only in multiples of 32 pixels"
                }
            }
            fileTree(root) { include("Server/Particles/**/*.particlespawner") }.forEach { file ->
                val particle = (groovy.json.JsonSlurper().parse(file) as Map<*, *>)["Particle"] as? Map<*, *> ?: return@forEach
                // An animation's opacities multiply the first frame's: from 0, it never shows.
                val first = particle["InitialAnimationFrame"] as? Map<*, *>
                if ((first?.get("Opacity") as? Number)?.toDouble() == 0.0) {
                    problems += "${file.name} starts at Opacity 0, which its animation only multiplies: it never shows"
                }
                val texture = particle["Texture"] as? String ?: return@forEach
                val png = File(root, "Common/$texture")
                if (!texture.startsWith("Particles/Textures/Infinite/")) return@forEach
                if (!png.isFile) {
                    problems += "${file.name} shows $texture, which isn't there"
                    return@forEach
                }
                val frame = particle["FrameSize"] as? Map<*, *> ?: return@forEach
                val fw = (frame["Width"] as Number).toInt()
                val fh = (frame["Height"] as Number).toInt()
                val (w, h) = pngSize(png)
                if (fw <= 0 || fh <= 0 || w % fw != 0 || h % fh != 0) {
                    problems += "${file.name} cuts $texture (${w}x$h) into frames of ${fw}x$fh, which don't fit it"
                }
            }
        }
        if (problems.isNotEmpty()) {
            problems.forEach { logger.error(it) }
            throw GradleException("${problems.size} problem(s) with the Infinite mods' particles")
        }
        logger.lifecycle("Every Infinite particle can be shown")
    }
}

tasks.register<Exec>("checkMods") {
    dependsOn(checkApiLinkage)
    group = "infinite"
    description = "Loads every mod in the real Hytale server (bare, no world) and fails on any plugin or asset error."
    dependsOn(releaseProjects.map { "${it.path}:jar" })
    dependsOn("checkParticles", "checkUiTranslations", "checkUiAtlas", "checkItemVisuals")
    val work = layout.buildDirectory.dir("check-server").get().asFile
    val log = work.resolve("check.log")
    workingDir = work
    executable = File(System.getProperty("java.home"), "bin/java").path
    args(
        "-jar", "${hytaleHome.get()}/Server/HytaleServer.jar",
        "--assets", "${hytaleHome.get()}/Assets.zip",
        "--bare",
        "--validate-assets",
        "--shutdown-after-validate",
        "--disable-sentry",
    )
    isIgnoreExitValue = true
    doFirst {
        // The server loads the mods folder in its working directory.
        val mods = work.resolve("mods")
        mods.deleteRecursively()
        mods.mkdirs()
        modJars.get().forEach { it.copyTo(mods.resolve(it.name), overwrite = true) }
        standardOutput = log.outputStream()
        errorOutput = standardOutput
    }
    doLast {
        // The server reports problems in its log but still exits cleanly, so read the log. A
        // problem is a warning or error, with the lines that follow it, that mentions our mods.
        val ours = Regex("infinite|kinetic|circuitry|lattice|rootstock|glyph|stowage|\\bsignals\\b", RegexOption.IGNORE_CASE)
        val entry = Regex("""^\[\d{4}/\d{2}/\d{2} [\d:]+\s+(\w+)]""")
        val colour = Regex("\u001B\\[[0-9;]*m")
        val problems = mutableListOf<String>()
        var current: MutableList<String>? = null
        fun close() {
            current?.let { if (it.any(ours::containsMatchIn)) problems += it.take(12).joinToString("\n") }
            current = null
        }
        log.readLines().map { it.replace(colour, "") }.forEach { line ->
            val level = entry.find(line)?.groupValues?.get(1)
            when {
                level != null -> {
                    close()
                    if (level == "SEVERE" || level == "WARN") current = mutableListOf(line)
                }
                line.contains("failed to load") -> {
                    close()
                    current = mutableListOf(line)
                }
                else -> current?.add(line)
            }
        }
        close()
        if (problems.isNotEmpty()) {
            problems.forEach { logger.error(it + "\n") }
            throw GradleException("${problems.size} problem(s) with the Infinite mods; full log: $log")
        }
        // A mismatched server and Assets.zip can stop validation before any plugin reports an error.
        val code = executionResult.get().exitValue
        if (code != 0) throw GradleException("Hytale validation exited with code $code. Check the server and Assets.zip versions. See $log")
        logger.lifecycle("All Infinite mods loaded cleanly (log: $log)")
    }
}

// Every phase starts in a fresh directory. The only input from the 0.0.10 installation is
// its six verified jars. In particular, no player save or live instance is ever opened.
fun exerciseStowageMigration(seed: File, release: File, checksums: File, files: List<File>,
                              run: (String, File) -> Unit) {
    fun digest(file: File) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.readBytes()))
    val originals = checksums.readLines().filter { it.isNotBlank() }.associate { row ->
        val (hash, name) = row.split("  ")
        require(name.matches(Regex("Infinite-(API|Kinetic|Circuitry|Signals|Rootstock|Glyph)-0[.]9[.]0[.]jar")))
        val file = release.resolve(name)
        require(file.isFile && digest(file) == hash) { "Need the 0.0.10 jar $name in $release" }
        name to file
    }
    require(originals.size == 6)
    val driver = seed.resolve("mods").listFiles().orEmpty().single { it.name.startsWith("Infinite-SelfTest-") }
    val workspace = seed.parentFile
    val prepared = java.nio.file.Files.createTempDirectory(workspace.toPath(), "migration-jars-").toFile()
    val current = files.map { it.copyTo(prepared.resolve(it.name)) }
    val report = workspace.resolve("stowageMigration.worlds.txt")
    report.writeText("")
    fun record(phase: String, target: File) {
        report.appendText("$phase  ${target.name}\n")
        target.resolve("disposable-migration-world").writeText(phase)
        run("stowageMigration$phase", target)
    }
    fun snapshot(source: File): List<File> = source.walkTopDown().onEnter {
        require(!java.nio.file.Files.isSymbolicLink(it.toPath())) { "Unexpected link in $source" }
        it.parentFile != source || it.name !in setOf("logs", "telemetry")
    }.filter {
        require(!java.nio.file.Files.isSymbolicLink(it.toPath())) { "Unexpected link in $source" }
        it.isFile && it.name != "disposable-migration-world" && it.extension != "jar"
    }.toList()

    fun hashes(source: File) = snapshot(source).associate { it.relativeTo(source).path to digest(it) }
    fun clone(source: File, phase: String, jars: Collection<File>): File {
        val target = java.nio.file.Files.createTempDirectory(workspace.toPath(), "migration-$phase-").toFile()
        for (file in snapshot(source)) file.copyTo(target.resolve(file.relativeTo(source)))
        for (file in jars + driver) file.copyTo(target.resolve("mods/" + file.name))
        record(phase, target)
        return target
    }

    originals.values.forEach { it.copyTo(seed.resolve("mods/" + it.name)) }
    record("Seed", seed)
    val backup = hashes(seed)
    check(backup.isNotEmpty())
    val upgraded = clone(seed, "Upgrade", current)
    val reference = hashes(upgraded)
    clone(upgraded, "Full", current)
    val partners = mapOf("Kinetic" to "Kinetic", "Circuitry" to "Circuitry", "Rootstock" to "Rootstock",
        "Glyph" to "Glyph", "Signals" to "Signals", "Interop" to "Trial", "Lattice" to "Lattice")
    for ((component, owner) in partners) {
        val without = current.filterNot { it.name.startsWith("Infinite-$component-") }
        if (component == "Lattice" && without.size == current.size) continue
        require(without.size + 1 == current.size) { "Missing or duplicate $component" }
        val reduced = clone(upgraded, "Remove$owner", without)
        clone(reduced, "Restore$owner", current)
    }
    clone(seed, "Rollback", originals.values)
    check(backup == hashes(seed) && reference == hashes(upgraded)) { "The original worlds changed" }
}

// Compare the independently saved files after each boot, including the interrupted one.
fun checkChannelReceipt(world: File) {
    val folder = world.resolve("mods/Infinite_Stowage")
    fun hash(file: File) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.readBytes()))
    val ledger = hash(folder.resolve("Channels.bson"))
    val marker = folder.resolve("Channels.bson.session").takeIf { it.exists() }?.let(::hash) ?: "-"
    check(folder.resolve("Channels.bson.receipt").readText() == "Stowage receipt 1\n$ledger\n$marker\n") {
        "Receipt does not match the shared ledger and session in $world"
    }
}

// The test driver, never the plugin, owns the file faults. Move the original out of the way
// and only restore it if the server has left the missing or substituted file untouched.
fun withChannelFault(world: File, name: String, substitute: ByteArray?, run: () -> Unit) {
    val root = world.toPath().toRealPath()
    val folder = root.resolve("mods/Infinite_Stowage")
    val target = folder.resolve(name)
    require(root.fileName.toString().startsWith("recovery-") && folder.toRealPath() == folder)
    require(world.resolve("disposable-recovery-world").readText() == "Probe")
    require(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS))
    val saved = Files.move(target, root.resolve("original-$name"))
    if (substitute != null) Files.write(target, substitute, StandardOpenOption.CREATE_NEW)
    try {
        run()
    } finally {
        if (substitute != null) {
            check(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) &&
                Files.readAllBytes(target).contentEquals(substitute)) { "Unexpected write to $target" }
            Files.delete(target)
        }
        check(Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) { "Unexpected replacement of $target" }
        Files.move(saved, target)
    }
}

fun exerciseLiveChannelFaults(seed: File, world: File, server: Process, timeoutMinutes: Long) {
    val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(timeoutMinutes)
    fun await(name: String) {
        while (!world.resolve(name).isFile) {
            check(System.nanoTime() < deadline && !server.waitFor(25, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                "Did not reach $name in $world"
            }
        }
    }
    val ledger = "mods/Infinite_Stowage/Channels.bson"
    val previous = seed.resolve(ledger).readBytes()
    val faults = listOf("Channels.bson.session" to null, "Channels.bson" to previous,
        "Channels.bson.receipt" to "truncated".toByteArray())
    for ((index, fault) in faults.withIndex()) {
        val gate = index + 1
        await("probe-ready-$gate")
        checkChannelReceipt(world)
        val paid = world.resolve(ledger).readBytes()
        check(paid.size == previous.size && !paid.contentEquals(previous)) { "Expected a different same-size ledger" }
        withChannelFault(world, fault.first, fault.second) {
            Files.createFile(world.resolve("probe-obstructed-$gate").toPath())
            await("probe-refused-$gate")
        }
        checkChannelReceipt(world)
        check(paid.contentEquals(world.resolve(ledger).readBytes())) { "Paid ledger changed at gate $gate" }
        Files.createFile(world.resolve("probe-restored-$gate").toPath())
    }
}

// Only new, private fixtures beneath build/selftest-server are eligible for a recovery trial.
fun exerciseStowageRecovery(seed: File, suite: String, run: (String, File) -> Unit) {
    val report = seed.parentFile.resolve("$suite.worlds.txt")
    report.writeText("")
    fun record(phase: String, world: File) {
        report.appendText("$phase  ${world.name}\n")
        world.resolve("disposable-recovery-world").writeText(phase)
        run("$suite$phase", world)
        if (phase != "Blocked") checkChannelReceipt(world)
    }

    record("Seed", seed)
    val backup = seed.walkTopDown().onEnter {
        require(!java.nio.file.Files.isSymbolicLink(it.toPath())) { "Unexpected link in $seed" }
        it.parentFile != seed || it.name !in setOf("logs", "telemetry")
    }.filter {
        require(!java.nio.file.Files.isSymbolicLink(it.toPath())) { "Unexpected link in $seed" }
        it.isFile && it.name != "disposable-recovery-world"
    }.toList()
    fun hashes() = backup.associate { it.relativeTo(seed).path to HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(it.readBytes())) }
    val clean = hashes()
    check(backup.any { it.name == "Channels.bson" } && backup.none { it.name == "Channels.bson.session" })
    fun copy(): File {
        val work = java.nio.file.Files.createTempDirectory(seed.parentFile.toPath(), "recovery-").toFile()
        for (source in backup) source.copyTo(work.resolve(source.relativeTo(seed)))
        return work
    }
    if (suite == "stowageFileFaults") {
        val probe = copy()
        record("Probe", probe)
        val ledger = probe.resolve("mods/Infinite_Stowage/Channels.bson")
        val paid = ledger.readBytes()
        withChannelFault(probe, "Channels.bson.receipt", null) {
            record("Blocked", probe)
            check(paid.contentEquals(ledger.readBytes())) { "Missing receipt caused a ledger rewrite" }
        }
        checkChannelReceipt(probe)
        record("Settled", probe)
        check(paid.contentEquals(ledger.readBytes()) && hashes() == clean) { "Paid ledger or baseline changed" }
        return
    }
    val interrupted = copy()
    record("Interrupt", interrupted)
    val marker = interrupted.resolve("mods").walkTopDown().single { it.name == "Channels.bson.session" }
    val ids = marker.readLines()
    check(ids.size == 2 && ids.first() == "Stowage channels 1") { "Expected one interrupted channel" }
    record("Quarantine", interrupted)
    check(marker.readLines() == ids) { "Clean shutdown lost the interrupted channel" }
    record("Recheck", interrupted)
    check(marker.readLines() == ids) { "The untouched group changed the interrupted list" }
    check(hashes() == clean) { "The baseline save changed" }
    val restored = copy()
    record("Restore", restored)
    record("Resume", restored)
    check(hashes() == clean && restored.walkTopDown().none { it.name == marker.name })
}

tasks.register("selfTest") {
    dependsOn(checkApiLinkage)
    group = "infinite"
    description = "Starts a headless Hytale server with a world, builds test machines with the self-test mod, and fails on any failed check."
    dependsOn(subprojects.map { "${it.path}:jar" })
    doLast {
        // Each run gets the same terrain and clean inventories. Keep saving enabled for the reload checks.
        val suite = providers.gradleProperty("kineticTest").getOrElse("full")
        val partners = listOf("Glyph", "Rootstock", "Kinetic", "Circuitry", "Signals", "GlyphRestricted")
            .map { "stowage$it" }
        val suites = listOf("full", "field", "grid", "rules", "motion", "rail", "railRestart", "print", "drive", "remote", "handling", "assembly", "hud", "guide", "chain", "stock", "fan", "steam", "fluids", "meters", "lift", "belts", "chutes", "processing", "tuning", "workshop", "direct", "tracks", "cab", "kit", "grove", "gate", "gateRestart", "gateRide", "gateCab", "gateCold", "gatePet", "stockWorld", "building", "ports", "visitors", "printerRestart", "circuitry", "reactor", "accelerator", "augments", "layouts", "industry", "transmission", "construction", "arcana", "equipment", "automation", "circuitryRestart", "acceleratorRestart", "fissionRestart", "production20", "production60", "treeCorpus", "pulverizerGuard", "signals", "signalsDevices", "signalsWiring", "signalsGates", "signalsRails", "signalsReload", "signalsRandom", "signalsCost", "rootstock", "glyph", "lattice", "latticeSurvival", "latticeScale", "stowage", "stowageFamily", "stowageLattice")
        val recovery = suite == "stowageRecovery" || suite == "stowageFileFaults"
        require(suite in suites || suite in partners || suite == "stowageLatticeInterop" || suite == "stowageLogin" || suite == "stowageCarriers" || suite == "stowageSurvey" || suite == "stowageRoutes" || recovery || suite == "stowageInterop" || suite == "stowageMigration") { "Unknown self-test selection: $suite" }
        // A busy build host may need more wall time for the same number of game ticks.
        val timeoutMinutes = providers.gradleProperty("selfTestTimeoutMinutes").orNull?.toLong()
            ?: when {
                suite == "full" -> 30L
                suite.startsWith("stowage") -> 20L
                else -> 10L
            }
        require(timeoutMinutes > 0) { "selfTestTimeoutMinutes must be positive" }
        // Each scenario has its own world, log and loopback port beside a running full suite.
        val testPort = when (suite) {
            in partners -> 55410 + partners.indexOf(suite)
            "stowageInterop" -> 55420
            "stowageMigration" -> 55421
            "stowageRecovery" -> 55422
            "stowageRoutes" -> 55423
            "stowageLatticeInterop" -> 55424
            "stowageSurvey" -> 55425
            "stowageCarriers" -> 55426
            "stowageLogin" -> 55427
            "stowageFileFaults" -> 55428
            else -> 55299 + suites.indexOf(suite)
        }
        val root = layout.buildDirectory.dir("selftest-server").get().asFile.apply { mkdirs() }
        val work = java.nio.file.Files.createTempDirectory(root.toPath(), "world-").toFile()
        val config = work.resolve("universe/worlds/default/config.json")
        config.parentFile.mkdirs()
        // Exercise a flooded Thermal exit with dry land two chunks east on the two-boot run.
        val survey = suite == "stowageSurvey"
        val seed = when {
            survey -> providers.gradleProperty("stowageSeed").orNull?.toLong() ?: System.currentTimeMillis()
            suite == "acceleratorRestart" -> 202612211430L
            else -> 1796794473443L
        }
        val worldGen = if (!survey && suite.startsWith("stowage")) """{"Type": "Void"}""" else """{"Type": "HytaleAssets", "Config": "Default"}"""
        config.writeText("""
            {
              "Version": 5, "Seed": $seed,
              "WorldGen": $worldGen, "WorldMap": {"Type": "WorldGen"},
              "IsSpawningNPC": false, "IsBlockSpawnersEnabled": $survey, "IsSpawnMarkersEnabled": false,
              "Plugin": {"WorldEvents": {"EnableWorldEvents": false}}
            }
        """.trimIndent())
        val mods = work.resolve("mods")
        mods.mkdirs()
        val carrying = providers.gradleProperty("stowageCarryRules").getOrElse("default")
        require(carrying in setOf("default", "limit", "slow", "both")) { "Unknown carry policy $carrying" }
        val capPacks = carrying == "limit" || carrying == "both"
        val slowPacks = carrying == "slow" || carrying == "both"
        if (carrying != "default") {
            require(suite.startsWith("stowage") && suite != "stowageMigration")
            val settings = mods.resolve("Infinite_Stowage/Stowage.json")
            settings.parentFile.mkdirs()
            settings.writeText(JsonOutput.toJson(mapOf(
                "PackLimit" to if (capPacks) 4 else 0, "SlowPacks" to slowPacks, "FullSpeedPacks" to 2
            )))
        }
        if (suite.startsWith("gate") || suite == "stockWorld" || suite == "transmission" || suite == "automation" || suite == "glyph" || suite == "lattice") {
            config.copyTo(work.resolve("universe/worlds/farshore/config.json"))
        }
        if (suite == "building") {
            val kinetic = mods.resolve("Infinite_Kinetic/Kinetic.json")
            kinetic.parentFile.mkdirs()
            kinetic.writeText("""{"CopperWeatherSamples":1}""")
        }
        if (suite == "grid") {
            val kinetic = mods.resolve("Infinite_Kinetic/Kinetic.json")
            kinetic.parentFile.mkdirs()
            kinetic.writeText("""{"NativeTrainGrids":true}""")
        }
        if (suite == "latticeScale") {
            // Let a single disposable network cross each progress threshold.
            val settings = mods.resolve("Infinite_Lattice/Lattice.json")
            settings.parentFile.mkdirs()
            settings.writeText("""
                {
                  "ChannelMode": "infinite",
                  "GridEnergyStoragePerNode": 41,
                  "PowerUsageMultiplier": 0.5,
                  "ChargerChargeRate": 1.5,
                  "WirelessBaseRange": 10,
                  "WirelessBoosterRangeMultiplier": 3,
                  "WirelessBoosterExp": 2,
                  "WirelessBaseCost": 2,
                  "WirelessCostMultiplier": 5,
                  "WirelessHighWirelessCount": 3,
                  "WirelessTerminalDrainMultiplier": 0.5,
                  "WirelessTerminalBattery": 58000,
                  "PortableCellBattery": 9000,
                  "ChargedStaffBattery": 11000,
                  "EntropyManipulatorBattery": 43000,
                  "ColourApplicatorBattery": 62000,
                  "MatterCannonBattery": 72000,
                  "SpatialPowerMultiplier": 40,
                  "SpatialPowerExponent": 1,
                  "SpatialAnchorEnableRandomTicks": false,
                  "CraftingCalculationTimePerTick": 0,
                  "UnsupportedDeveloperTools": true,
                  "ImportBusMin": 2,
                  "ImportBusMax": 8,
                  "ExportBusMin": 4,
                  "ExportBusMax": 12,
                  "IOPortMin": 3,
                  "IOPortMax": 9,
                  "ChargerMin": 6,
                  "ChargerMax": 14,
                  "InscriberMin": 2,
                  "InscriberMax": 6,
                  "LightTunnelMin": 3,
                  "LightTunnelMax": 12,
                  "VibrationChamberMin": 3,
                  "VibrationChamberMax": 7,
                  "InterfaceMin": 3,
                  "InterfaceMax": 8,
                  "AnnihilationPlaneMin": 3,
                  "AnnihilationPlaneMax": 13,
                  "FormationPlaneEntityLimit": 0,
                  "GrowthAcceleratorSpeed": 4,
                  "AnnihilationPlaneSkyDustGeneration": false,
                  "SpawnPressesInMeteorites": false,
                  "SpawnFlawlessOnly": true
                }
            """.trimIndent())
        }
        if (suite == "treeCorpus") {
            // Survey the full range on a disposable server. Ordinary installations keep their configured bound.
            val kinetic = mods.resolve("Infinite_Kinetic/Kinetic.json")
            kinetic.parentFile.mkdirs()
            kinetic.writeText("""{"TreeLimit":8192}""")
        }
        if (suite == "lift") {
            // Exercise the upper speed band in isolation. The full suite keeps the normal 256 RPM limit.
            val kinetic = mods.resolve("Infinite_Kinetic/Kinetic.json")
            kinetic.parentFile.mkdirs()
            kinetic.writeText("""{"MaxRotationSpeed":512}""")
        }
        if (suite == "tuning") {
            val kinetic = mods.resolve("Infinite_Kinetic/Kinetic.json")
            kinetic.parentFile.mkdirs()
            kinetic.writeText("""
                {
                    "BulkPressing": true, "BulkCutting": true, "CreativeCrateAlwaysActive": true,
                    "FanRange": 12, "FanProcessingTicks": 45, "CrushingDamage": 0, "HerdSizeLimit": 0,
                    "CartPickup": false, "AutomaticPacking": false, "AutomaticMixing": false,
                    "AutomaticBrewing": false, "AutomaticSawRecipes": false,
                    "BacktankMinutes": 20, "HelmetMinutes": 6, "CapacityRuneMinutes": 4,
                    "CompressorPercent": 50, "GripAirTenths": 3, "CannonAirTenths": 17,
                    "GripReach": 7, "PairedGripReach": 9, "ToolboxRange": 14, "DisplayRange": 4,
                    "PrinterIntervalTicks": 20, "CreativePrintBudget": 1, "PrinterScanBudget": 2,
                    "PrinterCheckBudget": 16,
                    "SurveyReach": 12, "SurveyCellsPerTick": 64, "MirrorRange": 8,
                    "BlueprintFileSlots": 12, "SharedBlueprintSlots": 0,
                    "RailFuelDistance": 4096, "RailTimedFuel": false, "ControllerRailRange": 4,
                    "MinimumSails": 12, "SailsPerRpm": 4, "WindmillMaxRpm": 22, "ChainCapacity": 27,
                    "WirelessRange": 40, "DeliveryRange": 41, "PumpRange": 1, "PistonPoles": 17, "ClockBlockDamage": false,
                    "RopeLength": 82, "ChassisReach": 9, "CartCouplingRange": 15, "ElevatorRange": 93,
                    "TankCapacity": 64000, "TankHeight": 1, "BoilerNeedsFlow": true,
                    "PrecisionPasses": 1, "PrecisionYieldPercent": 100, "PlacementRange": 0, "ZincVeins": 0,
                    "RailCurveSpeed": 12, "BoostedRailCurveSpeed": 16,
                    "MaxTrainLength": 512, "MaxTrainBogies": 200,
                    "DriveSoundRange": 6, "DriveSoundGroups": 1, "SpeedChangeLimit": 16,
                    "RotationRingBudget": 0, "StressPuffBudget": 0
                }
            """.trimIndent())
        }
        val subset = when (suite) {
            "direct" -> listOf(":api", ":kinetic")
            "stowage", "stowageRecovery", "stowageFileFaults", "stowageRoutes", "stowageSurvey" -> listOf(":api", ":stowage")
            "stowageInterop", "stowageCarriers" -> listOf(":api", ":stowage", ":interop")
            "stowageLatticeInterop" -> listOf(":api", ":stowage", ":kinetic", ":glyph", ":rootstock", ":circuitry", ":signals", ":lattice", ":interop")
            "stowageMigration" -> emptyList()
            in partners -> listOf(":api", ":stowage", ":" + suite.removePrefix("stowage").removeSuffix("Restricted").lowercase())
            else -> null
        }
        val tested = subset?.map {
            project(it).tasks.named<Jar>("jar").get().archiveFile.get().asFile
        } ?: modJars.get()
        (tested + project(":selftest").tasks.named<Jar>("jar").get().archiveFile.get().asFile)
            .forEach { it.copyTo(mods.resolve(it.name), overwrite = true) }
        // Retain the actual server inputs beside its log, including suites with a smaller mod set.
        val migration = suite == "stowageMigration"
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        fun installedJars(directory: File) = directory.resolve("mods").listFiles().orEmpty().filter { it.isFile && it.extension == "jar" }
            .sortedBy { it.name }.joinToString("") { jar ->
                java.util.HexFormat.of().formatHex(digest.digest(jar.readBytes())) + "  " + jar.name + "\n"
            }
        if (!migration) root.resolve("$suite.jars.sha256").writeText(installedJars(work))
        fun runServer(scenario: String, directory: File = work) {
            val jarManifest = root.resolve((if (migration) scenario else suite) + ".jars.sha256")
            if (migration) jarManifest.writeText(installedJars(directory))
            val log = root.resolve(if (scenario == "full") "selftest.log" else "$scenario.log")
            val process = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/java").path,
                "-Dinfinite.test=$scenario",
                "-Dinfinite.test.packLimit=$capPacks",
                "-Dinfinite.test.slowPacks=$slowPacks",
                "-Dinfinite.migration.lattice=${migration && project.findProject(":lattice") != null}",
                *if (suite == "stowageGlyphRestricted") arrayOf("-Dinfinite.glyph.disabledGenericMethods=inventory#list") else emptyArray(),
                // Compare every partial wiring solve with a complete one, unless the solving is being timed.
                "-Dinfinite.signals.audit=${scenario != "signalsCost"}",
                "-jar", "${hytaleHome.get()}/Server/HytaleServer.jar",
                "--assets", "${hytaleHome.get()}/Assets.zip",
                "--disable-sentry",
                // Loopback only: nothing outside this computer can reach the test server.
                "--bind", "127.0.0.1:$testPort",
            ).directory(directory).redirectErrorStream(true).redirectOutput(log).start()
            process.outputStream.close()
            if (scenario == "stowageFileFaultsProbe") {
                try {
                    exerciseLiveChannelFaults(work, directory, process, timeoutMinutes)
                } catch (failure: Throwable) {
                    if (process.isAlive) process.destroyForcibly()
                    process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                    throw GradleException("File fault trial failed. See $log", failure)
                }
            }
            if (suite == "stowageRecovery" && scenario == "stowageRecoveryInterrupt") {
                // Stop only the disposable child created above. No PID lookup, external world or game client.
                val ready = directory.resolve("recovery-stop-ready")
                val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(timeoutMinutes)
                try {
                    while (!ready.isFile && System.nanoTime() < deadline && !process.waitFor(50, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        // A fresh file can only appear after the test plugin has checked both loaded worlds.
                    }
                    check(process.isAlive && ready.isFile) { "No confirmed interruption point. See $log" }
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                    check(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) { "Disposable server did not exit" }
                }
                check(process.exitValue() != 0 && ready.readText() == "Echo debited") { "Unexpected interruption result" }
                check(installedJars(directory) == jarManifest.readText()) { "Jar mismatch at interruption" }
                logger.lifecycle("Interrupted the disposable server after a cross-world Echo withdrawal.")
                return
            }
            if (!process.waitFor(timeoutMinutes, java.util.concurrent.TimeUnit.MINUTES)) {
                process.destroyForcibly()
                throw GradleException("The self-test did not finish in $timeoutMinutes minutes. See $log")
            }
            val colour = Regex("\u001B\\[[0-9;]*m")
            val lines = log.readLines().map { it.replace(colour, "") }.filter { "[SelfTest]" in it }
            lines.forEach { logger.lifecycle(it.substringAfter("[SelfTest] ")) }
            val done = lines.lastOrNull { "DONE:" in it }
                ?: throw GradleException("The self-test never finished; log: $log")
            if ("checks failed" in done) {
                throw GradleException("Self-test failed; log: $log, world: $directory")
            }
            if (process.exitValue() != 0) throw GradleException("Server exited with code ${process.exitValue()}; log: $log")
            check(installedJars(directory) == jarManifest.readText()) { "Server jar set changed during $scenario" }
        }
        if (migration) {
            val source = providers.gradleProperty("stowageBaseline").orNull?.let { file(it) }
                ?: layout.buildDirectory.dir("stowage-runtime/pack-0.0.10").get().asFile
            val trial = project(":interop").tasks.named<Jar>("jar").get().archiveFile.get().asFile
            exerciseStowageMigration(work, source, file("tools/selftest/pack-0.0.10.sha256"), modJars.get() + trial, ::runServer)
        } else if (recovery) {
            exerciseStowageRecovery(work, suite, ::runServer)
        } else if (suite == "stowageLogin") {
            runServer(suite)
        } else if (suite.startsWith("stowage")) {
            runServer(suite + "Freeze")
            runServer(suite + "Resume")
        } else if (suite == "glyph") {
            runServer("glyphFreeze")
            runServer("glyphResume")
        } else if (suite == "rootstock") {
            runServer("rootstockFreeze")
            runServer("rootstockResume")
        } else if (suite == "lattice") {
            runServer("latticeFreeze")
            runServer("latticeResume")
        } else if (suite == "railRestart") {
            runServer("railFreeze")
            runServer("railResume")
        } else if (suite == "acceleratorRestart") {
            runServer("accelerator")
            runServer("acceleratorResume")
        } else if (suite == "circuitryRestart") {
            runServer("circuitryFreeze")
            runServer("circuitryResume")
        } else if (suite == "fissionRestart") {
            runServer("fissionFreeze")
            runServer("fissionResume")
        } else if (suite == "printerRestart") {
            runServer("printerFreeze")
            runServer("printerResume")
        } else if (suite == "gateRestart") {
            runServer("gateFreeze")
            runServer("gateResume")
        } else if (suite == "gateCold") {
            runServer("gatePark")
            runServer("gateWake")
        } else runServer(suite)
        // Remove only this run's scratch world after the server has successfully shut down.
        if (!work.deleteRecursively()) logger.warn("Could not remove temporary test world $work")
    }
}
