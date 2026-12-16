package com.furigana.overlay

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton

class VocabAdapter(
    private val onToggleMastered: (VocabEntry) -> Unit,
    private val onSpeakWord: (VocabEntry) -> Unit,
    private val onEditReading: (VocabEntry) -> Unit,
    private val onLongPressDelete: (VocabEntry) -> Unit
) : RecyclerView.Adapter<VocabAdapter.VocabViewHolder>() {

    private var entries: List<VocabEntry> = emptyList()
    private var altReadingsByWord: Map<String, String> = emptyMap()

    fun submitList(newEntries: List<VocabEntry>, altReadings: Map<String, String> = emptyMap()) {
        entries = newEntries
        altReadingsByWord = altReadings
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VocabViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_vocab, parent, false)
        return VocabViewHolder(view)
    }

    override fun onBindViewHolder(holder: VocabViewHolder, position: Int) {
        holder.bind(entries[position])
    }

    override fun getItemCount(): Int = entries.size

    inner class VocabViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val viewMasteryBar: View = itemView.findViewById(R.id.viewMasteryBar)
        private val tvWord: TextView = itemView.findViewById(R.id.tvVocabWord)
        private val tvReading: TextView = itemView.findViewById(R.id.tvVocabReading)
        private val tvJlpt: TextView = itemView.findViewById(R.id.tvVocabJlpt)
        private val tvAltReadings: TextView = itemView.findViewById(R.id.tvVocabAltReadings)
        private val tvEnglish: TextView = itemView.findViewById(R.id.tvVocabEnglish)
        private val tvSeenCount: TextView = itemView.findViewById(R.id.tvSeenCount)
        private val btnSpeak: TextView = itemView.findViewById(R.id.btnSpeakVocab)
        private val btnMastered: MaterialButton = itemView.findViewById(R.id.btnMarkMastered)

        fun bind(entry: VocabEntry) {
            val ctx = itemView.context
            tvWord.text = entry.word
            tvReading.text = entry.reading
            val altReadings = altReadingsByWord[entry.word]
            if (!altReadings.isNullOrBlank()) {
                tvAltReadings.visibility = View.VISIBLE
                tvAltReadings.text = altReadings
            } else {
                tvAltReadings.visibility = View.GONE
            }
            tvEnglish.text = entry.english.ifBlank { "(No offline English gloss)" }
            tvSeenCount.text = "seen ×${entry.seenCount}"

            val jlpt = OfflineDictionary.lookupJlptLevel(entry.word)
            if (!jlpt.isNullOrBlank()) {
                tvJlpt.visibility = View.VISIBLE
                tvJlpt.text = jlpt
                val colorRes = when (jlpt) {
                    "N5" -> R.color.accent_emerald
                    "N4" -> R.color.accent_cyan
                    "N3" -> R.color.accent_amber
                    "N2" -> R.color.accent_violet
                    else -> R.color.accent_rose
                }
                tvJlpt.setTextColor(ContextCompat.getColor(ctx, colorRes))
            } else {
                tvJlpt.visibility = View.GONE
            }

            if (entry.mastered) {
                val emerald = ContextCompat.getColor(ctx, R.color.accent_emerald)
                val emeraldDim = ContextCompat.getColor(ctx, R.color.accent_emerald_dim)
                viewMasteryBar.setBackgroundColor(emerald)
                btnMastered.text = "✓ Learned"
                btnMastered.setTextColor(emerald)
                btnMastered.backgroundTintList = ColorStateList.valueOf(emeraldDim)
                btnMastered.strokeColor = ColorStateList.valueOf(emerald)
            } else {
                val cyan = ContextCompat.getColor(ctx, R.color.accent_cyan)
                val muted = ContextCompat.getColor(ctx, R.color.text_secondary)
                val stroke = ContextCompat.getColor(ctx, R.color.surface_stroke)
                viewMasteryBar.setBackgroundColor(cyan)
                btnMastered.text = "Learning"
                btnMastered.setTextColor(muted)
                btnMastered.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                btnMastered.strokeColor = ColorStateList.valueOf(stroke)
            }

            btnSpeak.setOnClickListener { onSpeakWord(entry) }
            btnMastered.setOnClickListener { onToggleMastered(entry) }
            itemView.setOnClickListener { onEditReading(entry) }
            itemView.setOnLongClickListener {
                onLongPressDelete(entry)
                true
            }
        }
    }
}
