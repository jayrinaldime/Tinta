package com.tinta.core.storage

import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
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
        val parent =
            target.parentFile
                ?: throw IllegalArgumentException("Target file must have a parent directory: $target")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Unable to create parent directory: $parent")
        }

        val tempFile = File.createTempFile(".${target.name}.", ".tmp", parent)
        var succeeded = false
        try {
            FileOutputStream(tempFile).use { output ->
                output.write(bytes)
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
        return runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
    }

    private fun moveAtomically(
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
