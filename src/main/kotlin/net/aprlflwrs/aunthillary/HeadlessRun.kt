package net.aprlflwrs.aunthillary

import java.io.File
import java.util.Locale
import net.aprlflwrs.aunthillary.core.Action
import net.aprlflwrs.aunthillary.core.AntColony
import net.aprlflwrs.aunthillary.core.HeadingDistribution
import net.aprlflwrs.aunthillary.core.Replayer
import net.aprlflwrs.aunthillary.trails.DetectorInput
import net.aprlflwrs.aunthillary.trails.TrailDetector

/** One headless run: replays the script, writing metrics and images as it goes. */
class HeadlessRun(private val o: HeadlessOptions) {
    /** What a finished run hands back, for the baseline comparison. */
    class Summary(
        val seconds: Int, val linkedAny: Int, val linkedTwo: Int, val delivered: Long, val swing: PopulationSwing,
        val voices: VoiceScore?, val starved: Long, val oldAge: Long,
    )

    fun run(): Summary {
        o.out.mkdirs()
        val colony = AntColony(o.seed, gridSize = o.grid)
        // Built before the replay starts: it declares its own parameters in the colony's
        // registry, so a logged change to one of them can be replayed.
        val voices = if (o.detector) HeadlessDetection(colony) else null
        val replayer = Replayer(colony, o.script())
        val steps = seconds(o.duration)
        val csvEvery = seconds(o.csvEvery).coerceAtLeast(1)
        val pngEvery = seconds(o.pngEvery)
        val metrics = MetricsWriter(File(o.out, "metrics.csv"), o.linkThreshold, o.swingWindow, voices?.score)
        val started = System.nanoTime()
        metrics.write(colony)
        var stepsDone = 0L
        replayer.run(steps) {
            stepsDone++
            voices?.afterStep()
            if (stepsDone % csvEvery == 0L) metrics.write(colony)
            if (pngEvery > 0 && stepsDone % pngEvery == 0L) {
                writePheromonePng(colony, File(o.out, "pheromone_%06d.png".format(stepsDone)))
            }
        }
        metrics.close()
        colony.log.write(File(o.out, "actions.log"))
        val wall = (System.nanoTime() - started) / 1e9
        val total = colony.profile
        val n = total.ticks.coerceAtLeast(1).toDouble()
        println("Simulated %.0f s in %.1f s (%.1f× real time). Final population %d, store %.0f."
            .format(Locale.ROOT, o.duration, wall, o.duration / wall, colony.population, colony.store))
        println("Average ms per tick: ants %.3f, pheromone %.3f, other %.3f"
            .format(Locale.ROOT, total.antsNanos / n / 1e6, total.pheromoneNanos / n / 1e6, total.otherNanos / n / 1e6))
        println("Wrote ${o.out}/metrics.csv, ${o.out}/actions.log" + if (pngEvery > 0) " and pheromone images" else "")
        voices?.score?.let { score ->
            println("Voices: " + score.describe())
            // Not one of the plan's three numbers: how much of the shared opening lies beyond the
            // ants' hub, where the trails are the colony's and not the detector's tie-breaking.
            score.meanSharedOutside?.let {
                println("Shared opening beyond the ants' hub (%.1f units from the nest): %.1f units"
                    .format(Locale.ROOT, colony.p.hubRadius.value, it))
            }
        }
        if (colony.terrain.gateAngles.isNotEmpty()) {
            // So an experiment can place food in line with a gate of the nest ring.
            println("Ring gates (degrees): " + colony.terrain.gateAngles.joinToString(" ") {
                "%.1f".format(Locale.ROOT, Math.toDegrees(HeadingDistribution.wrap(it)))
            })
        }
        return Summary(metrics.rows, metrics.linkedAnyRows, metrics.linkedTwoRows, colony.totalDelivered, metrics.swing,
            voices?.score, colony.totalStarved, colony.totalDied - colony.totalStarved)
    }
}

/**
 * The trail detector, run in step with the ticks: every [DETECT_EVERY] ticks it takes a
 * snapshot of the colony, finds the voices, and hands them to `colony.voices`, the same way
 * the server's tick loop does (see `TickLoop.startDetection`), except that it waits for the
 * result instead of running it on another coroutine, so a fast-forwarded run never outpaces
 * it and the result is deterministic. After a reset or flood it clears the detector's memory
 * and the voices, as the server does. Nothing it produces feeds back into the colony.
 */
class HeadlessDetection(private val colony: AntColony) {
    private val detector = TrailDetector(colony.params)
    val score = VoiceScore(colony.nestX, colony.nestY, colony.p.hubRadius.value)
    private var seenActions = 0

    fun afterStep() {
        // A reset or flood since the last step makes the detector's memory stale.
        val actions = colony.log.actions
        while (seenActions < actions.size) {
            val a = actions[seenActions++].action
            if (a == Action.Reset || a == Action.Flood) { detector.reset(); colony.voices = emptyList() }
        }
        if (colony.tick % DETECT_EVERY != 0L) return
        val state = colony.state()
        val input = DetectorInput.of(colony.tick, colony.pheromone(), colony.terrain(), state.nest, state.food, colony.p.displayMax.value)
        colony.voices = detector.detect(input)
        score.add(colony.voices)
    }

    companion object {
        /** Twice a second, as on the server. */
        const val DETECT_EVERY = 15L
    }
}
