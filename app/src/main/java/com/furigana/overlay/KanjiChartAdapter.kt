package com.furigana.overlay

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
    private val onTileClick: (KanjiChartItem) -> Unit,
    private val onLockedHold: (KanjiChartItem) -> Unit = {},
    private val onSelectionChanged: () -> Unit = {}
) : RecyclerView.Adapter<KanjiChartAdapter.TileViewHolder>() {

    private var items: List<KanjiChartItem> = emptyList()
    var isSelectionMode: Boolean = false
        private set
    private val selectedKanji = LinkedHashSet<String>()

    fun submitList(newItems: List<KanjiChartItem>) {
        items = newItems
        if (isSelectionMode) {
            val validKeys = newItems.filter { it.state != KanjiTileState.LOCKED }
                .mapTo(HashSet()) { it.info.kanji }
            selectedKanji.retainAll(validKeys)
        }
        notifyDataSetChanged()
        if (isSelectionMode) onSelectionChanged()
    }

    fun enterSelectionMode(initialKanji: String) {
        isSelectionMode = true
        selectedKanji.add(initialKanji)
        notifyDataSetChanged()
        onSelectionChanged()
    }

    fun toggleSelection(kanji: String) {
        if (!selectedKanji.add(kanji)) {
            selectedKanji.remove(kanji)
        }
        notifyDataSetChanged()
        onSelectionChanged()
    }

    fun selectAllFoundOrUnlocked() {
        isSelectionMode = true
        val foundKeys = items.filter { it.state == KanjiTileState.FOUND }.map { it.info.kanji }
        if (foundKeys.isNotEmpty()) {
            selectedKanji.addAll(foundKeys)
        } else {
            val unlockedKeys = items.filter { it.state != KanjiTileState.LOCKED }.map { it.info.kanji }
            selectedKanji.addAll(unlockedKeys)
        }
        notifyDataSetChanged()
        onSelectionChanged()
    }

    fun clearSelection() {
        if (!isSelectionMode && selectedKanji.isEmpty()) return
        isSelectionMode = false
        selectedKanji.clear()
        notifyDataSetChanged()
        onSelectionChanged()
    }

    fun getSelectedItems(): List<KanjiChartItem> =
        items.filter { it.info.kanji in selectedKanji }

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
        private val tvSelectBadge: TextView = view.findViewById(R.id.tvTileSelectBadge)
        private val ivLock: ImageView = view.findViewById(R.id.ivTileLock)
        private val tvLearnedBadge: TextView = view.findViewById(R.id.tvTileLearnedBadge)
        private val tvKanji: TextView = view.findViewById(R.id.tvTileKanji)
        private val tvReading: TextView = view.findViewById(R.id.tvTileReading)

        fun bind(item: KanjiChartItem) {
            val ctx = itemView.context
            val density = ctx.resources.displayMetrics.density
            val isSelected = isSelectionMode && item.info.kanji in selectedKanji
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
                    card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.tile_locked_bg))
                    card.strokeColor = ContextCompat.getColor(ctx, R.color.tile_locked_stroke)
                    card.strokeWidth = (1f * density).toInt().coerceAtLeast(1)
                    card.setRippleColor(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.surface_elevated)))
                    tvKanji.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                    tvKanji.alpha = if (isSelectionMode) 0.32f else 0.52f
                    tvReading.text = "—"
                    tvReading.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                    tvReading.alpha = if (isSelectionMode) 0.28f else 0.45f
                    ivLock.visibility = View.VISIBLE
                    tvLearnedBadge.visibility = View.GONE
                }
            }

            if (isSelectionMode && item.state != KanjiTileState.LOCKED) {
                tvSelectBadge.visibility = View.VISIBLE
                if (isSelected) {
                    card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.tile_selected_bg))
                    card.strokeColor = ContextCompat.getColor(ctx, R.color.accent_cyan)
                    card.strokeWidth = (2.2f * density).toInt().coerceAtLeast(2)
                    tvSelectBadge.text = "✓"
                    tvSelectBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_ink))
                    tvSelectBadge.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
                    }
                } else {
                    tvSelectBadge.text = ""
                    tvSelectBadge.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.TRANSPARENT)
                        setStroke((1.2f * density).toInt().coerceAtLeast(1), Color.parseColor("#64748B"))
                    }
                }
            } else {
                tvSelectBadge.visibility = View.GONE
            }

            card.setOnClickListener {
                if (isSelectionMode) {
                    if (item.state == KanjiTileState.LOCKED) {
                        onLockedHold(item)
                    } else {
                        toggleSelection(item.info.kanji)
                    }
                } else {
                    onTileClick(item)
                }
            }

            card.setOnLongClickListener {
                if (item.state == KanjiTileState.LOCKED) {
                    onLockedHold(item)
                } else if (!isSelectionMode) {
                    enterSelectionMode(item.info.kanji)
                } else {
                    toggleSelection(item.info.kanji)
                }
                true
            }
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
