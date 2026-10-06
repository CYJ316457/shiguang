package com.shiguang.baby.data.repository

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeicMotionPhotoParserTest {

    @TempDir
    lateinit var tempDir: Path

    private fun tempFile(content: ByteArray): File {
        val f = tempDir.resolve("test_${System.nanoTime()}.heic").toFile()
        f.writeBytes(content)
        return f
    }

    // ---- ISOBMFF box 构造辅助 ----

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        val out = ByteArray(size)
        out[0] = ((size shr 24) and 0xFF).toByte()
        out[1] = ((size shr 16) and 0xFF).toByte()
        out[2] = ((size shr 8) and 0xFF).toByte()
        out[3] = (size and 0xFF).toByte()
        type.toByteArray(Charsets.ISO_8859_1).copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }

    private fun fullBoxPayload(version: Int, vararg rest: ByteArray): ByteArray {
        val total = 4 + rest.sumOf { it.size }
        val out = ByteArray(total)
        out[0] = version.toByte()
        // flags = 0
        var pos = 4
        rest.forEach { it.copyInto(out, pos); pos += it.size }
        return out
    }

    private fun u16(v: Int) = byteArrayOf(
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte()
    )

    private fun u32(v: Long) = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte()
    )

    private fun fourCC(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    private fun nullStr(s: String) = s.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0)

    /** infe v2：item_id + item_type + item_name(+ content_type if mime) */
    private fun infeV2(itemId: Int, itemType: String, contentType: String? = null): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(u16(itemId))
        baos.write(u16(0))          // protection_index
        baos.write(fourCC(itemType))
        baos.write(nullStr(""))     // item_name
        if (contentType != null) baos.write(nullStr(contentType))
        return box("infe", fullBoxPayload(2, baos.toByteArray()))
    }

    /** iinf v0：entry_count + infe entries */
    private fun iinf(entries: List<ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(u16(entries.size))
        entries.forEach { baos.write(it) }
        return box("iinf", fullBoxPayload(0, baos.toByteArray()))
    }

    private data class IlocEntry(val itemId: Int, val offset: Long, val length: Long)

    /** iloc v0：offset_size=4, length_size=4, base_offset_size=0 */
    private fun iloc(entries: List<IlocEntry>): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(byteArrayOf(0x44.toByte(), 0x00)) // offset_size=4|length_size=4, base_offset_size=0|reserved
        baos.write(u16(entries.size))
        for (e in entries) {
            baos.write(u16(e.itemId))
            baos.write(u16(0))     // data_reference_index
            baos.write(u16(1))     // extent_count
            baos.write(u32(e.offset))
            baos.write(u32(e.length))
        }
        return box("iloc", fullBoxPayload(0, baos.toByteArray()))
    }

    // ---- 测试 ----

    @Test
    fun `HEIC with video item returns offset and length`() {
        val ftyp = box("ftyp", fourCC("mif1") + u32(0) + fourCC("heic"))
        val infe1 = infeV2(1, "hvc1")
        val infe2 = infeV2(2, "mime", "video/mp4")
        val iinfBox = iinf(listOf(infe1, infe2))
        val ilocBox = iloc(listOf(
            IlocEntry(1, 0, 500),
            IlocEntry(2, 500, 1000)
        ))
        val meta = box("meta", fullBoxPayload(0, iinfBox, ilocBox))
        val file = tempFile(ftyp + meta)

        val result = HeicMotionPhotoParser.parse(file)
        assertEquals(MotionVideo(offset = 500, length = 1000), result)
    }

    @Test
    fun `HEIC without video item returns null`() {
        val ftyp = box("ftyp", fourCC("mif1") + u32(0) + fourCC("heic"))
        val infe1 = infeV2(1, "hvc1")
        val iinfBox = iinf(listOf(infe1))
        val ilocBox = iloc(listOf(IlocEntry(1, 0, 500)))
        val meta = box("meta", fullBoxPayload(0, iinfBox, ilocBox))
        val file = tempFile(ftyp + meta)

        assertNull(HeicMotionPhotoParser.parse(file))
    }

    @Test
    fun `empty file returns null`() {
        assertNull(HeicMotionPhotoParser.parse(tempFile(ByteArray(0))))
    }
}
