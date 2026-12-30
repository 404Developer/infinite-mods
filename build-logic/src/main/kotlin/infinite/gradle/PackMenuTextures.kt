package infinite.gradle

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SkipWhenEmpty
import org.gradle.api.tasks.TaskAction

/** Keep the logical UI size while removing exact pixel repetition from our @2x artwork. */
@CacheableTask
abstract class PackMenuTextures : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:SkipWhenEmpty
    abstract val images: ConfigurableFileCollection

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun pack() {
        val root = outputDir.get().asFile
        val sources = mutableMapOf<String, File>()
        images.asFileTree.visit {
            if (!isDirectory) sources[relativePath.pathString] = file
        }
        val written = mutableSetOf<File>()
        var saved = 0L
        for ((name, source) in sources) {
            if (!name.endsWith("@2x.png")) continue
            val normal = name.removeSuffix("@2x.png") + ".png"
            // If the artist supplied both densities the two files are intentional.
            val pixels = if (normal in sources) null else singleDensity(source)
            val target = root.resolve(if (pixels == null) name else normal)
            target.parentFile.mkdirs()
            if (pixels == null) {
                source.copyTo(target, overwrite = true)
            } else {
                check(ImageIO.write(pixels, "png", target)) { "Could not write $target" }
                saved += 3L * pixels.width * pixels.height
            }
            written += target
        }
        // An edit can change which density we ship. Never leave the previous alternative behind.
        root.walkTopDown().filter { it.isFile && it.extension == "png" && it !in written }.forEach {
            check(it.delete()) { "Could not remove old generated menu texture $it" }
        }
        logger.info("Saved $saved menu pixels in $path")
    }

    private fun singleDensity(source: File): BufferedImage? {
        val image = requireNotNull(ImageIO.read(source)) { "Invalid PNG: $source" }
        val w = image.width
        val h = image.height
        if (w % 2 != 0 || h % 2 != 0) return null
        // Keep every subpixel (including alpha) of genuine high resolution artwork.
        val data = image.getRGB(0, 0, w, h, null, 0, w)
        for (y in 0 until h step 2) for (x in 0 until w step 2) {
            val i = y * w + x
            val pixel = data[i]
            if (pixel != data[i + 1] || pixel != data[i + w] || pixel != data[i + w + 1]) return null
            data[(y / 2) * (w / 2) + x / 2] = pixel
        }
        return BufferedImage(w / 2, h / 2, BufferedImage.TYPE_INT_ARGB).apply {
            setRGB(0, 0, width, height, data, 0, width)
        }
    }
}
