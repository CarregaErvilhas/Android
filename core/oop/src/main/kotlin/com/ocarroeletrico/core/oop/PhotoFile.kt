package com.ocarroeletrico.core.oop

import com.ocarroeletrico.core.common.Point
import java.io.ByteArrayOutputStream

/** [gpsLeftOut]: the photo has a position, and Android did not hand it over. [orientation]: EXIF orientation (1..8). */
data class PhotoMeta(
    val lat: Double? = null,
    val lon: Double? = null,
    val takenAt: String? = null,
    val gpsLeftOut: Boolean = false,
    val orientation: Int = 1,
) {
    val at: Point? get() = if (lat != null && lon != null) Point(lat, lon) else null
}

/**
 * What is inside a photo's file: the few things a send needs, and the certainty that nothing else
 * leaves the phone. The same rules as olh'o'posto's `jpeg.js` and `heif.js`, whose server refuses
 * a file with anything else in it.
 */
object PhotoFile {
    private const val SOS = 0xda
    private const val EOI = 0xd9
    private val TYPE_SIZE = intArrayOf(0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8)

    private class Piece(val marker: Int, val start: Int, val end: Int)

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xff
    private fun ByteArray.u16(at: Int) = (u8(at) shl 8) or u8(at + 1)
    private fun ByteArray.u32(at: Int) = (u16(at).toLong() shl 16) or u16(at + 2).toLong()
    private fun ByteArray.says(at: Int, text: String) = at + text.length <= size && text.indices.all { u8(at + it) == text[it].code }

    /**
     * A whole JPEG in pieces, up to its first end: each segment, and after each start of scan the
     * image data, as a piece with marker -1. Null when it is not a well-formed JPEG.
     */
    private fun pieces(b: ByteArray): Pair<List<Piece>, Int>? {
        if (b.size < 4 || b.u16(0) != 0xffd8) return null
        val out = mutableListOf<Piece>()
        var i = 2
        while (i + 1 < b.size) {
            if (b.u8(i) != 0xff) return null
            val m = b.u8(i + 1)
            if (m == 0xff) { i++; continue }
            if (m == EOI) return (out + Piece(m, i, i + 2)) to i + 2
            if (m == 0 || m == 1 || m == 0xd8 || m in 0xd0..0xd7 || i + 4 > b.size) return null
            val end = i + 2 + b.u16(i + 2)
            if (end < i + 4 || end > b.size) return null
            out += Piece(m, i, end)
            i = end
            if (m == SOS) {
                var j = i
                while (true) {
                    while (j < b.size && b.u8(j) != 0xff) j++
                    if (j + 1 >= b.size) return null
                    // JPEG permits 0xff fill bytes before any marker (including restart markers).
                    var k = j + 1
                    while (k < b.size && b.u8(k) == 0xff) k++
                    if (k >= b.size) return null
                    val n = b.u8(k)
                    if (n != 0 && n !in 0xd0..0xd7) break
                    j = k + 1
                }
                out += Piece(-1, i, j)
                i = j
            }
        }
        return null
    }

    private fun isJfif(b: ByteArray, p: Piece) = p.marker == 0xe0 && p.end - p.start >= 9 && b.says(p.start + 4, "JFIF\u0000")

    /** A JFIF APP0 without an embedded thumbnail: 18 bytes, length 16, both thumbnail dimensions zero. */
    private fun jfifClean(b: ByteArray, p: Piece): Boolean =
        p.end - p.start == 18 && b.u8(p.start + 16) == 0 && b.u8(p.start + 17) == 0

    /** The JFIF APP0 with its thumbnail removed (the thumbnail is a copy of the photo, it must not stay). */
    private fun cleanJfif(b: ByteArray, p: Piece): ByteArray {
        val out = ByteArray(18)
        System.arraycopy(b, p.start, out, 0, 18)
        out[2] = 0
        out[3] = 16
        out[16] = 0
        out[17] = 0
        return out
    }

    /** What is needed to show the image the same way: a thumbnail-free JFIF, the colour profile, Adobe's transform. */
    private fun keeps(b: ByteArray, p: Piece) = when (p.marker) {
        0xfe, in 0xf0..0xfd -> false
        0xe0 -> isJfif(b, p) && jfifClean(b, p)
        0xe2 -> b.says(p.start + 4, "ICC_PROFILE\u0000")
        0xee -> b.says(p.start + 4, "Adobe\u0000")
        in 0xe0..0xef -> false
        else -> true
    }

    /**
     * The JPEG without metadata and without anything after its end, such as the second image of an
     * Ultra HDR photo or a JFIF thumbnail, which would show what was blurred in the first. Null
     * when it isn't one.
     */
    fun strip(b: ByteArray): ByteArray? {
        val (all, _) = pieces(b) ?: return null
        return ByteArrayOutputStream(b.size).apply {
            write(b, 0, 2)
            for (p in all) {
                when {
                    isJfif(b, p) && !jfifClean(b, p) -> {
                        if (p.end - p.start < 18) return null
                        write(cleanJfif(b, p))
                    }
                    keeps(b, p) -> write(b, p.start, p.end - p.start)
                }
            }
        }.toByteArray()
    }

    /** No metadata anywhere, no thumbnail and nothing after the end. What the server checks too. */
    fun isClean(b: ByteArray): Boolean {
        val (all, end) = pieces(b) ?: return false
        return end == b.size && all.all { keeps(b, it) }
    }

    /** The position and date of a JPEG or HEIC, or nothing: never throws on a bad file. */
    fun read(b: ByteArray): PhotoMeta = try {
        (if (isHeic(b)) heicExif(b) else jpegExif(b))?.let(::readTiff) ?: PhotoMeta()
    } catch (_: IndexOutOfBoundsException) {
        PhotoMeta()
    }

    private fun jpegExif(b: ByteArray): ByteArray? {
        if (b.size < 4 || b.u16(0) != 0xffd8) return null
        var i = 2
        while (i + 4 <= b.size && b.u8(i) == 0xff) {
            val m = b.u8(i + 1)
            if (m == 0xff) { i++; continue }
            if (m == SOS || m == EOI) return null
            val end = i + 2 + b.u16(i + 2)
            if (end < i + 4 || end > b.size) return null
            if (m == 0xe1 && end >= i + 10 && b.says(i + 4, "Exif\u0000\u0000")) return b.copyOfRange(i + 10, end)
            i = end
        }
        return null
    }

    private class Part(val type: String, val start: Int, val end: Int)

    private fun ByteArray.type(at: Int) = String(this, at, 4, Charsets.ISO_8859_1)

    private fun parts(b: ByteArray, from: Int, to: Int): List<Part> = buildList {
        var at = from
        while (at + 8 <= to) {
            var size = b.u32(at)
            var header = 8
            if (size == 1L) {
                if (at + 16 > to) break
                size = (b.u32(at + 8) shl 32) or b.u32(at + 12)
                header = 16
            } else if (size == 0L) size = (to - at).toLong()
            if (size < header || size > to - at) break
            add(Part(b.type(at + 4), at + header, at + size.toInt()))
            at += size.toInt()
        }
    }

    private val HEIC = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1")

    private fun isHeic(b: ByteArray): Boolean {
        if (b.size < 12 || b.type(4) != "ftyp") return false
        val end = minOf(b.u32(0), b.size.toLong()).toInt()
        // At 12 is the minor version, not a brand.
        return (8..end - 4 step 4).any { it != 12 && b.type(it) in HEIC }
    }

    private fun heicExif(b: ByteArray): ByteArray? {
        val meta = parts(b, 0, b.size).find { it.type == "meta" } ?: return null
        val inner = parts(b, meta.start + 4, meta.end)
        val names = inner.find { it.type == "iinf" } ?: return null
        val places = inner.find { it.type == "iloc" } ?: return null
        val idat = inner.find { it.type == "idat" }
        val id = parts(b, names.start + if (b.u8(names.start) == 0) 6 else 8, names.end).firstNotNullOfOrNull { e ->
            val v = b.u8(e.start)
            if (e.type != "infe" || v < 2) return@firstNotNullOfOrNull null
            val wide = if (v == 2) 2 else 4
            if (b.type(e.start + 4 + wide + 2) != "Exif") null
            else if (v == 2) b.u16(e.start + 4).toLong() else b.u32(e.start + 4)
        } ?: return null
        val item = readItem(b, places, id, idat) ?: return null
        if (item.size < 10) return null
        // It starts with how far the TIFF header is, usually after "Exif\0\0".
        val tiff = 4L + item.u32(0)
        return if (tiff < item.size) item.copyOfRange(tiff.toInt(), item.size) else null
    }

    private fun readItem(b: ByteArray, iloc: Part, wanted: Long, idat: Part?): ByteArray? {
        val v = b.u8(iloc.start)
        var at = iloc.start + 4
        val offsetSize = b.u8(at) shr 4
        val lengthSize = b.u8(at) and 15
        val baseSize = b.u8(at + 1) shr 4
        val indexSize = if (v == 1 || v == 2) b.u8(at + 1) and 15 else 0
        at += 2
        fun read(n: Int): Long {
            var x = 0L
            repeat(n) { x = (x shl 8) or b.u8(at++).toLong() }
            return x
        }
        val count = read(if (v < 2) 2 else 4)
        var i = 0L
        while (i++ < count && at < iloc.end) {
            val id = read(if (v < 2) 2 else 4)
            val method = if (v == 1 || v == 2) (read(2) and 15).toInt() else 0
            read(2)
            val base = read(baseSize)
            val extCount = read(2).toInt()
            val extents = ArrayList<Pair<Long, Long>>(extCount)
            repeat(extCount) {
                read(indexSize)
                val offset = read(offsetSize)
                val length = read(lengthSize)
                extents += offset to length
            }
            if (id == wanted) {
                val origin = when (method) {
                    0 -> 0L
                    1 -> idat?.start?.toLong() ?: return null
                    else -> return null
                }
                val limit = when (method) {
                    0 -> b.size.toLong()
                    1 -> idat!!.end.toLong()
                    else -> return null
                }
                val out = ByteArrayOutputStream()
                var total = 0L
                for ((offset, length) in extents) {
                    val start = origin + base + offset
                    if (start < origin || start > limit || length < 0 || length > limit - start) return null
                    total += length
                    if (total > 1_048_576L) return null
                    out.write(b, start.toInt(), length.toInt())
                }
                return out.toByteArray()
            }
        }
        return null
    }

    private class Entry(val type: Int, val count: Int, val at: Int)

    private fun readTiff(t: ByteArray): PhotoMeta {
        val little = when (t.u16(0)) { 0x4949 -> true; 0x4d4d -> false; else -> return PhotoMeta() }
        fun u16(at: Int) = if (little) t.u8(at) or (t.u8(at + 1) shl 8) else t.u16(at)
        fun u32(at: Int) = if (little) u16(at).toLong() or (u16(at + 2).toLong() shl 16) else t.u32(at)
        if (u16(2) != 42) return PhotoMeta()

        fun entries(from: Long): Map<Int, Entry> {
            if (from < 8 || from + 2 > t.size) return emptyMap()
            val off = from.toInt()
            val n = u16(off)
            if (n > 512 || off + 2 + n * 12 > t.size) return emptyMap()
            return (0 until n).mapNotNull { k ->
                val e = off + 2 + k * 12
                val size = TYPE_SIZE.getOrElse(u16(e + 2)) { 0 }
                val count = u32(e + 4)
                if (size == 0 || count > 4096) return@mapNotNull null
                val at = if (size * count <= 4) e + 8L else u32(e + 8)
                if (at + size * count > t.size) null else u16(e) to Entry(u16(e + 2), count.toInt(), at.toInt())
            }.toMap()
        }
        fun ascii(e: Entry?) = if (e == null || e.type != 2) null
        else String(t, e.at, e.count, Charsets.ISO_8859_1).substringBefore('\u0000')
        fun pointer(e: Entry?) = if (e != null && e.type == 4 && e.count == 1) u32(e.at) else 0

        val top = entries(u32(4))
        val orientation = top[0x0112]?.takeIf { it.type == 3 && it.count == 1 }?.let { u16(it.at) }?.takeIf { it in 1..8 } ?: 1
        val exif = entries(pointer(top[0x8769]))
        val taken = Regex("""(\d{4}):(\d\d):(\d\d) (\d\d:\d\d:\d\d)""").matchEntire(ascii(exif[0x9003]).orEmpty())
            ?.destructured?.let { (y, m, d, time) -> if (y == "0000") null else "$y-$m-${d}T$time" }
            ?.plus(ascii(exif[0x9011])?.takeIf { Regex("""[+-]\d\d:\d\d""").matches(it) }.orEmpty())

        val gps = entries(pointer(top[0x8825]))
        fun degrees(refTag: Int, tag: Int, negative: String, max: Int): Double? {
            val e = gps[tag] ?: return null
            val ref = ascii(gps[refTag])?.takeIf { it.isNotEmpty() } ?: return null
            if (e.type != 5 || e.count != 3) return null
            var sum = 0.0
            var unit = 1.0
            for (k in 0 until 3) {
                val under = u32(e.at + k * 8 + 4)
                if (under == 0L) return null
                sum += u32(e.at + k * 8).toDouble() / under / unit
                unit *= 60
            }
            return if (sum > max) null else if (ref.uppercase() == negative) -sum else sum
        }
        val lat = degrees(1, 2, "S", 90)
        val lon = degrees(3, 4, "W", 180)
        // Some cameras write 0,0 when they don't know.
        if (lat != null && lon != null && (lat != 0.0 || lon != 0.0)) return PhotoMeta(lat, lon, taken, orientation = orientation)
        // Android keeps the tags of a position it does not hand over, and fills them with zeros.
        fun zeroed(tag: Int) = gps[tag]?.let { e -> e.count > 0 && (0 until TYPE_SIZE[e.type] * e.count).all { t[e.at + it].toInt() == 0 } } == true
        return PhotoMeta(takenAt = taken, gpsLeftOut = (1..4).all(::zeroed), orientation = orientation)
    }
}
