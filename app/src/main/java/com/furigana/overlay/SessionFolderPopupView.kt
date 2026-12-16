package com.furigana.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Compact floating Sumi Dark overlay card shown when tapping `REC` on the bubble.
 * Lets the user type a custom folder name, accept the pre-filled default in 1 tap,
 * or resume one of their most recent session folders.
 */
@SuppressLint("ViewConstructor")
class SessionFolderPopupView(
    context: Context,
    defaultName: String,
    recentFolders: List<VocabFolder>,
    private val onStartNewFolder: (String) -> Unit,
    private val onResumeExistingFolder: (VocabFolder) -> Unit,
    private val onCancel: () -> Unit
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val etName: EditText

    init {
        orientation = VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.argb(248, 18, 21, 27))
            cornerRadius = 16f * density
            setStroke((1.5f * density).toInt(), Color.parseColor("#FB7185"))
        }
        elevation = 12f * density
        val pad = (14 * density).toInt()
        setPadding(pad, (12 * density).toInt(), pad, pad)

        // Header
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = "● Start Session Folder"
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FDA4AF"))
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(context).apply {
            text = "✕"
            textSize = 15f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding((8 * density).toInt(), (2 * density).toInt(), (4 * density).toInt(), (2 * density).toInt())
            setOnClickListener { onCancel() }
        })
        addView(header)

        addView(TextView(context).apply {
            text = "All kanji detected during this session will save under this folder (and still count in your global stats)."
            textSize = 11.5f
            setTextColor(Color.parseColor("#9CA3AF"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4 * density).toInt()
            }
        })

        // Folder name input
        etName = EditText(context).apply {
            setText(defaultName)
            hint = "Folder name (e.g. Kotone Commu 5)"
            textSize = 13.5f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B0D10"))
                cornerRadius = 10f * density
                setStroke((1f * density).toInt(), Color.parseColor("#334155"))
            }
            setPadding((11 * density).toInt(), (8 * density).toInt(), (11 * density).toInt(), (8 * density).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * density).toInt()
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    val chosen = text.toString().trim().ifEmpty { defaultName }
                    onStartNewFolder(chosen)
                    true
                } else {
                    false
                }
            }
        }
        addView(etName)

        // Optional 1-tap recent folders row
        if (recentFolders.isNotEmpty()) {
            addView(TextView(context).apply {
                text = "OR RESUME RECENT FOLDER"
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#94A3B8"))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (10 * density).toInt()
                    bottomMargin = (5 * density).toInt()
                }
            })

            val chipRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (folder in recentFolders.take(4)) {
                chipRow.addView(TextView(context).apply {
                    text = "${folder.name} (${folder.wordCount})"
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#CBD5E1"))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#191D26"))
                        cornerRadius = 99f * density
                        setStroke((1f * density).toInt(), Color.parseColor("#2D3442"))
                    }
                    setPadding((10 * density).toInt(), (5 * density).toInt(), (10 * density).toInt(), (5 * density).toInt())
                    layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = (6 * density).toInt()
                    }
                    setOnClickListener { onResumeExistingFolder(folder) }
                })
            }
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(chipRow)
            })
        }

        // Action buttons
        val btnRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (12 * density).toInt()
            }
        }
        val btnCancel = makeButton("Cancel", Color.parseColor("#191D26"), Color.parseColor("#CBD5E1"), Color.parseColor("#2D3442")) {
            onCancel()
        }.apply {
            layoutParams = LayoutParams(0, (38 * density).toInt(), 1f).apply {
                marginEnd = (6 * density).toInt()
            }
        }
        val btnStart = makeButton("Start REC", Color.parseColor("#F43F5E"), Color.WHITE, Color.parseColor("#FB7185")) {
            val chosen = etName.text.toString().trim().ifEmpty { defaultName }
            onStartNewFolder(chosen)
        }.apply {
            layoutParams = LayoutParams(0, (38 * density).toInt(), 1f).apply {
                marginStart = (6 * density).toInt()
            }
        }
        btnRow.addView(btnCancel)
        btnRow.addView(btnStart)
        addView(btnRow)
    }

    fun focusNameInput() {
        etName.requestFocus()
        etName.selectAll()
    }

    private fun makeButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = 10f * density
            setStroke((1f * density).toInt(), strokeColor)
        }
        setOnClickListener { onClick() }
    }
}
