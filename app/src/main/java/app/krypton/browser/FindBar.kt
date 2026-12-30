package app.krypton.browser

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import org.mozilla.geckoview.GeckoSession

class FindBar(private val bar: View, private val session: () -> GeckoSession) {

    private val input = bar.findViewById<EditText>(R.id.find_input)
    private val count = bar.findViewById<TextView>(R.id.find_count)
    private var target: GeckoSession? = null

    val visible get() = bar.visibility == View.VISIBLE

    init {
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = search(s?.toString().orEmpty(), 0)
        })
        input.setOnEditorActionListener { _, _, _ ->
            search(null, 0)
            true
        }
        bar.findViewById<View>(R.id.find_next).setOnClickListener { search(null, 0) }
        bar.findViewById<View>(R.id.find_previous).setOnClickListener {
            search(null, GeckoSession.FINDER_FIND_BACKWARDS)
        }
        bar.findViewById<View>(R.id.find_close).setOnClickListener { close() }
    }

    fun open() {
        target = session()
        target?.finder?.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        input.hint = bar.context.localized().getString(R.string.find_in_page)
        bar.visibility = View.VISIBLE
        input.requestFocus()
        keyboard().showSoftInput(input, 0)
    }

    fun close() {
        if (!visible) return
        keyboard().hideSoftInputFromWindow(bar.windowToken, 0)
        input.setText("")
        target?.finder?.clear()
        target = null
        count.text = ""
        bar.visibility = View.GONE
    }

    private fun search(query: String?, flags: Int) {
        val finder = target?.finder ?: return
        if (input.text.isEmpty()) {
            finder.clear()
            count.text = ""
            return
        }
        finder.find(query, flags).accept { result ->
            if (result != null && visible) {
                count.text = if (result.found) "${result.current}/${result.total}" else "0/0"
            }
        }
    }

    private fun keyboard() = bar.context.getSystemService(InputMethodManager::class.java)
}
