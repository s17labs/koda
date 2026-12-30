package com.s17labs.koda

import android.app.Dialog
import android.content.Context
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class CustomRecentFilesDialog(context: Context) {

    private val dialog = Dialog(context)
    private var title: String = ""
    private var entries: List<String> = emptyList()
    private var onPickListener: ((Int) -> Unit)? = null
    private var onClearListener: (() -> Unit)? = null

    fun setTitle(title: String): CustomRecentFilesDialog {
        this.title = title
        return this
    }

    fun setEntries(entries: List<String>): CustomRecentFilesDialog {
        this.entries = entries
        return this
    }

    fun setOnPickListener(listener: (Int) -> Unit): CustomRecentFilesDialog {
        onPickListener = listener
        return this
    }

    fun setOnClearListener(listener: () -> Unit): CustomRecentFilesDialog {
        onClearListener = listener
        return this
    }

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_recent_files)
        dialog.showKodaDialog()

        dialog.findViewById<TextView>(R.id.dialogTitle).text = title
        val list = dialog.findViewById<LinearLayout>(R.id.recentList)
        val density = dialog.context.resources.displayMetrics.density
        entries.forEachIndexed { index, name ->
            val row = TextView(dialog.context).apply {
                text = name
                textSize = 15f
                setTextColor(dialog.context.getColor(R.color.kodaText))
                setPadding(
                    (8 * density).toInt(), (12 * density).toInt(),
                    (8 * density).toInt(), (12 * density).toInt()
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                val attrs = intArrayOf(android.R.attr.selectableItemBackground)
                val ta = dialog.context.obtainStyledAttributes(attrs)
                background = ta.getDrawable(0)
                ta.recycle()
                setOnClickListener {
                    onPickListener?.invoke(index)
                    dialog.dismiss()
                }
            }
            list.addView(row)
        }

        dialog.findViewById<Button>(R.id.btnClear).setOnClickListener {
            onClearListener?.invoke()
            dialog.dismiss()
        }
        dialog.findViewById<Button>(R.id.btnCancel).setOnClickListener {
            dialog.dismiss()
        }
    }
}
