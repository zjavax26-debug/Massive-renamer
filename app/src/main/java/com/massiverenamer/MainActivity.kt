package com.massiverenamer

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var permissionText: TextView
    private lateinit var folderText: TextView
    private lateinit var searchText: EditText
    private lateinit var replacementText: EditText
    private lateinit var renameFilesCheck: CheckBox
    private lateinit var renameFoldersCheck: CheckBox
    private lateinit var replaceContentsCheck: CheckBox
    private lateinit var ignoreBinariesCheck: CheckBox
    private lateinit var permissionButton: Button
    private lateinit var chooseFolderButton: Button
    private lateinit var analyzeButton: Button
    private lateinit var applyButton: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var summaryText: TextView
    private lateinit var logText: TextView
    private lateinit var matchesCountText: TextView
    private lateinit var matchesEmptyText: TextView
    private lateinit var quickFilterText: EditText
    private lateinit var matchesList: ListView
    private lateinit var matchAdapter: MatchListAdapter

    private var selectedRoot = File("/storage/emulated/0")
    private var currentScan: ScanResult? = null
    private var scannedOptions: ScanOptions? = null
    private var busy = false
    private var allMatches: List<MatchEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        folderText.text = selectedRoot.absolutePath

        matchAdapter = MatchListAdapter(this)
        matchesList.adapter = matchAdapter
        matchesList.setOnItemClickListener { _, _, position, _ ->
            matchAdapter.toggleExpanded(position)
        }
        matchesList.setOnTouchListener { view, _ ->
            view.parent?.requestDisallowInterceptTouchEvent(true)
            false
        }
        quickFilterText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterMatchList()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        updateMatchList(emptyList())

        permissionButton.setOnClickListener { requestAllFilesAccess() }
        chooseFolderButton.setOnClickListener { openFolderPicker() }
        analyzeButton.setOnClickListener { analyze() }
        applyButton.setOnClickListener { confirmApply() }

        updatePermissionUi()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionUi()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun bindViews() {
        permissionText = findViewById(R.id.permissionText)
        folderText = findViewById(R.id.folderText)
        searchText = findViewById(R.id.searchText)
        replacementText = findViewById(R.id.replacementText)
        renameFilesCheck = findViewById(R.id.renameFilesCheck)
        renameFoldersCheck = findViewById(R.id.renameFoldersCheck)
        replaceContentsCheck = findViewById(R.id.replaceContentsCheck)
        ignoreBinariesCheck = findViewById(R.id.ignoreBinariesCheck)
        permissionButton = findViewById(R.id.permissionButton)
        chooseFolderButton = findViewById(R.id.chooseFolderButton)
        analyzeButton = findViewById(R.id.analyzeButton)
        applyButton = findViewById(R.id.applyButton)
        progressBar = findViewById(R.id.progressBar)
        summaryText = findViewById(R.id.summaryText)
        logText = findViewById(R.id.logText)
        matchesCountText = findViewById(R.id.matchesCountText)
        matchesEmptyText = findViewById(R.id.matchesEmptyText)
        quickFilterText = findViewById(R.id.quickFilterText)
        matchesList = findViewById(R.id.matchesList)
    }

    private fun hasAllFilesAccess(): Boolean {
        return Environment.isExternalStorageManager()
    }

    private fun updatePermissionUi() {
        val allowed = hasAllFilesAccess()
        permissionText.text = if (allowed) {
            "Acceso concedido. La app puede trabajar con el almacenamiento compartido permitido por Android."
        } else {
            "Android requiere que concedas manualmente el permiso especial para administrar todos los archivos."
        }

        permissionButton.isEnabled = !allowed && !busy
        permissionButton.text = if (allowed) "Acceso completo concedido" else "Conceder acceso a todos los archivos"
        chooseFolderButton.isEnabled = allowed && !busy
        analyzeButton.isEnabled = allowed && !busy
    }

    private fun requestAllFilesAccess() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = Uri.parse("package:" + packageName)
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (_: Exception) {
                Toast.makeText(this, "No se pudo abrir la pantalla de permisos.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openFolderPicker() {
        if (!hasAllFilesAccess()) {
            Toast.makeText(this, "Primero concede el permiso de almacenamiento.", Toast.LENGTH_SHORT).show()
            return
        }

        DirectoryPickerDialog.show(this, selectedRoot) { directory ->
            selectedRoot = directory
            folderText.text = directory.absolutePath
            currentScan = null
            scannedOptions = null
            applyButton.isEnabled = false
            summaryText.text = "Carpeta seleccionada. Analiza para ver los cambios."
            logText.text = ""
            quickFilterText.text.clear()
            updateMatchList(emptyList())
        }
    }

    private fun collectOptions(showErrors: Boolean = true): ScanOptions? {
        val search = searchText.text.toString()
        val replacement = replacementText.text.toString()

        if (search.isEmpty()) {
            if (showErrors) {
                searchText.error = "Escribe el texto que quieres buscar."
            }
            return null
        }

        val renameFiles = renameFilesCheck.isChecked
        val renameFolders = renameFoldersCheck.isChecked
        val replaceContents = replaceContentsCheck.isChecked

        if (!renameFiles && !renameFolders && !replaceContents) {
            if (showErrors) {
                Toast.makeText(this, "Activa al menos un tipo de reemplazo.", Toast.LENGTH_SHORT).show()
            }
            return null
        }

        if ((renameFiles || renameFolders) &&
            (replacement.contains('/') || replacement.contains('\\'))
        ) {
            if (showErrors) {
                replacementText.error = "Los nombres no pueden contener barras / ni \\."
            }
            return null
        }

        if (!selectedRoot.isDirectory) {
            if (showErrors) {
                Toast.makeText(this, "La carpeta seleccionada ya no está disponible.", Toast.LENGTH_LONG).show()
            }
            return null
        }

        return ScanOptions(
            root = selectedRoot,
            search = search,
            replacement = replacement,
            renameFiles = renameFiles,
            renameFolders = renameFolders,
            replaceContents = replaceContents,
            ignoreBinaries = ignoreBinariesCheck.isChecked
        )
    }

    private fun analyze() {
        if (!hasAllFilesAccess()) {
            updatePermissionUi()
            Toast.makeText(this, "Concede el permiso de almacenamiento antes de analizar.", Toast.LENGTH_LONG).show()
            return
        }

        val options = collectOptions() ?: return
        currentScan = null
        scannedOptions = null
        applyButton.isEnabled = false
        logText.text = ""
        quickFilterText.text.clear()
        updateMatchList(emptyList())
        summaryText.text = "Analizando la carpeta y sus subcarpetas..."
        setBusy(true)

        executor.execute {
            val result = ScanEngine.scan(options)
            runOnUiThread {
                setBusy(false)
                currentScan = result
                scannedOptions = options
                showScanResult(result)
            }
        }
    }

    private fun showScanResult(result: ScanResult) {
        val planned = result.fileRenames.size +
            result.folderRenames.size +
            result.contentActions.size

        val summary = StringBuilder()
        summary.append("Archivos revisados: ").append(result.filesSeen)
        summary.append("\nCarpetas revisadas: ").append(result.foldersSeen)
        summary.append("\nNombres de archivos: ").append(result.fileRenames.size)
        summary.append("\nNombres de carpetas: ").append(result.folderRenames.size)
        summary.append("\nArchivos con contenido coincidente: ").append(result.contentActions.size)
        summary.append("\nCoincidencias dentro del contenido: ").append(result.totalContentMatches)
        summary.append("\nElementos con coincidencias: ").append(result.matches.size)
        summary.append("\nArchivos omitidos por extensión: ").append(result.skippedBinary)

        if (result.errors.isNotEmpty()) {
            summary.append("\nAvisos de lectura: ").append(result.errors.size)
        }

        summaryText.text = summary.toString()
        logText.text = result.errors.joinToString("\n")
        updateMatchList(result.matches)

        applyButton.isEnabled = planned > 0 && hasAllFilesAccess()
        if (planned == 0) {
            summaryText.append("\n\nNo se encontraron cambios que aplicar.")
        } else {
            summaryText.append("\n\nRevisa el resultado antes de aplicar.")
        }
    }

    private fun updateMatchList(matches: List<MatchEntry>) {
        allMatches = matches
        filterMatchList()
    }

    private fun filterMatchList() {
        val query = quickFilterText.text.toString().trim()
        val filtered = if (query.isEmpty()) {
            allMatches
        } else {
            allMatches.filter { entry ->
                entry.file.name.contains(query, ignoreCase = true) ||
                    entry.file.absolutePath.contains(query, ignoreCase = true)
            }
        }

        matchAdapter.submitList(filtered)
        matchesCountText.text = if (query.isEmpty()) {
            "Elementos encontrados: " + allMatches.size
        } else {
            "Mostrando " + filtered.size + " de " + allMatches.size + " elementos"
        }

        if (filtered.isEmpty()) {
            matchesList.visibility = View.GONE
            matchesEmptyText.visibility = View.VISIBLE
            matchesEmptyText.text = if (allMatches.isEmpty()) {
                "No se encontraron archivos ni carpetas con coincidencias."
            } else {
                "No hay resultados para este filtro."
            }
        } else {
            matchesList.visibility = View.VISIBLE
            matchesEmptyText.visibility = View.GONE
        }
    }

    private fun confirmApply() {
        val result = currentScan ?: return
        val previousOptions = scannedOptions ?: return
        val currentOptions = collectOptions() ?: return

        if (!sameScanParameters(currentOptions, previousOptions)) {
            applyButton.isEnabled = false
            Toast.makeText(this, "Cambió la búsqueda o el alcance. Vuelve a analizar.", Toast.LENGTH_LONG).show()
            return
        }

        if (!validateReplacementForApply(currentOptions, result)) {
            return
        }

        val planned = result.fileRenames.size +
            result.folderRenames.size +
            result.contentActions.size

        AlertDialog.Builder(this)
            .setTitle("Confirmar reemplazos")
            .setMessage(
                "Se aplicarán " + planned + " operaciones sobre la carpeta seleccionada. " +
                    "El contenido se editará directamente en las mismas posiciones, sin cambiar el tamaño de los archivos. No se crearán temporales. " +
                    "Comprueba que la carpeta sea la correcta."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Aplicar") { _, _ ->
                applyChanges(result, currentOptions)
            }
            .show()
    }

    private fun validateReplacementForApply(options: ScanOptions, result: ScanResult): Boolean {
        if (!options.replaceContents || result.contentActions.isEmpty()) return true

        val search = options.search
        val replacement = options.replacement
        val searchCharacters = search.codePointCount(0, search.length)
        val replacementCharacters = replacement.codePointCount(0, replacement.length)
        val searchBytes = search.toByteArray(Charsets.UTF_8).size
        val replacementBytes = replacement.toByteArray(Charsets.UTF_8).size

        if (searchCharacters != replacementCharacters || searchBytes != replacementBytes) {
            replacementText.error =
                "Para aplicar el reemplazo, introduce el mismo número de caracteres y bytes UTF-8 que la búsqueda."
            replacementText.requestFocus()
            Toast.makeText(
                this,
                "Puedes analizar con el campo vacío, pero debes completar un reemplazo de igual longitud antes de aplicar.",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        return true
    }

    private fun sameScanParameters(current: ScanOptions, scanned: ScanOptions): Boolean {
        // El texto de reemplazo no cambia las coincidencias ya encontradas.
        return current.root == scanned.root &&
            current.search == scanned.search &&
            current.renameFiles == scanned.renameFiles &&
            current.renameFolders == scanned.renameFolders &&
            current.replaceContents == scanned.replaceContents &&
            current.ignoreBinaries == scanned.ignoreBinaries
    }

    private fun applyChanges(result: ScanResult, options: ScanOptions) {
        if (!hasAllFilesAccess()) {
            updatePermissionUi()
            return
        }

        setBusy(true)
        summaryText.text = "Aplicando reemplazos..."
        logText.text = ""

        executor.execute {
            val applied = ScanEngine.apply(
                result = result,
                search = options.search,
                replacement = options.replacement
            )

            runOnUiThread {
                setBusy(false)
                currentScan = null
                scannedOptions = null
                applyButton.isEnabled = false

                val summary = StringBuilder()
                summary.append("Proceso terminado.")
                summary.append("\nArchivos cuyo contenido cambió: ").append(applied.contentFilesChanged)
                summary.append("\nArchivos renombrados: ").append(applied.filesRenamed)
                summary.append("\nCarpetas renombradas: ").append(applied.foldersRenamed)
                summary.append("\nOperaciones omitidas o fallidas: ").append(applied.skipped)
                summaryText.text = summary.toString()
                logText.text = applied.errors.joinToString("\n")
            }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        progressBar.visibility = if (value) View.VISIBLE else View.GONE
        permissionButton.isEnabled = !value && !hasAllFilesAccess()
        chooseFolderButton.isEnabled = !value && hasAllFilesAccess()
        analyzeButton.isEnabled = !value && hasAllFilesAccess()
        applyButton.isEnabled = !value && currentScan != null
    }
}
