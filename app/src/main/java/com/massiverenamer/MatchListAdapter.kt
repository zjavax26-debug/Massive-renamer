package com.massiverenamer

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView

class MatchListAdapter(context: Context) : BaseAdapter() {
    private val inflater = LayoutInflater.from(context)
    private var items: List<MatchEntry> = emptyList()
    private val expandedPaths = mutableSetOf<String>()

    fun submitList(newItems: List<MatchEntry>) {
        items = newItems
        val validPaths = newItems.mapTo(mutableSetOf()) { it.file.absolutePath }
        expandedPaths.retainAll(validPaths)
        notifyDataSetChanged()
    }

    fun toggleExpanded(position: Int) {
        val entry = items.getOrNull(position) ?: return
        val path = entry.file.absolutePath
        if (!expandedPaths.add(path)) {
            expandedPaths.remove(path)
        }
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): MatchEntry = items[position]

    override fun getItemId(position: Int): Long = items[position].file.absolutePath.hashCode().toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView ?: inflater.inflate(R.layout.row_match, parent, false)
        val entry = getItem(position)

        val name = row.findViewById<TextView>(R.id.matchNameText)
        val path = row.findViewById<TextView>(R.id.matchPathText)
        val details = row.findViewById<TextView>(R.id.matchDetailsText)
        val preview = row.findViewById<TextView>(R.id.matchPreviewText)

        val type = if (entry.isDirectory) "CARPETA" else "ARCHIVO"
        name.text = "[$type] " + entry.file.name
        path.text = entry.file.absolutePath

        val parts = mutableListOf<String>()
        if (entry.nameMatches > 0) {
            parts.add("Nombre: " + entry.nameMatches)
        }
        if (entry.contentMatches > 0) {
            parts.add("Contenido: " + entry.contentMatches)
        }
        details.text = parts.joinToString("  •  ") +
            "  |  Total: " + entry.totalMatches

        if (expandedPaths.contains(entry.file.absolutePath)) {
            val sections = mutableListOf<String>()
            if (entry.nameSnippets.isNotEmpty()) {
                sections.add("Coincidencia en el nombre:\n" +
                    entry.nameSnippets.joinToString("\n"))
            }
            if (entry.contentSnippets.isNotEmpty()) {
                sections.add("Coincidencias en el contenido:\n" +
                    entry.contentSnippets.mapIndexed { index, snippet ->
                        (index + 1).toString() + ". " + snippet
                    }.joinToString("\n"))
            }
            if (sections.isEmpty()) {
                sections.add("No hay fragmentos de texto disponibles para mostrar.")
            }
            preview.text = sections.joinToString("\n\n")
            preview.visibility = View.VISIBLE
            name.text = "▼ [$type] " + entry.file.name
        } else {
            preview.text = ""
            preview.visibility = View.GONE
            name.text = "▶ [$type] " + entry.file.name
        }

        row.isClickable = true
        return row
    }
}
