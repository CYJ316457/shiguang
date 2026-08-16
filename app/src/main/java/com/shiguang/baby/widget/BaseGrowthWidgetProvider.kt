package com.shiguang.baby.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.shiguang.baby.ShiGuangApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

abstract class BaseGrowthWidgetProvider : AppWidgetProvider() {

    protected abstract val variant: WidgetVariant

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        refresh(context, appWidgetIds)
    }

    override fun onEnabled(context: Context) {
        refreshAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetRefreshScheduler.ACTION_REFRESH) {
            refreshAll(context)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        refresh(context, intArrayOf(appWidgetId))
    }

    private fun refreshAll(context: Context) {
        val component = ComponentName(context, javaClass)
        refresh(context, AppWidgetManager.getInstance(context).getAppWidgetIds(component))
    }

    private fun refresh(context: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as ShiGuangApp
                val snapshot = WidgetSnapshotBuilder(
                    loadBabyInfo = app.babyRepository::getBabyInfoOnce,
                    loadLatestMedia = app.mediaRepository::getLatestMediaItemOnce
                ).build()
                val views = WidgetRemoteViewsRenderer(context.applicationContext)
                    .render(snapshot, variant)
                AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
            } catch (error: Exception) {
                Log.e(TAG, "更新${variant.name}成长卡小组件失败", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "GrowthWidget"
    }
}
