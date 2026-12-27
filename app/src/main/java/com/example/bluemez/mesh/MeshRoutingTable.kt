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
 * Loop-free, TTL-bounded, multi-path mesh routing table supporting automatic relay failover,
 * backup route storage, route expiration, route refresh, and link-failure invalidation.
 *
 * For each destination, stores up to [maxCandidatesPerDestination] distinct next-hop routes
 * ranked by hop count (ascending) and freshness (descending). When an intermediate relay
 * disconnects, [invalidateNextHop] removes only routes traversing that relay and immediately
 * promotes the best surviving alternate path.
 */
class MeshRoutingTable(
    private val routeTtlMs: Long = 5L * 60L * 1000L,
    private val maxCandidatesPerDestination: Int = 4
) {
    private val routes = ConcurrentHashMap<String, MutableList<RouteEntry>>()

    @Synchronized
    fun updateRoute(
        destinationPeerId: String,
        nextHopPeerId: String,
        hopCount: Int,
        routePath: List<String>,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (destinationPeerId.isBlank() || nextHopPeerId.isBlank() || hopCount <= 0) return false
        val candidates = routes.getOrPut(destinationPeerId) { mutableListOf() }
        candidates.removeAll { it.isExpired(now) }

        val previousBest = candidates.firstOrNull()
        val newEntry = RouteEntry(
            destinationPeerId = destinationPeerId,
            nextHopPeerId = nextHopPeerId,
            hopCount = hopCount,
            routePath = routePath,
            discoveredAt = now,
            expiresAt = now + routeTtlMs
        )

        val existingIdx = candidates.indexOfFirst { it.nextHopPeerId == nextHopPeerId }
        val changed: Boolean
        if (existingIdx >= 0) {
            val existing = candidates[existingIdx]
            if (hopCount < existing.hopCount ||
                now - existing.discoveredAt >= 1_000L ||
                existing.routePath != routePath
            ) {
                candidates[existingIdx] = newEntry
                changed = true
            } else {
                changed = false
            }
        } else {
            candidates.add(newEntry)
            changed = true
        }

        // Rank by fewest hops first, then freshest discovery timestamp
        candidates.sortWith(
            compareBy<RouteEntry> { it.hopCount }.thenByDescending { it.discoveredAt }
        )
        while (candidates.size > maxCandidatesPerDestination) {
            candidates.removeAt(candidates.lastIndex)
        }

        val newBest = candidates.firstOrNull()
        return changed || previousBest?.nextHopPeerId != newBest?.nextHopPeerId
    }

    @Synchronized
    fun getRoute(destinationPeerId: String, now: Long = System.currentTimeMillis()): RouteEntry? {
        val candidates = routes[destinationPeerId] ?: return null
        candidates.removeAll { it.isExpired(now) }
        if (candidates.isEmpty()) {
            routes.remove(destinationPeerId)
            return null
        }
        return candidates.first()
    }

    @Synchronized
    fun getAlternateRoutes(destinationPeerId: String, now: Long = System.currentTimeMillis()): List<RouteEntry> {
        val candidates = routes[destinationPeerId] ?: return emptyList()
        candidates.removeAll { it.isExpired(now) }
        if (candidates.isEmpty()) {
            routes.remove(destinationPeerId)
            return emptyList()
        }
        return candidates.toList()
    }

    @Synchronized
    fun getNextHop(destinationPeerId: String, now: Long = System.currentTimeMillis()): String? {
        return getRoute(destinationPeerId, now)?.nextHopPeerId
    }

    @Synchronized
    fun getAllActiveRoutes(now: Long = System.currentTimeMillis()): List<RouteEntry> {
        pruneExpired(now)
        return routes.values
            .mapNotNull { it.firstOrNull() }
            .sortedWith(compareBy<RouteEntry> { it.hopCount }.thenBy { it.destinationPeerId })
    }

    /**
     * Removes every candidate path traversing [neighborPeerId] (either as direct destination,
     * next hop, or intermediate node inside `routePath`). Returns all destinations that were
     * affected — callers can check [getRoute] immediately to see if a backup route was promoted.
     */
    @Synchronized
    fun invalidateNextHop(neighborPeerId: String): List<String> {
        val affected = mutableListOf<String>()
        val iter = routes.entries.iterator()
        while (iter.hasNext()) {
            val (dest, candidates) = iter.next()
            if (dest == neighborPeerId) {
                affected.add(dest)
                iter.remove()
                continue
            }
            val removedAny = candidates.removeAll { entry ->
                entry.nextHopPeerId == neighborPeerId || entry.routePath.contains(neighborPeerId)
            }
            if (removedAny) {
                affected.add(dest)
                if (candidates.isEmpty()) {
                    iter.remove()
                }
            }
        }
        return affected
    }

    @Synchronized
    fun pruneExpired(now: Long = System.currentTimeMillis()): Int {
        var removed = 0
        val iter = routes.entries.iterator()
        while (iter.hasNext()) {
            val candidates = iter.next().value
            val before = candidates.size
            candidates.removeAll { it.isExpired(now) }
            removed += before - candidates.size
            if (candidates.isEmpty()) {
                iter.remove()
            }
        }
        return removed
    }

    @Synchronized
    fun clear() {
        routes.clear()
    }
}
