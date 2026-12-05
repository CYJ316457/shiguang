package com.shiguang.baby.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.domain.model.MediaItem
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
                updateWidgets(context, ids, variant)
            } catch (error: Exception) {
                Log.e(TAG, "更新${variant.name}成长卡小组件失败", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "GrowthWidget"

        /** 快照重建 + RemoteViews 渲染 + 提交系统。onUpdate 与应用内直刷共用。 */
        internal suspend fun updateWidgets(context: Context, ids: IntArray, variant: WidgetVariant) {
            val app = context.applicationContext as ShiGuangApp
            val loadLatestMedia = if (variant.visualMediaOnly) {
                app.mediaRepository::getLatestVisualMediaItemOnce
            } else {
                app.mediaRepository::getLatestMediaItemOnce
            }
            val loadRecentMedia: suspend (Int) -> List<MediaItem> =
                if (variant == WidgetVariant.TWO_BY_TWO_POLAROID) {
                    { limit -> app.mediaRepository.getRecentVisualMediaOnce(limit) }
                } else {
                    { _ -> emptyList() }
                }
            val snapshot = WidgetSnapshotBuilder(
                loadBabyInfo = app.babyRepository::getBabyInfoOnce,
                loadLatestMedia = loadLatestMedia,
                loadRecentMedia = loadRecentMedia
            ).build()
            val views = WidgetRemoteViewsRenderer(context.applicationContext).render(snapshot, variant)
            AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
        }
    }
}
