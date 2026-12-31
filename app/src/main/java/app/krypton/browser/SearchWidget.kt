package app.krypton.browser

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class SearchWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val search = Intent(context, MainActivity::class.java)
            .setAction(ACTION_SEARCH)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val click = PendingIntent.getActivity(context, 0, search, PendingIntent.FLAG_IMMUTABLE)
        val views = RemoteViews(context.packageName, R.layout.widget_search)
        views.setOnClickPendingIntent(R.id.widget, click)
        manager.updateAppWidget(ids, views)
    }

    companion object {
        const val ACTION_SEARCH = "app.krypton.browser.SEARCH"
    }
}
