package com.furigana.overlay

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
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
    private val onLongPressDelete: (VocabEntry) -> Unit,
    private val onExportAnki: (VocabEntry) -> Unit = {}
) : RecyclerView.Adapter<VocabAdapter.VocabViewHolder>() {

    private var entries: List<VocabEntry> = emptyList()
    private var altReadingsByWord: Map<String, String> = emptyMap()
    private var examplesByWord: Map<String, ExampleSentenceInfo> = emptyMap()

    fun submitList(
        newEntries: List<VocabEntry>,
        altReadings: Map<String, String> = emptyMap(),
        examples: Map<String, ExampleSentenceInfo> = emptyMap()
    ) {
        entries = newEntries
        altReadingsByWord = altReadings
        examplesByWord = examples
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
        private val containerSentence: View = itemView.findViewById(R.id.containerVocabSentence)
        private val tvSentence: TextView = itemView.findViewById(R.id.tvVocabSentence)
        private val tvSentenceEn: TextView = itemView.findViewById(R.id.tvVocabSentenceEn)
        private val tvSrs: TextView = itemView.findViewById(R.id.tvVocabSrs)
        private val btnAnki: TextView = itemView.findViewById(R.id.btnVocabAnki)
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

            val example = examplesByWord[entry.word]
            if (example != null && example.japanese.isNotBlank()) {
                containerSentence.visibility = View.VISIBLE
                val isUsageLine = example.japanese.startsWith("Usage: ")
                val shownJp = if (isUsageLine) example.japanese else "「${example.japanese}」"
                tvSentence.text = highlightTargetWord(shownJp, entry.word)
                if (example.english.isNotBlank()) {
                    tvSentenceEn.visibility = View.VISIBLE
                    tvSentenceEn.text = example.english
                } else {
                    tvSentenceEn.visibility = View.GONE
                }
            } else {
                containerSentence.visibility = View.GONE
            }

            val nowMs = System.currentTimeMillis()
            if (!entry.mastered) {
                tvSrs.visibility = View.VISIBLE
                if (entry.srsStage > 0) {
                    val remaining = entry.nextReviewAt - nowMs
                    if (remaining <= 0L) {
                        tvSrs.text = "SRS Stage ${entry.srsStage} · Due now"
                        tvSrs.setBackgroundResource(R.drawable.bg_srs_pill_due)
                        tvSrs.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber))
                    } else {
                        tvSrs.text = "SRS Stage ${entry.srsStage} · Review in ${SrsScheduler.formatRemainingShort(remaining)}"
                        tvSrs.setBackgroundResource(R.drawable.bg_srs_pill_due)
                        tvSrs.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber))
                    }
                } else {
                    tvSrs.text = "SRS · Ready to quiz"
                    tvSrs.setBackgroundResource(R.drawable.bg_srs_pill_active)
                    tvSrs.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
                }
            } else {
                tvSrs.visibility = View.GONE
            }

            btnAnki.text = "+ Anki"
            btnAnki.setOnClickListener {
                btnAnki.text = "✓ Anki"
                onExportAnki(entry)
            }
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

        private fun highlightTargetWord(text: String, targetWord: String): CharSequence {
            if (targetWord.isBlank()) return text
            val idx = text.indexOf(targetWord)
            if (idx < 0) return text
            val ssb = SpannableStringBuilder(text)
            val end = idx + targetWord.length
            ssb.setSpan(
                BackgroundColorSpan(Color.parseColor("#FDE047")),
                idx,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            ssb.setSpan(
                ForegroundColorSpan(Color.parseColor("#0F172A")),
                idx,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            ssb.setSpan(
                StyleSpan(Typeface.BOLD),
                idx,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            return ssb
        }
    }
}
