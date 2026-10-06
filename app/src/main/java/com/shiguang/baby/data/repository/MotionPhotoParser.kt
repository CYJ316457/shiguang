package com.shiguang.baby.data.repository

import java.io.File
import java.io.RandomAccessFile

/** 内嵌短视频在主文件中的字节区间；length=null 表示读到文件尾。 */
data class MotionVideo(
    val offset: Long,
    val length: Long?
)

/**
 * 动态照片解析入口：按 MIME 分派到 JPEG 或 HEIC 路径。
 * 纯 Kotlin（java.io），无 Android 依赖，便于 JVM 单测。
 *
 * JPEG：优先解析 XMP（GContainer / MicroVideoOffset），失败则尾部 ftyp 扫描兜底。
 * HEIC：解析 ISOBMFF 的 meta box，从 iinf 找 video item、iloc 取字节区间。
 */
object MotionPhotoParser {

    private const val XMP_NS = "http://ns.adobe.com/xap/1.0/"
    private const val FTYP = "ftyp"
    private const val TAIL_SCAN_WINDOW = 32L * 1024 * 1024

    fun parse(file: File, mime: String): MotionVideo? {
        val normalized = mime.substringBefore(';').trim().lowercase()
        return when {
            normalized == "image/jpeg" || normalized == "image/jpg" -> parseJpeg(file)
            normalized == "image/heic" || normalized == "image/heif" ->
                // HEIC 自身以 ftyp 开头，meta 解析失败时再用尾部 ftyp 扫描兜底；
                // 排除 offset=0（HEIC 自己的头 ftyp），避免把整张静态 HEIC 误判成 MP4。
                HeicMotionPhotoParser.parse(file) ?: scanFtypTail(file)?.takeIf { it.offset > 0 }
            else -> null
        }
    }

    // ---------- JPEG ----------

    private fun parseJpeg(file: File): MotionVideo? {
        val xmp = readXmpFromJpeg(file)
        xmp?.let { parseMotionFromXmp(it, file.length()) }?.let { return it }
        return scanFtypTail(file)
    }

    /** 在 JPEG 头部 APP1 段定位 XMP packet（"http://ns.adobe.com/xap/1.0/" + NUL + packet）。 */
    private fun readXmpFromJpeg(file: File): String? {
        return try {
            val limit = minOf(file.length(), 1L * 1024 * 1024).toInt().coerceAtLeast(1)
            val head = ByteArray(limit)
            val n = java.io.FileInputStream(file).use { it.read(head) }
            val s = String(head, 0, n, Charsets.ISO_8859_1)
            val nsIdx = s.indexOf(XMP_NS)
            if (nsIdx < 0) return null
            // 跳过命名空间串 + 1 字节 NUL
            var p = nsIdx + XMP_NS.length + 1
            if (p > s.length) return null
            val endMarker = "<?xpacket end"
            val endIdx = s.indexOf(endMarker, p)
            val end = if (endIdx >= 0) endIdx + endMarker.length else s.length
            s.substring(p, end)
        } catch (_: Exception) {
            null
        }
    }

    /** XMP → 内嵌视频区间：GContainer 或 MicroVideoOffset。 */
    internal fun parseMotionFromXmp(xmp: String, fileLength: Long): MotionVideo? {
        parseGContainer(xmp, fileLength)?.let { return it }
        val microOffset = extractAttr(xmp, "MicroVideoOffset")?.toLongOrNull()
        if (microOffset != null && microOffset in 1 until fileLength) {
            return MotionVideo(offset = fileLength - microOffset, length = microOffset)
        }
        return null
    }

    /**
     * GContainer:Directory：找 Motion item，视频总在文件尾部，故 offset = fileLength - length。
     *
     * 真机常见两种写法：
     * - 旧格式：属性直接挂在 <rdf:li Item:Semantic="..."> 上；
     * - 新格式（OPPO / 现代 Google）：rdf:parseType="Resource"，属性在子元素
     *   <Container:Item Item:Mime="..." Item:Semantic="..." Item:Length="..."/> 上。
     *
     * 用 fileLength - length 而非累加偏移，避免 OPPO Primary Length=0 时算错。
     * 语义匹配 Motion / MotionPhoto，或 mime 以 video/ 开头。
     */
    private fun parseGContainer(xmp: String, fileLength: Long): MotionVideo? {
        val itemRegex = Regex("<Container:Item\\b[^>]*>", RegexOption.IGNORE_CASE)
        var items = itemRegex.findAll(xmp).map { it.value }.toList()
        if (items.isEmpty()) {
            items = Regex("<rdf:li\\b[^>]*>", RegexOption.IGNORE_CASE)
                .findAll(xmp).map { it.value }.toList()
        }
        if (items.isEmpty()) return null
        for (item in items) {
            val semantic = extractAttr(item, "Semantic")
            val length = extractAttr(item, "Length")?.toLongOrNull() ?: 0L
            val mime = extractAttr(item, "Mime").orEmpty()
            val isMotion = semantic.equals("Motion", ignoreCase = true) ||
                semantic.equals("MotionPhoto", ignoreCase = true) ||
                mime.startsWith("video/", ignoreCase = true)
            if (isMotion && length in 1 until fileLength) {
                return MotionVideo(offset = fileLength - length, length = length)
            }
        }
        return null
    }

    /** 提取属性值，容忍任意命名空间前缀（Item:Semantic / Semantic 都匹配）。 */
    private fun extractAttr(xml: String, attr: String): String? {
        val regex = Regex("(\\w+:)?$attr=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.get(2)
    }

    /** 从文件尾部窗口找最后一个 ISO BMFF "ftyp" box，定位内嵌 MP4 起始。
     *  窗口取 32MB 以覆盖大动态照片（视频 ftyp 可能距文件尾较远）；
     *  校验 ftyp 后的 major brand 为可打印 ASCII，过滤图像数据中巧合的 "ftyp" 串；
     *  length 取到文件尾（视频在尾部，可能含 trailer，ExoPlayer 按 moov/mdat 解析会忽略）。 */
    private fun scanFtypTail(file: File): MotionVideo? {
        return try {
            val len = file.length()
            if (len < 16) return null
            val window = minOf(len, TAIL_SCAN_WINDOW)
            val raf = RandomAccessFile(file, "r")
            raf.use { r ->
                val start = len - window
                r.seek(start)
                val buf = ByteArray(window.toInt())
                r.readFully(buf)
                val s = String(buf, Charsets.ISO_8859_1)
                var idx = s.indexOf(FTYP)
                var lastIdx = -1
                while (idx >= 0) {
                    // ftyp 后 4 字节是 major brand，要求可打印 ASCII 以过滤巧合串
                    if (idx + 8 <= s.length) {
                        val brand = s.substring(idx + 4, idx + 8)
                        if (brand.all { it in ' '..'~' }) lastIdx = idx
                    }
                    idx = s.indexOf(FTYP, idx + 4)
                }
                if (lastIdx < 4) return null // ftyp 前需有 4 字节 size
                val offset = start + lastIdx - 4
                if (offset <= 0) return null // 排除 HEIC 自身的头 ftyp
                MotionVideo(offset = offset, length = len - offset)
            }
        } catch (_: Exception) {
            null
        }
    }
}
