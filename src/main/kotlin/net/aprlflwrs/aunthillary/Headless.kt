package net.aprlflwrs.aunthillary

import kotlin.system.exitProcess

/**
 * Runs the colony without a browser, as fast as the CPU allows, and writes what it did:
 * pheromone images and a metrics CSV (see [usage]). It has three modes:
 *
 *  - **run** (the default): one colony, from a seed and a script of actions (`--food`, `--set`,
 *    or a whole recorded `--replay` log).
 *  - **baseline**: the comparison from the plan's Timeline & Risks. The same script twice at
 *    the same fixed population, once as the colony and once with trail-following off, with
 *    both runs' metrics written side by side.
 *  - **lesion**: the lesion test from the plan. A colony learns where food is, the food is
 *    taken away, and after the trail has faded new food is placed in the same direction.
 *    The run is done twice from the same seed, identical up to the removal; in the second the
 *    heading distribution is flattened at that moment. No ant differs between the two then;
 *    any difference in how fast the colony brings the new food home is the symbol's.
 *
 * Run it with `./gradlew runHeadless --args="..."`.
 *
 * The runner is split across these files, all in this package:
 *  - `Headless.kt`: this entry point and the usage text;
 *  - `HeadlessOptions.kt`: the command line, and the script of actions a run replays;
 *  - `HeadlessRun.kt`: one run, and the trail detector run in step with it;
 *  - `HeadlessMetrics.kt`: what a run measures (the metrics CSV, the comparison's voice
 *    score, population swings) and the pheromone images;
 *  - `Baseline.kt` and `Lesion.kt`: the two experiments.
 */
fun main(args: Array<String>) {
    val options = try {
        HeadlessOptions.parse(args)
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message)
        System.err.println(usage)
        exitProcess(2)
    }
    if (options.help) { println(usage); return }
    when {
        options.lesion -> Lesion(options).run()
        options.baseline != null -> Baseline(options).run()
        else -> HeadlessRun(options).run()
    }
}

private val usage = """
    Usage: runHeadless [options]
      --seed N             random seed (default 1)
      --duration S         simulated seconds to run (default 600)
      --grid N             pheromone grid cells per side (default 512)
      --food X,Y[@S]       place a pile at (X, Y) at S seconds (default 0); repeatable
      --set KEY=VALUE      set a parameter before starting (then the colony resets); repeatable
      --replay FILE        replay a recorded action log instead of --food/--set
      --out DIR            output directory (default build/headless)
      --csv-every S        seconds between metrics rows (default 1)
      --png-every S        seconds between pheromone images, 0 for none (default 30)
      --link-threshold D   food density counted as trail when testing links (default ${TRAIL_THRESHOLD})
      --no-detector        don't run the trail detector (faster; the voice columns stay empty)
      --profile N          hold the population at N ants (fixed-population mode) to profile the tick
      --swing-window S     seconds of history behind the population swing columns (default 900)
      --baseline N         run the script twice at a fixed population of N, as the colony and with
                           trail-following off; writes DIR/colony and DIR/baseline
      --lesion             run the lesion test instead (options below)
      --seeds A,B,...      lesion: seeds to run (default 1,2,3)
      --lesion-build S     lesion: seconds with food before it is removed (default 300)
      --lesion-wait S      lesion: seconds after removal before new food appears (default 120)
      --lesion-deliveries K  lesion: deliveries from the new pile that count as found (default 100)
      --lesion-timeout S   lesion: give up measuring after this many seconds (default 300)
      --lesion-angle A     lesion: direction of the food from the nest, radians (default 0.785)
      --lesion-distance D  lesion: distance of the food from the nest (default 150)
      --no-lesion-sustain  lesion: no second pile opposite to keep the colony fed through the wait
      --lesion-population N  lesion: hold the population at N, 0 for the free economy (default 10000)
""".trimIndent()
