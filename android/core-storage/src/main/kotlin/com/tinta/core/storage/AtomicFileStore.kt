package com.tinta.core.storage

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Shared JSON serializer configuration for all Tinta persistence files.
 */
val TintaJson: Json =
    Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

/**
 * Ensures [dir] exists as a directory, safely handling concurrent `mkdirs()` calls.
 */
internal fun ensureDirectory(dir: File) {
    if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
        throw IllegalStateException("Unable to create directory: $dir")
    }
}

/**
 * Resolves [childName] as a direct child of [parent], rejecting blank names, path separators,
 * parent-traversal segments (`..`), and any path escaping [parent].
 */
internal fun safeChildFile(
    parent: File,
    childName: String,
): File {
    val trimmed = childName.trim()
    require(trimmed.isNotEmpty()) { "Child file name must not be blank." }
    require(
        trimmed != "." &&
            trimmed != ".." &&
            !trimmed.contains('/') &&
            !trimmed.contains('\\') &&
            !trimmed.contains('\u0000'),
    ) {
        "Invalid path segment: $childName"
    }
    val parentCanonical = parent.canonicalFile.toPath()
    val child = File(parent, trimmed)
    val childCanonical = child.canonicalFile.toPath()
    require(childCanonical.startsWith(parentCanonical) && childCanonical != parentCanonical) {
        "Path escapes parent directory: $childName"
    }
    return child
}

/**
 * Writes files atomically via a sibling `.tmp` file + fsync + atomic rename so auto-save never
 * leaves partially written JSON or image files on disk.
 */
class AtomicFileStore {
    /**
     * Atomically writes UTF-8 [content] to [target].
     */
    fun writeText(
        target: File,
        content: String,
    ) {
        writeBytes(target, content.toByteArray(Charsets.UTF_8))
    }

    /**
     * Atomically writes [bytes] to [target].
     */
    fun writeBytes(
        target: File,
        bytes: ByteArray,
    ) {
        write(target) { output -> output.write(bytes) }
    }

    /**
     * Atomically streams data written by [writer] to [target] via a sibling `.tmp` file + fsync.
     */
    fun write(
        target: File,
        writer: (OutputStream) -> Unit,
    ) {
        val parent =
            target.parentFile
                ?: throw IllegalArgumentException("Target file must have a parent directory: $target")
        ensureDirectory(parent)

        val tempFile = File.createTempFile(".${target.name}.", ".tmp", parent)
        var succeeded = false
        try {
            FileOutputStream(tempFile).use { output ->
                writer(output)
                output.flush()
                output.fd.sync()
            }
            moveAtomically(tempFile, target)
            succeeded = true
        } finally {
            if (!succeeded && tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    /**
     * Reads UTF-8 text from [target], or returns `null` if the file does not exist or cannot be read.
     */
    fun readTextOrNull(target: File): String? {
        if (!target.isFile) {
            return null
        }
        return try {
            target.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    internal fun <T> readJsonOrNull(
        target: File,
        json: Json,
        serializer: KSerializer<T>,
    ): T? {
        val raw = readTextOrNull(target) ?: return null
        return try {
            json.decodeFromString(serializer, raw)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    internal fun moveAtomically(
        source: File,
        target: File,
    ) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }
}
