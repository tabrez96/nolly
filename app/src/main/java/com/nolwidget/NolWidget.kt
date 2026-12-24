package com.nolwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService

class NolWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        ids.forEach { draw(c, m, it) }
    }

    companion object {
        fun redraw(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            m.getAppWidgetIds(ComponentName(c, NolWidget::class.java)).forEach { draw(c, m, it) }
        }

        fun draw(c: Context, m: AppWidgetManager, id: Int) {
            val nothing = isNothingOs(Build.MANUFACTURER, Build.BRAND)
            val v = RemoteViews(c.packageName, if (nothing) R.layout.widget_nothing else R.layout.widget_material)
            if (nothing) v.setImageViewBitmap(R.id.title, dotMatrix(c, "nol", 2.4f))
            // The data URI makes the adapter distinct per widget and style; extras alone are ignored.
            v.setRemoteAdapter(R.id.list, Intent(c, CardListService::class.java)
                .setData(Uri.parse("nol://widget/$id/$nothing")).putExtra("nothing", nothing))
            v.setEmptyView(R.id.list, R.id.empty)
            val open = Intent(c, MainActivity::class.java)
            val check = Intent(c, CheckActivity::class.java)
            val immutable = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            v.setOnClickPendingIntent(R.id.empty, PendingIntent.getActivity(c, 0, open, immutable))
            v.setOnClickPendingIntent(R.id.title, PendingIntent.getActivity(c, 0, open, immutable))
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            v.setPendingIntentTemplate(R.id.list,
                PendingIntent.getActivity(c, 1, check, PendingIntent.FLAG_UPDATE_CURRENT or mutable))
            v.setOnClickPendingIntent(R.id.refresh, PendingIntent.getActivity(c, 2, check, immutable))
            m.updateAppWidget(id, v)
            m.notifyAppWidgetViewDataChanged(id, R.id.list)
        }
    }
}

class CardListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(applicationContext, intent.getBooleanExtra("nothing", false))

    private class Factory(val c: Context, val nothing: Boolean) : RemoteViewsFactory {
        private var cards = emptyList<Card>()
        override fun onCreate() {}
        override fun onDestroy() {}
        override fun onDataSetChanged() { cards = CardStore(c).cards() }
        override fun getCount() = cards.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(p: Int) = cards.getOrNull(p)?.id?.hashCode()?.toLong() ?: p.toLong()
        override fun hasStableIds() = true

        override fun getViewAt(p: Int): RemoteViews {
            val v = RemoteViews(c.packageName, if (nothing) R.layout.row_nothing else R.layout.row_material)
            val card = cards.getOrNull(p) ?: return v
            val amount = formatFils(card.balanceFils)
            v.setTextViewText(R.id.name, card.name)
            v.setTextViewText(R.id.status, statusText(c, card))
            // Two views rather than recolouring one: recycled rows would keep the old colour.
            val (shown, hidden) = if (card.isLow) R.id.value_low to R.id.value else R.id.value to R.id.value_low
            v.setViewVisibility(shown, View.VISIBLE)
            v.setViewVisibility(hidden, View.GONE)
            if (nothing) v.setImageViewBitmap(shown, dotMatrix(c, amount, 3f)) else v.setTextViewText(shown, amount)
            v.setContentDescription(shown, if (card.balanceFils == null) c.getString(R.string.no_balance)
                else c.getString(if (card.isLow) R.string.balance_low_desc else R.string.balance_desc, amount))
            v.setOnClickFillInIntent(R.id.row, Intent().putExtra(CheckActivity.CARD_ID, card.id))
            return v
        }
    }
}

/** Always includes the date: the widget is not redrawn at midnight, so a bare time could mislead. */
fun statusText(c: Context, card: Card): String {
    val at = card.updatedAt ?: return c.getString(R.string.not_checked)
    val time = DateUtils.formatDateTime(c, at,
        DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_ALL)
    return if (card.isLow) c.getString(R.string.low, time) else time
}
