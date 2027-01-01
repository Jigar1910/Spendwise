package com.jigss.spendwise

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.jigss.spendwise.ui.theme.PALETTES
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// The home screen widget: today's spending and a + button
class SpendWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refreshNow(app)
            } catch (e: Exception) {
                Log.e("Spendwise", "Could not update the widget", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // Called after every saved change
        fun refresh(context: Context) {
            val app = context.applicationContext
            scope.launch {
                try {
                    refreshNow(app)
                } catch (e: Exception) {
                    Log.e("Spendwise", "Could not update the widget", e)
                }
            }
        }

        suspend fun refreshNow(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, SpendWidget::class.java))
            if (ids.isEmpty()) return

            val n = todayNumbers(context)
            val left = n.left
            val views = RemoteViews(context.packageName, R.layout.spend_widget)
            // With a privacy PIN, the widget shows no amounts
            views.setTextViewText(
                R.id.widget_amount,
                if (n.hideAmounts) "₹ ••••" else rupeesRaw(n.spent)
            )
            views.setTextViewText(
                R.id.widget_left,
                when {
                    n.hideAmounts || left == null ->
                        if (n.count == 1) "1 payment" else "${n.count} payments"
                    left >= 1 -> "${rupeesRaw(left)} left today"
                    else -> "Today's limit is used up"
                }
            )
            // The same colour as the app. Older phones keep the green card.
            if (Build.VERSION.SDK_INT >= 31) {
                val key = savedPalette(context)
                val palette = PALETTES.firstOrNull { it.key == key } ?: PALETTES.first()
                val colour = palette.lightStart.toArgb()
                views.setColorStateList(
                    R.id.widget_root, "setBackgroundTintList", ColorStateList.valueOf(colour)
                )
                views.setTextColor(R.id.widget_add, colour)
            }
            views.setOnClickPendingIntent(R.id.widget_root, open(context, false))
            views.setOnClickPendingIntent(R.id.widget_add, open(context, true))
            manager.updateAppWidget(ids, views)
        }

        private fun open(context: Context, add: Boolean): PendingIntent =
            PendingIntent.getActivity(
                context, if (add) 4 else 3,
                Intent(context, MainActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    .putExtra(OpenRequest.EXTRA_ADD, add),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}