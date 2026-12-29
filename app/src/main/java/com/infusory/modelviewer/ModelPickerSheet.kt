package com.infusory.modelviewer

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog

/** The "Add model" sheet: lists the five bundled catalog entries, one tap loads one onto the screen. */
class ModelPickerSheet(
    private val context: android.content.Context,
    private val onPicked: (CatalogEntry) -> Unit
) {

    fun show() {
        val dialog = BottomSheetDialog(context)
        val sheet = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_models, null)
        sheet.findViewById<RecyclerView>(R.id.modelList).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = Adapter(dialog)
        }
        dialog.setContentView(sheet)
        dialog.show()
    }

    private inner class Adapter(private val dialog: BottomSheetDialog) : RecyclerView.Adapter<Adapter.VH>() {
        inner class VH(val text: TextView) : RecyclerView.ViewHolder(text)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_model_pick, parent, false) as TextView
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = ModelCatalog.entries[position]
            holder.text.text = entry.displayName
            holder.text.setOnClickListener {
                onPicked(entry)
                dialog.dismiss()
            }
        }

        override fun getItemCount() = ModelCatalog.entries.size
    }
}
