package com.hespek.present

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home-screen widget: the plant, today's count, and the plant's stage. */
class PresenceWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        fun refresh(c: Context) {
            try {
                val manager = AppWidgetManager.getInstance(c)
                val ids = manager.getAppWidgetIds(ComponentName(c, PresenceWidget::class.java))
                if (ids.isNotEmpty()) update(c, manager, ids)
            } catch (_: Exception) {
            }
        }

        private fun update(c: Context, manager: AppWidgetManager, ids: IntArray) {
            val back = Prefs.get(c, Prefs.kBack())
            val stage = Prefs.stage(c)
            val wilting = Prefs.wilting(c)
            val views = RemoteViews(c.packageName, R.layout.widget_plant)
            views.setImageViewBitmap(R.id.widget_plant, PlantRenderer.bitmap(360, stage, back, wilting))
            views.setTextViewText(R.id.widget_count, if (back == 0) "Be here" else "Chose life ×$back")
            views.setTextViewText(R.id.widget_sub, Prefs.STAGES[stage] + if (wilting) " · thirsty" else "")
            val open = PendingIntent.getActivity(
                c, 1, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            manager.updateAppWidget(ids, views)
        }
    }
}
