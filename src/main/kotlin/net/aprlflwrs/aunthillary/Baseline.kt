package net.aprlflwrs.aunthillary

import java.io.File
import java.util.Locale

/**
 * The comparison baseline: the same seed and script twice, both at a fixed population of
 * `--baseline N` ants, once as the colony and once with trail-following off. A free-running
 * baseline starves down to the floor, so without the fixed size the comparison would be
 * "following" against "a colony 50 times smaller".
 */
class Baseline(private val o: HeadlessOptions) {
    fun run() {
        val n = o.baseline!!.toDouble()
        val fixed = listOf("nest.initialAnts" to n, "nest.fixedPopulation" to n)
        val colony = HeadlessRun(o.copy(out = File(o.out, "colony"), set = o.set + fixed)).run()
        val baseline = HeadlessRun(o.copy(out = File(o.out, "baseline"), set = o.set + fixed + ("ants.followTrails" to 0.0))).run()
        val line = { name: String, r: HeadlessRun.Summary ->
            "%-9s voices: %s; delivered %d, starved %d, died of age %d"
                .format(Locale.ROOT, name, r.voices?.describe() ?: "(detector off)", r.delivered, r.starved, r.oldAge)
        }
        println("Comparison at a fixed population of ${n.toInt()}:")
        println(line("colony", colony))
        println(line("baseline", baseline))
        println("Metrics in ${o.out}/colony/metrics.csv and ${o.out}/baseline/metrics.csv")
    }
}
