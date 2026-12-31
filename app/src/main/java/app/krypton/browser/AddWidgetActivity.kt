package app.krypton.browser

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.Toast

class AddWidgetActivity : Activity() {

    override fun onResume() {
        super.onResume()
        val manager = getSystemService(AppWidgetManager::class.java)
        val widget = ComponentName(this, SearchWidget::class.java)
        if (!manager.isRequestPinAppWidgetSupported || !manager.requestPinAppWidget(widget, null, null)) {
            Toast.makeText(this, localized().getString(R.string.widget_unsupported), Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
