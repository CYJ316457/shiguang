package com.shiguang.baby.data.sync

import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncResultNotifierTest {

    @Test
    fun `发布完成事件时接收相同的完成事件`() = runBlocking {
        val notifier = SyncResultNotifier()
        val expected = SyncResultEvent.Completed("同步完成")
        val received = async(start = CoroutineStart.UNDISPATCHED) { notifier.events.first() }

        notifier.publish(expected)

        assertEquals(expected, received.await())
    }

    @Test
    fun `发布失败事件时接收相同的失败事件`() = runBlocking {
        val notifier = SyncResultNotifier()
        val expected = SyncResultEvent.Failed("同步失败")
        val received = async(start = CoroutineStart.UNDISPATCHED) { notifier.events.first() }

        notifier.publish(expected)

        assertEquals(expected, received.await())
    }

    @Test
    fun `先发布后订阅时仍接收相同的完成事件`() = runBlocking {
        val notifier = SyncResultNotifier()
        val expected = SyncResultEvent.Completed("同步完成")

        notifier.publish(expected)

        assertEquals(expected, withTimeout(100) { notifier.events.first() })
    }
}
