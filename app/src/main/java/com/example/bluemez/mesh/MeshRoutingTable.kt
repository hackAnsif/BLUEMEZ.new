package com.example.bluemez.mesh

import java.util.concurrent.ConcurrentHashMap

data class RouteEntry(
    val destinationPeerId: String,
    val nextHopPeerId: String,
    val hopCount: Int,
    val routePath: List<String>,
    val discoveredAt: Long,
    val expiresAt: Long
) {
    fun isExpired(now: Long): Boolean = now >= expiresAt
}

/**
 * Loop-free, TTL-bounded mesh routing table supporting multi-hop path selection,
 * route expiration, route refresh, and link-failure invalidation.
 */
class MeshRoutingTable(
    private val routeTtlMs: Long = 5L * 60L * 1000L
) {
    private val routes = ConcurrentHashMap<String, RouteEntry>()

    @Synchronized
    fun updateRoute(
        destinationPeerId: String,
        nextHopPeerId: String,
        hopCount: Int,
        routePath: List<String>,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (destinationPeerId.isBlank() || nextHopPeerId.isBlank() || hopCount <= 0) return false
        val existing = routes[destinationPeerId]
        val newEntry = RouteEntry(
            destinationPeerId = destinationPeerId,
            nextHopPeerId = nextHopPeerId,
            hopCount = hopCount,
            routePath = routePath,
            discoveredAt = now,
            expiresAt = now + routeTtlMs
        )

        if (existing == null || existing.isExpired(now)) {
            routes[destinationPeerId] = newEntry
            return true
        }
        // Prefer strictly fewer hops; if equal hops, refresh with newer/same path
        if (hopCount < existing.hopCount ||
            (hopCount == existing.hopCount && nextHopPeerId == existing.nextHopPeerId) ||
            (hopCount == existing.hopCount && now - existing.discoveredAt > 15_000L)
        ) {
            routes[destinationPeerId] = newEntry
            return true
        }
        return false
    }

    @Synchronized
    fun getRoute(destinationPeerId: String, now: Long = System.currentTimeMillis()): RouteEntry? {
        val entry = routes[destinationPeerId] ?: return null
        if (entry.isExpired(now)) {
            routes.remove(destinationPeerId)
            return null
        }
        return entry
    }

    @Synchronized
    fun getNextHop(destinationPeerId: String, now: Long = System.currentTimeMillis()): String? {
        return getRoute(destinationPeerId, now)?.nextHopPeerId
    }

    @Synchronized
    fun getAllActiveRoutes(now: Long = System.currentTimeMillis()): List<RouteEntry> {
        pruneExpired(now)
        return routes.values.sortedWith(compareBy<RouteEntry> { it.hopCount }.thenBy { it.destinationPeerId })
    }

    @Synchronized
    fun invalidateNextHop(neighborPeerId: String): List<String> {
        val affected = mutableListOf<String>()
        val iter = routes.entries.iterator()
        while (iter.hasNext()) {
            val (dest, entry) = iter.next()
            if (entry.nextHopPeerId == neighborPeerId || dest == neighborPeerId) {
                affected.add(dest)
                iter.remove()
            }
        }
        return affected
    }

    @Synchronized
    fun pruneExpired(now: Long = System.currentTimeMillis()): Int {
        var removed = 0
        val iter = routes.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.isExpired(now)) {
                iter.remove()
                removed++
            }
        }
        return removed
    }

    @Synchronized
    fun clear() {
        routes.clear()
    }
}
