package com.shiguang.baby.widget

import android.content.Context

object WidgetRefreshScheduler {
    /** 兼容入口（仓库数据变化回调）。进程内直刷，不再发广播。 */
    fun request(context: Context) = GrowthWidgetRefresher.requestRefresh(context)
}
