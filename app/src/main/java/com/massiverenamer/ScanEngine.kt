package com.massiverenamer

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.ArrayDeque
import java.io.RandomAccessFile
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

data class MatchEntry(
    val file: File,
    val isDirectory: Boolean,
    val nameMatches: Int,
    val contentMatches: Int,
    val nameSnippets: List<String> = emptyList(),
    val contentSnippets: List<String> = emptyList()
) {
    val totalMatches: Int
        get() = nameMatches + contentMatches
}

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
    val matches: List<MatchEntry>,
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
    // Esta es la lista completa de exclusiones. No se descartan otros formatos
    // por su contenido, firma binaria o validez UTF-8.
    private val ignoredExtensions = setOf(
        "exe", "bin", "so",
        "png", "jpg", "bmp", "webp"
    )

    private data class ByteChunkResult(
        val output: ByteArray,
        val carry: ByteArray,
        val matches: Int
    )

    private data class ContentSearchResult(
        val count: Int,
        val snippets: List<String>
    )

    private const val MAX_CONTENT_SNIPPETS = 5
    private const val CONTENT_CONTEXT_BYTES = 48

    fun scan(options: ScanOptions, onProgress: (Int) -> Unit = {}): ScanResult {
        val searchBytes = options.search.toByteArray(StandardCharsets.UTF_8)
        val fileRenames = mutableListOf<RenameAction>()
        val folderRenames = mutableListOf<RenameAction>()
        val contentActions = mutableListOf<ContentAction>()
        val matchesByPath = linkedMapOf<String, MatchEntry>()
        val errors = mutableListOf<String>()
        val pending = ArrayDeque<File>()
        pending.add(options.root)

        var filesSeen = 0
        var foldersSeen = 0
        var skippedByExtension = 0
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
                    val nameSnippets = if (options.renameFolders) {
                        findStringSnippets(child.name, options.search, maxSnippets = 3)
                    } else {
                        emptyList()
                    }
                    val nameMatches = if (options.renameFolders) {
                        countStringMatches(child.name, options.search)
                    } else {
                        0
                    }

                    if (nameMatches > 0) {
                        // Guardamos el candidato, no el nombre final: el texto de
                        // reemplazo puede cambiar después del análisis.
                        folderRenames.add(RenameAction(child, child.name))
                        matchesByPath[child.absolutePath] = MatchEntry(
                            file = child,
                            isDirectory = true,
                            nameMatches = nameMatches,
                            contentMatches = 0,
                            nameSnippets = nameSnippets
                        )
                    }
                    pending.add(child)
                } else if (child.isFile) {
                    filesSeen += 1

                    val nameSnippets = if (options.renameFiles) {
                        findStringSnippets(child.name, options.search, maxSnippets = 3)
                    } else {
                        emptyList()
                    }
                    val nameMatches = if (options.renameFiles) {
                        countStringMatches(child.name, options.search)
                    } else {
                        0
                    }

                    if (nameMatches > 0) {
                        // El nombre definitivo se calcula al aplicar, usando
                        // el texto de reemplazo actual.
                        fileRenames.add(RenameAction(child, child.name))
                    }

                    var contentMatches = 0
                    var contentSnippets = emptyList<String>()
                    if (options.replaceContents) {
                        val extension = child.extension.lowercase(Locale.ROOT)
                        if (options.ignoreBinaries && ignoredExtensions.contains(extension)) {
                            skippedByExtension += 1
                        } else {
                            val found = findMatches(child, searchBytes)
                            if (found == null) {
                                addError(errors, "No se pudo leer: " + child.absolutePath)
                            } else if (found.count > 0) {
                                contentMatches = found.count
                                contentSnippets = found.snippets
                                contentActions.add(
                                    ContentAction(
                                        file = child,
                                        matches = found.count,
                                        originalLength = child.length(),
                                        originalModified = child.lastModified()
                                    )
                                )
                                totalMatches += found.count
                            }
                        }
                    }

                    if (nameMatches > 0 || contentMatches > 0) {
                        matchesByPath[child.absolutePath] = MatchEntry(
                            file = child,
                            isDirectory = false,
                            nameMatches = nameMatches,
                            contentMatches = contentMatches,
                            nameSnippets = nameSnippets,
                            contentSnippets = contentSnippets
                        )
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
            matches = matchesByPath.values.sortedBy { it.file.absolutePath.lowercase(Locale.ROOT) },
            totalContentMatches = totalMatches,
            skippedBinary = skippedByExtension,
            errors = errors
        )
    }

    fun apply(
        result: ScanResult,
        search: String,
        replacement: String,
        onProgress: (Int) -> Unit = {}
    ): ApplyResult {
        val searchBytes = search.toByteArray(StandardCharsets.UTF_8)
        val replacementBytes = replacement.toByteArray(StandardCharsets.UTF_8)
        var contentChanged = 0
        var filesRenamed = 0
        var foldersRenamed = 0
        var skipped = 0
        val errors = mutableListOf<String>()
        var completed = 0

        for (action in result.contentActions) {
            val file = action.file
            if (!file.isFile ||
                file.length() != action.originalLength ||
                file.lastModified() != action.originalModified
            ) {
                skipped += 1
                addError(errors, "Se omitió porque cambió desde el análisis: " + file.absolutePath)
            } else if (replaceFileContent(
                    file = file,
                    search = searchBytes,
                    replacement = replacementBytes,
                    expectedMatches = action.matches,
                    expectedLength = action.originalLength,
                    expectedModified = action.originalModified
                )
            ) {
                contentChanged += 1
            } else {
                skipped += 1
                addError(errors, "No se pudo reemplazar el contenido: " + file.absolutePath)
            }
            completed += 1
            onProgress(completed)
        }

        for (action in result.fileRenames) {
            val newName = action.source.name.replace(search, replacement, ignoreCase = true)
            if (newName == action.source.name) {
                // El texto nuevo puede dejar el nombre exactamente igual.
            } else if (rename(RenameAction(action.source, newName))) {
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
            val newName = action.source.name.replace(search, replacement, ignoreCase = true)
            if (newName == action.source.name) {
                // El texto nuevo puede dejar el nombre exactamente igual.
            } else if (rename(RenameAction(action.source, newName))) {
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

    private fun countStringMatches(value: String, search: String): Int {
        if (search.isEmpty()) return 0
        var count = 0
        var position = 0
        while (position <= value.length - search.length) {
            val found = value.indexOf(search, position, ignoreCase = true)
            if (found < 0) break
            count += 1
            position = found + search.length
        }
        return count
    }

    private fun findStringSnippets(
        value: String,
        search: String,
        maxSnippets: Int
    ): List<String> {
        if (search.isEmpty() || maxSnippets <= 0) return emptyList()
        val snippets = mutableListOf<String>()
        var position = 0
        while (position <= value.length - search.length && snippets.size < maxSnippets) {
            val found = value.indexOf(search, position, ignoreCase = true)
            if (found < 0) break
            val start = (found - 32).coerceAtLeast(0)
            val end = (found + search.length + 32).coerceAtMost(value.length)
            val prefix = if (start > 0) "…" else ""
            val suffix = if (end < value.length) "…" else ""
            snippets.add(prefix + value.substring(start, end) + suffix)
            position = found + search.length
        }
        return snippets
    }

    private fun findMatches(file: File, pattern: ByteArray): ContentSearchResult? {
        if (pattern.isEmpty()) return ContentSearchResult(0, emptyList())

        return try {
            val offsets = mutableListOf<Long>()
            var count = 0
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                var carry = ByteArray(0)
                var baseOffset = 0L

                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break

                    val combined = joinBytes(carry, buffer, read)
                    val safeLimit = (combined.size - pattern.size + 1).coerceAtLeast(0)
                    var cursor = 0
                    while (true) {
                        val found = indexOfBytes(combined, pattern, cursor)
                        if (found < 0 || found >= safeLimit) break
                        count += 1
                        if (offsets.size < MAX_CONTENT_SNIPPETS) {
                            offsets.add(baseOffset + found.toLong())
                        }
                        cursor = found + pattern.size
                    }

                    val consumed = maxOf(safeLimit, cursor).coerceAtMost(combined.size)
                    carry = combined.copyOfRange(consumed, combined.size)
                    baseOffset += consumed.toLong()
                }

                var cursor = 0
                while (true) {
                    val found = indexOfBytes(carry, pattern, cursor)
                    if (found < 0) break
                    count += 1
                    if (offsets.size < MAX_CONTENT_SNIPPETS) {
                        offsets.add(baseOffset + found.toLong())
                    }
                    cursor = found + pattern.size
                }
            }

            val snippets = readContextSnippets(file, offsets, pattern.size)
            ContentSearchResult(count = count, snippets = snippets)
        } catch (_: Exception) {
            null
        }
    }

    private fun readContextSnippets(
        file: File,
        offsets: List<Long>,
        matchLength: Int
    ): List<String> {
        if (offsets.isEmpty()) return emptyList()
        return try {
            RandomAccessFile(file, "r").use { random ->
                val fileLength = random.length()
                offsets.mapNotNull { offset ->
                    val start = (offset - CONTENT_CONTEXT_BYTES).coerceAtLeast(0L)
                    val end = (offset + matchLength + CONTENT_CONTEXT_BYTES).coerceAtMost(fileLength)
                    val length = (end - start).toInt()
                    if (length <= 0) {
                        null
                    } else {
                        val bytes = ByteArray(length)
                        random.seek(start)
                        random.readFully(bytes)
                        val decoded = String(bytes, StandardCharsets.UTF_8)
                        val safeText = decoded.map { character ->
                            if (character == '\\n' || character == '\\r' || character == '\\t') {
                                ' '
                            } else if (character.isISOControl()) {
                                '·'
                            } else {
                                character
                            }
                        }.joinToString("")
                        val prefix = if (start > 0) "…" else ""
                        val suffix = if (end < fileLength) "…" else ""
                        prefix + safeText + suffix
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun countMatches(file: File, pattern: ByteArray): Int? {
        return try {
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                var carry = ByteArray(0)
                var count = 0

                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break

                    val combined = joinBytes(carry, buffer, read)
                    val safeLimit = (combined.size - pattern.size + 1).coerceAtLeast(0)
                    val processed = transformBytes(combined, safeLimit, pattern, null)
                    count += processed.matches
                    carry = processed.carry
                }

                val finalChunk = transformBytes(carry, carry.size, pattern, null)
                count += finalChunk.matches
                count
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun transformBytes(
        data: ByteArray,
        safeLimit: Int,
        pattern: ByteArray,
        replacement: ByteArray?
    ): ByteChunkResult {
        val output = ByteArrayOutputStream()
        var cursor = 0
        var matches = 0
        var found = indexOfBytes(data, pattern, cursor)

        while (found >= 0 && found < safeLimit) {
            if (replacement != null) {
                writeRange(output, data, cursor, found)
                output.write(replacement)
            }
            cursor = found + pattern.size
            matches += 1
            found = indexOfBytes(data, pattern, cursor)
        }

        val consumed = maxOf(safeLimit, cursor).coerceAtMost(data.size)
        if (replacement != null) {
            writeRange(output, data, cursor, consumed)
        }

        return ByteChunkResult(
            output = output.toByteArray(),
            carry = data.copyOfRange(consumed, data.size),
            matches = matches
        )
    }

    private fun indexOfBytes(data: ByteArray, pattern: ByteArray, start: Int): Int {
        if (pattern.isEmpty() || start < 0 || start + pattern.size > data.size) {
            return -1
        }

        val lastStart = data.size - pattern.size
        var candidate = start
        while (candidate <= lastStart) {
            var matched = true
            for (offset in pattern.indices) {
                if (foldAscii(data[candidate + offset]) != foldAscii(pattern[offset])) {
                    matched = false
                    break
                }
            }
            if (matched) return candidate
            candidate += 1
        }
        return -1
    }

    // Ignora mayusculas/minusculas en el alfabeto ASCII.
    // Los bytes UTF-8 no ASCII se comparan exactamente.
    private fun foldAscii(value: Byte): Int {
        val unsigned = value.toInt() and 0xFF
        return if (unsigned in 65..90) unsigned + 32 else unsigned
    }

    private fun writeRange(
        output: ByteArrayOutputStream,
        data: ByteArray,
        start: Int,
        end: Int
    ) {
        if (end > start) {
            output.write(data, start, end - start)
        }
    }

    private fun joinBytes(carry: ByteArray, buffer: ByteArray, length: Int): ByteArray {
        val combined = ByteArray(carry.size + length)
        System.arraycopy(carry, 0, combined, 0, carry.size)
        System.arraycopy(buffer, 0, combined, carry.size, length)
        return combined
    }

    /**
     * Reemplaza directamente en el archivo, en las mismas posiciones.
     * No crea archivos temporales ni cambia el tamaño del archivo.
     */
    private fun replaceFileContent(
        file: File,
        search: ByteArray,
        replacement: ByteArray,
        expectedMatches: Int,
        expectedLength: Long,
        expectedModified: Long
    ): Boolean {
        if (search.isEmpty() || search.size != replacement.size) {
            return false
        }

        if (!file.isFile ||
            file.length() != expectedLength ||
            file.lastModified() != expectedModified
        ) {
            return false
        }

        // Revalida el recuento antes de escribir, por si el archivo cambió
        // después de generar la vista previa.
        val currentMatches = countMatches(file, search) ?: return false
        if (currentMatches != expectedMatches || currentMatches == 0) {
            return false
        }

        return try {
            RandomAccessFile(file, "rw").use { randomFile ->
                if (randomFile.length() != expectedLength ||
                    file.lastModified() != expectedModified
                ) {
                    return false
                }

                val buffer = ByteArray(64 * 1024)
                var carry = ByteArray(0)
                var baseOffset = 0L
                var replaced = 0

                while (true) {
                    val read = randomFile.read(buffer)
                    if (read < 0) break

                    val readEnd = randomFile.filePointer
                    val combined = joinBytes(carry, buffer, read)
                    val safeLimit = (combined.size - search.size + 1).coerceAtLeast(0)
                    var cursor = 0

                    while (true) {
                        val found = indexOfBytes(combined, search, cursor)
                        if (found < 0 || found >= safeLimit) break

                        val fileOffset = baseOffset + found.toLong()
                        randomFile.seek(fileOffset)
                        randomFile.write(replacement)
                        replaced += 1
                        cursor = found + search.size
                    }

                    // No conservamos bytes que ya forman parte de una
                    // coincidencia reemplazada: así las coincidencias solapadas
                    // no se procesan dos veces entre bloques.
                    val consumed = maxOf(safeLimit, cursor).coerceAtMost(combined.size)
                    carry = combined.copyOfRange(consumed, combined.size)
                    baseOffset += consumed.toLong()

                    // Las escrituras aleatorias mueven el puntero; volvemos
                    // al punto donde terminó la lectura secuencial.
                    randomFile.seek(readEnd)
                }

                replaced == expectedMatches && randomFile.length() == expectedLength
            }
        } catch (_: Exception) {
            false
        }
    }
}
