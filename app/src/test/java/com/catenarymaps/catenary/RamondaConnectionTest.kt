package com.catenarymaps.catenary

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test

class RamondaConnectionTest {
    private class FakeSocket(
        private val originalRequest: Request,
        private val listener: WebSocketListener
    ) : WebSocket {
        val sent = mutableListOf<String>()
        var cancelled = false
        override fun request() = originalRequest
        override fun queueSize() = 0L
        override fun send(text: String): Boolean {
            sent.add(text)
            return !cancelled
        }
        override fun send(bytes: ByteString) = !cancelled
        override fun close(code: Int, reason: String?) = true
        override fun cancel() { cancelled = true }

        fun open() = listener.onOpen(
            this,
            Response.Builder().request(originalRequest).protocol(Protocol.HTTP_1_1)
                .code(101).message("Switching Protocols").build()
        )

        fun full(id: String) = listener.onMessage(
            this,
            """{"type":"nearby_departures","request_id":"$id","phase":"full","complete":true,"data":{}}"""
        )

        fun frame(text: String) = listener.onMessage(this, text)

        fun fail() = listener.onFailure(this, IOException("disconnected"), null)
    }

    private class FakeFactory : WebSocket.Factory {
        val sockets = mutableListOf<FakeSocket>()
        override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket =
            FakeSocket(request, listener).also(sockets::add)
    }

    private fun payload(id: String) = """{"type":"nearby_departures","request_id":"$id","lat":1,"lon":2}"""

    @Test
    fun consecutiveQueriesReusePrewarmedSocketAlongsideTripSubscriptions() = runBlocking {
        val factory = FakeFactory()
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val connection = RamondaConnection(factory, scope)
        try {
            connection.init()
            val socket = factory.sockets.single()
            val first = Channel<NearbyDepartureMessage>(Channel.BUFFERED)
            connection.requestNearby("first", payload("first"), first).join()
            assertTrue(socket.sent.isEmpty())
            socket.open()
            assertEquals(listOf(payload("first")), socket.sent)
            val trip = RamondaTripIdentity("feed", "trip")
            connection.subscribe(trip)
            socket.full("first")
            assertEquals("first", first.tryReceive().getOrThrow().requestId)
            assertTrue(first.tryReceive().isClosed)
            connection.cancelNearby("first").join()

            val second = Channel<NearbyDepartureMessage>(Channel.BUFFERED)
            connection.requestNearby("second", payload("second"), second).join()
            assertEquals(1, factory.sockets.size)
            assertEquals(payload("second"), socket.sent.last())
            socket.full("second")
            assertEquals("second", second.tryReceive().getOrThrow().requestId)
            assertTrue(socket.sent.any { it.contains("subscribe_trip") })
            assertFalse(socket.cancelled)
            connection.unsubscribe(trip)
            assertFalse(socket.cancelled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun staleFramesAndOldCollectorCancellationCannotAffectReplacement() = runBlocking {
        val factory = FakeFactory()
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val connection = RamondaConnection(factory, scope)
        try {
            connection.init()
            val socket = factory.sockets.single()
            socket.open()
            val first = Channel<NearbyDepartureMessage>(Channel.BUFFERED)
            val second = Channel<NearbyDepartureMessage>(Channel.BUFFERED)
            connection.requestNearby("first", payload("first"), first).join()
            connection.requestNearby("second", payload("second"), second).join()
            assertTrue(first.tryReceive().exceptionOrNull() is CancellationException)
            connection.cancelNearby("first").join()
            assertEquals(payload("second"), socket.sent.last())
            socket.full("first")
            assertTrue(second.tryReceive().isFailure)
            connection.cancelNearby("second").join()
            assertEquals("""{"type":"cancel_nearby_departures"}""", socket.sent.last())
            assertFalse(socket.cancelled)

            val third = Channel<NearbyDepartureMessage>(Channel.BUFFERED)
            connection.requestNearby("third", payload("third"), third).join()
            socket.full("second")
            assertTrue(third.tryReceive().isFailure)
            socket.full("third")
            assertEquals("third", third.tryReceive().getOrThrow().requestId)
            assertEquals(1, factory.sockets.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun connectionFailureReleasesCurrentQueryAndNextQueryReconnectsImmediately() = runBlocking {
        val factory = FakeFactory()
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val connection = RamondaConnection(factory, scope)
        try {
            connection.init()
            val old = factory.sockets.single()
            old.open()
            val first = Channel<NearbyDepartureMessage>(Channel.BUFFERED)
            connection.requestNearby("first", payload("first"), first).join()
            old.fail()
            assertTrue(first.tryReceive().exceptionOrNull() is IOException)
            val next = Channel<NearbyDepartureMessage>(Channel.BUFFERED)
            connection.requestNearby("next", payload("next"), next).join()
            assertEquals(2, factory.sockets.size)
            val replacement = factory.sockets.last()
            replacement.open()
            old.full("next")
            assertTrue(next.tryReceive().isFailure)
            replacement.full("next")
            assertEquals("next", next.tryReceive().getOrThrow().requestId)
            connection.stopIdleConnection()
            assertTrue(replacement.cancelled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun vehicleFramesAreIndependentOfArrivalsAndFollowAssignments() = runBlocking {
        val factory = FakeFactory()
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val connection = RamondaConnection(factory, scope)
        try {
            val trip = RamondaTripIdentity("feed", "trip", start_date = "20261221", start_time = "25:00:00")
            val physical = RamondaVehicleIdentity("feed", "bus", "entity")
            connection.subscribe(trip)
            connection.subscribeTrackedTrip(trip, "bus")
            connection.subscribeVehicle(physical)
            val socket = factory.sockets.single()
            socket.open()
            assertTrue(socket.sent.any { it.contains("\"include_vehicle_positions\":true") })
            assertTrue(socket.sent.any { it.contains("subscribe_vehicle") })
            socket.frame("""{"type":"update_trip","subscription":{"chateau":"feed","trip_id":"trip","start_date":"20261221","start_time":"25:00:00"},"data":{"timestamp":123,"stoptimes":[]}}""")
            val arrivals = connection.tripSnapshots.value[trip]
            assertEquals(123L, arrivals?.latestUpdate?.timestamp)
            val directQuery = """{"Vehicle":{"vehicle_id":"bus","gtfs_rt_id":"entity"}}"""
            val tripQuery = """{"Trip":{"params":{"trip_id":"trip","start_date":"20261221","start_time":"25:00:00"},"vehicle_id":"bus"}}"""
            val deadhead = """[{"entity_id":"entity","position":{"vehicle":{"id":"bus","wheelchair_accessible":1},"route_type":3,"occupancy_status":2,"position":{"latitude":34.0,"longitude":-118.0},"trip":null}}]"""
            val assigned = """[{"entity_id":"entity","position":{"vehicle":{"id":"bus"},"route_type":3,"trip":{"trip_id":"trip","start_date":"2026-12-21","start_time":"25:00:00","schedule_relationship":"Scheduled"}}}]"""
            socket.frame("""{"type":"initial_vehicle","chateau":"feed","query":$directQuery,"vehicles":$deadhead}""")
            assertEquals("2", connection.followedVehicles.value[physical]?.occupancy_status)
            assertNull(connection.followedVehicles.value[physical]?.assignedTrip("feed"))
            socket.frame("""{"type":"vehicle_trip_changed","chateau":"feed","query":$directQuery,"vehicles":$assigned}""")
            assertEquals("20261221", connection.followedVehicles.value[physical]?.assignedTrip("feed")?.start_date)
            socket.frame("""{"type":"update_vehicle","chateau":"feed","query":$tripQuery,"vehicles":$assigned}""")
            assertEquals("entity", connection.tripVehicles.value[trip]?.entity_id)
            assertEquals(arrivals, connection.tripSnapshots.value[trip])
            socket.frame("""{"type":"update_vehicle","chateau":"feed","query":$tripQuery,"vehicles":[]}""")
            assertTrue(connection.tripVehicles.value.containsKey(trip))
            assertNull(connection.tripVehicles.value[trip])
            connection.unsubscribeTrackedTrip(trip)
            assertTrue(connection.tripSnapshots.value.containsKey(trip))
            socket.frame("""{"type":"update_vehicle","chateau":"feed","query":$tripQuery,"vehicles":$assigned}""")
            assertFalse(connection.tripVehicles.value.containsKey(trip))
            connection.unsubscribe(trip)
            assertFalse(socket.cancelled)
            connection.unsubscribeVehicle(physical)
            assertTrue(socket.cancelled)
        } finally {
            scope.cancel()
        }
    }
}
