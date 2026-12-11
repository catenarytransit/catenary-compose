package com.catenarymaps.catenary

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class TripPlannerPaginationTest {
    private fun journey(id: String, hour: Int) = DirectionsItinerary(
        startTime = "2026-11-09T${hour}:00:00Z",
        endTime = "2026-11-09T${hour}:30:00Z",
        legs = listOf(DirectionsLeg("BUS")), id = id
    )

    private val initial = journey("initial", 11)
    private val earlier = journey("earlier", 10)
    private val later = journey("later", 12)

    private fun planner() = TripPlannerViewModel().apply {
        val from = DirectionsLocation("A", 34.0, -118.0)
        val to = DirectionsLocation("B", 35.0, -117.0)
        val options = DirectionsOptions()
        restoreSession(
            TripPlannerSession(
                origin = from, destination = to, options = options,
                arriveBy = false, now = false, time = 1793898000,
                itineraries = listOf(initial), details = true,
                requestQuery = directionsRequest(from, to, 1793898000, false, options),
                previousPageCursor = "before", nextPageCursor = "after"
            )
        )
    }

    private class Request(
        val session: DirectionsSocketSession,
        val query: JsonObject,
        val id: String,
        val publish: (DirectionsPlan) -> Unit
    ) {
        val response = CompletableDeferred<DirectionsPlan>()
    }

    private class Loader {
        val requests = Channel<Request>(Channel.UNLIMITED)

        suspend fun load(
            session: DirectionsSocketSession,
            query: JsonObject,
            id: String,
            onPage: (DirectionsPlan) -> Unit
        ) {
            val request = Request(session, query, id, onPage)
            requests.send(request)
            onPage(request.response.await())
        }
    }

    @Test
    fun bothDirectionsLoadConcurrentlyAndMergeInEitherCompletionOrder() = runBlocking {
        withTimeout(5000) {
            for (earlierFirst in listOf(true, false)) {
                val planner = planner()
                val loader = Loader()
                val firstJob = planner.loadConnections(earlierFirst, this, load = loader::load)!!
                val first = loader.requests.receive()
                assertTrue(if (earlierFirst) planner.canLoadLater else planner.canLoadEarlier)
                assertNull(planner.loadConnections(earlierFirst, this, load = loader::load))
                val secondJob = planner.loadConnections(!earlierFirst, this, load = loader::load)!!
                val second = loader.requests.receive()

                val before = if (earlierFirst) first else second
                val after = if (earlierFirst) second else first
                val beforeJob = if (earlierFirst) firstJob else secondJob
                val afterJob = if (earlierFirst) secondJob else firstJob
                assertNotSame(before.session, after.session)
                assertNotEquals(before.id, after.id)
                assertEquals("before", before.query["page_cursor"]!!.jsonPrimitive.content)
                assertEquals("after", after.query["page_cursor"]!!.jsonPrimitive.content)
                assertEquals(3, before.query["number_of_results_before"]!!.jsonPrimitive.int)
                assertEquals(0, before.query["number_of_results_after"]!!.jsonPrimitive.int)
                assertEquals(0, after.query["number_of_results_before"]!!.jsonPrimitive.int)
                assertEquals(5, after.query["number_of_results_after"]!!.jsonPrimitive.int)
                assertTrue(planner.earlierLoading && planner.laterLoading)
                assertFalse(planner.canLoadEarlier || planner.canLoadLater)

                // Provisional frames must not be inserted into the scrolled list.
                before.publish(DirectionsPlan(listOf(journey("snapshot", 9))))
                assertEquals(listOf(initial), planner.itineraries)
                val beforePage = DirectionsPlan(
                    listOf(earlier, initial), previousPageCursor = "older",
                    nextPageCursor = "must-not-overwrite-after"
                )
                val afterPage = DirectionsPlan(
                    listOf(later, initial), previousPageCursor = "must-not-overwrite-before",
                    nextPageCursor = "newer"
                )
                if (earlierFirst) {
                    before.response.complete(beforePage)
                    beforeJob.join()
                    assertFalse(planner.earlierLoading)
                    assertTrue(planner.laterLoading)
                    assertEquals("after", planner.nextPageCursor)
                    assertTrue(planner.canLoadEarlier)
                    after.response.complete(afterPage)
                    afterJob.join()
                } else {
                    after.response.complete(afterPage)
                    afterJob.join()
                    assertFalse(planner.laterLoading)
                    assertTrue(planner.earlierLoading)
                    assertEquals("before", planner.previousPageCursor)
                    assertTrue(planner.canLoadLater)
                    before.response.complete(beforePage)
                    beforeJob.join()
                }
                assertEquals(listOf(earlier, initial, later), planner.itineraries)
                assertEquals(initial, planner.selectedJourney)
                assertTrue(planner.details)
                assertEquals(setOf("earlier"), planner.earlierInsertedIds)
                assertEquals("older", planner.previousPageCursor)
                assertEquals("newer", planner.nextPageCursor)
                assertTrue(planner.canLoadEarlier && planner.canLoadLater)
                assertNotNull(planner.session(true))
            }
        }
    }

    @Test
    fun failedDirectionCanRetryWhileTheOtherIsStillLoading() = runBlocking {
        withTimeout(5000) {
            for (failEarlier in listOf(true, false)) {
                val planner = planner()
                val loader = Loader()
                val failedJob = planner.loadConnections(failEarlier, this, load = loader::load)!!
                val failed = loader.requests.receive()
                val otherJob = planner.loadConnections(!failEarlier, this, load = loader::load)!!
                val other = loader.requests.receive()

                failed.response.completeExceptionally(IllegalStateException("network failure"))
                failedJob.join()
                assertEquals(failEarlier, planner.earlierError)
                assertEquals(!failEarlier, planner.laterError)
                assertNull(planner.error)
                assertTrue(if (failEarlier) planner.laterLoading else planner.earlierLoading)
                assertTrue(if (failEarlier) planner.canLoadEarlier else planner.canLoadLater)

                val retryJob = planner.loadConnections(failEarlier, this, load = loader::load)!!
                val retry = loader.requests.receive()
                assertSame(failed.session, retry.session)
                assertEquals(failed.query, retry.query)
                assertNotEquals(failed.id, retry.id)
                assertFalse(planner.earlierError || planner.laterError)
                assertTrue(planner.earlierLoading && planner.laterLoading)

                retry.response.complete(DirectionsPlan(listOf(if (failEarlier) earlier else later)))
                other.response.complete(DirectionsPlan(listOf(if (failEarlier) later else earlier)))
                retryJob.join()
                otherJob.join()
                assertEquals(listOf(earlier, initial, later), planner.itineraries)
                assertFalse(planner.earlierLoading || planner.laterLoading)
                assertFalse(planner.earlierError || planner.laterError)
                assertFalse(planner.canLoadEarlier || planner.canLoadLater)
            }
        }
    }

    @Test
    fun invalidatingOrLeavingCancelsBothRequestsAndRejectsLateFrames() = runBlocking {
        withTimeout(5000) {
            for (invalidate in listOf(true, false)) {
                val planner = planner()
                val loader = Loader()
                val beforeJob = planner.loadConnections(true, this, load = loader::load)!!
                val before = loader.requests.receive()
                val afterJob = planner.loadConnections(false, this, load = loader::load)!!
                val after = loader.requests.receive()

                if (invalidate) planner.invalidate() else planner.leave()
                before.publish(DirectionsPlan(listOf(earlier)))
                after.publish(DirectionsPlan(listOf(later)))
                beforeJob.join()
                afterJob.join()

                assertTrue(beforeJob.isCancelled && afterJob.isCancelled)
                assertFalse(planner.earlierLoading || planner.laterLoading)
                assertFalse(planner.earlierError || planner.laterError)
                assertEquals(if (invalidate) emptyList() else listOf(initial), planner.itineraries)
                assertEquals(!invalidate, planner.canLoadEarlier)
                assertEquals(!invalidate, planner.canLoadLater)
            }
        }
    }
}
