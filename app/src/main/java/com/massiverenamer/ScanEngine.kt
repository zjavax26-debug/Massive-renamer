package com.massiverenamer

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.ArrayDeque
import java.util.Locale

data class ScanOptions(
    val root: File,
    val search: String,
    val replacement: String,
    val renameFiles: Boolean,
    val renameFolders: Boolean,
    val replaceContents: Boolean,
    val ignoreBinaries: Boolean
)

data class RenameAction(val source: File, val newName: String)

data class ContentAction(
    val file: File,
    val matches: Int,
    val originalLength: Long,
    val originalModified: Long
)

data class ScanResult(
    val filesSeen: Int,
    val foldersSeen: Int,
    val fileRenames: List<RenameAction>,
    val folderRenames: List<RenameAction>,
    val contentActions: List<ContentAction>,
    val totalContentMatches: Int,
    val skippedBinary: Int,
    val errors: List<String>
)

data class ApplyResult(
    val contentFilesChanged: Int,
    val filesRenamed: Int,
    val foldersRenamed: Int,
    val skipped: Int,
    val errors: List<String>
)

object ScanEngine {
    private val binaryExtensions = setOf(
        "exe", "dll", "so", "elf", "bin", "class", "dex", "odex", "vdex",
        "o", "a", "lib", "sys", "msi", "apk", "aab", "ap_", "jar", "war",
        "zip", "7z", "rar", "gz", "bz2", "xz", "tar", "tgz", "zst",
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "tif", "tiff",
        "heic", "avif", "psd", "ai", "mp3", "wav", "ogg", "flac", "m4a",
        "aac", "opus", "mp4", "mkv", "mov", "webm", "avi", "3gp",
        "ttf", "otf", "woff", "woff2", "pdf", "db", "sqlite", "sqlite3",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "pak", "wad"
    )

    private data class ChunkResult(
        val output: String,
        val carry: String,
        val matches: Int
    )

    fun scan(options: ScanOptions, onProgress: (Int) -> Unit = {}): ScanResult {
        val fileRenames = mutableListOf<RenameAction>()
        val folderRenames = mutableListOf<RenameAction>()
        val contentActions = mutableListOf<ContentAction>()
        val errors = mutableListOf<String>()
        val pending = ArrayDeque<File>()
        pending.add(options.root)

        var filesSeen = 0
        var foldersSeen = 0
        var skippedBinary = 0
        var totalMatches = 0

        while (pending.isNotEmpty()) {
            val directory = pending.removeLast()

            if (isRestrictedAndroidDirectory(directory, options.root)) {
                continue
            }

            val children = directory.listFiles()
            if (children == null) {
                addError(errors, "No se pudo leer: " + directory.absolutePath)
                continue
            }

            foldersSeen += 1
            for (child in children) {
                if (isSymbolicLink(child)) {
                    continue
                }

                if (child.isDirectory) {
                    if (options.renameFolders && child.name.contains(options.search)) {
                        val newName = child.name.replace(options.search, options.replacement)
                        if (isValidName(newName) && newName != child.name) {
                            folderRenames.add(RenameAction(child, newName))
                        }
                    }
                    pending.add(child)
                } else if (child.isFile) {
                    filesSeen += 1

                    if (options.renameFiles && child.name.contains(options.search)) {
                        val newName = child.name.replace(options.search, options.replacement)
                        if (isValidName(newName) && newName != child.name) {
                            fileRenames.add(RenameAction(child, newName))
                        }
                    }

                    if (options.replaceContents) {
                        val extension = child.extension.lowercase(Locale.ROOT)
                        if (options.ignoreBinaries && binaryExtensions.contains(extension)) {
                            skippedBinary += 1
                        } else {
                            val count = countMatches(child, options.search)
                            if (count == null) {
                                skippedBinary += 1
                            } else if (count > 0) {
                                contentActions.add(
                                    ContentAction(
                                        file = child,
                                        matches = count,
                                        originalLength = child.length(),
                                        originalModified = child.lastModified()
                                    )
                                )
                                totalMatches += count
                            }
                        }
                    }

                    if (filesSeen % 150 == 0) {
                        onProgress(filesSeen)
                    }
                }
            }
        }

        onProgress(filesSeen)
        return ScanResult(
            filesSeen = filesSeen,
            foldersSeen = foldersSeen,
            fileRenames = fileRenames,
            folderRenames = folderRenames,
            contentActions = contentActions,
            totalContentMatches = totalMatches,
            skippedBinary = skippedBinary,
            errors = errors
        )
    }

    fun apply(
        result: ScanResult,
        search: String,
        replacement: String,
        onProgress: (Int) -> Unit = {}
    ): ApplyResult {
        var contentChanged = 0
        var filesRenamed = 0
        var foldersRenamed = 0
        var skipped = 0
        val errors = mutableListOf<String>()
        var completed = 0
        val total = result.contentActions.size + result.fileRenames.size + result.folderRenames.size

        for (action in result.contentActions) {
            val file = action.file
            if (!file.isFile ||
                file.length() != action.originalLength ||
                file.lastModified() != action.originalModified
            ) {
                skipped += 1
                addError(errors, "Se omitió porque cambió desde el análisis: " + file.absolutePath)
            } else if (replaceFileContent(file, search, replacement)) {
                contentChanged += 1
            } else {
                skipped += 1
                addError(errors, "No se pudo modificar como texto UTF-8: " + file.absolutePath)
            }
            completed += 1
            onProgress(completed)
        }

        for (action in result.fileRenames) {
            if (rename(action)) {
                filesRenamed += 1
            } else {
                skipped += 1
                addError(errors, "No se pudo renombrar el archivo: " + action.source.absolutePath)
            }
            completed += 1
            onProgress(completed)
        }

        val deepestFirst = result.folderRenames.sortedByDescending {
            it.source.absolutePath.count { character -> character == File.separatorChar }
        }

        for (action in deepestFirst) {
            if (rename(action)) {
                foldersRenamed += 1
            } else {
                skipped += 1
                addError(errors, "No se pudo renombrar la carpeta: " + action.source.absolutePath)
            }
            completed += 1
            onProgress(completed)
        }

        return ApplyResult(
            contentFilesChanged = contentChanged,
            filesRenamed = filesRenamed,
            foldersRenamed = foldersRenamed,
            skipped = skipped,
            errors = errors
        )
    }

    private fun rename(action: RenameAction): Boolean {
        val source = action.source
        if (!source.exists() || !isValidName(action.newName)) {
            return false
        }

        val parent = source.parentFile ?: return false
        val destination = File(parent, action.newName)
        if (destination.exists()) {
            return false
        }
        return source.renameTo(destination)
    }

    private fun isValidName(name: String): Boolean {
        return name.isNotBlank() &&
            name != "." &&
            name != ".." &&
            !name.contains('/') &&
            !name.contains('\\') &&
            !name.contains('\u0000')
    }

    private fun isSymbolicLink(file: File): Boolean {
        return try {
            Files.isSymbolicLink(file.toPath())
        } catch (_: Exception) {
            false
        }
    }

    private fun isRestrictedAndroidDirectory(directory: File, root: File): Boolean {
        val relative = try {
            root.toPath().relativize(directory.toPath()).toString()
                .replace(File.separatorChar, '/')
        } catch (_: Exception) {
            return false
        }
        return relative == "Android/data" ||
            relative.startsWith("Android/data/") ||
            relative == "Android/obb" ||
            relative.startsWith("Android/obb/")
    }

    private fun addError(errors: MutableList<String>, message: String) {
        if (errors.size < 20) {
            errors.add(message)
        }
    }

    private fun isLikelyBinary(file: File): Boolean {
        val sample = ByteArray(8192)
        val count = try {
            FileInputStream(file).use { it.read(sample) }
        } catch (_: Exception) {
            return true
        }

        if (count <= 0) {
            return false
        }

        var suspicious = 0
        for (index in 0 until count) {
            val value = sample[index].toInt() and 0xFF
            if (value == 0) {
                return true
            }
            if (value < 0x09 || value in 0x0E..0x1F) {
                suspicious += 1
            }
        }
        return suspicious.toFloat() / count.toFloat() > 0.02f
    }

    private fun newUtf8Decoder() = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    private fun countMatches(file: File, search: String): Int? {
        if (isLikelyBinary(file)) {
            return null
        }

        return try {
            val reader = BufferedReader(
                InputStreamReader(FileInputStream(file), newUtf8Decoder())
            )
            reader.use {
                val buffer = CharArray(8192)
                var carry = ""
                var count = 0

                while (true) {
                    val read = it.read(buffer)
                    if (read < 0) {
                        break
                    }

                    val combined = carry + String(buffer, 0, read)
                    val safeLimit = (combined.length - search.length + 1).coerceAtLeast(0)
                    val processed = transformChunk(combined, safeLimit, search, null)
                    count += processed.matches
                    carry = processed.carry
                }

                val finalChunk = transformChunk(carry, carry.length, search, null)
                count += finalChunk.matches
                count
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun transformChunk(
        data: String,
        safeLimit: Int,
        search: String,
        replacement: String?
    ): ChunkResult {
        val output = StringBuilder()
        var cursor = 0
        var matches = 0
        var found = data.indexOf(search, cursor)

        while (found >= 0 && found < safeLimit) {
            if (replacement != null) {
                output.append(data, cursor, found)
                output.append(replacement)
            }
            cursor = found + search.length
            matches += 1
            found = data.indexOf(search, cursor)
        }

        val consumed = maxOf(safeLimit, cursor)
        if (replacement != null && cursor < consumed) {
            output.append(data, cursor, consumed)
        }

        return ChunkResult(
            output = output.toString(),
            carry = data.substring(consumed),
            matches = matches
        )
    }

    private fun replaceFileContent(file: File, search: String, replacement: String): Boolean {
        if (isLikelyBinary(file)) {
            return false
        }

        val parent = file.parentFile ?: return false
        val originalModified = file.lastModified()
        val temporary = File(parent, ".massive-renamer-" + System.nanoTime() + ".tmp")
        var matchCount = 0

        try {
            val reader = BufferedReader(
                InputStreamReader(FileInputStream(file), newUtf8Decoder())
            )
            val writer = BufferedWriter(
                OutputStreamWriter(FileOutputStream(temporary), StandardCharsets.UTF_8)
            )

            reader.use { input ->
                writer.use { output ->
                    val buffer = CharArray(8192)
                    var carry = ""

                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) {
                            break
                        }

                        val combined = carry + String(buffer, 0, read)
                        val safeLimit = (combined.length - search.length + 1).coerceAtLeast(0)
                        val processed = transformChunk(combined, safeLimit, search, replacement)
                        output.write(processed.output)
                        matchCount += processed.matches
                        carry = processed.carry
                    }

                    val finalChunk = transformChunk(carry, carry.length, search, replacement)
                    output.write(finalChunk.output)
                    matchCount += finalChunk.matches
                    output.flush()
                }
            }

            if (matchCount == 0) {
                temporary.delete()
                return false
            }

            try {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }

            file.setLastModified(originalModified)
            return true
        } catch (_: Exception) {
            temporary.delete()
            return false
        }
    }
}
