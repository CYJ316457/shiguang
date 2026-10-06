package com.shiguang.baby.data.repository

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MotionPhotoParserTest {

    @TempDir
    lateinit var tempDir: Path

    private fun tempFile(content: ByteArray, suffix: String = ".jpg"): File {
        val f = tempDir.resolve("test_${System.nanoTime()}$suffix").toFile()
        f.writeBytes(content)
        return f
    }

    // ---------- XMP 路径 ----------

    @Test
    fun `GContainer XMP - Motion offset equals accumulated primary length`() {
        val xmp = """
            <?xpacket begin="..." id="W5M0MpCehiHzreSzNTkqPw"?>
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
            <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            <rdf:Description xmlns:GContainer="http://ns.google.com/photos/1.0/container/"
                xmlns:Item="http://ns.google.com/photos/1.0/container/item/">
            <GContainer:Directory>
            <rdf:Seq>
            <rdf:li Item:Semantic="Primary" Item:Mime="image/jpeg" Item:Length="1000"/>
            <rdf:li Item:Semantic="Motion" Item:Mime="video/mp4" Item:Length="5000"/>
            </rdf:Seq>
            </GContainer:Directory>
            </rdf:Description>
            </rdf:RDF>
            </x:xmpmeta>
            <?xpacket end="w"?>
        """.trimIndent()

        val result = MotionPhotoParser.parseMotionFromXmp(xmp, fileLength = 6000)
        assertEquals(MotionVideo(offset = 1000, length = 5000), result)
    }

    @Test
    fun `MicroVideoOffset - offset from file end`() {
        val xmp = """<rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" GCamera:MicroVideoOffset="3000"/>"""
        val result = MotionPhotoParser.parseMotionFromXmp(xmp, fileLength = 10000)
        assertEquals(MotionVideo(offset = 7000, length = 3000), result)
    }

    @Test
    fun `OPPO GContainer with Container Item child - offset is fileLength minus length`() {
        // 真机 OPPO 动态照片：rdf:parseType="Resource"，属性在 <Container:Item> 子元素上，
        // Primary Length=0，Semantic="MotionPhoto"。offset 必须用 fileLength - length，不能累加。
        val xmp = """
            <?xpacket begin="..." id="W5M0MpCehiHzreSzNTkqPw"?>
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
            <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            <rdf:Description rdf:about=""
                xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                xmlns:Container="http://ns.google.com/photos/1.0/container/"
                xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
              GCamera:MotionPhoto="1"
              GCamera:MotionPhotoVersion="1">
              <Container:Directory>
              <rdf:Seq>
                <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/>
                </rdf:li>
                <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap" Item:Length="228567" Item:Padding="0"/>
                </rdf:li>
                <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="9329547"/>
                </rdf:li>
              </rdf:Seq>
              </Container:Directory>
            </rdf:Description>
            </rdf:RDF>
            </x:xmpmeta>
            <?xpacket end="w"?>
        """.trimIndent()
        // fileLength=15254799 → offset = 15254799 - 9329547 = 5925252
        val result = MotionPhotoParser.parseMotionFromXmp(xmp, fileLength = 15254799)
        assertEquals(MotionVideo(offset = 5925252, length = 9329547), result)
    }

    @Test
    fun `plain XMP without motion returns null`() {
        val xmp = """<rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/" dc:title="hello"/>"""
        assertNull(MotionPhotoParser.parseMotionFromXmp(xmp, fileLength = 100))
    }

    // ---------- JPEG 文件路径 ----------

    @Test
    fun `plain JPEG without motion returns null`() {
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),                          // SOI
            0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10,              // APP0 JFIF
            'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
            0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0xFF.toByte(), 0xD9.toByte()                           // EOI
        )
        assertNull(MotionPhotoParser.parse(tempFile(jpeg), "image/jpeg"))
    }

    @Test
    fun `ftyp box at JPEG tail is found by scan`() {
        // 假 JPEG 头（SOI + 填充），不含 XMP → 走 ftyp 兜底
        val head = ByteArray(120) { 0x00 }
        head[0] = 0xFF.toByte(); head[1] = 0xD8.toByte()
        // 假 MP4 数据（不含 ftyp）
        val mp4Padding = ByteArray(200) { 0x41 }
        // ftyp box: size=32
        val ftypBox = ByteArray(32)
        ftypBox[0] = 0; ftypBox[1] = 0; ftypBox[2] = 0; ftypBox[3] = 32
        ftypBox[4] = 'f'.code.toByte(); ftypBox[5] = 't'.code.toByte()
        ftypBox[6] = 'y'.code.toByte(); ftypBox[7] = 'p'.code.toByte()
        ftypBox[8] = 'i'.code.toByte(); ftypBox[9] = 's'.code.toByte()
        ftypBox[10] = 'o'.code.toByte(); ftypBox[11] = 'm'.code.toByte()

        val file = tempFile(head + mp4Padding + ftypBox)
        val result = MotionPhotoParser.parse(file, "image/jpeg")
        assertNotNull(result)
        // ftyp box 起始 = 120 + 200 = 320
        assertEquals(320, result.offset)
        assertEquals(32, result.length)
    }

    @Test
    fun `non-image mime returns null`() {
        assertNull(MotionPhotoParser.parse(tempFile(byteArrayOf(0)), "video/mp4"))
    }

    // ---------- HEIC ftyp 兜底 ----------

    @Test
    fun `static HEIC with only leading ftyp returns null`() {
        // HEIC 头：一个 ftyp box（size=8），无 meta、无内嵌视频
        val head = ByteArray(64) { 0x00 }
        head[0] = 0; head[1] = 0; head[2] = 0; head[3] = 8
        head[4] = 'f'.code.toByte(); head[5] = 't'.code.toByte()
        head[6] = 'y'.code.toByte(); head[7] = 'p'.code.toByte()
        assertNull(MotionPhotoParser.parse(tempFile(head, ".heic"), "image/heic"))
    }

    @Test
    fun `HEIC with appended MP4 ftyp at tail returns embedded offset`() {
        // HEIC 头 + 图像数据 + 尾部追加的 MP4 ftyp（模拟动态照片）
        val head = ByteArray(64) { 0x00 }
        head[0] = 0; head[1] = 0; head[2] = 0; head[3] = 8
        head[4] = 'f'.code.toByte(); head[5] = 't'.code.toByte()
        head[6] = 'y'.code.toByte(); head[7] = 'p'.code.toByte()
        val imageData = ByteArray(200) { 0x41 } // 不含 "ftyp"
        val mp4Ftyp = ByteArray(32)
        mp4Ftyp[0] = 0; mp4Ftyp[1] = 0; mp4Ftyp[2] = 0; mp4Ftyp[3] = 32
        mp4Ftyp[4] = 'f'.code.toByte(); mp4Ftyp[5] = 't'.code.toByte()
        mp4Ftyp[6] = 'y'.code.toByte(); mp4Ftyp[7] = 'p'.code.toByte()
        mp4Ftyp[8] = 'm'.code.toByte(); mp4Ftyp[9] = 'p'.code.toByte()
        mp4Ftyp[10] = '4'.code.toByte(); mp4Ftyp[11] = '2'.code.toByte() // major brand "mp42"
        val file = tempFile(head + imageData + mp4Ftyp, ".heic")
        val result = MotionPhotoParser.parse(file, "image/heic")
        assertNotNull(result)
        // 内嵌 MP4 ftyp box 起始 = 64 + 200 = 264
        assertEquals(264, result.offset)
    }
}
