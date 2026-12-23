package com.lilly.randombell

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class MusicListAdapter(
    private val onSelectionChanged: (Long, Boolean) -> Unit,
    private val onTrackClicked: (Long) -> Unit
) : RecyclerView.Adapter<MusicListAdapter.RowHolder>() {

    private var rows: List<AudioRow> = emptyList()
    private var query: String = ""
    private val collapsedFolders = mutableSetOf<Long>()

    fun submitRows(newRows: List<AudioRow>) {
        rows = newRows
        notifyDataSetChanged()
    }

    fun setSearchQuery(value: String) {
        query = value.trim()
        notifyDataSetChanged()
    }

    private fun visibleRows(): List<AudioRow> {
        if (query.isEmpty()) {
            val result = mutableListOf<AudioRow>()
            var collapsedSourceId: Long? = null
            for (row in rows) {
                when (row) {
                    is AudioRow.Folder -> {
                        collapsedSourceId = if (collapsedFolders.contains(row.sourceId)) row.sourceId else null
                        result.add(row)
                    }
                    is AudioRow.Track -> if (collapsedSourceId != row.sourceId) result.add(row)
                }
            }
            return result
        }

        val result = mutableListOf<AudioRow>()
        var index = 0
        while (index < rows.size) {
            val row = rows[index]
            if (row is AudioRow.Folder) {
                val folderTracks = mutableListOf<AudioRow.Track>()
                var next = index + 1
                while (next < rows.size && rows[next] is AudioRow.Track) {
                    val track = rows[next] as AudioRow.Track
                    if (track.sourceId == row.sourceId) folderTracks.add(track)
                    next++
                }
                val matching = folderTracks.filter { it.name.contains(query, ignoreCase = true) }
                if (row.name.contains(query, ignoreCase = true)) {
                    result.add(row)
                    if (!collapsedFolders.contains(row.sourceId)) result.addAll(folderTracks)
                } else if (matching.isNotEmpty()) {
                    result.add(row)
                    if (!collapsedFolders.contains(row.sourceId)) result.addAll(matching)
                }
                index = next
            } else {
                if (row is AudioRow.Track && row.name.contains(query, ignoreCase = true)) result.add(row)
                index++
            }
        }
        return result
    }

    override fun getItemCount(): Int = visibleRows().size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
        val context = parent.context
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            minimumHeight = 56
        }
        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(context).apply { textSize = 15f }
        val subtitle = TextView(context).apply {
            textSize = 12f
            setTextColor(0xFF777777.toInt())
        }
        textColumn.addView(title)
        textColumn.addView(subtitle)
        val checkbox = CheckBox(context).apply {
            contentDescription = context.getString(R.string.random_candidate)
        }
        container.addView(textColumn)
        container.addView(checkbox)
        return RowHolder(container, title, subtitle, checkbox)
    }

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        when (val row = visibleRows()[position]) {
            is AudioRow.Folder -> {
                holder.checkbox.visibility = View.GONE
                holder.title.setTypeface(null, Typeface.BOLD)
                holder.title.text = (if (collapsedFolders.contains(row.sourceId)) "▸ " else "▾ ") + "📁 " + row.name
                holder.subtitle.text = "${row.trackCount}곡 · ${statusLabel(row.status)}"
                holder.itemView.setOnClickListener {
                    if (!collapsedFolders.add(row.sourceId)) collapsedFolders.remove(row.sourceId)
                    notifyDataSetChanged()
                }
            }
            is AudioRow.Track -> {
                holder.title.setTypeface(null, Typeface.NORMAL)
                holder.title.text = row.name
                holder.subtitle.text = durationLabel(row.durationMs) + " · " + statusLabel(row.status)
                holder.checkbox.visibility = View.VISIBLE
                holder.checkbox.setOnCheckedChangeListener(null)
                holder.checkbox.isChecked = row.selected
                holder.checkbox.setOnCheckedChangeListener { _, checked ->
                    onSelectionChanged(row.id, checked)
                }
                holder.itemView.setOnClickListener {
                    onTrackClicked(row.id)
                }
            }
        }
    }

    private fun durationLabel(duration: Long): String {
        if (duration <= 0L) return "--:--"
        val seconds = duration / 1000
        return "%02d:%02d".format(seconds / 60, seconds % 60)
    }

    private fun statusLabel(status: String): String = when (status) {
        AudioCatalog.STATUS_AVAILABLE -> "사용 가능"
        AudioCatalog.STATUS_SCANNING -> "검색 중"
        AudioCatalog.STATUS_NEEDS_PERMISSION -> "권한 복구 필요"
        AudioCatalog.STATUS_RECHECK -> "접근 확인 필요"
        AudioCatalog.STATUS_COPY_FAILED -> "시스템용 음악 복사 실패"
        AudioCatalog.STATUS_MISSING -> "원본 접근 불가"
        AudioCatalog.STATUS_EMPTY -> "음악 없음"
        else -> status
    }

    class RowHolder(
        root: LinearLayout,
        val title: TextView,
        val subtitle: TextView,
        val checkbox: CheckBox
    ) : RecyclerView.ViewHolder(root)
}
