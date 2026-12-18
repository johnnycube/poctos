package io.github.johnnycube.poctos.data.vault

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.UTFDataFormatException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardOpenOption

/** The vault file cannot be read: wrong magic, unknown version or truncated. */
class VaultFileCorruptedException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * The vault's file: the content key wrapped by the Keystore key, and one sealed entry per vault ref.
 *
 * Refs stay in the clear on purpose. They name owners by random ids and purposes, nothing secret, and keeping them
 * readable lets `delete` work while the vault is locked, which removing a cluster needs.
 */
internal class VaultDocument(val wrappedKey: Sealed?, val entries: Map<String, Sealed>) {
    fun with(ref: String, sealed: Sealed): VaultDocument = VaultDocument(wrappedKey, entries + (ref to sealed))

    fun without(ref: String): VaultDocument = VaultDocument(wrappedKey, entries - ref)

    companion object {
        val Empty: VaultDocument = VaultDocument(null, emptyMap())
    }
}

/** Reads and writes [VaultDocument]s in one file, never leaving a half-written one behind. */
internal class VaultFileStore(private val file: File, private val bytesOf: (File) -> ByteArray? = AtomicFiles::read) {
    /** Throws [VaultFileCorruptedException] for a file that is damaged, and a plain [IOException] when it could not be read now. */
    fun read(): VaultDocument {
        val bytes = bytesOf(file) ?: return VaultDocument.Empty
        val input = DataInputStream(ByteArrayInputStream(bytes))
        try {
            if (input.readInt() != MAGIC) throw VaultFileCorruptedException("not a vault file")
            val version = input.readInt()
            if (version != VaultAad.FORMAT_VERSION) throw VaultFileCorruptedException("unknown vault format $version")
            val wrapped = if (input.readBoolean()) input.readSealed() else null
            if (wrapped?.canHoldAKey == false) throw VaultFileCorruptedException("bad wrapped key")
            val count = input.readInt()
            if (count !in 0..MAX_ENTRIES) throw VaultFileCorruptedException("bad entry count")
            val entries = LinkedHashMap<String, Sealed>(count)
            repeat(count) { entries[input.readUTF()] = input.readSealed() }
            return VaultDocument(wrapped, entries)
        } catch (e: EOFException) {
            throw VaultFileCorruptedException("truncated vault file", e)
        } catch (e: UTFDataFormatException) {
            throw VaultFileCorruptedException("a name that is no text", e)
        }
    }

    fun write(document: VaultDocument) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VaultAad.FORMAT_VERSION)
            out.writeBoolean(document.wrappedKey != null)
            document.wrappedKey?.let { out.writeSealed(it) }
            out.writeInt(document.entries.size)
            document.entries.forEach { (ref, sealed) ->
                out.writeUTF(ref)
                out.writeSealed(sealed)
            }
        }
        AtomicFiles.write(file, bytes.toByteArray())
    }

    fun delete() = AtomicFiles.delete(file)

    private fun DataInputStream.readSealed(): Sealed = Sealed(readBlock(), readBlock())

    private fun DataInputStream.readBlock(): ByteArray {
        val size = readInt()
        if (size !in 0..MAX_BLOCK) throw VaultFileCorruptedException("bad block size")
        return ByteArray(size).also(::readFully)
    }

    private fun DataOutputStream.writeSealed(sealed: Sealed) {
        writeInt(sealed.iv.size)
        write(sealed.iv)
        writeInt(sealed.ciphertext.size)
        write(sealed.ciphertext)
    }

    private companion object {
        /** "P8VT". */
        const val MAGIC = 0x50385654
        const val MAX_ENTRIES = 10_000
        const val MAX_BLOCK = 1 shl 20
    }
}

/**
 * Atomic replacement of a small file: write a temporary file next to the target, fsync it,
 * rename it over the target, then fsync the directory. A crash leaves either the old or the new file, never a mix, so
 * a power cut during a put cannot lose the wrapped content key and with it every credential.
 */
object AtomicFiles {
    /**
     * Null only when there is no file. `File.exists` also says false when the file system gave no answer, and a file taken
     * for missing would be written anew over the old one.
     */
    fun read(file: File): ByteArray? = try {
        Files.readAllBytes(file.toPath())
    } catch (_: NoSuchFileException) {
        null
    }

    /** Deletes [target] and a half-written successor. Throws when one of them stays. */
    fun delete(target: File) {
        Files.deleteIfExists(target.toPath())
        Files.deleteIfExists(temporary(target).toPath())
        target.absoluteFile.parentFile?.let(::syncDirectory)
    }

    private fun temporary(target: File) = File(target.absoluteFile.parentFile, "${target.name}.tmp")

    fun write(target: File, bytes: ByteArray) {
        val directory = target.absoluteFile.parentFile ?: throw IOException("no parent directory for the vault file")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("cannot create the vault directory")
        val temporary = temporary(target)
        FileOutputStream(temporary).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        if (!temporary.renameTo(target)) {
            temporary.delete()
            throw IOException("cannot replace the vault file")
        }
        syncDirectory(directory)
    }

    /** Makes a rename or a deletion durable. Not every platform lets a directory be opened for this; then the rename alone stands. */
    fun syncDirectory(directory: File) {
        try {
            FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: IOException) {
            // Best effort: each step is atomic either way, only its durability across a power cut is weaker.
        } catch (_: UnsupportedOperationException) {
            // Same as above on file systems that cannot open directories.
        }
    }
}
