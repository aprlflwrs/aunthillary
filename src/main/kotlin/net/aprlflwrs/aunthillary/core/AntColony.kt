package net.aprlflwrs.aunthillary.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.random.Random

/**
 * The real colony.
 *
 * One tick ([step]), in order:
 *  1. Pick up any parameter changes the server made directly, and log them.
 *  2. **Ants** (oldest index last, swap-removing the dead): each ant ages (dying of old age
 *     past its lifespan), moves one step along its heading (slower on slopes, never into a
 *     blocked cell), then reacts where it lands: a searcher picks up food (if the pile has
 *     yield left this tick; otherwise it stands and waits), homes in on a nearby pile's scent,
 *     or steers by food pheromone, and gives up after a while; a returning ant steers by home
 *     pheromone and a weak pull toward the nest, and on arrival delivers its load (or its
 *     empty-handed report), which is the only thing that changes the heading distribution,
 *     and eats from the store. Then a random turn, the ant burns energy
 *     for the distance it walked and the time that passed (dying of starvation at zero), and
 *     it lays pheromone: home pheromone while searching, food pheromone while carrying,
 *     fading with the time since its trip began.
 *  3. **Pheromone**: both layers evaporate and diffuse.
 *  4. **Everything else**: the nest hatches newborns from the store's surplus over its
 *     reserve (heading drawn from the heading distribution), or, in fixed-population mode,
 *     tops up and culls to the fixed size; it tops the population up to its floor; the
 *     mound's terrain is rebuilt once a second if it grew; and twice a second the symbol
 *     tracker reads the distribution. (The distribution doesn't fade with time: it changes
 *     only when an ant reports at the nest, in step 2.)
 *
 * The economy (see "Nest and food economy" in the plan). Energy E runs from 1 to 0:
 *
 *     dE = −(distance walked) / range − dt / fastingTime
 *
 * At the nest an ant eats min((1 − E) · mealSize, store) and E rises accordingly; at E = 0 it
 * starves. Deliveries are limited per pile to `pileYield` units per second, which is what
 * lets the population settle: once the piles are worked at that rate, more ants only eat
 * more. The nest keeps a reserve of `reserveTime` seconds of what the colony has been eating
 * (a running average) and hatches from the surplus above it at the rate
 *
 *     births per second = (store − reserve) / (hatchCost · hatchTime)
 *
 * so births follow surplus food and nothing else sets the colony's size.
 *
 * Determinism: all randomness comes from [rng], seeded from [seed] on every reset; every tick
 * is exactly [World.DT]; nothing runs on another thread; and every sin, cos, exp, atan2 and
 * sqrt goes through StrictMath, which gives bit-identical results everywhere (Math's versions
 * may differ between the interpreter and JIT-compiled code). With the same seed and the same
 * [log], a colony replays exactly (see [Replayer]).
 *
 * @param gridSize pheromone grid resolution (cells per side). Every rate is in world units,
 *   so changing it should change how the colony looks, not how it behaves.
 * @param terrainSize terrain grid resolution, which is also what the terrain frame sends.
 */
class AntColony(
    val seed: Long,
    val gridSize: Int = 512,
    val terrainSize: Int = 256,
) : Colony {
    override val params = Params()
    val p = ColonyParams(params)

    /** Every outside change, with its tick. Kept across resets so a whole session replays. */
    val log = ActionLog()
    val profile = StageProfile()

    override var tick = 0L
        private set
    override var terrainVersion = 0
        private set

    val nestX = World.SIZE / 2
    val nestY = World.SIZE / 2

    private var rng = Random(seed)
    val grid = PheromoneGrid(gridSize)
    val terrain = Terrain(terrainSize)
    val ants = Ants()
    val headings = HeadingDistribution()
    private val tracker = SymbolTracker()

    class Pile(val id: Int, val x: Double, val y: Double, var amount: Double, val placedTick: Long) {
        /** Units ants may still take this tick (see `food.pileYield`). */
        internal var yieldLeft = 0.0
        /** Units carried away from the pile, and units of those that reached the nest. */
        var pickedUp = 0L
        var delivered = 0L
        /** Tick the pile ran out (or was removed), or −1. */
        var emptiedTick = -1L
    }

    private val pileList = mutableListOf<Pile>()
    /** Every pile placed since the last reset, empty or not, in the order placed. */
    val piles: List<Pile> get() = pileList
    private var nextPileId = 1

    var store = 0.0
        private set
    var moundHeight = 0.0
        private set
    private var appliedMound = 0.0
    /** Fractional births carried over between ticks. */
    private var hatchBudget = 0.0
    /** Running average of food eaten from the store per second. */
    var eatingRate = 0.0
        private set
    private var eatenThisTick = 0.0

    /** Running totals since the last reset, for metrics. */
    var totalDelivered = 0L; private set
    var totalEmptyReturns = 0L; private set
    var totalHatched = 0L; private set
    var totalDied = 0L; private set
    var totalStarved = 0L; private set
    var totalEaten = 0.0; private set

    /**
     * The trail detector's latest voices, set from outside (by the tick loop or the headless runner). The colony never reads them except
     * to fill in each symbol's `voiceIds` and to pass them through in [state]; nothing they
     * contain feeds back into the simulation, so setting them can't affect a replay.
     */
    var voices: List<Voice> = emptyList()

    // Parameter values as of the last check, so changes made straight through [params] (as the
    // server's tick loop does) are noticed and logged before anything else happens.
    private var seenVersion = -1
    private val seenValues = HashMap<String, Double>()

    init {
        markParamsSeen()
        resetInternal()
    }

    // ---- outside actions (each logged with the tick it was applied on) ----

    override fun placeFood(x: Double, y: Double) {
        record(Action.PlaceFood(x, y))
        // Food off the map or on a rock would be unreachable, so it's ignored.
        if (x !in 0.0..World.SIZE || y !in 0.0..World.SIZE || terrain.isBlocked(x, y)) return
        pileList += Pile(nextPileId++, x, y, p.pileAmount.value, tick)
    }

    override fun flood() {
        record(Action.Flood)
        grid.clear()
        val scatter = p.floodScatter.value
        for (i in 0 until ants.count) {
            val a = rng.nextDouble() * 2 * PI
            val d = rng.nextDouble() * scatter
            val nx = (ants.x[i] + d * StrictMath.cos(a)).coerceIn(EDGE, World.SIZE - EDGE)
            val ny = (ants.y[i] + d * StrictMath.sin(a)).coerceIn(EDGE, World.SIZE - EDGE)
            if (!terrain.isBlocked(nx, ny)) { ants.x[i] = nx.toFloat(); ants.y[i] = ny.toFloat() }
            // Everyone heads home, dropping any load, and reports nothing on arrival.
            ants.flags[i] = (Ants.RETURNING or (ants.flags[i].toInt() and Ants.SCOUT)).toByte()
            ants.eventAngle[i] = Float.NaN
            ants.pile[i] = 0
            ants.tripTime[i] = 0f
            ants.strength[i] = 0f
        }
        moundHeight *= p.floodKeep.value
        rebuildTerrain()
    }

    override fun editTerrain(tool: TerrainTool, x: Double, y: Double, radius: Double) {
        record(Action.EditTerrain(tool, x, y, radius))
        if (x !in 0.0..World.SIZE || y !in 0.0..World.SIZE) return
        // Rocks keep out of the nest's hub, so the colony can never be walled in.
        terrain.paint(
            tool, x, y, radius.coerceIn(1.0, MAX_BRUSH), p.brushHeight.value, p.editMaxHeight.value,
            nestX, nestY, p.hubRadius.value,
        )
        rebuildTerrain()
    }

    override fun reset() {
        record(Action.Reset)
        resetInternal()
    }

    /** Takes pile [id] away at once. */
    fun removeFood(id: Int) {
        record(Action.RemoveFood(id))
        pileList.firstOrNull { it.id == id }?.let { pile ->
            if (pile.amount > 0) { pile.amount = 0.0; pile.emptiedTick = tick }
        }
    }

    /** The lesion: forgets the heading distribution, so newborns head evenly until it relearns. */
    fun flattenHeadings() {
        record(Action.FlattenHeadings)
        headings.clear()
    }

    /** Same as `params.set`, but logged at once rather than at the next step. */
    fun setParam(key: String, value: Double) {
        syncParams()
        params.set(key, value)
        syncParams()
    }

    fun apply(action: Action) = when (action) {
        is Action.PlaceFood -> placeFood(action.x, action.y)
        Action.Flood -> flood()
        Action.Reset -> reset()
        is Action.SetParam -> setParam(action.key, action.value)
        is Action.RemoveFood -> removeFood(action.id)
        Action.FlattenHeadings -> flattenHeadings()
        is Action.EditTerrain -> editTerrain(action.tool, action.x, action.y, action.radius)
    }

    private fun record(action: Action) {
        syncParams() // a parameter changed before this action must be logged before it
        log.add(tick, action)
    }

    private fun syncParams() {
        if (params.version == seenVersion) return
        for (info in params.specs()) {
            val seen = seenValues[info.key]
            if (seen == null) {
                // Declared after the colony was built (the trail detector declares its own
                // parameters in this registry): not a change, so not logged.
                seenValues[info.key] = info.value
            } else if (seen != info.value) {
                log.add(tick, Action.SetParam(info.key, info.value))
                seenValues[info.key] = info.value
            }
        }
        seenVersion = params.version
    }

    private fun markParamsSeen() {
        for (info in params.specs()) seenValues[info.key] = info.value
        seenVersion = params.version
    }

    private fun resetInternal() {
        rng = Random(seed)
        tick = 0
        grid.clear()
        ants.clear()
        headings.clear()
        tracker.clear()
        pileList.clear()
        nextPileId = 1
        store = p.initialStore.value
        moundHeight = 0.0
        hatchBudget = 0.0
        eatingRate = 0.0; eatenThisTick = 0.0
        totalDelivered = 0; totalEmptyReturns = 0; totalHatched = 0; totalDied = 0
        totalStarved = 0; totalEaten = 0.0
        voices = emptyList()
        terrain.generate(
            rng, p.hillHeight.value, p.hillScale.value, p.rockCount.value.toInt(), p.rockRadius.value,
            nestX, nestY, p.rockClearance.value,
        )
        if (p.nestRing.value >= 0.5) {
            val outer = p.ringRadius.value + p.ringThickness.value
            terrain.addNestRing(
                rng, nestX, nestY, p.ringRadius.value, p.ringThickness.value, p.ringGates.value.toInt(),
                p.gateWidth.value, p.gateJitter.value, clearTo = outer + 2 * p.rockRadius.value,
                ridgeHeight = p.ridgeHeight.value,
            )
        }
        rebuildTerrain()
        // The first ants have random ages, so they don't all die in the same moment.
        repeat(p.initialAnts.value.toInt().coerceAtMost(p.populationCap.value.toInt())) {
            val i = hatch()
            ants.age[i] = (rng.nextDouble() * ants.lifespan[i]).toFloat()
        }
        // Start the eating-rate average where these ants would be if they walked all the time,
        // rather than at 0, so the whole initial store doesn't count as surplus and hatch a
        // burst of ants that then starve.
        val perAnt = (p.speed.value / p.range.value + 1 / p.fastingTime.value) * p.mealSize.value
        eatingRate = ants.count * perAnt
    }

    private fun rebuildTerrain() {
        terrain.applyMound(nestX, nestY, moundHeight, p.moundRadius.value)
        appliedMound = moundHeight
        terrainVersion++
    }

    // ---- the tick ----

    override fun step() {
        syncParams()
        val t0 = System.nanoTime()
        stepAnts()
        val t1 = System.nanoTime()
        grid.update(World.DT, p.evaporation.value, p.diffusion.value, p.cutoff.value)
        val t2 = System.nanoTime()
        stepNest()
        tick++
        if (tick % SYMBOL_EVERY == 0L) {
            tracker.update(headingShares(), tick, p.symbolAppear.value, p.symbolDisappear.value)
        }
        val t3 = System.nanoTime()
        profile.ticks++
        profile.antsNanos += t1 - t0
        profile.pheromoneNanos += t2 - t1
        profile.otherNanos += t3 - t2
    }

    /**
     * Steps every ant once (stage 2 in the class comment). Each ant goes through the same
     * phases in order: [ageOrDie], then 1. [move], 2. [react], 3. [wander], 4. [starves] and
     * 5. [layPheromone]. Its working values travel between them in [walker] and are written
     * back at the end.
     *
     * The order of the phases, and of the random draws within them, is part of the colony's
     * behavior: moving a draw changes every run that comes after it (see "Determinism" above).
     */
    private fun stepAnts() {
        val r = AntRates(p)
        // Each pile can give up to pileYield units a second, no more than one tick's worth at a time.
        for (pile in pileList) pile.yieldLeft = minOf(pile.yieldLeft + r.yieldPerTick, r.yieldPerTick + 1)
        val active = pileList.filter { it.amount > 0 }
        val w = walker

        // Oldest index last: a dead ant is swap-removed, and the last ant, which moves into its
        // slot, has already been updated this tick.
        var i = ants.count - 1
        while (i >= 0) {
            if (ageOrDie(i, r)) { i--; continue }
            w.begin(ants, i)
            move(w, r)
            react(i, w, r, active)
            wander(w, r)
            if (starves(i, w, r)) { i--; continue }
            layPheromone(i, w, r)
            w.end(ants, i)
            i--
        }
    }

    /**
     * Time passes for ant [i]: it ages, its trip clock runs, and the strength of the pheromone
     * it lays fades. Returns true if it died of old age (and was removed).
     */
    private fun ageOrDie(i: Int, r: AntRates): Boolean {
        val age = ants.age[i] + r.dt.toFloat()
        if (age >= ants.lifespan[i]) {
            ants.remove(i)
            totalDied++
            return true
        }
        ants.age[i] = age
        ants.tripTime[i] += r.dt.toFloat()
        ants.strength[i] *= r.fadeKeep
        return false
    }

    /**
     * 1. One step along the heading: slower on slopes, bouncing off the world's edge, and
     * never into a blocked cell (bumping into a rock, it stays put and turns away instead).
     */
    private fun move(w: Walker, r: AntRates) {
        val step = r.speedDt / (1 + r.slope * abs(terrain.grade(w.x0, w.y0, w.c, w.s)))
        var x = w.x0 + w.c * step
        var y = w.y0 + w.s * step
        if (x < EDGE || x > World.SIZE - EDGE) { w.h = PI - w.h; x = x.coerceIn(EDGE, World.SIZE - EDGE) }
        if (y < EDGE || y > World.SIZE - EDGE) { w.h = -w.h; y = y.coerceIn(EDGE, World.SIZE - EDGE) }
        // An ant already standing on rock (the terrain editor painted it there) may walk on, so it
        // can get out; otherwise it would turn on the spot forever. The second check runs only
        // when the step lands on rock, so a colony without edits behaves exactly as before.
        if (terrain.isBlocked(x, y) && !terrain.isBlocked(w.x0, w.y0)) {
            // Stay put and turn somewhere between a right angle and right round.
            x = w.x0; y = w.y0
            val side = if (rng.nextBoolean()) 1 else -1
            w.h += side * (PI / 2 + rng.nextDouble() * PI / 2)
        }
        w.x = x
        w.y = y
    }

    /** 2. React to where the step landed, depending on what the ant is doing. */
    private fun react(i: Int, w: Walker, r: AntRates, active: List<Pile>) {
        w.toNestX = nestX - w.x
        w.toNestY = nestY - w.y
        w.nestD2 = w.toNestX * w.toNestX + w.toNestY * w.toNestY
        val searching = w.flags and Ants.RETURNING == 0
        when {
            searching && ants.energy[i] * r.range < r.returnSafety * StrictMath.sqrt(w.nestD2) + r.returnMargin ->
                turnBackHungry(i, w)
            searching -> search(i, w, r, active)
            w.nestD2 < r.nest2 -> arriveHome(i, w, r)
            else -> headHome(w, r)
        }
    }

    /**
     * A searcher with just enough energy left to get home turns back to eat. This says nothing
     * about the direction it searched, so it won't count against it on arrival.
     */
    private fun turnBackHungry(i: Int, w: Walker) {
        w.flags = (w.flags and Ants.SCOUT) or Ants.RETURNING
        ants.eventAngle[i] = Float.NaN
        ants.tripTime[i] = 0f
        w.h += PI
    }

    /**
     * A searcher. The scent of a nearby pile beats everything else: within reach it picks up
     * food (or waits, if the pile is giving out all it can this tick); within scent it homes in.
     * Away from any pile it explores.
     */
    private fun search(i: Int, w: Walker, r: AntRates, active: List<Pile>) {
        var near: Pile? = null
        var nearD2 = r.scent2
        for (pile in active) {
            val dx = pile.x - w.x
            val dy = pile.y - w.y
            val d2 = dx * dx + dy * dy
            if (d2 < nearD2 && pile.amount > 0) { near = pile; nearD2 = d2 }
        }
        when {
            near == null -> explore(i, w, r)
            nearD2 < r.pickup2 && near.yieldLeft < minOf(1.0, near.amount) -> waitAtBusyPile(i, w, r, near)
            nearD2 < r.pickup2 -> pickUp(i, w, near)
            else -> homeInOnScent(i, w, r, near)
        }
    }

    /**
     * The pile is being worked as fast as it can be: wait at it, if it was already within reach
     * before this step, rather than walking about; give up once the trip has taken too long.
     */
    private fun waitAtBusyPile(i: Int, w: Walker, r: AntRates, pile: Pile) {
        val bx = pile.x - w.x0
        val by = pile.y - w.y0
        if (bx * bx + by * by < r.pickup2) { w.x = w.x0; w.y = w.y0 }
        if (w.tripTime > r.giveUp) { w.flags = leaveCrowd(i, w.flags); w.h += PI }
    }

    /** Takes one unit from [pile] and turns round, back the way it came, now carrying food. */
    private fun pickUp(i: Int, w: Walker, pile: Pile) {
        val load = minOf(1.0, pile.amount)
        pile.yieldLeft -= load
        pile.amount -= load
        pile.pickedUp++
        if (pile.amount <= 0) { pile.amount = 0.0; pile.emptiedTick = tick }
        w.flags = (w.flags and Ants.SCOUT) or Ants.RETURNING or Ants.CARRYING
        ants.pile[i] = pile.id
        // The direction the food came from, seen from the nest: what the delivery will vote for.
        ants.eventAngle[i] = StrictMath.atan2(pile.y - nestY, pile.x - nestX).toFloat()
        ants.tripTime[i] = 0f
        ants.strength[i] = 1f
        w.h += PI
    }

    /** Turns toward [pile]'s scent, at most `scentTurnRate`; gives up if the trip has taken too long. */
    private fun homeInOnScent(i: Int, w: Walker, r: AntRates, pile: Pile) {
        val tx = pile.x - w.x
        val ty = pile.y - w.y
        val diff = StrictMath.atan2(w.c * ty - w.s * tx, w.c * tx + w.s * ty)
        w.h += diff.coerceIn(-r.scentTurn, r.scentTurn)
        if (w.tripTime > r.giveUp) { w.flags = leaveCrowd(i, w.flags); w.h += PI }
    }

    /**
     * No pile nearby: follow food pheromone (outside the hub, with a chance set by the ant's
     * fidelity) and drift back toward the preferred heading. After `giveUpTime` it turns home
     * empty-handed, and its arrival will count against the direction it searched.
     */
    private fun explore(i: Int, w: Walker, r: AntRates) {
        if (r.follow && w.nestD2 > r.hub2) {
            w.h += steer(grid.food, w, r, ants.fidelity[i].toDouble())
        }
        // A gentle drift back toward its preferred heading: sin(preferred − heading).
        w.h += r.headingPull * (ants.prefSin[i] * w.c - ants.prefCos[i] * w.s)
        if (w.tripTime > r.giveUp) {
            w.flags = (w.flags and Ants.SCOUT) or Ants.RETURNING
            ants.eventAngle[i] = StrictMath.atan2(w.y - nestY, w.x - nestX).toFloat()
            ants.tripTime[i] = 0f
            w.h += PI
        }
    }

    /**
     * A returning ant reaches the nest. It delivers its load (or reports its empty-handed trip),
     * which is the only thing that changes the heading distribution; eats; and heads back out.
     */
    private fun arriveHome(i: Int, w: Walker, r: AntRates) {
        val angle = ants.eventAngle[i].toDouble()
        val carried = w.flags and Ants.CARRYING != 0
        if (carried) {
            deliver(ants.pile[i])
            if (!angle.isNaN()) headings.recordDelivery(angle, r.capacity)
        } else if (!angle.isNaN()) {
            headings.recordEmpty(angle, r.emptyWeight)
            totalEmptyReturns++
        }
        eat(i, r.mealSize)
        w.flags = w.flags and Ants.SCOUT
        ants.pile[i] = 0
        ants.eventAngle[i] = Float.NaN
        ants.tripTime[i] = 0f
        ants.strength[i] = 1f
        // Recruitment at meals: an ant that came home without food draws a fresh preferred
        // heading from the distribution, the same way a newborn does, and sets off that way.
        // A forager that brought food keeps its heading and goes back the way it came: it
        // has just found food there, and the distribution would mostly send it there anyway.
        if (!carried && rng.nextDouble() < r.recruitShare) {
            val pref = headings.sample(rng, r.randomShare, r.prior)
            ants.prefCos[i] = StrictMath.cos(pref).toFloat()
            ants.prefSin[i] = StrictMath.sin(pref).toFloat()
            w.h = pref
        } else {
            w.h += PI
        }
    }

    /** Returning: follow home pheromone, with a weak pull toward the nest as a backup. */
    private fun headHome(w: Walker, r: AntRates) {
        if (r.follow && w.nestD2 > r.hub2) {
            w.h += steer(grid.home, w, r, 1.0)
        }
        w.h += r.nestPull * (w.c * w.toNestY - w.s * w.toNestX) / StrictMath.sqrt(w.nestD2) // sin(toward nest − heading)
    }

    /** 3. A small random turn. */
    private fun wander(w: Walker, r: AntRates) {
        w.h += (rng.nextDouble() * 2 - 1) * r.wanderAmp
    }

    /**
     * 4. Hunger: energy falls with the distance walked and with time. Returns true if ant [i]
     * starved (and was removed; any load it carried is lost).
     */
    private fun starves(i: Int, w: Walker, r: AntRates): Boolean {
        val dx = w.x - w.x0
        val dy = w.y - w.y0
        val walked = if (dx == 0.0 && dy == 0.0) 0.0 else StrictMath.sqrt(dx * dx + dy * dy)
        val energy = ants.energy[i] - (walked * r.walkBurn).toFloat() - r.timeBurn
        if (energy <= 0f) {
            ants.remove(i)
            totalDied++
            totalStarved++
            return true
        }
        ants.energy[i] = energy
        return false
    }

    /** 5. Lay pheromone: each layer is laid by the ants not following it. */
    private fun layPheromone(i: Int, w: Walker, r: AntRates) {
        if (w.flags and Ants.RETURNING == 0) {
            grid.deposit(grid.home, w.x, w.y, r.homeDep * ants.strength[i])
        } else if (w.flags and Ants.CARRYING != 0) {
            grid.deposit(grid.food, w.x, w.y, r.foodDep * ants.strength[i])
        }
    }

    /**
     * Samples [layer] at the center of three forward cones (straight ahead, and `sensorAngle`
     * to either side, `sensorDistance` ahead of where the ant now stands, along its heading at
     * the start of the tick) and returns the turn toward the strongest, taken with probability
     * [chance]. No turn if ahead is strongest or nothing passes `followThreshold`.
     */
    private fun steer(layer: FloatArray, w: Walker, r: AntRates, chance: Double): Double {
        val x = w.x; val y = w.y; val c = w.c; val s = w.s
        val sd = r.sd; val ca = r.ca; val sa = r.sa
        val ahead = grid.sample(layer, x + sd * c, y + sd * s)
        val left = grid.sample(layer, x + sd * (c * ca - s * sa), y + sd * (s * ca + c * sa))
        val right = grid.sample(layer, x + sd * (c * ca + s * sa), y + sd * (s * ca - c * sa))
        if (maxOf(ahead, left, right) <= r.threshold) return 0.0
        if (chance < 1.0 && rng.nextDouble() >= chance) return 0.0
        return when {
            left > ahead && left >= right -> r.turn
            right > ahead && right > left -> -r.turn
            else -> 0.0
        }
    }

    private fun deliver(pileId: Int) {
        totalDelivered++
        pileList.firstOrNull { it.id == pileId }?.let { it.delivered++ }
        store += 1
        moundHeight = minOf(moundHeight + p.moundGrowth.value, p.moundMax.value)
    }

    /**
     * Ant [i] gives up waiting at a pile that is being worked as fast as it yields (the give-up
     * timer keeps running inside a pile's scent) and heads home empty-handed. It found food, so
     * its trip doesn't count against the direction. Returns the new flags.
     */
    private fun leaveCrowd(i: Int, flags: Int): Int {
        ants.eventAngle[i] = Float.NaN
        ants.tripTime[i] = 0f
        return (flags and Ants.SCOUT) or Ants.RETURNING
    }

    /** Ant [i] is at the nest: it eats from the store until full, or until the store is empty. */
    private fun eat(i: Int, mealSize: Double) {
        val want = (1.0 - ants.energy[i]) * mealSize
        val meal = minOf(want, store)
        if (meal <= 0) return
        store -= meal
        eatenThisTick += meal
        totalEaten += meal
        ants.energy[i] = minOf(1.0, ants.energy[i] + meal / mealSize).toFloat()
    }

    private fun stepNest() {
        val dt = World.DT
        val cap = p.populationCap.value.toInt()
        val fixed = p.fixedPopulation.value.toInt()

        // How fast the colony has been eating: a running average with time constant eatingAverage.
        val k = 1 - StrictMath.exp(-dt / p.eatingAverage.value)
        eatingRate += (eatenThisTick / dt - eatingRate) * k
        eatenThisTick = 0.0

        if (fixed > 0) {
            // Fixed-population mode: exactly `fixed` ants, whatever the food. Newborns are free
            // and cost the store nothing; the culled are chosen at random.
            val target = minOf(fixed, cap)
            while (ants.count < target) hatch()
            while (ants.count > target) { ants.remove(rng.nextInt(ants.count)); totalDied++ }
            hatchBudget = 0.0
        } else {
            // Births from surplus only: the store beyond a reserve of reserveTime seconds of eating
            // is turned into ants over about hatchTime seconds. Newborns pay hatchCost, which
            // includes their first full meal.
            val cost = p.hatchCost.value
            val reserve = eatingRate * p.reserveTime.value
            val surplus = store - reserve
            if (surplus > 0 && cost > 0) {
                hatchBudget += surplus / (cost * p.hatchTime.value) * dt
                while (hatchBudget >= 1 && store - cost >= reserve && ants.count < cap) {
                    hatch()
                    store -= cost
                    hatchBudget -= 1
                }
                // Don't bank births through a lean spell: at most one is carried to the next tick.
                hatchBudget = hatchBudget.coerceAtMost(1.0)
            } else {
                hatchBudget = 0.0
            }
        }
        // The floor: a colony that has shrunk this far is topped up for free, so it never dies out.
        val floor = minOf(p.populationFloor.value.toInt(), cap)
        while (ants.count < floor) hatch()

        // The mound's terrain is rebuilt at most once a second (on whole-second ticks).
        if ((tick + 1) % World.TICKS_PER_SECOND == 0L && moundHeight != appliedMound) rebuildTerrain()
    }

    /** Adds one newborn at the nest and returns its index. */
    private fun hatch(): Int {
        val i = ants.add()
        val pref = headings.sample(rng, p.randomShare.value, p.headingPrior.value)
        val scout = rng.nextDouble() < p.scoutShare.value
        val base = if (scout) p.scoutFidelity.value else p.foragerFidelity.value
        val fidelity = (base + (rng.nextDouble() * 2 - 1) * p.fidelityJitter.value).coerceIn(0.0, 1.0)
        val r = rng.nextDouble() * p.nestRadius.value
        val a = rng.nextDouble() * 2 * PI
        val jitter = p.lifespanJitter.value
        ants.x[i] = (nestX + r * StrictMath.cos(a)).toFloat()
        ants.y[i] = (nestY + r * StrictMath.sin(a)).toFloat()
        ants.heading[i] = pref.toFloat()
        ants.prefCos[i] = StrictMath.cos(pref).toFloat()
        ants.prefSin[i] = StrictMath.sin(pref).toFloat()
        ants.fidelity[i] = fidelity.toFloat()
        ants.flags[i] = (if (scout) Ants.SCOUT else 0).toByte()
        ants.tripTime[i] = 0f
        ants.strength[i] = 1f
        ants.age[i] = 0f
        ants.energy[i] = 1f
        ants.lifespan[i] = (p.lifespan.value * (1 + (rng.nextDouble() * 2 - 1) * jitter)).toFloat()
        ants.eventAngle[i] = Float.NaN
        ants.pile[i] = 0
        totalHatched++
        return i
    }

    // ---- reading the colony ----

    val population get() = ants.count

    fun headingShares(): DoubleArray = headings.shares(p.randomShare.value, p.headingPrior.value)

    override fun writeAnts(out: AntBuffer) {
        val n = ants.count
        out.ensureCapacity(n)
        out.count = n
        ants.x.copyInto(out.x, endIndex = n)
        ants.y.copyInto(out.y, endIndex = n)
        ants.heading.copyInto(out.heading, endIndex = n)
        ants.flags.copyInto(out.flags, endIndex = n)
    }

    override fun pheromone(): PheromoneView = grid.view()

    override fun terrain(): TerrainView = terrain.view()

    fun symbols(): List<Symbol> = tracker.symbols.map { t ->
        Symbol(
            id = t.id, direction = t.direction, width = t.width, strength = t.strength, bornTick = t.bornTick,
            // A voice belongs to a symbol when its food pile lies in one of the symbol's bins, seen from the nest.
            voiceIds = voices.filter { v ->
                val pile = pileList.firstOrNull { it.id == v.foodId } ?: return@filter false
                HeadingDistribution.binOf(StrictMath.atan2(pile.y - nestY, pile.x - nestX)) in t.bins
            }.map { it.id },
        )
    }

    override fun state(): ColonyState {
        val linger = (p.emptyLinger.value * World.TICKS_PER_SECOND).toLong()
        return ColonyState(
            tick = tick,
            nest = Nest(nestX, nestY, p.hubRadius.value, store, ants.count, moundHeight),
            food = pileList.filter { it.amount > 0 || tick - it.emptiedTick <= linger }
                .map { FoodPile(it.id, it.x, it.y, it.amount) },
            voices = voices,
            symbols = symbols(),
            headings = headingShares().toList(),
        )
    }

    /**
     * A hash of the colony's whole state (ants, both pheromone layers, the store, mound, piles,
     * heading weights and symbols), bit for bit. Two colonies with the same fingerprint at the
     * same tick are, for every practical purpose, identical.
     */
    fun fingerprint(): Long {
        var h = -0x340d631b7bdddcdbL // FNV-1a offset basis
        fun mix(v: Long) { h = (h xor v) * 0x100000001b3L }
        fun mixF(v: Float) = mix(java.lang.Float.floatToRawIntBits(v).toLong())
        fun mixD(v: Double) = mix(java.lang.Double.doubleToRawLongBits(v))
        mix(tick); mix(ants.count.toLong())
        for (i in 0 until ants.count) {
            mixF(ants.x[i]); mixF(ants.y[i]); mixF(ants.heading[i]); mix(ants.flags[i].toLong())
            mixF(ants.fidelity[i]); mixF(ants.prefCos[i]); mixF(ants.tripTime[i]); mixF(ants.strength[i])
            mixF(ants.age[i]); mixF(ants.lifespan[i]); mixF(ants.energy[i]); mixF(ants.eventAngle[i]); mix(ants.pile[i].toLong())
        }
        for (v in grid.food) mixF(v)
        for (v in grid.home) mixF(v)
        for (v in terrain.heights) mixF(v)
        mixD(store); mixD(moundHeight); mixD(hatchBudget); mixD(eatingRate)
        for (pile in pileList) { mix(pile.id.toLong()); mixD(pile.amount); mix(pile.delivered) }
        for (w in headings.weightsCopy()) mixD(w)
        for (s in tracker.symbols) { mix(s.id.toLong()); mixD(s.direction); mixD(s.strength) }
        return h
    }

    /**
     * One ant's working values while [stepAnts] updates it: read from the arrays by [begin],
     * changed by each phase, and written back by [end]. A single instance is reused for every
     * ant, so the tick allocates nothing per ant.
     */
    private class Walker {
        /** Where the ant stood at the start of the tick, and where it is now. */
        var x0 = 0.0; var y0 = 0.0
        var x = 0.0; var y = 0.0
        /** Its heading, which every phase may turn. */
        var h = 0.0
        /** Cosine and sine of the heading at the start of the tick: the step and the sensors use these. */
        var c = 0.0; var s = 0.0
        var flags = 0
        /** Seconds since its trip began, as of this tick (before any phase resets it). */
        var tripTime = 0f
        /** From the ant to the nest, after its step. */
        var toNestX = 0.0; var toNestY = 0.0; var nestD2 = 0.0

        fun begin(ants: Ants, i: Int) {
            h = ants.heading[i].toDouble()
            c = StrictMath.cos(h)
            s = StrictMath.sin(h)
            flags = ants.flags[i].toInt()
            x0 = ants.x[i].toDouble(); y0 = ants.y[i].toDouble()
            x = x0; y = y0
            tripTime = ants.tripTime[i]
        }

        fun end(ants: Ants, i: Int) {
            ants.x[i] = x.toFloat()
            ants.y[i] = y.toFloat()
            ants.heading[i] = HeadingDistribution.wrap(h).toFloat()
            ants.flags[i] = flags.toByte()
        }
    }

    private val walker = Walker()

    /**
     * The parameters [stepAnts] uses, read once per tick and turned into per-tick amounts
     * (most rates are per second; see the Interfaces section of the plan).
     */
    private class AntRates(p: ColonyParams) {
        val dt = World.DT
        val speedDt = p.speed.value * dt
        // Uniform noise in ±a has standard deviation a/√3; this makes it wander·√dt per tick.
        val wanderAmp = p.wander.value * StrictMath.sqrt(3 * dt)
        val turn = p.turnRate.value * dt
        val sd = p.sensorDistance.value
        val ca = StrictMath.cos(p.sensorAngle.value)
        val sa = StrictMath.sin(p.sensorAngle.value)
        val follow = p.followTrails.value >= 0.5
        val threshold = p.followThreshold.value
        val headingPull = p.headingPull.value * dt
        val nestPull = p.nestPull.value * dt
        val giveUp = p.giveUpTime.value.toFloat()
        val fadeKeep = StrictMath.exp(-dt / p.depositFade.value).toFloat()
        val homeDep = p.homeDeposit.value * dt
        val foodDep = p.foodDeposit.value * dt
        val slope = p.slopePenalty.value
        val hub2 = p.hubRadius.value * p.hubRadius.value
        val nest2 = p.nestRadius.value * p.nestRadius.value
        val pickup2 = p.pickupRadius.value * p.pickupRadius.value
        val scent2 = p.scentRadius.value * p.scentRadius.value
        val scentTurn = p.scentTurnRate.value * dt
        val emptyWeight = p.emptyWeight.value
        val capacity = p.headingCapacity.value
        val recruitShare = p.recruitShare.value
        val randomShare = p.randomShare.value
        val prior = p.headingPrior.value
        val range = p.range.value
        val walkBurn = 1.0 / range
        val returnSafety = p.returnSafety.value
        val returnMargin = p.returnMargin.value
        val timeBurn = (dt / p.fastingTime.value).toFloat()
        val mealSize = p.mealSize.value
        val yieldPerTick = p.pileYield.value * dt
    }

    companion object {
        /** The symbol tracker runs every this many ticks (twice a second). */
        const val SYMBOL_EVERY = 15L

        /** Ants keep this far inside the world's edge. */
        private const val EDGE = 0.5
        /** The terrain editor's largest brush radius, in world units. */
        const val MAX_BRUSH = 60.0
    }
}
