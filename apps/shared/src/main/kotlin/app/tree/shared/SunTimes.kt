package app.tree.shared

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sunrise and sunset for "Use Local Sunset & Sunrise" (reference
 * ThemeActivity / Theme.needSwitchToTheme, which uses Paul Schlyter's public
 * domain sunriset method with the sun's upper limb at -35'). Written anew
 * from that method.
 */
object SunTimes {
    private const val RAD = Math.PI / 180.0
    private fun sind(x: Double) = sin(x * RAD)
    private fun cosd(x: Double) = cos(x * RAD)
    private fun rev(x: Double) = x - 360.0 * floor(x / 360.0)
    private fun rev180(x: Double) = x - 360.0 * floor(x / 360.0 + 0.5)

    /** Sunrise and sunset in minutes after local midnight on [day] (UTC hours shifted by the zone's offset). */
    fun minutes(lat: Double, lon: Double, day: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Pair<Int, Int> {
        val y = day.year; val m = day.monthValue; val dd = day.dayOfMonth
        val d0 = 367L * y - (7 * (y + (m + 9) / 12)) / 4 + (275 * m) / 9 + dd - 730530L
        val d = d0 + 0.5 - lon / 360.0
        val sidtime = rev(rev(180.0 + 356.0470 + 282.9404 + (0.9856002585 + 4.70935E-5) * d) + 180.0 + lon)
        // Sun's position.
        val ms = rev(356.0470 + 0.9856002585 * d)
        val w = 282.9404 + 4.70935E-5 * d
        val e = 0.016709 - 1.151E-9 * d
        val ea = ms + e / RAD * sind(ms) * (1.0 + e * cosd(ms))
        val xv = cosd(ea) - e
        val yv = sqrt(1.0 - e * e) * sind(ea)
        val r = sqrt(xv * xv + yv * yv)
        val lonSun = atan2(yv, xv) / RAD + w
        val xs = r * cosd(lonSun); val ys = r * sind(lonSun)
        val obl = 23.4393 - 3.563E-7 * d
        val xe = xs; val ye = ys * cosd(obl); val ze = ys * sind(obl)
        val ra = atan2(ye, xe) / RAD
        val dec = atan2(ze, sqrt(xe * xe + ye * ye)) / RAD
        val south = 12.0 - rev180(sidtime - ra) / 15.0
        val altit = -35.0 / 60.0 - 0.2666 / r
        val cost = (sind(altit) - sind(lat) * sind(dec)) / (cosd(lat) * cosd(dec))
        val t = when {
            cost >= 1.0 -> 0.0
            cost <= -1.0 -> 12.0
            else -> acos(cost) / RAD / 15.0
        }
        val offset = zone.rules.getOffset(day.atStartOfDay(zone).toInstant()).totalSeconds / 60
        fun wrap(v: Int) = ((v % 1440) + 1440) % 1440
        return wrap(((south - t) * 60).toInt() + offset) to wrap(((south + t) * 60).toInt() + offset)
    }
}
