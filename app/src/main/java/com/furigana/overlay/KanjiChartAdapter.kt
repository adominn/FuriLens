package com.furigana.overlay

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView

enum class KanjiTileState {
    LOCKED,
    FOUND,
    LEARNED
}

data class KanjiChartItem(
    val info: JlptKanjiInfo,
    val state: KanjiTileState,
    val matchedWords: List<VocabEntry>,
    val totalSeenCount: Int
)

class KanjiChartAdapter(
    private val onTileClick: (KanjiChartItem) -> Unit
) : RecyclerView.Adapter<KanjiChartAdapter.TileViewHolder>() {

    private var items: List<KanjiChartItem> = emptyList()

    fun submitList(newItems: List<KanjiChartItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_kanji_tile, parent, false)
        return TileViewHolder(view)
    }

    override fun onBindViewHolder(holder: TileViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class TileViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val card: MaterialCardView = view.findViewById(R.id.cardKanjiTile)
        private val ivLock: ImageView = view.findViewById(R.id.ivTileLock)
        private val tvLearnedBadge: TextView = view.findViewById(R.id.tvTileLearnedBadge)
        private val tvKanji: TextView = view.findViewById(R.id.tvTileKanji)
        private val tvReading: TextView = view.findViewById(R.id.tvTileReading)

        fun bind(item: KanjiChartItem) {
            val ctx = itemView.context
            val density = ctx.resources.displayMetrics.density
            tvKanji.text = item.info.kanji

            val reading = extractPrimaryReading(item.info.reading)
            when (item.state) {
                KanjiTileState.LEARNED -> {
                    card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_emerald_dim))
                    card.strokeColor = ContextCompat.getColor(ctx, R.color.accent_emerald)
                    card.strokeWidth = (1.5f * density).toInt().coerceAtLeast(1)
                    card.setRippleColor(ColorStateList.valueOf(Color.parseColor("#3334D399")))
                    tvKanji.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    tvKanji.alpha = 1.0f
                    tvReading.text = reading.ifBlank { "✓" }
                    tvReading.setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald))
                    tvReading.alpha = 1.0f
                    ivLock.visibility = View.GONE
                    tvLearnedBadge.visibility = View.VISIBLE
                }

                KanjiTileState.FOUND -> {
                    card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_card))
                    card.strokeColor = ContextCompat.getColor(ctx, R.color.accent_cyan)
                    card.strokeWidth = (1.25f * density).toInt().coerceAtLeast(1)
                    card.setRippleColor(ColorStateList.valueOf(Color.parseColor("#2638BDF8")))
                    tvKanji.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    tvKanji.alpha = 1.0f
                    tvReading.text = reading.ifBlank { "seen" }
                    tvReading.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
                    tvReading.alpha = 1.0f
                    ivLock.visibility = View.GONE
                    tvLearnedBadge.visibility = View.GONE
                }

                KanjiTileState.LOCKED -> {
                    card.setCardBackgroundColor(Color.parseColor("#0D121B"))
                    card.strokeColor = Color.parseColor("#1B2433")
                    card.strokeWidth = (1f * density).toInt().coerceAtLeast(1)
                    card.setRippleColor(ColorStateList.valueOf(Color.parseColor("#1A94A3B8")))
                    tvKanji.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                    tvKanji.alpha = 0.52f
                    tvReading.text = "—"
                    tvReading.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                    tvReading.alpha = 0.45f
                    ivLock.visibility = View.VISIBLE
                    tvLearnedBadge.visibility = View.GONE
                }
            }

            card.setOnClickListener { onTileClick(item) }
        }
    }

    companion object {
        fun extractPrimaryReading(rawReading: String): String {
            return rawReading
                .split(',', '、', ';', ' ')
                .firstOrNull { it.isNotBlank() }
                ?.trim()
                .orEmpty()
        }

        fun buildChartItems(
            kanjiList: List<JlptKanjiInfo>,
            vocabEntries: List<VocabEntry>
        ): List<KanjiChartItem> {
            val vocabByKanji = HashMap<Char, MutableList<VocabEntry>>(vocabEntries.size * 2)
            for (entry in vocabEntries) {
                val seenInWord = HashSet<Char>()
                for (ch in entry.word) {
                    if (FuriganaAligner.isKanji(ch) && seenInWord.add(ch)) {
                        vocabByKanji.getOrPut(ch) { ArrayList(2) }.add(entry)
                    }
                }
            }

            return kanjiList.map { info ->
                val ch = info.kanji.firstOrNull()
                val matched = if (ch != null) {
                    vocabByKanji[ch]?.sortedByDescending { it.seenCount } ?: emptyList()
                } else {
                    emptyList()
                }
                val state = when {
                    matched.isEmpty() -> KanjiTileState.LOCKED
                    matched.any { it.mastered } -> KanjiTileState.LEARNED
                    else -> KanjiTileState.FOUND
                }
                val totalSeen = matched.sumOf { it.seenCount }
                KanjiChartItem(
                    info = info,
                    state = state,
                    matchedWords = matched,
                    totalSeenCount = totalSeen
                )
            }
        }
    }
}
