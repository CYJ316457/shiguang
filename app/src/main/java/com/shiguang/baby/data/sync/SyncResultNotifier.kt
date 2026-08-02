package com.shiguang.baby.data.sync

import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

internal class SyncResultNotifier {
    private val eventsChannel = Channel<SyncResultEvent>(Channel.BUFFERED)
    val events: Flow<SyncResultEvent> = eventsChannel.receiveAsFlow()

    fun publish(event: SyncResultEvent) {
        eventsChannel.trySend(event)
    }
}
