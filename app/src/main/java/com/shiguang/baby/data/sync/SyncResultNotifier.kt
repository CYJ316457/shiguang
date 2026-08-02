package com.shiguang.baby.data.sync

import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

internal class SyncResultNotifier {
    private val _events = MutableSharedFlow<SyncResultEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<SyncResultEvent> = _events.asSharedFlow()

    fun publish(event: SyncResultEvent) {
        _events.tryEmit(event)
    }
}
