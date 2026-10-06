package com.shiguang.baby.data.repository

import java.io.File
import java.io.RandomAccessFile

/**
 * 最小 ISOBMFF reader：解析 HEIC 的 meta box（iinf/iloc），
 * 提取各 item 的类型与文件字节区间。纯 Kotlin，无 Android 依赖。
 *
 * 仅实现动态照片所需：定位 meta → iinf（item 类型）→ iloc（item 位置）。
 * construction_method=0（文件直接偏移，主路径）支持；method=1（idat 内偏移）暂不支持。
 */
internal object HeicBoxReader {

    data class ItemInfo(
        val itemId: Long,
        val itemType: String,    // 4 字符，如 "hvc1"、"Exif"、"mime"
        val contentType: String? = null
    )

    data class ItemExtent(
        val offset: Long,
        val length: Long
    )

    data class Meta(
        val items: List<ItemInfo>,
        val itemExtents: Map<Long, List<ItemExtent>>
    )

    private data class Box(
        val type: String,
        val payloadStart: Long,
        val payloadEnd: Long
    )

    fun readMeta(file: File): Meta? = try {
        RandomAccessFile(file, "r").use { r ->
            val metaBox = findTopLevelBox(r, "meta") ?: return null
            // meta 是 FullBox：1 字节 version + 3 字节 flags
            parseMetaChildren(r, metaBox.payloadStart + 4, metaBox.payloadEnd)
        }
    } catch (_: Exception) {
        null
    }

    /** 在顶层 box 中找到指定类型（ftyp 之后）。 */
    private fun findTopLevelBox(r: RandomAccessFile, type: String): Box? {
        val end = r.length()
        var pos = 0L
        while (pos + 8 <= end) {
            r.seek(pos)
            val size = r.readInt().toLong() and 0xFFFFFFFF
            val boxType = readFourCC(r)
            var payloadStart = pos + 8
            val payloadEnd: Long
            when {
                size == 1L -> { // 64 位 size
                    val largeSize = r.readLong()
                    payloadStart = pos + 16
                    payloadEnd = pos + largeSize
                }
                size == 0L -> payloadEnd = end
                else -> payloadEnd = pos + size
            }
            if (boxType == type) return Box(boxType, payloadStart, payloadEnd)
            if (payloadEnd <= pos) break
            pos = payloadEnd
        }
        return null
    }

    private fun parseMetaChildren(r: RandomAccessFile, start: Long, end: Long): Meta {
        val items = mutableListOf<ItemInfo>()
        val extents = mutableMapOf<Long, MutableList<ItemExtent>>()
        var pos = start
        while (pos + 8 <= end) {
            r.seek(pos)
            val size = r.readInt().toLong() and 0xFFFFFFFF
            val type = readFourCC(r)
            val payloadStart: Long
            val payloadEnd: Long
            when {
                size == 1L -> {
                    val largeSize = r.readLong()
                    payloadStart = pos + 16
                    payloadEnd = pos + largeSize
                }
                size == 0L -> {
                    payloadStart = pos + 8
                    payloadEnd = end
                }
                else -> {
                    payloadStart = pos + 8
                    payloadEnd = pos + size
                }
            }
            when (type) {
                "iinf" -> parseIinf(r, payloadStart, payloadEnd, items)
                "iloc" -> parseIloc(r, payloadStart, payloadEnd, extents)
            }
            if (size == 0L) break
            pos = payloadEnd
        }
        return Meta(items, extents)
    }

    private fun parseIinf(
        r: RandomAccessFile, start: Long, end: Long, out: MutableList<ItemInfo>
    ) = try {
        r.seek(start)
        val version = r.readUnsignedByte()
        r.skipBytes(3) // flags
        val count = if (version == 0)
            r.readUnsignedShort() else r.readInt() and 0x7FFFFFFF
        // iinf 头部：version(1)+flags(3)+count（v0=u16 共 6 字节；v1+=u32 共 8 字节）。
        // 之前写死 start+8 对 v0 多跳 2 字节，导致首个 infe 条目解析错乱、找不到 video item。
        var pos = r.filePointer
        repeat(count.coerceAtMost(1024)) {
            if (pos + 8 > end) return@repeat
            r.seek(pos)
            var size = r.readInt().toLong() and 0xFFFFFFFF
            val type = readFourCC(r)
            var payloadStart = pos + 8
            if (size == 1L) {
                val largeSize = r.readLong()
                payloadStart = pos + 16
                size = largeSize
            }
            if (size == 0L) size = end - pos
            if (type == "infe") {
                parseInfe(r, payloadStart, pos + size)?.let(out::add)
            }
            pos += size
        }
        Unit
    } catch (_: Exception) {
        Unit
    }

    private fun parseInfe(r: RandomAccessFile, start: Long, end: Long): ItemInfo? = try {
        r.seek(start)
        val version = r.readUnsignedByte()
        r.skipBytes(3) // flags
        when {
            version >= 2 -> {
                val itemId = r.readUnsignedShort().toLong()
                r.skipBytes(2) // protection_index
                val itemType = readFourCC(r)
                readNullTerminatedString(r) // item_name
                if (itemType.equals("mime", ignoreCase = true)) {
                    val contentType = readNullTerminatedString(r)
                    ItemInfo(itemId, itemType, contentType.ifBlank { null })
                } else {
                    ItemInfo(itemId, itemType, null)
                }
            }
            else -> { // v0/v1
                val itemId = r.readUnsignedShort().toLong()
                r.skipBytes(2) // protection_index
                readNullTerminatedString(r) // item_name
                val contentType = readNullTerminatedString(r)
                ItemInfo(itemId, "mime", contentType.ifBlank { null })
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun parseIloc(
        r: RandomAccessFile, start: Long, end: Long,
        out: MutableMap<Long, MutableList<ItemExtent>>
    ) = try {
        r.seek(start)
        val version = r.readUnsignedByte()
        r.skipBytes(3) // flags
        val b1 = r.readUnsignedByte()
        val offsetSize = (b1 ushr 4) and 0x0F
        val lengthSize = b1 and 0x0F
        val b2 = r.readUnsignedByte()
        val baseOffsetSize = (b2 ushr 4) and 0x0F
        val indexSize = if (version in 1..2) b2 and 0x0F else 0
        val itemCount = when (version) {
            0 -> r.readUnsignedShort().toLong()
            1, 2 -> r.readInt().toLong() and 0xFFFFFFFF
            else -> r.readUnsignedShort().toLong()
        }
        repeat(itemCount.coerceAtMost(4096).toInt()) {
            if (r.filePointer + 4 > end) return@repeat
            val itemId = when (version) {
                0, 1 -> r.readUnsignedShort().toLong()
                2 -> r.readInt().toLong() and 0xFFFFFFFF
                else -> r.readUnsignedShort().toLong()
            }
            if (version in 1..2) {
                r.readUnsignedByte() // construction_method（低 2 位；method=1 暂不支持）
                r.readUnsignedShort() // data_reference_index
            } else {
                r.readUnsignedShort() // data_reference_index
            }
            val baseOffset = when (baseOffsetSize) {
                0 -> 0L
                4 -> r.readInt().toLong() and 0xFFFFFFFF
                8 -> r.readLong()
                else -> readN(r, baseOffsetSize)
            }
            val extentCount = r.readUnsignedShort()
            val extents = mutableListOf<ItemExtent>()
            repeat(extentCount.coerceAtMost(64)) {
                if (version in 1..2 && indexSize > 0) {
                    readN(r, indexSize) // extent_index
                }
                val extOffset = readN(r, offsetSize)
                val extLength = readN(r, lengthSize)
                extents.add(ItemExtent(baseOffset + extOffset, extLength))
            }
            out.getOrPut(itemId) { mutableListOf() }.addAll(extents)
        }
        Unit
    } catch (_: Exception) {
        Unit
    }

    private fun readFourCC(r: RandomAccessFile): String {
        val b = ByteArray(4)
        r.readFully(b)
        return String(b, Charsets.ISO_8859_1)
    }

    private fun readNullTerminatedString(r: RandomAccessFile): String {
        val sb = StringBuilder()
        while (true) {
            val b = r.read()
            if (b == -1 || b == 0) break
            sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun readN(r: RandomAccessFile, bytes: Int): Long {
        var v = 0L
        repeat(maxOf(0, bytes)) { v = (v shl 8) or (r.readUnsignedByte().toLong() and 0xFF) }
        return v
    }
}
