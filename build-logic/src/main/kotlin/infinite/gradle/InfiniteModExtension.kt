package infinite.gradle

import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property

/** What a mod says about itself; written into its manifest.json. */
abstract class InfiniteModExtension {
    /** Manifest group: the family. Every mod in this repo is "Infinite". */
    abstract val group: Property<String>

    /** Manifest name, e.g. "Kinetic": the plugin id becomes "Infinite:Kinetic". */
    abstract val name: Property<String>

    /** Shown to players, e.g. "Infinite Kinetic". */
    abstract val displayName: Property<String>

    abstract val description: Property<String>

    /** Fully qualified class of the plugin's entry point. */
    abstract val mainClass: Property<String>

    /** Whether the jar carries Common/ and Server/ assets. */
    abstract val includesAssetPack: Property<Boolean>

    /** Plugins that must load first, e.g. "Infinite:API" to ">=0.1.0". */
    abstract val dependencies: MapProperty<String, String>

    /** Plugins that load first when they are present. */
    abstract val optionalDependencies: MapProperty<String, String>
}
