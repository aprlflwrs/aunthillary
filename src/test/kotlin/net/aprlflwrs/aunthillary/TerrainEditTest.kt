package net.aprlflwrs.aunthillary

import net.aprlflwrs.aunthillary.core.Action
import net.aprlflwrs.aunthillary.core.AntColony
import net.aprlflwrs.aunthillary.core.LoggedAction
import net.aprlflwrs.aunthillary.core.TerrainTool
import net.aprlflwrs.aunthillary.core.World
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The terrain editor's brush (`editTerrain`): rocks, clearing, hills, and what it must never do. */
class TerrainEditTest {
    private fun colony() = AntColony(7, gridSize = 128, terrainSize = 128).apply {
        setParam("terrain.rockCount", 0.0); setParam("terrain.hillHeight", 0.0); apply(Action.Reset)
    }

    @Test
    fun `rock blocks a disc, clear unblocks it`() {
        val c = colony()
        assertFalse(c.terrain.isBlocked(400.0, 400.0))
        c.editTerrain(TerrainTool.ROCK, 400.0, 400.0, 12.0)
        assertTrue(c.terrain.isBlocked(400.0, 400.0))
        assertTrue(c.terrain.isBlocked(409.0, 400.0), "inside the radius")
        assertFalse(c.terrain.isBlocked(420.0, 400.0), "outside the radius")
        c.editTerrain(TerrainTool.CLEAR, 400.0, 400.0, 12.0)
        assertFalse(c.terrain.isBlocked(400.0, 400.0))
    }

    @Test
    fun `rock never walls in the nest`() {
        val c = colony()
        val nest = c.state().nest
        c.editTerrain(TerrainTool.ROCK, nest.x, nest.y, 40.0)
        assertFalse(c.terrain.isBlocked(nest.x, nest.y))
        assertFalse(c.terrain.isBlocked(nest.x + nest.hubRadius - 1, nest.y), "the hub stays open")
        assertTrue(c.terrain.isBlocked(nest.x + 30, nest.y), "beyond the hub it is rock")
    }

    @Test
    fun `raise builds a smooth hill, lower takes it away, never below zero`() {
        val c = colony()
        val before = c.terrain.heightAt(150.0, 150.0)
        val version = c.terrainVersion
        repeat(3) { c.editTerrain(TerrainTool.RAISE, 150.0, 150.0, 20.0) }
        assertNotEquals(version, c.terrainVersion, "the server must resend the terrain")
        val top = c.terrain.heightAt(150.0, 150.0)
        val side = c.terrain.heightAt(160.0, 150.0)
        assertTrue(top > before + 2.5, "three dabs of 1.0 at the centre: $top")
        assertTrue(side in before + 0.1..top - 0.1, "lower towards the rim: $side")
        assertEquals(before, c.terrain.heightAt(175.0, 150.0), 1e-6, "unchanged outside the brush")
        repeat(10) { c.editTerrain(TerrainTool.LOWER, 150.0, 150.0, 20.0) }
        assertEquals(0.0, c.terrain.heightAt(150.0, 150.0), 1e-6)
    }

    @Test
    fun `an ant on newly painted rock walks out`() {
        val c = colony()
        c.placeFood(380.0, 256.0)
        repeat(20 * World.TICKS_PER_SECOND) { c.step() }
        // Paint rock over a band where ants walk, just outside the hub.
        c.editTerrain(TerrainTool.ROCK, 300.0, 256.0, 20.0)
        repeat(10 * World.TICKS_PER_SECOND) { c.step() }
        val buf = net.aprlflwrs.aunthillary.core.AntBuffer()
        c.writeAnts(buf)
        val stuck = (0 until buf.count).count { c.terrain.isBlocked(buf.x[it].toDouble(), buf.y[it].toDouble()) }
        assertEquals(0, stuck, "ants still standing on rock after 10 s")
    }

    @Test
    fun `an edit round-trips through the action log`() {
        val line = LoggedAction(12, Action.EditTerrain(TerrainTool.LOWER, 1.5, 2.25, 8.0)).toLine()
        assertEquals("12 editTerrain lower 1.5 2.25 8.0", line)
        assertEquals(Action.EditTerrain(TerrainTool.LOWER, 1.5, 2.25, 8.0), LoggedAction.parse(line).action)
    }
}
