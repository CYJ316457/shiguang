package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AvatarMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class P2pProtocolTest {

    @Test
    fun `Hello 往返`() {
        val msg = P2pMessage.Hello(
            protocolVersion = P2P_PROTOCOL_VERSION,
            deviceName = "拾光·Pixel 9",
            deviceId = "abc"
        )
        assertEquals(msg, P2pProtocol.decode(P2pProtocol.encode(msg)))
        assertFalse(P2pProtocol.encode(msg).contains("pairCode"))
    }

    @Test
    fun `PairCodeRequired与PairCodeProof往返`() {
        val required = P2pMessage.PairCodeRequired(
            protocolVersion = P2P_PROTOCOL_VERSION,
            deviceName = "拾光·Pixel 9",
            deviceId = "abc"
        )
        assertEquals(required, P2pProtocol.decode(P2pProtocol.encode(required)))
        val proof = P2pMessage.PairCodeProof("123456")
        assertEquals(proof, P2pProtocol.decode(P2pProtocol.encode(proof)))
    }

    @Test
    fun `HelloAck信任标记往返与缺省值`() {
        val msg = P2pMessage.HelloAck(
            protocolVersion = P2P_PROTOCOL_VERSION, deviceName = "n", deviceId = "d",
            babyJson = null, mediaIndexJson = "{}", deleteLogJson = "{}",
            dirtyUuids = emptyList(), avatarMetaJson = null, freeBytes = 0L,
            trustGranted = true
        )
        assertTrue((P2pProtocol.decode(P2pProtocol.encode(msg)) as P2pMessage.HelloAck).trustGranted)
        val legacy = P2pProtocol.decode(
            """{"t":"HelloAck","protocolVersion":2,"mediaIndexJson":"{}","deleteLogJson":"{}"}"""
        ) as P2pMessage.HelloAck
        assertFalse(legacy.trustGranted)
    }

    @Test
    fun `HelloAck 往返含删除日志与脏列表`() {
        val msg = P2pMessage.HelloAck(
            protocolVersion = P2P_PROTOCOL_VERSION,
            deviceName = "n", deviceId = "d",
            babyJson = """{"uuid":"b1"}""",
            mediaIndexJson = """{"formatVersion":1,"items":[]}""",
            deleteLogJson = """{"u1":100,"u2":200}""",
            dirtyUuids = listOf("u2"),
            avatarMetaJson = """{"contentHash":"h","extension":".jpg","updatedAt":9,"fileName":"SYNC_baby-avatar.jpg"}""",
            freeBytes = 123L
        )
        assertEquals(msg, P2pProtocol.decode(P2pProtocol.encode(msg)))
    }

    @Test
    fun `HelloAck 空可选字段往返`() {
        val msg = P2pMessage.HelloAck(
            protocolVersion = P2P_PROTOCOL_VERSION, deviceName = "n", deviceId = "d",
            babyJson = null, mediaIndexJson = "{}", deleteLogJson = "{}",
            dirtyUuids = emptyList(), avatarMetaJson = null, freeBytes = 0L
        )
        assertEquals(msg, P2pProtocol.decode(P2pProtocol.encode(msg)))
    }

    @Test
    fun `FileRequest与FileMeta往返`() {
        val req = P2pMessage.FileRequest(uuids = listOf("a", "baby-avatar"))
        assertEquals(req, P2pProtocol.decode(P2pProtocol.encode(req)))
        val meta = P2pMessage.FileMeta("a", "a.jpg", "image/jpeg", 10L, "hash1")
        assertEquals(meta, P2pProtocol.decode(P2pProtocol.encode(meta)))
    }

    @Test
    fun `FileMeta空哈希往返`() {
        val meta = P2pMessage.FileMeta("a", "a.jpg", "image/jpeg", 10L, null)
        assertEquals(meta, P2pProtocol.decode(P2pProtocol.encode(meta)))
    }

    @Test
    fun `ConflictChoice与Done往返`() {
        val c = P2pMessage.ConflictChoice("uuid1", "MEDIA_CONTENT", P2pProtocol.KEEP_PEER)
        assertEquals(c, P2pProtocol.decode(P2pProtocol.encode(c)))
        val d = P2pMessage.Done(uploaded = 1, downloaded = 2, deleted = 3, conflictCount = 4)
        assertEquals(d, P2pProtocol.decode(P2pProtocol.encode(d)))
    }

    @Test
    fun `Cancel与Err往返`() {
        val c = P2pMessage.Cancel(reason = "用户取消")
        assertEquals(c, P2pProtocol.decode(P2pProtocol.encode(c)))
        val e = P2pMessage.Err(code = 2, message = "配对码错误")
        assertEquals(e, P2pProtocol.decode(P2pProtocol.encode(e)))
    }

    @Test
    fun `FileEnd往返`() {
        val f = P2pMessage.FileEnd("uuid1", "hashX")
        assertEquals(f, P2pProtocol.decode(P2pProtocol.encode(f)))
    }

    @Test
    fun `FilePush与BabyUpdate往返`() {
        val p = P2pMessage.FilePush("""{"uuid":"a","file":"a.jpg"}""")
        assertEquals(p, P2pProtocol.decode(P2pProtocol.encode(p)))
        val b = P2pMessage.BabyUpdate("""{"uuid":"b1","name":"小宝"}""")
        assertEquals(b, P2pProtocol.decode(P2pProtocol.encode(b)))
    }

    @Test
    fun `未知消息类型抛协议异常`() {
        assertFailsWith<P2pProtocolException> { P2pProtocol.decode("""{"t":"Nope"}""") }
    }

    @Test
    fun `AvatarMeta编解码往返`() {
        val m = AvatarMeta("h1", ".jpg", 99L, "SYNC_baby-avatar.jpg")
        assertEquals(m, P2pProtocol.decodeAvatarMeta(P2pProtocol.encodeAvatarMeta(m)))
    }

    @Test
    fun `AvatarMeta空值处理`() {
        assertEquals(null, P2pProtocol.encodeAvatarMeta(null))
        assertEquals(null, P2pProtocol.decodeAvatarMeta(null))
        assertEquals(null, P2pProtocol.decodeAvatarMeta("垃圾{"))
    }

    @Test
    fun `畸形JSON抛协议异常`() {
        assertFailsWith<P2pProtocolException> { P2pProtocol.decode("垃圾{") }
    }

    @Test
    fun `freeBytes大数值精确往返`() {
        val msg = P2pMessage.HelloAck(
            protocolVersion = P2P_PROTOCOL_VERSION, deviceName = "n", deviceId = "d",
            babyJson = null, mediaIndexJson = "{}", deleteLogJson = "{}",
            dirtyUuids = emptyList(), avatarMetaJson = null, freeBytes = 9_007_199_254_740_993L
        )
        assertEquals(msg, P2pProtocol.decode(P2pProtocol.encode(msg)))
    }

    @Test
    fun `AvatarMeta空哈希往返`() {
        val m = AvatarMeta(null, ".png", 1L, "a.png")
        assertEquals(m, P2pProtocol.decodeAvatarMeta(P2pProtocol.encodeAvatarMeta(m)))
    }
}
