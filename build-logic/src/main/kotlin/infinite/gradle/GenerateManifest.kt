package infinite.gradle

import groovy.json.JsonOutput
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

/** Writes the manifest.json Hytale reads from every plugin jar. */
@CacheableTask
abstract class GenerateManifest : DefaultTask() {
    @get:Input abstract val manifestGroup: Property<String>
    @get:Input abstract val manifestName: Property<String>
    @get:Input abstract val manifestVersion: Property<String>
    @get:Input abstract val manifestDescription: Property<String>
    @get:Input abstract val website: Property<String>
    @get:Input abstract val serverVersion: Property<String>
    @get:Input abstract val mainClass: Property<String>
    @get:Input abstract val includesAssetPack: Property<Boolean>
    @get:Input abstract val dependencies: MapProperty<String, String>
    @get:Input abstract val optionalDependencies: MapProperty<String, String>

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun write() {
        val manifest = linkedMapOf<String, Any>(
            "Group" to manifestGroup.get(),
            "Name" to manifestName.get(),
            "Version" to manifestVersion.get(),
            "Description" to manifestDescription.get(),
            "Authors" to listOf(linkedMapOf("Name" to "404Developer", "Url" to "https://github.com/404Developer")),
            "Website" to website.get(),
            "ServerVersion" to serverVersion.get(),
            "Dependencies" to dependencies.get().toSortedMap(),
            "OptionalDependencies" to optionalDependencies.get().toSortedMap(),
            "LoadBefore" to emptyMap<String, String>(),
            "DisabledByDefault" to false,
            "IncludesAssetPack" to includesAssetPack.get(),
            "SubPlugins" to emptyList<Any>(),
            "Main" to mainClass.get(),
        )
        val file = outputDir.get().file("manifest.json").asFile
        file.parentFile.mkdirs()
        file.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)) + "\n")
    }
}
