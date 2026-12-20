package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.util.zip.ZipFile

/**
 * The projects whose code is in the native libraries of the release APK, inside a library that Gradle knows. No POM names them,
 * so the list is kept here by hand, and [problems] holds it against the APK.
 */
object NativeParts {
    /**
     * [name] is in the native library [file] of [module]. [version] is null where the binary does not say it; otherwise it is what
     * the only text in [file] that fits [versionText] says. [cpe] is the product under which the CVE lists have it.
     */
    class Part(
        val module: String,
        val file: String,
        val name: String,
        val version: String?,
        val versionText: Regex?,
        val licence: Map<String, String>,
        val cpe: String?,
    )

    private const val SQLCIPHER = "net.zetetic:sqlcipher-android"

    // A version as a text of its own in a binary, such as `3.54.1`: no letter before it, and the end of the text after it.
    private val SQLITE_VERSION = Regex("""(?<![ -~])3\.\d+\.\d+(?=\u0000)""")
    private val LIBTOMCRYPT_VERSION = Regex("""(?<![ -~])1\.\d+\.\d+(?=\u0000)""")

    val PARTS = listOf(
        Part(
            SQLCIPHER,
            "libsqlcipher.so",
            "sqlite",
            "3.54.1",
            SQLITE_VERSION,
            mapOf("id" to "blessing"),
            "sqlite:sqlite",
        ),
        Part(
            SQLCIPHER,
            "libsqlcipher.so",
            "libtomcrypt",
            "1.18.2",
            LIBTOMCRYPT_VERSION,
            mapOf("name" to "Public domain"),
            "libtom:libtomcrypt",
        ),
        Part(
            "androidx.camera:camera-core",
            "libimage_processing_util_jni.so",
            "libyuv",
            null,
            null,
            mapOf("id" to "BSD-3-Clause"),
            null,
        ),
    )

    /** Native libraries with nothing in them but the code of their own project. */
    private val PLAIN = setOf("libandroidx.graphics.path.so", "libsurface_util_jni.so")

    /** The components of CycloneDX for what is in [module], whose own reference is [ref]. */
    fun components(module: String, ref: String): List<Map<String, Any>> = PARTS.filter { it.module == module }.map { part ->
        buildMap {
            put("type", "library")
            put("bom-ref", "$ref#${part.name}")
            put("name", part.name)
            part.version?.let { put("version", it) }
            put("licenses", listOf(mapOf("license" to part.licence)))
            if (part.cpe != null && part.version != null) put("cpe", "cpe:2.3:a:${part.cpe}:${part.version}:*:*:*:*:*:*:*")
            put("purl", "pkg:generic/${part.name}" + part.version?.let { "@$it" }.orEmpty())
        }
    }

    /** The native libraries of [apk], for every processor, by their path. */
    fun librariesIn(apk: File): Map<String, ByteArray> = ZipFile(apk).use { zip ->
        zip.entries().asSequence().filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
            .associate { entry -> entry.name to zip.getInputStream(entry).use { it.readBytes() } }
    }

    /** One line per native library of the APK that nobody has looked into, and per part that is gone or has another version. */
    fun problems(libraries: Map<String, ByteArray>): List<String> {
        fun named(file: String) = libraries.filterKeys { it.substringAfterLast('/') == file }
        val known = PARTS.map { it.file }.toSet() + PLAIN
        val unknown = libraries.keys.filter { it.substringAfterLast('/') !in known }.sorted()
            .map { "The APK holds $it: find out whose code is in it, and say so in NativeParts." }
        val gone = known.filter { named(it).isEmpty() }.sorted().map { "The APK holds no $it any more, which NativeParts names." }
        return unknown + gone + PARTS.flatMap { part ->
            val text = part.versionText ?: return@flatMap emptyList()
            named(part.file).toSortedMap().mapNotNull { (path, bytes) ->
                val found = text.findAll(bytes.toString(Charsets.ISO_8859_1)).map { it.value }.toSortedSet()
                if (found == setOf(part.version)) null else "$path holds ${part.name} $found, NativeParts says ${part.version}."
            }
        }
    }
}
