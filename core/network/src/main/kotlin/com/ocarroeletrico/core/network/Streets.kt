package com.ocarroeletrico.core.network

import com.ocarroeletrico.core.common.METRES_PER_DEGREE
import com.ocarroeletrico.core.common.Point
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sinh
import kotlin.math.tan

/** The group's own copy of OpenStreetMap, made by Postos PT: one PMTiles file for the whole country. */
const val STREETS_URL = "https://maptiles.ocarroeletrico.com"

/** Up to here the map shows the streets. Further out they would be a blur. */
const val STREETS_M = 2_000.0

private const val ZOOM = 14
private const val BLOCK_ZOOM = 11
private const val PER_BLOCK = 1 shl (ZOOM - BLOCK_ZOOM)
private const val MAX_BYTES = 8 shl 20
private const val MAX_FEATURES = 20_000
private const val MAX_POINTS = 50_000

/** A square of the map about 2 km wide, as the file has them. */
data class Tile(val x: Int, val y: Int) {
    val block get() = Block(x / PER_BLOCK, y / PER_BLOCK)
}

/** 64 tiles, about 15 km wide. Never ask for less: it is all that the server learns about where the person is. */
data class Block(val x: Int, val y: Int) {
    val tiles get() = List(PER_BLOCK * PER_BLOCK) { Tile(x * PER_BLOCK + it % PER_BLOCK, y * PER_BLOCK + it / PER_BLOCK) }
}

/** A part of the map: what has to show in it, and no more. */
data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    val middle get() = Point((south + north) / 2, (west + east) / 2)

    companion object {
        fun of(points: List<Point>) = Bounds(points.minOf { it.lat }, points.minOf { it.lon }, points.maxOf { it.lat }, points.maxOf { it.lon })
    }
}

/** More blocks than this would be a lot to download, for streets too small to see. */
private const val MAX_BLOCKS = 4

/** The streets and the water in one tile. */
class Streets(val roads: List<Road>, val water: List<List<DoubleArray>>) {
    companion object {
        /** The tiles that a circle touches. */
        fun tiles(lat: Double, lon: Double, metres: Double): Set<Tile> =
            tiles(lat, lon, halfHeightMetres = metres, halfWidthMetres = metres)

        /** The tiles that a rectangular viewport touches ([halfHeightMetres] N/S by [halfWidthMetres] E/W). */
        fun tiles(lat: Double, lon: Double, halfHeightMetres: Double, halfWidthMetres: Double): Set<Tile> {
            val dLat = halfHeightMetres / METRES_PER_DEGREE
            val dLon = halfWidthMetres / (METRES_PER_DEGREE * cos(Math.toRadians(lat)).coerceAtLeast(0.2))
            return buildSet {
                for (y in tileY(lat + dLat)..tileY(lat - dLat)) for (x in tileX(lon - dLon)..tileX(lon + dLon)) add(Tile(x, y))
            }
        }

        /**
         * The tiles to draw a trip on: those around its middle, [metres] to each side, that are in the
         * blocks the trip itself touches: those of the rectangle around it. None when they are many.
         *
         * A trip's start is private, and what is asked for says where it is. So which blocks those are,
         * and whether any is asked for, depends on [trip] alone, the bounds of its stops and its start,
         * and only on the blocks it is in: never on how wide it is, nor on the room drawn around it. Each
         * block is then downloaded whole. `tilesFor()` in site/streets.js has the same rule.
         */
        fun tiles(trip: Bounds, metres: Double): Set<Tile> {
            val from = Tile(tileX(trip.west), tileY(trip.north)).block
            val to = Tile(tileX(trip.east), tileY(trip.south)).block
            if ((to.x - from.x + 1) * (to.y - from.y + 1) > MAX_BLOCKS) return emptySet()
            return trip.middle.let { tiles(it.lat, it.lon, metres) }.filterTo(LinkedHashSet()) { it.block.x in from.x..to.x && it.block.y in from.y..to.y }
        }

        private fun tileX(lon: Double) = floor((lon + 180) / 360 * (1 shl ZOOM)).toInt()
        private fun tileY(lat: Double) = floor((1 - asinh(tan(Math.toRadians(lat))) / PI) / 2 * (1 shl ZOOM)).toInt()

        /** One tile: a Mapbox Vector Tile, with the layers that Protomaps gives them. Without [small], only the through roads. */
        fun parse(tile: Tile, bytes: ByteArray, small: Boolean = true): Streets {
            val roads = mutableListOf<Road>()
            val water = mutableListOf<List<DoubleArray>>()
            Proto(gunzip(bytes)).each { field, layer ->
                if (field == 3) layer(tile, layer.bytes(), roads, water, small)
            }
            return Streets(roads, water)
        }

        private fun layer(tile: Tile, bytes: ByteArray, roads: MutableList<Road>, water: MutableList<List<DoubleArray>>, small: Boolean) {
            var name = ""
            var extent = 4096
            val keys = mutableListOf<String>()
            val values = mutableListOf<String?>()
            val features = mutableListOf<ByteArray>()
            Proto(bytes).each { field, p ->
                when (field) {
                    1 -> name = p.text()
                    2 -> features += p.bytes()
                    3 -> keys += p.text()
                    4 -> {
                        var text: String? = null
                        Proto(p.bytes()).each { f, v -> if (f == 1) text = v.text() }
                        values += text
                    }
                    5 -> extent = p.varint().toInt()
                }
            }
            if ((name != "roads" && name != "water") || extent <= 0) return
            var pointsTotal = 0
            for (feature in features.take(MAX_FEATURES)) {
                var type = 0
                val tagsBuf = ByteArrayOutputStream()
                val shapeBuf = ByteArrayOutputStream()
                Proto(feature).each { field, p ->
                    when (field) {
                        2 -> tagsBuf.write(p.bytes())
                        3 -> type = p.varint().toInt()
                        4 -> shapeBuf.write(p.bytes())
                    }
                }
                val tags = tagsBuf.toByteArray()
                val shape = shapeBuf.toByteArray()
                if (name == "water") {
                    if (type == 3) {
                        val poly = lines(tile, shape, extent, MAX_POINTS - pointsTotal)
                        pointsTotal += poly.sumOf { it.size / 2 }
                        water += poly
                    }
                } else if (type == 2) {
                    val about = Proto(tags).run {
                        buildMap {
                            while (more) {
                                val ki = varint().toInt()
                                if (!more) break
                                val vi = varint().toInt()
                                val k = keys.getOrNull(ki) ?: continue
                                put(k, values.getOrNull(vi))
                            }
                        }
                    }
                    val rank = rank(about["kind"], about["kind_detail"])?.takeIf { small || it < 4 } ?: continue
                    val poly = lines(tile, shape, extent, MAX_POINTS - pointsTotal)
                    pointsTotal += poly.sumOf { it.size / 2 }
                    poly.filter { it.size >= 4 }.mapTo(roads) { Road(rank, it, about["name"]) }
                }
                if (pointsTotal >= MAX_POINTS) break
            }
        }

        /** Null for what no car goes on. */
        private fun rank(kind: String?, detail: String?) = when (kind) {
            "highway" -> 0
            "major_road" -> if (detail?.startsWith("trunk") == true) 1 else if (detail?.startsWith("primary") == true) 2 else 3
            "minor_road" -> 4
            "other" -> if (detail == "living_street") 4 else null
            else -> null
        }

        private fun lines(tile: Tile, shape: ByteArray, extent: Int, maxPoints: Int = MAX_POINTS): List<DoubleArray> {
            if (extent <= 0 || maxPoints <= 0) return emptyList()
            val n = (1 shl ZOOM).toDouble()
            fun lat(y: Int) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / n))))
            val (north, south) = lat(tile.y) to lat(tile.y + 1)
            val out = mutableListOf<DoubleArray>()
            var line = mutableListOf<Double>()
            var count = 0
            fun end() { if (line.isNotEmpty()) out += line.toDoubleArray(); line = mutableListOf() }
            var x = 0
            var y = 0
            val p = Proto(shape)
            while (p.more && count < maxPoints) {
                val command = p.varint().toInt()
                if (command and 7 == 7) continue
                if (command and 7 == 1) end()
                val steps = command ushr 3
                for (s in 0 until steps) {
                    if (count >= maxPoints) break
                    x += p.signed()
                    y += p.signed()
                    line += (tile.x + x.toDouble() / extent) / n * 360 - 180
                    // Straight between the tile's edges: over 2 km that is right to a few centimetres.
                    line += north + (south - north) * y / extent
                    count++
                }
            }
            end()
            return out
        }

        /**
         * Everything the country's file has for a block, to keep on the phone. [read] gets that many
         * bytes from that place in the file. Neighbours in the map are together in it, so this is
         * the header, the index and, nearly always, one more request.
         */
        fun download(block: Block, read: (from: Long, length: Int) -> ByteArray): ByteArray {
            fun readExact(from: Long, length: Int): ByteArray {
                if (from < 0 || length < 0 || length > MAX_BYTES) throw IOException("Bad range: $from+$length")
                val bytes = read(from, length)
                if (bytes.size != length) throw IOException("Short read: ${bytes.size} of $length")
                return bytes
            }
            val header = Proto(readExact(0, 127))
            fun long(at: Int) = (7 downTo 0).fold(0L) { n, i -> n shl 8 or (header.data[at + i].toLong() and 0xff) }
            // PMTiles 3, with its index and its tiles in gzip.
            if (String(header.data, 0, 7) != "PMTiles" || header.data[7].toInt() != 3 || header.data[97].toInt() != 2 || header.data[98].toInt() != 2) throw IOException("Not the map")
            val leaves = mutableMapOf<Entry, List<Entry>>()
            val root = index(readExact(long(8), size(long(16))))
            fun find(id: Long): Entry? {
                var entries = root
                repeat(4) {
                    val i = entries.binarySearchBy(id) { it.id }.let { if (it < 0) -it - 2 else it }
                    val e = entries.getOrNull(i) ?: return null
                    if (e.run > 0) return e.takeIf { id < it.id + it.run }
                    entries = leaves.getOrPut(e) { index(readExact(long(40) + e.from, size(e.length))) }
                }
                return null
            }
            val found = block.tiles.mapNotNull { t -> find(id(t))?.let { t to it } }
            // Fetch the whole block's span in one request so offsets/lengths never reveal which
            // individual ~2 km tiles exist or were wanted inside the 15 km block.
            val data = mutableMapOf<Long, ByteArray>()
            val pieces = found.map { it.second }.distinctBy { it.from }.sortedBy { it.from }
            if (pieces.isNotEmpty()) {
                val spanFrom = pieces.first().from
                val spanEnd = pieces.maxOf { p ->
                    if (p.from < 0 || p.length < 0 || p.length > MAX_BYTES) throw IOException("Bad tile entry")
                    p.from + p.length
                }
                val spanLen = size(spanEnd - spanFrom)
                val bytes = readExact(long(56) + spanFrom, spanLen)
                for (p in pieces) {
                    val rel = (p.from - spanFrom).toInt()
                    val end = rel + size(p.length)
                    if (rel < 0 || end > bytes.size) throw IOException("Tile entry out of span")
                    data[p.from] = bytes.copyOfRange(rel, end)
                }
            }
            return ByteArrayOutputStream().also { out ->
                DataOutputStream(out).run {
                    for ((t, e) in found) {
                        writeInt(t.x)
                        writeInt(t.y)
                        data.getValue(e.from).let { writeInt(it.size); write(it) }
                    }
                }
            }.toByteArray()
        }

        /** The tiles in what [download] gave. */
        fun unpack(bytes: ByteArray): Map<Tile, ByteArray> = DataInputStream(ByteArrayInputStream(bytes)).run {
            var total = 0L
            buildMap {
                while (available() > 0) {
                    val tile = Tile(readInt(), readInt())
                    val len = size(readInt().toLong())
                    total += len
                    if (total > MAX_BYTES) throw IOException("Unpacked block too large: $total")
                    put(tile, ByteArray(len).also(::readFully))
                }
            }
        }

        private fun size(n: Long) = if (n in 0..MAX_BYTES) n.toInt() else throw IOException("Too big: $n")

        /** [run]: how many tiles in a row are this one. 0: more index, not a tile. */
        private class Entry(val id: Long, val run: Long, val length: Long, val from: Long)

        private fun index(bytes: ByteArray): List<Entry> = Proto(gunzip(bytes)).run {
            val count = varint()
            if (count < 0 || count > remaining.toLong() / 4L || count > MAX_BYTES.toLong() / 32L) throw IOException("Too many entries: $count")
            val n = count.toInt()
            var id = 0L
            val ids = LongArray(n) { id += varint(); id }
            val runs = LongArray(n) { varint() }
            val lengths = LongArray(n) { varint() }
            val froms = LongArray(n)
            for (i in 0 until n) froms[i] = varint().let { if (it == 0L && i > 0) froms[i - 1] + lengths[i - 1] else it - 1 }
            List(n) { Entry(ids[it], runs[it], lengths[it], froms[it]) }
        }

        /** Where the tile comes in the file: along a Hilbert curve, after every smaller zoom. */
        internal fun id(tile: Tile): Long {
            var (x, y) = tile
            var id = ((1L shl (2 * ZOOM)) - 1) / 3
            var s = 1 shl (ZOOM - 1)
            while (s > 0) {
                val right = x and s != 0
                val down = y and s != 0
                id += s.toLong() * s * ((if (right) 3 else 0) xor (if (down) 1 else 0))
                x = x and (s - 1)
                y = y and (s - 1)
                if (!down) {
                    if (right) { x = s - 1 - x; y = s - 1 - y }
                    x = y.also { y = x }
                }
                s = s shr 1
            }
            return id
        }

        /** Decompresses with a hard cap: a small gzip payload must not exhaust the heap. */
        private fun gunzip(bytes: ByteArray): ByteArray =
            GZIPInputStream(bytes.inputStream()).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) throw IOException("decompressed data larger than $MAX_BYTES bytes")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
    }
}

/** Just enough of Protocol Buffers to read a tile. */
private class Proto(val data: ByteArray) {
    private var at = 0
    val more get() = at < data.size
    val remaining get() = data.size - at

    fun varint(): Long {
        var n = 0L
        var shift = 0
        while (true) {
            if (at >= data.size || shift >= 64) throw IOException("Truncated varint")
            val b = data[at++].toLong()
            n = n or ((b and 0x7f) shl shift)
            if (b >= 0) return n
            shift += 7
        }
    }

    fun signed() = varint().toInt().let { (it ushr 1) xor -(it and 1) }

    fun bytes(): ByteArray {
        val length = varint()
        if (length < 0 || length > remaining) throw IOException("Truncated bytes: $length")
        val n = length.toInt()
        return data.copyOfRange(at, at + n).also { at += n }
    }

    fun text() = String(bytes())

    /** Every field. Whatever [read] leaves alone is skipped. */
    fun each(read: (field: Int, p: Proto) -> Unit) {
        while (more) {
            val key = varint().toInt()
            val start = at
            read(key ushr 3, this)
            if (at == start) when (key and 7) {
                0 -> varint()
                1 -> { if (remaining < 8) throw IOException("Truncated fixed64"); at += 8 }
                2 -> bytes()
                5 -> { if (remaining < 4) throw IOException("Truncated fixed32"); at += 4 }
                else -> throw IOException("Not a tile")
            }
        }
    }
}
