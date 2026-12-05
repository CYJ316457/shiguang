package com.shiguang.baby.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 应用内直刷六个小组件。原实现经 exported receiver 的自定义 action 广播，
 *  任意应用可显式触发；改为进程内直调后广播通道整体移除。 */
object GrowthWidgetRefresher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun requestRefresh(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val manager = AppWidgetManager.getInstance(appContext)
            listOf(
                GrowthWidgetProvider::class.java to WidgetVariant.FOUR_BY_TWO,
                GrowthWidgetCompactProvider::class.java to WidgetVariant.FOUR_BY_ONE,
                GrowthWidgetSquareProvider::class.java to WidgetVariant.TWO_BY_TWO,
                GrowthWidgetPhotoProvider::class.java to WidgetVariant.TWO_BY_TWO_PHOTO,
                GrowthWidgetDayProvider::class.java to WidgetVariant.FOUR_BY_TWO_DAY,
                GrowthWidgetPolaroidProvider::class.java to WidgetVariant.TWO_BY_TWO_POLAROID
            ).forEach { (cls, variant) ->
                runCatching {
                    val ids = manager.getAppWidgetIds(ComponentName(appContext, cls))
                    if (ids.isNotEmpty()) BaseGrowthWidgetProvider.updateWidgets(appContext, ids, variant)
                }
            }
        }
    }
}
