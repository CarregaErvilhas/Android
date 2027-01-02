package com.ocarroeletrico.core.common

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A place on the Earth. Lives in RAM only: never written to disk, never sent to a server. */
data class Point(val lat: Double, val lon: Double)

const val METRES_PER_DEGREE = 111_195.0

/** Great-circle distance in metres between two points. */
fun metresBetween(a: Point, b: Point): Double = metresBetween(a.lat, a.lon, b.lat, b.lon)

/** Great-circle distance in metres (haversine). */
fun metresBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val h = sin(Math.toRadians(lat2 - lat1) / 2).let { it * it } +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(Math.toRadians(lon2 - lon1) / 2).let { it * it }
    return 2 * 6_371_000 * asin(min(1.0, sqrt(h)))
}
