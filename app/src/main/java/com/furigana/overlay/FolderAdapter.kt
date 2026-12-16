package com.furigana.overlay

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FolderAdapter(
    private val onOpen: (VocabFolder) -> Unit,
    private val onQuiz: (VocabFolder) -> Unit,
    private val onRename: (VocabFolder) -> Unit,
    private val onDelete: (VocabFolder) -> Unit
) : RecyclerView.Adapter<FolderAdapter.Holder>() {

    private var items: List<VocabFolder> = emptyList()
    private val dateFormat = SimpleDateFormat("MMM d", Locale.US)

    fun submitList(newItems: List<VocabFolder>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_folder, parent, false)
        return Holder(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val folder = items[position]
        holder.tvName.text = folder.name
        holder.tvCountPill.text = if (folder.wordCount == 1) "1 word" else "${folder.wordCount} words"

        val pct = if (folder.wordCount > 0) {
            ((folder.learnedCount * 100f) / folder.wordCount).toInt().coerceIn(0, 100)
        } else {
            0
        }
        val dateStr = dateFormat.format(Date(folder.updatedAt))
        holder.tvMeta.text = "${folder.learnedCount} learned ($pct%) · Updated $dateStr"
        holder.progressMastery.progress = pct

        holder.btnQuiz.alpha = if (folder.wordCount > 0) 1f else 0.45f

        holder.itemView.setOnClickListener { onOpen(folder) }
        holder.btnOpen.setOnClickListener { onOpen(folder) }
        holder.btnQuiz.setOnClickListener { onQuiz(folder) }
        holder.btnRename.setOnClickListener { onRename(folder) }
        holder.btnDelete.setOnClickListener { onDelete(folder) }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName: TextView = view.findViewById(R.id.tvFolderName)
        val tvCountPill: TextView = view.findViewById(R.id.tvFolderCountPill)
        val tvMeta: TextView = view.findViewById(R.id.tvFolderMeta)
        val progressMastery: LinearProgressIndicator = view.findViewById(R.id.progressFolderMastery)
        val btnOpen: MaterialButton = view.findViewById(R.id.btnFolderOpen)
        val btnQuiz: MaterialButton = view.findViewById(R.id.btnFolderQuiz)
        val btnRename: MaterialButton = view.findViewById(R.id.btnFolderRename)
        val btnDelete: MaterialButton = view.findViewById(R.id.btnFolderDelete)
    }
}
