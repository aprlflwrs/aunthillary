package net.aprlflwrs.aunthillary

import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.sqrt
import net.aprlflwrs.aunthillary.core.AntColony
import net.aprlflwrs.aunthillary.core.StageProfile
import net.aprlflwrs.aunthillary.core.TrailMetrics
import net.aprlflwrs.aunthillary.core.Voice
import net.aprlflwrs.aunthillary.core.World

/** The metrics CSV: one row per interval. Stage timings are averages over the interval. */
class MetricsWriter(
    file: File, private val linkThreshold: Double, swingWindow: Double = 900.0, private val voices: VoiceScore? = null,
) {
    private val w = file.bufferedWriter()
    private var last: StageProfile.Snapshot? = null
    val swing = PopulationSwing(swingWindow)
    var rows = 0; private set
    var linkedAnyRows = 0; private set
    var linkedTwoRows = 0; private set

    init {
        w.write("tick,seconds,population,store,mound,piles,food_left,delivered,empty_returns,piles_linked," +
            "symbols,symbol_directions,food_pheromone,home_pheromone,ms_ants,ms_pheromone,ms_other," +
            "hatched,starved,old_age,eating_rate,pop_mean,pop_swing,pop_period," +
            "voices,voice_share_1,voice_share_2,shared_opening,symbol_ids,symbol_strengths\n")
    }

    fun write(colony: AntColony) {
        val snap = colony.profile.snapshot()
        val ms = last?.let { snap.msPerTickSince(it) } ?: doubleArrayOf(0.0, 0.0, 0.0)
        last = snap
        val piles = colony.piles
        val linked = if (piles.isEmpty()) emptyList() else TrailMetrics.linked(
            colony.grid.food, colony.grid.size, colony.nestX, colony.nestY, colony.p.hubRadius.value,
            piles.map { it.x to it.y }, colony.p.scentRadius.value, linkThreshold,
        )
        val symbols = colony.symbols()
        val f = { v: Double -> "%.4f".format(Locale.ROOT, v) }
        val seconds = colony.tick * World.DT
        swing.add(seconds, colony.population)
        rows++
        if (linked.count { it } >= 1) linkedAnyRows++
        if (linked.count { it } >= 2) linkedTwoRows++
        w.write(listOf(
            colony.tick.toString(),
            f(seconds),
            colony.population.toString(),
            f(colony.store),
            f(colony.moundHeight),
            piles.joinToString(";") { "${it.id}:${"%.0f".format(Locale.ROOT, it.amount)}" },
            f(piles.sumOf { it.amount }),
            colony.totalDelivered.toString(),
            colony.totalEmptyReturns.toString(),
            piles.indices.filter { linked[it] }.joinToString(";") { piles[it].id.toString() },
            symbols.size.toString(),
            symbols.joinToString(";") { "%.2f".format(Locale.ROOT, it.direction) },
            f(TrailMetrics.total(colony.grid.food, colony.grid.size)),
            f(TrailMetrics.total(colony.grid.home, colony.grid.size)),
            f(ms[0]), f(ms[1]), f(ms[2]),
            colony.totalHatched.toString(),
            colony.totalStarved.toString(),
            (colony.totalDied - colony.totalStarved).toString(),
            f(colony.eatingRate),
            f(swing.mean), f(swing.swing), if (swing.period.isNaN()) "" else f(swing.period),
            voices?.lastCount?.toString() ?: "",
            voices?.let { f(it.shareOne) } ?: "",
            voices?.let { f(it.shareTwo) } ?: "",
            voices?.lastShared?.takeIf { !it.isNaN() }?.let { f(it) } ?: "",
            symbols.joinToString(";") { it.id.toString() },
            symbols.joinToString(";") { "%.3f".format(Locale.ROOT, it.strength) },
        ).joinToString(",") + "\n")
    }

    fun close() = w.close()
}

/**
 * The comparison's three numbers (see Timeline & Risks in the plan), counted over every
 * detection: the share of detections with at least one voice, the share with at least two,
 * and, over the detections with at least two, the average length of the opening that pairs of
 * voices share. That length is the matching prefix of the two voices' point lists, in world
 * units: points at the same index closer than [MATCH] count as matching, and the length is
 * the distance walked along the first voice through the last matching point.
 *
 * Beside the plan's three numbers it also keeps [meanSharedOutside]: the same shared length,
 * counting only the stretches farther than [outsideRadius] from the nest at ([nestX], [nestY]).
 * Inside `nest.hubRadius` ants don't steer by pheromone and the field is nearly saturated, so a
 * shared opening there says more about how the detector breaks ties than about the colony. It
 * matters once the detector's hub (`trails.hubRadius`) is smaller than the ants'.
 */
class VoiceScore(
    private val nestX: Double = 0.0,
    private val nestY: Double = 0.0,
    private val outsideRadius: Double = 0.0,
) {
    var detections = 0; private set
    var withOne = 0; private set
    var withTwo = 0; private set
    private var sharedSum = 0.0
    private var sharedOutsideSum = 0.0
    /** The latest detection's mean shared opening over its pairs, or NaN with fewer than two voices. */
    var lastShared = Double.NaN; private set
    var lastCount = 0; private set

    fun add(voices: List<Voice>) {
        detections++
        lastCount = voices.size
        if (voices.isNotEmpty()) withOne++
        lastShared = Double.NaN
        if (voices.size >= 2) {
            withTwo++
            var sum = 0.0; var outside = 0.0; var pairs = 0
            for (a in voices.indices) for (b in a + 1 until voices.size) {
                sum += shared(voices[a], voices[b])
                outside += shared(voices[a], voices[b], nestX, nestY, outsideRadius)
                pairs++
            }
            lastShared = sum / pairs
            sharedSum += lastShared
            sharedOutsideSum += outside / pairs
        }
    }

    val shareOne get() = withOne.toDouble() / detections.coerceAtLeast(1)
    val shareTwo get() = withTwo.toDouble() / detections.coerceAtLeast(1)
    /** Undefined (null) if there were never two voices at once, as the plan says: not zero. */
    val meanShared: Double? get() = if (withTwo == 0) null else sharedSum / withTwo
    /** Like [meanShared], counting only the shared stretches beyond [outsideRadius] of the nest. */
    val meanSharedOutside: Double? get() = if (withTwo == 0) null else sharedOutsideSum / withTwo

    fun describe() = "at least one %.1f%% of the time, at least two %.1f%%, shared opening %s"
        .format(Locale.ROOT, 100 * shareOne, 100 * shareTwo, meanShared?.let { "%.1f units".format(Locale.ROOT, it) } ?: "undefined")

    companion object {
        const val MATCH = 1.0

        /**
         * The shared opening of [a] and [b]. With a [radius], only the segments of the matching
         * prefix whose both ends lie farther than [radius] from ([nestX], [nestY]) count.
         */
        fun shared(a: Voice, b: Voice, nestX: Double = 0.0, nestY: Double = 0.0, radius: Double = 0.0): Double {
            val n = minOf(a.points.size, b.points.size)
            var length = 0.0
            for (k in 0 until n) {
                val pa = a.points[k]; val pb = b.points[k]
                if (StrictMath.hypot(pa[0] - pb[0], pa[1] - pb[1]) > MATCH) break
                if (k == 0) continue
                val prev = a.points[k - 1]
                if (radius > 0 && (StrictMath.hypot(prev[0] - nestX, prev[1] - nestY) <= radius ||
                        StrictMath.hypot(pa[0] - nestX, pa[1] - nestY) <= radius)) continue
                length += StrictMath.hypot(pa[0] - prev[0], pa[1] - prev[1])
            }
            return length
        }
    }
}

/**
 * Size and period of the population's swings over a trailing window: swing is
 * (max − min) / mean, and the period is the mean time between upward crossings of the mean
 * (with a hysteresis of 2% of the mean, so noise doesn't count as crossings). NaN when
 * there are fewer than two crossings in the window.
 */
class PopulationSwing(private val windowSeconds: Double) {
    private val times = ArrayDeque<Double>()
    private val pops = ArrayDeque<Int>()
    var mean = 0.0; private set
    var swing = 0.0; private set
    var period = Double.NaN; private set

    fun add(seconds: Double, population: Int) {
        times.addLast(seconds); pops.addLast(population)
        while (times.first() < seconds - windowSeconds) { times.removeFirst(); pops.removeFirst() }
        mean = pops.average()
        swing = if (mean > 0) (pops.max() - pops.min()) / mean else 0.0
        val band = 0.02 * mean
        var below = false
        val ups = mutableListOf<Double>()
        for (k in pops.indices) {
            if (pops[k] < mean - band) below = true
            else if (below && pops[k] > mean + band) { ups += times[k]; below = false }
        }
        period = if (ups.size >= 2) (ups.last() - ups.first()) / (ups.size - 1) else Double.NaN
    }
}

/**
 * A picture of the pheromone grid, north at the top: terrain in dark greys (rocks lighter),
 * home pheromone in blue, food pheromone in orange, the nest in white and piles in green.
 * Brightness is sqrt(value / displayMax), like the pheromone frame.
 */
fun writePheromonePng(colony: AntColony, file: File) {
    val n = colony.grid.size
    val img = BufferedImage(n, n, BufferedImage.TYPE_INT_RGB)
    val max = colony.p.displayMax.value
    val terrain = colony.terrain
    val maxHeight = (terrain.heights.maxOrNull() ?: 1f).coerceAtLeast(1e-3f)
    for (r in 0 until n) for (c in 0 until n) {
        val i = r * n + c
        val x = (c + 0.5) * colony.grid.cell
        val y = (r + 0.5) * colony.grid.cell
        val ground = if (terrain.isBlocked(x, y)) 90.0 else 15 + 30 * terrain.heightAt(x, y) / maxHeight
        val food = sqrt((colony.grid.food[i] / max).coerceIn(0.0, 1.0))
        val home = sqrt((colony.grid.home[i] / max).coerceIn(0.0, 1.0))
        val red = ground + 240 * food
        val green = ground + 140 * food + 60 * home
        val blue = ground + 220 * home
        img.setRGB(c, n - 1 - r, rgb(red, green, blue))
    }
    fun dot(x: Double, y: Double, radius: Double, color: Int) {
        val cx = x / colony.grid.cell; val cy = y / colony.grid.cell; val rr = radius / colony.grid.cell
        for (r in (cy - rr).toInt()..(cy + rr).toInt()) for (c in (cx - rr).toInt()..(cx + rr).toInt()) {
            if (r !in 0 until n || c !in 0 until n) continue
            val d = sqrt((c + 0.5 - cx) * (c + 0.5 - cx) + (r + 0.5 - cy) * (r + 0.5 - cy))
            if (abs(d - rr) < 0.8) img.setRGB(c, n - 1 - r, color)
        }
    }
    dot(colony.nestX, colony.nestY, colony.p.nestRadius.value + 1, 0xffffff)
    for (pile in colony.piles) dot(pile.x, pile.y, colony.p.pickupRadius.value + 2, if (pile.amount > 0) 0x40ff40 else 0x406040)
    ImageIO.write(img, "png", file)
}

private fun rgb(r: Double, g: Double, b: Double): Int {
    fun ch(v: Double) = v.toInt().coerceIn(0, 255)
    return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}
