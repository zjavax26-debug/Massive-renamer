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

    fun submitList(newItems: List<MatchEntry>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): MatchEntry = items[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView ?: inflater.inflate(R.layout.row_match, parent, false)
        val entry = getItem(position)

        val name = row.findViewById<TextView>(R.id.matchNameText)
        val path = row.findViewById<TextView>(R.id.matchPathText)
        val details = row.findViewById<TextView>(R.id.matchDetailsText)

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

        return row
    }
}
