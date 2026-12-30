package app.krypton.browser

import android.app.Activity
import android.graphics.Color
import android.text.TextUtils
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class TabSwitcher(
    private val activity: Activity,
    private val overlay: View,
    private val list: LinearLayout,
    private val actions: Actions
) {
    interface Actions {
        fun select(tab: Tab)
        fun close(tab: Tab)
        fun open(isPrivate: Boolean)
        fun reopen()
        fun closeAll()
    }

    val visible get() = overlay.visibility == View.VISIBLE

    fun show(tabs: List<Tab>, current: Tab, canReopen: Boolean) {
        val strings = activity.localized()
        list.removeAllViews()
        button(strings.getString(R.string.new_tab)) { actions.open(false) }
        button(strings.getString(R.string.new_private_tab)) { actions.open(true) }
        tabs.forEach { tab ->
            val name = when {
                tab.home -> strings.getString(R.string.new_tab)
                tab.title.isNotEmpty() -> tab.title
                else -> tab.url
            }
            val detail = listOfNotNull(
                strings.getString(R.string.private_tab).takeIf { tab.isPrivate },
                tab.url.takeIf { it.isNotEmpty() }
            ).joinToString(" · ")
            val color = when {
                tab === current -> 0xFF39395A.toInt()
                tab.isPrivate -> 0xFF3A2C5A.toInt()
                else -> 0xFF22222C.toInt()
            }
            val row = activity.entryRow(name, detail, color, { actions.select(tab) }) {
                actions.close(tab)
            }
            list.addView(row, activity.spaced())
        }
        if (canReopen) button(strings.getString(R.string.reopen_tab)) { actions.reopen() }
        button(strings.getString(R.string.close_all)) { actions.closeAll() }
        overlay.visibility = View.VISIBLE
    }

    fun hide() {
        overlay.visibility = View.GONE
        list.removeAllViews()
    }

    private fun button(title: String, action: () -> Unit) {
        list.addView(activity.wideButton(title, action), activity.spaced())
    }
}

fun Activity.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

fun Activity.spaced() = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) }

fun Activity.wideButton(title: String, action: () -> Unit) = Button(this).apply {
    text = title
    isAllCaps = false
    setBackgroundResource(R.drawable.bg_card)
    setOnClickListener { action() }
}

fun Activity.entryRow(
    title: String,
    detail: String,
    color: Int,
    open: () -> Unit,
    remove: () -> Unit
): LinearLayout {
    val texts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(10), dp(8), dp(10))
        setOnClickListener { open() }
    }
    fun line(value: String, size: Float, shade: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(shade)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    texts.addView(line(title, 16f, Color.WHITE))
    if (detail.isNotEmpty()) texts.addView(line(detail, 13f, 0xFFAAAAB8.toInt()))
    val row = LinearLayout(this).apply { setBackgroundColor(color) }
    row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
    val close = Button(this).apply {
        text = "✕"
        contentDescription = localized().getString(R.string.remove)
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { remove() }
    }
    row.addView(close, LinearLayout.LayoutParams(dp(56), -1))
    return row
}
