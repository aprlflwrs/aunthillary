package net.aprlflwrs.aunthillary

import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import net.aprlflwrs.aunthillary.core.Action
import net.aprlflwrs.aunthillary.core.AntColony
import net.aprlflwrs.aunthillary.core.Ants
import net.aprlflwrs.aunthillary.core.HeadingDistribution
import net.aprlflwrs.aunthillary.core.LoggedAction
import net.aprlflwrs.aunthillary.core.Replayer
import net.aprlflwrs.aunthillary.core.TrailMetrics
import net.aprlflwrs.aunthillary.core.World

/**
 * The lesion test (see the comment on `main` in Headless.kt).
 *
 * Per seed, two colonies replay the same script: food in one direction, learned for
 * `--lesion-build` seconds, then removed. At that tick the two are bit-identical (checked by
 * fingerprint), and the second colony's heading distribution is flattened. Both then wait
 * `--lesion-wait` seconds (long enough for the old trail to fade, checked by the link metric)
 * and get new food at the same spot. The result is the time until `--lesion-deliveries` units
 * of the new food reach the nest.
 *
 * The flattening happens when the food is removed, not when the new food appears, because the
 * distribution acts only through the ants that draw a heading from it (newborns, and ants
 * recruited when they come home empty-handed): flattening at the new food would change only
 * ants that draw after that moment, which mostly haven't left the nest by the time the food is
 * found. So what is tested is the lingering peak during the wait, the colony's "belief in food
 * that is no longer there".
 *
 * At the new food, besides the distribution's share toward it and the symbol's strength, the
 * test reports two steps of how the belief reaches the ground: the share of all ants whose
 * preferred heading points into that bin, and the share of searching ants (outside the hub)
 * that actually stand in that bin's wedge of the map. An evenly spread colony has 1/bins of each.
 * It also reports when the new food was first picked up and first delivered.
 *
 * By default the population is held fixed (`--lesion-population`, 10,000), so that both runs
 * have the same number of ants: under the free hunger economy, removing a pile puts the colony
 * in deficit and it starves down to a new size, and how fast it does so then differs between
 * the runs. At a fixed size, every ant that dies is replaced by a newborn, and every ant that
 * comes home empty-handed is recruited; both draw their heading from the distribution.
 *
 * The summary pairs the runs by seed: the runs of one seed share everything up to the lesion,
 * so the noise that matters is the spread of the per-seed differences, not of the times.
 */
class Lesion(private val o: HeadlessOptions) {
    private class Run(
        val fingerprintAtLesion: Long,
        val shareAtPlacement: Double,
        val symbolAtPlacement: Double,
        val preferringAtPlacement: Double,
        val searchingThereAtPlacement: Double,
        val oldTrailLinked: Boolean,
        val firstPickup: Double?,
        val firstDelivery: Double?,
        val time: Double?,
    )

    fun run() {
        o.out.mkdirs()
        val px = World.SIZE / 2 + o.lesionDistance * StrictMath.cos(o.lesionAngle)
        val py = World.SIZE / 2 + o.lesionDistance * StrictMath.sin(o.lesionAngle)
        println(("Lesion test: food at (%.1f, %.1f) for %.0f s, removed, new food there %.0f s later; " +
            "found = %d deliveries. Even share per bin is %.4f.")
            .format(Locale.ROOT, px, py, o.lesionBuild, o.lesionWait, o.lesionDeliveries, 1.0 / HeadingDistribution.BINS))
        val csv = File(o.out, "lesion.csv").printWriter()
        csv.println("seed,identical_at_lesion,share_intact,share_flattened,symbol_intact,symbol_flattened," +
            "preferring_intact,preferring_flattened,searching_there_intact,searching_there_flattened," +
            "old_trail_linked_intact,old_trail_linked_flattened,first_pickup_intact,first_pickup_flattened," +
            "first_delivery_intact,first_delivery_flattened,seconds_intact,seconds_flattened")
        val pairs = mutableListOf<Triple<Double, Double, Boolean>>()
        val f4 = { v: Double -> "%.4f".format(Locale.ROOT, v) }
        for (seed in o.seeds) {
            val a = runOnce(seed, px, py, flatten = false)
            val b = runOnce(seed, px, py, flatten = true)
            val identical = a.fingerprintAtLesion == b.fingerprintAtLesion
            println(("  seed %d: found in %s s intact, %s s flattened (first pickup %s / %s s, first delivery %s / %s s). " +
                "At the new food, intact / flattened: share toward it %.4f / %.4f; symbol strength %.2f / %.2f; " +
                "ants preferring it %.4f / %.4f; searchers out there %.4f / %.4f; old trail %s / %s; identical at the lesion: %s")
                .format(Locale.ROOT, seed, fmt(a.time), fmt(b.time), fmt(a.firstPickup), fmt(b.firstPickup),
                    fmt(a.firstDelivery), fmt(b.firstDelivery), a.shareAtPlacement, b.shareAtPlacement,
                    a.symbolAtPlacement, b.symbolAtPlacement, a.preferringAtPlacement, b.preferringAtPlacement,
                    a.searchingThereAtPlacement, b.searchingThereAtPlacement, trail(a.oldTrailLinked), trail(b.oldTrailLinked), identical))
            csv.println(listOf(seed, identical, f4(a.shareAtPlacement), f4(b.shareAtPlacement),
                "%.3f".format(Locale.ROOT, a.symbolAtPlacement), "%.3f".format(Locale.ROOT, b.symbolAtPlacement),
                f4(a.preferringAtPlacement), f4(b.preferringAtPlacement), f4(a.searchingThereAtPlacement), f4(b.searchingThereAtPlacement),
                a.oldTrailLinked, b.oldTrailLinked, a.firstPickup ?: "", b.firstPickup ?: "", a.firstDelivery ?: "", b.firstDelivery ?: "",
                a.time ?: "", b.time ?: "").joinToString(","))
            if (a.time != null && b.time != null) pairs += Triple(a.time, b.time, !a.oldTrailLinked && !b.oldTrailLinked)
        }
        csv.close()
        fun summary(label: String, ps: List<Triple<Double, Double, Boolean>>) {
            if (ps.isEmpty()) return
            val diffs = ps.map { it.second - it.first } // positive: the intact colony was faster
            val mean = diffs.average()
            val sd = if (diffs.size > 1) StrictMath.sqrt(diffs.sumOf { (it - mean) * (it - mean) } / (diffs.size - 1)) else Double.NaN
            println(("%s: mean time to find %.1f s intact, %.1f s flattened; intact faster in %d of %d seeds; " +
                "paired difference (flattened − intact) %.1f s, standard deviation %.1f s, standard error %.1f s.")
                .format(Locale.ROOT, label, ps.sumOf { it.first } / ps.size, ps.sumOf { it.second } / ps.size,
                    ps.count { it.first < it.second }, ps.size, mean, sd, sd / StrictMath.sqrt(diffs.size.toDouble())))
        }
        summary("All seeds", pairs)
        // A seed where the old trail outlived the wait measures the pheromone, not the symbol.
        summary("Seeds whose old trail had faded in both runs", pairs.filter { it.third })
        println("Wrote ${o.out}/lesion.csv and each run's action log")
    }

    private fun runOnce(seed: Long, px: Double, py: Double, flatten: Boolean): Run {
        val colony = AntColony(seed, gridSize = o.grid)
        // The script both runs share, so they stay bit-identical until the lesion.
        val script = mutableListOf<LoggedAction>()
        val settings = o.set.toMutableList()
        if (o.lesionPopulation > 0) {
            val n = o.lesionPopulation.toDouble()
            settings += listOf("nest.initialAnts" to n, "nest.fixedPopulation" to n)
        }
        for ((k, v) in settings) script += LoggedAction(0, Action.SetParam(k, v))
        if (settings.isNotEmpty()) script += LoggedAction(0, Action.Reset)
        script += LoggedAction(0, Action.PlaceFood(px, py))
        if (o.lesionSustain) {
            // A second pile opposite, so the colony stays fed (and doesn't starve to its floor) while the
            // lesion pile is gone. It is placed after the lesion pile, so the lesion pile is pile 1.
            script += LoggedAction(0, Action.PlaceFood(World.SIZE - px, World.SIZE - py))
        }
        val removeTick = seconds(o.lesionBuild)
        Replayer(colony, script).run(removeTick)
        check(colony.piles.firstOrNull()?.let { it.x == px && it.y == py } == true) { "Food at ($px, $py) could not be placed (rock?) for seed $seed" }

        val fingerprint = colony.fingerprint()
        if (flatten) colony.flattenHeadings()
        colony.removeFood(colony.piles.first().id)
        repeat(seconds(o.lesionWait).toInt()) { colony.step() }

        val bin = HeadingDistribution.binOf(o.lesionAngle)
        val share = colony.headingShares()[bin]
        val symbol = colony.symbols().filter { angleBetween(it.direction, o.lesionAngle) < it.width / 2 + 0.2 }
            .maxOfOrNull { it.strength } ?: 0.0
        val linked = TrailMetrics.linked(colony.grid.food, colony.grid.size, colony.nestX, colony.nestY,
            colony.p.hubRadius.value, listOf(px to py), colony.p.scentRadius.value, o.linkThreshold)[0]
        val (preferring, searchingThere) = antsToward(colony, bin)

        colony.placeFood(px, py)
        val pile = colony.piles.last()
        val limit = seconds(o.lesionTimeout)
        var t = 0L
        var firstPickup: Double? = null
        var firstDelivery: Double? = null
        while (pile.delivered < o.lesionDeliveries && t < limit) {
            colony.step(); t++
            if (firstPickup == null && pile.pickedUp > 0) firstPickup = t * World.DT
            if (firstDelivery == null && pile.delivered > 0) firstDelivery = t * World.DT
        }
        colony.log.write(File(o.out, "lesion_seed${seed}_${if (flatten) "flattened" else "intact"}.log"))
        val time = if (pile.delivered >= o.lesionDeliveries) t * World.DT else null
        return Run(fingerprint, share, symbol, preferring, searchingThere, linked, firstPickup, firstDelivery, time)
    }

    /**
     * The share of all ants whose preferred heading falls in [bin], and the share of searching
     * ants outside the hub that stand in [bin]'s wedge of the map, seen from the nest.
     */
    private fun antsToward(colony: AntColony, bin: Int): Pair<Double, Double> {
        val ants = colony.ants
        val hub2 = colony.p.hubRadius.value * colony.p.hubRadius.value
        var preferring = 0
        var searching = 0
        var searchingThere = 0
        for (i in 0 until ants.count) {
            val pref = StrictMath.atan2(ants.prefSin[i].toDouble(), ants.prefCos[i].toDouble())
            if (HeadingDistribution.binOf(pref) == bin) preferring++
            if (ants.flags[i].toInt() and Ants.RETURNING != 0) continue
            val dx = ants.x[i] - colony.nestX
            val dy = ants.y[i] - colony.nestY
            if (dx * dx + dy * dy <= hub2) continue
            searching++
            if (HeadingDistribution.binOf(StrictMath.atan2(dy, dx)) == bin) searchingThere++
        }
        return preferring.toDouble() / ants.count.coerceAtLeast(1) to searchingThere.toDouble() / searching.coerceAtLeast(1)
    }

    private fun trail(linked: Boolean) = if (linked) "STILL LINKED" else "gone"

    private fun fmt(v: Double?) = v?.let { "%.1f".format(Locale.ROOT, it) } ?: "never"
}

/** Smallest angle between two headings, 0–π. */
fun angleBetween(a: Double, b: Double): Double {
    val d = abs(HeadingDistribution.wrap(a) - HeadingDistribution.wrap(b))
    return if (d > PI) 2 * PI - d else d
}
