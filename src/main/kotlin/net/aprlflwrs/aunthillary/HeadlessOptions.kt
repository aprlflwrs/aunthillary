package net.aprlflwrs.aunthillary

import java.io.File
import kotlin.math.PI
import net.aprlflwrs.aunthillary.core.Action
import net.aprlflwrs.aunthillary.core.ActionLog
import net.aprlflwrs.aunthillary.core.LoggedAction
import net.aprlflwrs.aunthillary.core.World

/** Food pheromone density that counts as trail for the link metric (and in the tests). */
const val TRAIL_THRESHOLD = 0.05

data class HeadlessOptions(
    val help: Boolean = false,
    val seed: Long = 1,
    val duration: Double = 600.0,
    val grid: Int = 512,
    val food: List<Triple<Double, Double, Double>> = emptyList(),
    val set: List<Pair<String, Double>> = emptyList(),
    val replay: File? = null,
    val out: File = File("build/headless"),
    val csvEvery: Double = 1.0,
    val pngEvery: Double = 30.0,
    val linkThreshold: Double = TRAIL_THRESHOLD,
    val profileAnts: Int? = null,
    val detector: Boolean = true,
    val swingWindow: Double = 900.0,
    val baseline: Int? = null,
    val lesion: Boolean = false,
    val seeds: List<Long> = listOf(1, 2, 3),
    val lesionBuild: Double = 300.0,
    val lesionWait: Double = 120.0,
    val lesionDeliveries: Int = 100,
    val lesionTimeout: Double = 300.0,
    val lesionAngle: Double = PI / 4,
    val lesionDistance: Double = 150.0,
    val lesionSustain: Boolean = true,
    val lesionPopulation: Int = 10_000,
) {
    companion object {
        fun parse(args: Array<String>): HeadlessOptions {
            var o = HeadlessOptions()
            var i = 0
            fun value(): String {
                require(i + 1 < args.size) { "Missing value after ${args[i]}" }
                return args[++i]
            }
            fun num(s: String) = s.toDoubleOrNull() ?: throw IllegalArgumentException("Not a number: $s")
            while (i < args.size) {
                o = when (val a = args[i]) {
                    "--help", "-h" -> o.copy(help = true)
                    "--seed" -> o.copy(seed = num(value()).toLong())
                    "--duration" -> o.copy(duration = num(value()))
                    "--grid" -> o.copy(grid = num(value()).toInt())
                    "--food" -> {
                        val v = value()
                        val (pos, at) = if ('@' in v) v.substringBefore('@') to num(v.substringAfter('@')) else v to 0.0
                        val xy = pos.split(',')
                        require(xy.size == 2) { "--food takes X,Y[@S], got $v" }
                        o.copy(food = o.food + Triple(num(xy[0]), num(xy[1]), at))
                    }
                    "--set" -> {
                        val v = value()
                        require('=' in v) { "--set takes KEY=VALUE, got $v" }
                        o.copy(set = o.set + (v.substringBefore('=') to num(v.substringAfter('='))))
                    }
                    "--replay" -> o.copy(replay = File(value()))
                    "--out" -> o.copy(out = File(value()))
                    "--csv-every" -> o.copy(csvEvery = num(value()))
                    "--png-every" -> o.copy(pngEvery = num(value()))
                    "--link-threshold" -> o.copy(linkThreshold = num(value()))
                    "--profile" -> o.copy(profileAnts = num(value()).toInt())
                    "--no-detector" -> o.copy(detector = false)
                    "--swing-window" -> o.copy(swingWindow = num(value()))
                    "--baseline" -> o.copy(baseline = num(value()).toInt())
                    "--lesion" -> o.copy(lesion = true)
                    "--seeds" -> o.copy(seeds = value().split(',').map { num(it).toLong() })
                    "--lesion-build" -> o.copy(lesionBuild = num(value()))
                    "--lesion-wait" -> o.copy(lesionWait = num(value()))
                    "--lesion-deliveries" -> o.copy(lesionDeliveries = num(value()).toInt())
                    "--lesion-timeout" -> o.copy(lesionTimeout = num(value()))
                    "--lesion-angle" -> o.copy(lesionAngle = num(value()))
                    "--lesion-distance" -> o.copy(lesionDistance = num(value()))
                    "--no-lesion-sustain" -> o.copy(lesionSustain = false)
                    "--lesion-population" -> o.copy(lesionPopulation = num(value()).toInt())
                    else -> throw IllegalArgumentException("Unknown option $a")
                }
                i++
            }
            return o
        }
    }

    /** The script for a normal run: settings at tick 0 (then a reset, so start-up settings apply), then the food. */
    fun script(): List<LoggedAction> {
        replay?.let { return ActionLog.read(it) }
        val actions = mutableListOf<LoggedAction>()
        val settings = set.toMutableList()
        profileAnts?.let { n ->
            // The population stays at n for the whole run, and the piles never run out.
            settings += listOf("nest.initialAnts" to n.toDouble(), "nest.fixedPopulation" to n.toDouble(),
                "food.pileAmount" to 500_000.0)
        }
        for ((k, v) in settings) actions += LoggedAction(0, Action.SetParam(k, v))
        if (settings.isNotEmpty()) actions += LoggedAction(0, Action.Reset)
        for ((x, y, at) in food.sortedBy { it.third }) {
            actions += LoggedAction(seconds(at), Action.PlaceFood(x, y))
        }
        return actions
    }
}

/** Seconds to ticks, rounded to the nearest tick. */
fun seconds(s: Double): Long = Math.round(s * World.TICKS_PER_SECOND)
