package com.example.bluemez

import com.example.bluemez.mesh.MeshRoutingTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTableTest {

    @Test
    fun `routing table selects shorter hop path and expires stale routes`() {
        val table = MeshRoutingTable(routeTtlMs = 10_000L)
        val t0 = 1000L

        assertTrue(table.updateRoute("C", "B2", 3, listOf("A", "B1", "B2", "C"), now = t0))
        assertEquals("B2", table.getNextHop("C", now = t0 + 100L))
        assertEquals(3, table.getRoute("C", now = t0 + 100L)?.hopCount)

        // Shorter 2-hop path replaces 3-hop path
        assertTrue(table.updateRoute("C", "B", 2, listOf("A", "B", "C"), now = t0 + 500L))
        assertEquals("B", table.getNextHop("C", now = t0 + 600L))
        assertEquals(2, table.getRoute("C", now = t0 + 600L)?.hopCount)

        // Expires after TTL
        assertNull(table.getRoute("C", now = t0 + 12_000L))
    }

    @Test
    fun `link failure invalidates all routes traversing down neighbor`() {
        val table = MeshRoutingTable()
        table.updateRoute("B", "B", 1, listOf("A", "B"))
        table.updateRoute("C", "B", 2, listOf("A", "B", "C"))
        table.updateRoute("D", "E", 2, listOf("A", "E", "D"))

        val affected = table.invalidateNextHop("B")
        assertTrue(affected.contains("B"))
        assertTrue(affected.contains("C"))
        assertNull(table.getRoute("C"))
        assertEquals("E", table.getNextHop("D"))
    }

    @Test
    fun `multi-path failover promotes backup relay automatically when primary relay fails`() {
        val table = MeshRoutingTable()
        val t0 = 1000L

        // Primary 2-hop path via B, backup 3-hop path via C->X
        assertTrue(table.updateRoute("D", "B", 2, listOf("A", "B", "D"), now = t0))
        assertTrue(table.updateRoute("D", "C", 3, listOf("A", "C", "X", "D"), now = t0 + 50L))

        // Best route must stay shortest hop via B
        assertEquals("B", table.getNextHop("D", now = t0 + 100L))
        assertEquals(2, table.getAlternateRoutes("D", now = t0 + 100L).size)

        // When intermediate relay B disconnects, backup route via C must promote instantaneously!
        val affected = table.invalidateNextHop("B")
        assertTrue(affected.contains("D"))
        assertEquals("C", table.getNextHop("D", now = t0 + 200L))
        assertEquals(3, table.getRoute("D", now = t0 + 200L)?.hopCount)

        // When intermediate node X (inside routePath, not direct neighbor) fails, route via C->X is removed
        table.invalidateNextHop("X")
        assertNull(table.getRoute("D", now = t0 + 300L))
    }
}
