package com.shiguang.baby.widget

import android.content.Context
import android.content.Intent

object WidgetRefreshScheduler {
    const val ACTION_REFRESH = "com.shiguang.baby.action.REFRESH_GROWTH_WIDGET"

    fun request(context: Context) {
        listOf(
            GrowthWidgetProvider::class.java,
            GrowthWidgetCompactProvider::class.java,
            GrowthWidgetSquareProvider::class.java
        ).forEach { provider ->
            context.sendBroadcast(
                Intent(context, provider).setAction(ACTION_REFRESH)
            )
        }
    }
}
