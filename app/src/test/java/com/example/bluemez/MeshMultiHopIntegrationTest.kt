package com.example.bluemez

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.bluemez.crypto.CryptoEngine
import com.example.bluemez.data.BlueMezDatabase
import com.example.bluemez.data.MessageStatus
import com.example.bluemez.mesh.MeshConfigSnapshot
import com.example.bluemez.mesh.MeshRouter
import com.example.bluemez.transport.PeerLink
import com.example.bluemez.transport.StreamPeerLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.PipedInputStream
import java.io.PipedOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MeshMultiHopIntegrationTest {

    private fun createPipePair(nameA: String, nameB: String): Pair<PeerLink, PeerLink> {
        val aToBOut = PipedOutputStream()
        val aToBIn = PipedInputStream(aToBOut, 65536)
        val bToAOut = PipedOutputStream()
        val bToAIn = PipedInputStream(bToAOut, 65536)

        val linkOnA = StreamPeerLink(
            remoteAddress = "00:11:22:33:44:02",
            remoteDeviceName = nameB,
            isOutgoing = true,
            inputStream = bToAIn,
            outputStream = aToBOut
        )
        val linkOnB = StreamPeerLink(
            remoteAddress = "00:11:22:33:44:01",
            remoteDeviceName = nameA,
            isOutgoing = false,
            inputStream = aToBIn,
            outputStream = bToAOut
        )
        return linkOnA to linkOnB
    }

    private suspend fun waitUntil(timeoutMs: Long = 5000L, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            delay(40L)
        }
    }

    @Test
    fun `three-node A-B-C multi-hop discovery E2EE messaging and store-and-forward recovery`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbA = Room.inMemoryDatabaseBuilder(context, BlueMezDatabase::class.java).allowMainThreadQueries().build()
        val dbB = Room.inMemoryDatabaseBuilder(context, BlueMezDatabase::class.java).allowMainThreadQueries().build()
        val dbC = Room.inMemoryDatabaseBuilder(context, BlueMezDatabase::class.java).allowMainThreadQueries().build()

        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeC = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val idA = CryptoEngine.generateIdentity()
        val idB = CryptoEngine.generateIdentity()
        val idC = CryptoEngine.generateIdentity()

        val routerA = MeshRouter(idA, dbA.peerDao(), dbA.messageDao(), dbA.relayQueueDao(), dbA.deduplicationDao(), scopeA)
        val routerB = MeshRouter(idB, dbB.peerDao(), dbB.messageDao(), dbB.relayQueueDao(), dbB.deduplicationDao(), scopeB)
        val routerC = MeshRouter(idC, dbC.peerDao(), dbC.messageDao(), dbC.relayQueueDao(), dbC.deduplicationDao(), scopeC)

        routerA.updateConfig(MeshConfigSnapshot(displayName = "Phone A", requirePeerApproval = false))
        routerB.updateConfig(MeshConfigSnapshot(displayName = "Relay B", relayEnabled = true, requirePeerApproval = false))
        routerC.updateConfig(MeshConfigSnapshot(displayName = "Phone C", requirePeerApproval = false))

        try {
            // Connect A <-> B and B <-> C (A has NO direct link to C!)
            val (linkAB_onA, linkAB_onB) = createPipePair("Phone A", "Relay B")
            val (linkBC_onB, linkBC_onC) = createPipePair("Relay B", "Phone C")

            routerA.attachLink(linkAB_onA)
            routerB.attachLink(linkAB_onB)
            routerB.attachLink(linkBC_onB)
            routerC.attachLink(linkBC_onC)

            // Wait for A to discover C at 2 hops via B
            waitUntil {
                val peerCOnA = dbA.peerDao().getPeer(idC.peerId)
                peerCOnA != null && peerCOnA.hopCount == 2 && peerCOnA.nextHopPeerId == idB.peerId
            }

            val peerCOnA = dbA.peerDao().getPeer(idC.peerId)
            assertNotNull("A should discover C through relay B", peerCOnA)
            assertEquals(2, peerCOnA!!.hopCount)
            assertEquals(idB.peerId, peerCOnA.nextHopPeerId)

            // A sends Malayalam + emoji E2EE message to C
            val malayalamMsg = "നമസ്കാരം BlueMez! 2-hop mesh test 🚀"
            val sentMsg = routerA.sendTextMessage(idC.peerId, malayalamMsg)

            // Wait until C receives & decrypts the message and A receives E2E_ACK
            waitUntil {
                val receivedOnC = dbC.messageDao().getMessage(sentMsg.messageId)
                val statusOnA = dbA.messageDao().getMessage(sentMsg.messageId)?.status
                receivedOnC != null && statusOnA == MessageStatus.DELIVERED
            }

            val receivedOnC = dbC.messageDao().getMessage(sentMsg.messageId)
            assertNotNull("C must receive and decrypt A's multi-hop message", receivedOnC)
            assertEquals(malayalamMsg, receivedOnC!!.body)
            assertEquals(MessageStatus.DELIVERED, dbA.messageDao().getMessage(sentMsg.messageId)?.status)

            // Verify B (relay) NEVER stores plaintext in its relay queue or messages table
            assertEquals(0, dbB.messageDao().getAllQueuedOutgoing().size)
            assertNotNull(dbB.relayQueueDao().getRelayItem("msg-${sentMsg.messageId}"))
            val relayOpaqueBytes = dbB.relayQueueDao().getRelayItem("msg-${sentMsg.messageId}")!!.encodedPacket
            val relayAsString = String(relayOpaqueBytes, Charsets.UTF_8)
            assertFalse("Relay B must never hold plaintext message body", relayAsString.contains("നമസ്കാരം"))

            // Store-and-forward test: B disconnects from C, A sends offline message, B reconnects to C
            linkBC_onB.close()
            linkBC_onC.close()
            waitUntil { routerB.activeConnectionCount() == 1 }

            val queuedMsg = routerA.sendTextMessage(idC.peerId, "Store-and-forward recovery message")
            delay(300L)

            // Reconnect B <-> C
            val (newBC_onB, newBC_onC) = createPipePair("Relay B", "Phone C")
            routerB.attachLink(newBC_onB)
            routerC.attachLink(newBC_onC)

            waitUntil {
                dbC.messageDao().getMessage(queuedMsg.messageId) != null &&
                    dbA.messageDao().getMessage(queuedMsg.messageId)?.status == MessageStatus.DELIVERED
            }

            assertEquals(
                "Store-and-forward recovery message",
                dbC.messageDao().getMessage(queuedMsg.messageId)?.body
            )
            assertTrue(dbA.messageDao().getMessage(queuedMsg.messageId)?.status == MessageStatus.DELIVERED)
        } finally {
            routerA.stopAll()
            routerB.stopAll()
            routerC.stopAll()
            scopeA.cancel()
            scopeB.cancel()
            scopeC.cancel()
            dbA.close()
            dbB.close()
            dbC.close()
        }
    }

    @Test
    fun `four-node diamond automatically fails over when intermediate relay drops and keeps strict message order`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbA = Room.inMemoryDatabaseBuilder(context, BlueMezDatabase::class.java).allowMainThreadQueries().build()
        val dbB = Room.inMemoryDatabaseBuilder(context, BlueMezDatabase::class.java).allowMainThreadQueries().build()
        val dbC = Room.inMemoryDatabaseBuilder(context, BlueMezDatabase::class.java).allowMainThreadQueries().build()
        val dbD = Room.inMemoryDatabaseBuilder(context, BlueMezDatabase::class.java).allowMainThreadQueries().build()

        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeC = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeD = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val idA = CryptoEngine.generateIdentity()
        val idB = CryptoEngine.generateIdentity()
        val idC = CryptoEngine.generateIdentity()
        val idD = CryptoEngine.generateIdentity()

        val routerA = MeshRouter(idA, dbA.peerDao(), dbA.messageDao(), dbA.relayQueueDao(), dbA.deduplicationDao(), scopeA)
        val routerB = MeshRouter(idB, dbB.peerDao(), dbB.messageDao(), dbB.relayQueueDao(), dbB.deduplicationDao(), scopeB)
        val routerC = MeshRouter(idC, dbC.peerDao(), dbC.messageDao(), dbC.relayQueueDao(), dbC.deduplicationDao(), scopeC)
        val routerD = MeshRouter(idD, dbD.peerDao(), dbD.messageDao(), dbD.relayQueueDao(), dbD.deduplicationDao(), scopeD)

        routerA.updateConfig(MeshConfigSnapshot(displayName = "Phone A", requirePeerApproval = false))
        routerB.updateConfig(MeshConfigSnapshot(displayName = "Relay B", relayEnabled = true, requirePeerApproval = false))
        routerC.updateConfig(MeshConfigSnapshot(displayName = "Relay C", relayEnabled = true, requirePeerApproval = false))
        routerD.updateConfig(MeshConfigSnapshot(displayName = "Phone D", requirePeerApproval = false))

        try {
            // Diamond topology: A <-> B <-> D AND A <-> C <-> D
            val (abA, abB) = createPipePair("Phone A", "Relay B")
            val (bdB, bdD) = createPipePair("Relay B", "Phone D")
            val (acA, acC) = createPipePair("Phone A", "Relay C")
            val (cdC, cdD) = createPipePair("Relay C", "Phone D")

            routerA.attachLink(abA)
            routerB.attachLink(abB)
            routerB.attachLink(bdB)
            routerD.attachLink(bdD)
            routerA.attachLink(acA)
            routerC.attachLink(acC)
            routerC.attachLink(cdC)
            routerD.attachLink(cdD)

            // Wait for A and D to discover each other across BOTH relays
            waitUntil {
                dbA.peerDao().getPeer(idD.peerId)?.hopCount == 2 &&
                    dbD.peerDao().getPeer(idA.peerId)?.hopCount == 2
            }
            // Also force a fresh discovery pass once all 4 links are established so backup routes are populated
            routerA.discoverPeersAcrossMesh(idD.peerId, force = true)
            delay(250L)

            // Message 1 from A -> D
            val m1 = routerA.sendTextMessage(idD.peerId, "Msg 1 from A")
            waitUntil {
                dbD.messageDao().getMessage(m1.messageId) != null &&
                    dbA.messageDao().getMessage(m1.messageId)?.status == MessageStatus.DELIVERED
            }
            assertNotNull(dbD.messageDao().getMessage(m1.messageId))

            // Simulate intermediate Relay B dying completely!
            abA.close()
            abB.close()
            bdB.close()
            bdD.close()
            waitUntil { routerA.activeConnectionCount() == 1 && routerD.activeConnectionCount() == 1 }

            // Conversation continues seamlessly through Relay C without user intervention
            val m2 = routerD.sendTextMessage(idA.peerId, "Msg 2 reply from D via C")
            waitUntil { dbA.messageDao().getMessage(m2.messageId) != null }
            val m3 = routerA.sendTextMessage(idD.peerId, "Msg 3 follow-up from A via C")
            waitUntil {
                dbD.messageDao().getMessage(m3.messageId) != null &&
                    dbA.messageDao().getMessage(m3.messageId)?.status == MessageStatus.DELIVERED
            }

            // Verify exact chronological alternating order & alignment flags on BOTH phones
            val onA = listOfNotNull(
                dbA.messageDao().getMessage(m1.messageId),
                dbA.messageDao().getMessage(m2.messageId),
                dbA.messageDao().getMessage(m3.messageId)
            ).sortedBy { it.createdAt }
            assertEquals(listOf("Msg 1 from A", "Msg 2 reply from D via C", "Msg 3 follow-up from A via C"), onA.map { it.body })
            assertEquals(listOf(true, false, true), onA.map { it.isOutgoing })
            assertTrue(onA[0].createdAt < onA[1].createdAt)
            assertTrue(onA[1].createdAt < onA[2].createdAt)

            val onD = listOfNotNull(
                dbD.messageDao().getMessage(m1.messageId),
                dbD.messageDao().getMessage(m2.messageId),
                dbD.messageDao().getMessage(m3.messageId)
            ).sortedBy { it.createdAt }
            assertEquals(listOf("Msg 1 from A", "Msg 2 reply from D via C", "Msg 3 follow-up from A via C"), onD.map { it.body })
            assertEquals(listOf(false, true, false), onD.map { it.isOutgoing })
            assertTrue(onD[0].createdAt < onD[1].createdAt)
            assertTrue(onD[1].createdAt < onD[2].createdAt)
        } finally {
            routerA.stopAll()
            routerB.stopAll()
            routerC.stopAll()
            routerD.stopAll()
            scopeA.cancel()
            scopeB.cancel()
            scopeC.cancel()
            scopeD.cancel()
            dbA.close()
            dbB.close()
            dbC.close()
            dbD.close()
        }
    }
}
