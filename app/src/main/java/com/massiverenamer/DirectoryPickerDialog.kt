package com.massiverenamer

import android.app.AlertDialog
import android.content.Context
import android.widget.ArrayAdapter
import java.io.File
import java.nio.file.Files

object DirectoryPickerDialog {
    fun show(
        context: Context,
        initialDirectory: File,
        onSelected: (File) -> Unit
    ) {
        var current = if (initialDirectory.isDirectory) {
            initialDirectory
        } else {
            File("/storage/emulated/0")
        }

        val adapter = ArrayAdapter<String>(
            context,
            android.R.layout.simple_list_item_1,
            mutableListOf<String>()
        )
        val entries = mutableListOf<File>()
        var hasParentRow = false

        val dialog = AlertDialog.Builder(context)
            .setTitle(current.absolutePath)
            .setAdapter(adapter, null)
            .setPositiveButton("Elegir esta carpeta") { _, _ ->
                onSelected(current)
            }
            .setNegativeButton("Cancelar", null)
            .create()

        fun refreshList() {
            adapter.clear()
            entries.clear()

            val parent = current.parentFile
            hasParentRow = parent != null
            if (hasParentRow) {
                adapter.add("↑  ..")
            }

            val folders = current.listFiles()
                ?.filter { folder ->
                    folder.isDirectory && !isSymbolicLink(folder)
                }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()

            for (folder in folders) {
                entries.add(folder)
                adapter.add("📁  " + folder.name)
            }

            dialog.setTitle(current.absolutePath)
            adapter.notifyDataSetChanged()
        }

        dialog.setOnShowListener {
            dialog.listView.setOnItemClickListener { _, _, position, _ ->
                if (hasParentRow && position == 0) {
                    current.parentFile?.let { current = it }
                } else {
                    val index = position - if (hasParentRow) 1 else 0
                    if (index in entries.indices) {
                        current = entries[index]
                    }
                }
                refreshList()
            }
            refreshList()
        }

        dialog.show()
    }

    private fun isSymbolicLink(file: File): Boolean {
        return try {
            Files.isSymbolicLink(file.toPath())
        } catch (_: Exception) {
            false
        }
    }
}
