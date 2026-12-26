package com.catenarymaps.catenary

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.flow.first
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import io.ktor.client.HttpClient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.maplibre.spatialk.geojson.Position
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** Shared by the drawer surface and its cards, using the active app theme. */
internal object TripPlannerColors {
    private val dark: Boolean
        @Composable get() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val background: Color
        @Composable get() = if (dark) Color(0xFF111214) else Color(0xFFF7F7F7)
    val card: Color
        @Composable get() = if (dark) Color(0xFF202124) else Color.White
    val content: Color
        @Composable get() = if (dark) Color(0xFFF1F3F4) else Color(0xFF202124)
    val secondaryContent: Color
        @Composable get() = if (dark) Color(0xFFBDC1C6) else Color(0xFF5F6368)
    val streetLine: Color
        @Composable get() = if (dark) Color(0xFF67E8F9) else Color(0xFF2563EB)
    val streetBorder: Color
        @Composable get() = if (dark) Color(0xFF5F6368) else Color(0xFF9AA0A6)
}

/** Fullscreen results and drawer details share rendering, but never share scroll state. */
@Composable
fun TripPlannerScreen(
    planner: TripPlannerViewModel, client: HttpClient, streetUsUnits: Boolean,
    detailsTopPadding: androidx.compose.ui.unit.Dp = 0.dp,
    resultsOnly: Boolean = false,
    resultsState: LazyListState = rememberLazyListState(),
    onTripInfo: ((CatenaryStackEnum.SingleTrip) -> Unit)? = null,
    onSelectJourney: (DirectionsItinerary) -> Unit = {}
) {
    val focus = LocalFocusManager.current
    DisposableEffect(planner) {
        planner.connectRouting()
        onDispose { planner.disconnectRouting() }
    }
    // Match the web planner: resolve a new journey after choosing endpoints or changing options.
    LaunchedEffect(
        planner.origin,
        planner.destination,
        planner.time,
        planner.now,
        planner.arriveBy,
        planner.options
    ) {
        if (planner.origin != null && planner.destination != null) {
            kotlinx.coroutines.delay(300)
            if (!planner.searched) planner.search(client)
        }
    }
    androidx.activity.compose.BackHandler(enabled = planner.details) { planner.details = false }
    if (planner.details && !resultsOnly) {
        planner.selectedJourney?.let { journey ->
            JourneyDetails(
                planner,
                journey,
                streetUsUnits,
                detailsTopPadding,
                onTripInfo
            )
        }
    } else {
        ConnectionResults(planner, client, streetUsUnits, resultsState) { journey ->
            planner.selectJourney(journey)
            focus.clearFocus()
            onSelectJourney(journey)
        }
    }
}

@Composable
internal fun JourneyDetails(
    planner: TripPlannerViewModel, journey: DirectionsItinerary, streetUsUnits: Boolean,
    topPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onTripInfo: ((CatenaryStackEnum.SingleTrip) -> Unit)? = null
) {
    key(journey.identity()) {
        val liveJourney = rememberLiveJourney(journey)
        val clock = rememberJourneyClock()
        val journeyEnded = rememberJourneyEnded(liveJourney, clock)
        val initialDetails = remember { journey.detailLegs() to journey.detailLegGroups() }
        // Publish the new leg list and its transfer groups together; never clear the list on a live update.
        val (detailLegs, transferGroups) = rememberRetainedBackgroundValue(
            journey.identity(), liveJourney, initialDetails
        ) { it.detailLegs() to it.detailLegGroups() }
        val state = rememberLazyListState()
        val thresholdPx = with(LocalDensity.current) { 24.dp.toPx() }
        val summaryScroll = remember(planner, state, thresholdPx) {
            JourneyDetailsScrollConnection(
                thresholdPx,
                range = { planner.detailsCollapseRangePx },
                fraction = { planner.detailsCollapse },
                setFraction = { planner.detailsCollapse = it },
                settle = { target ->
                    // Use the list's scroll mutation so touching it again cancels settling.
                    state.scroll {
                        val range = planner.detailsCollapseRangePx
                        var previous = planner.detailsCollapse
                        animate(
                            previous,
                            target,
                            animationSpec = tween(220, easing = LinearOutSlowInEasing)
                        ) { value, _ ->
                            planner.detailsCollapse = value
                            // Continue the gesture in the list while its header settles.
                            scrollBy((value - previous) * range)
                            previous = value
                        }
                    }
                })
        }
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(top = topPadding)
                .then(if (planner.usingMap) Modifier else Modifier.nestedScroll(summaryScroll)),
            state = state, contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { JourneyEndpoint(planner.origin?.name.orEmpty(), true, journeyEnded) }
            itemsIndexed(detailLegs) { index, leg ->
                val transfer = remember(transferGroups, index) {
                    transferFocusAt(transferGroups, index)
                }
                JourneyLegDetails(
                    leg,
                    streetUsUnits,
                    onTripInfo,
                    clock = clock,
                    transfer = transfer,
                    onOpenTransfer = { transfer?.let(planner::openTransfer) },
                    journeyEnded = journeyEnded
                )
            }
            item { JourneyEndpoint(planner.destination?.name.orEmpty(), false, journeyEnded) }
        }
    }
}

@Composable
private fun ConnectionResults(
    planner: TripPlannerViewModel, client: HttpClient, streetUsUnits: Boolean,
    state: LazyListState,
    onSelectJourney: (DirectionsItinerary) -> Unit
) {
    val journeys = planner.itineraries
    val clock = rememberJourneyClock()
    val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
        .withLocale(LocalConfiguration.current.locales[0])
    LaunchedEffect(planner.searched) {
        if (planner.searched && state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) {
            snapshotFlow { planner.itineraries.isNotEmpty() }.first { it }
            // Align the first connection with the inputs; skip the idle progress slot.
            state.requestScrollToItem(2)
        }
    }
    PreserveConnectionScrollPosition(state, journeys.map { it.identity() })
    var scrollDirection by remember { mutableIntStateOf(0) }
    fun loadAtEdge(direction: Int) {
        if (planner.error != null || planner.itineraries.isEmpty()) return
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return
        // Prefetch roughly one viewport ahead. This also works for fast flings that
        // cross multiple rows between frames, before the spinner enters view.
        val page = connectionPageAtEdge(
            direction, visible.first().index, visible.last().index,
            planner.itineraries.size, prefetchItems = visible.size.coerceAtLeast(3)
        )
        if (page == ConnectionDirection.BEFORE && planner.canLoadEarlier && !planner.earlierError) {
            planner.loadConnections(client, earlier = true)
        } else if (page == ConnectionDirection.AFTER && planner.canLoadLater && !planner.laterError) {
            planner.loadConnections(client, earlier = false)
        }
    }
    // Observe layout throughout the drag and fling, including when a new page cursor
    // becomes available. Do not start another page on a stationary idle list.
    LaunchedEffect(state, planner, client) {
        snapshotFlow {
            listOf(
                state.isScrollInProgress, state.firstVisibleItemIndex,
                state.layoutInfo.visibleItemsInfo.lastOrNull()?.index,
                scrollDirection, planner.canLoadEarlier, planner.canLoadLater, planner.error,
                planner.earlierError, planner.laterError,
                planner.previousPageCursor, planner.nextPageCursor
            )
        }.collect { if (state.isScrollInProgress) loadAtEdge(scrollDirection) }
    }
    val paging = remember(state, planner, client) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    scrollDirection = if (available.y > 0) 1 else -1
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                // A fling continues after the user's finger leaves the screen.
                // Keep its last direction so crossing the placeholder still loads.
                if (consumed.y != 0f) scrollDirection = if (consumed.y > 0f) 1 else -1
                loadAtEdge(scrollDirection)
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                scrollDirection = 0
                return Velocity.Zero
            }
        }
    }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(TripPlannerColors.background)
            .nestedScroll(paging),
        state = state,
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp)
    ) {
        item(key = "results-status") {
            planner.error?.let {
                Text(
                    stringResource(it),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(8.dp)
                )
            }
            if (planner.searched && !planner.loading && planner.error == null && journeys.isEmpty()) {
                Text(
                    stringResource(R.string.directions_no_journeys),
                    color = TripPlannerColors.content
                )
            }
        }
        item(key = "earlier") { ConnectionLoadingEdge(planner, client, earlier = true) }
        // Keep each date label in its connection item so paging indices and keys stay stable.
        itemsIndexed(journeys, key = { _, journey -> journey.identity() }) { index, journey ->
            Column {
                connectionDateHeading(
                    journeys.getOrNull(index - 1)?.startTime,
                    journey.startTime,
                    directionsZone(journey.departureTimezone)
                )?.let { date ->
                    Text(
                        date.format(dateFormatter),
                        style = MaterialTheme.typography.titleSmall,
                        color = TripPlannerColors.secondaryContent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                JourneyPreview(
                    journey, streetUsUnits, onClick = { onSelectJourney(journey) },
                    clock = clock,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
        }
        if (planner.loading && journeys.isEmpty()) items(3, key = { "skeleton-$it" }) {
            Box(Modifier.padding(bottom = 8.dp)) { ConnectionSkeleton() }
        }
        item(key = "later") { ConnectionLoadingEdge(planner, client, earlier = false) }
    }
}

@Composable
private fun ConnectionLoadingEdge(
    planner: TripPlannerViewModel,
    client: HttpClient,
    earlier: Boolean
) {
    val busy = if (earlier) planner.earlierLoading else planner.laterLoading
    val failed = if (earlier) planner.earlierError else planner.laterError
    val retry = (failed || planner.error != null) &&
            (if (earlier) planner.canLoadEarlier else planner.canLoadLater)
    // Keep the indicator inside the keyed LazyColumn row. The idle row collapses
    // completely, while loading/retry keeps a touch-sized area in the list.
    Box(
        Modifier
            .fillMaxWidth()
            .animateContentSize()
            .height(if (busy || retry) 48.dp else 0.dp),
        contentAlignment = Alignment.Center
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        else if (retry) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (failed) Text(
                    stringResource(R.string.directions_error),
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp)
                )
                IconButton(onClick = { planner.loadConnections(client, earlier) }) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.directions_retry))
                }
            }
        }
    }
}

@Composable
private fun ConnectionSkeleton() {
    val transition = rememberInfiniteTransition(label = "connection-loading")
    val alpha by transition.animateFloat(
        0.25f, 0.65f,
        infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "connection-pulse"
    )
    Card(
        colors = CardDefaults.cardColors(containerColor = TripPlannerColors.card),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .fillMaxWidth(0.65f)
                    .height(18.dp)
                    .background(
                        TripPlannerColors.secondaryContent.copy(alpha = alpha),
                        MaterialTheme.shapes.small
                    )
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(
                        TripPlannerColors.secondaryContent.copy(alpha = alpha),
                        MaterialTheme.shapes.small
                    )
            )
        }
    }
}

@Composable
fun TripPlannerHeader(
    planner: TripPlannerViewModel,
    search: SearchViewModel,
    currentLocation: Pair<Double, Double>?,
    mapCenter: Position,
    stationHistory: StationHistory,
    streetUsUnits: Boolean,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    compact: Boolean = false,
    collapseInputs: Boolean = false,
    collapseDetails: Float = planner.detailsCollapse,
    onBack: () -> Unit = {},
    onHome: () -> Unit,
    onExpandedHeight: (Int) -> Unit = {},
    onDetailsHeight: (Int) -> Unit = {},
    forceInputs: Boolean = false,
    client: HttpClient,
    onEndpointFocusChanged: (Boolean) -> Unit = {}
) {
    val focus = LocalFocusManager.current
    val originFocus = remember { FocusRequester() }
    val destinationFocus = remember { FocusRequester() }
    var originFieldFocused by remember { mutableStateOf(false) }
    var destinationFieldFocused by remember { mutableStateOf(false) }
    SideEffect { onEndpointFocusChanged(originFieldFocused || destinationFieldFocused) }
    val currentFocusListener by rememberUpdatedState(onEndpointFocusChanged)
    DisposableEffect(Unit) { onDispose { currentFocusListener(false) } }
    LaunchedEffect(planner.editing, forceInputs, planner.details) {
        if (!planner.details || forceInputs) {
            when (planner.editing) {
                true -> originFocus.requestFocus()
                false -> destinationFocus.requestFocus()
                null -> focus.clearFocus()
            }
        }
    }
    val rows by search.searchRows.collectAsState()
    val searchLoading by search.isLoading.collectAsState()
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences(
            "directions_recent",
            android.content.Context.MODE_PRIVATE
        )
    }
    var recent by remember {
        mutableStateOf(runCatching {
            Json.decodeFromString<List<DirectionsLocation>>(prefs.getString("places", "[]")!!)
        }.getOrDefault(emptyList()).filter { it.isValid() })
    }

    fun select(isOrigin: Boolean, location: DirectionsLocation, save: Boolean = true) {
        planner.choose(isOrigin, location)
        if (planner.editing == null) focus.clearFocus()
        if (save) {
            recent = (listOf(location) + recent.filter {
                it.name != location.name || kotlin.math.abs(it.lat - location.lat) > 0.00001 ||
                        kotlin.math.abs(it.lon - location.lon) > 0.00001
            }).take(20)
            prefs.edit().putString("places", Json.encodeToString(recent)).apply()
        }
    }
    LaunchedEffect(planner.editing) { if (planner.editing == null) focus.clearFocus() }
    val query = when (planner.editing) {
        true -> planner.originText; false -> planner.destinationText; null -> ""
    }
    val rankedRecent = recent + stationHistory.topHistory(100).mapNotNull { entry ->
        val latitude = entry.latitude
        val longitude = entry.longitude
        if (latitude != null && longitude != null) {
            DirectionsLocation(entry.name, latitude, longitude).takeIf { it.isValid() }
        } else null
    }
    val matchingRecent = matchingRecentDirections(
        query, recent, stationHistory.topHistory(100)
    )
    LaunchedEffect(query, planner.editing) {
        search.onSearchQueryChanged(
            if (planner.editing == null) "" else query,
            currentLocation,
            mapCenter
        )
    }
    DisposableEffect(Unit) { onDispose { search.onSearchQueryChanged("", null, mapCenter) } }

    androidx.activity.compose.BackHandler(enabled = planner.editing != null) {
        planner.editing = null
        focus.clearFocus()
    }
    var inputsExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(collapseInputs) { inputsExpanded = false }
    val collapsed = collapseInputs && !inputsExpanded && planner.editing == null
    val originName = planner.originText.ifBlank { stringResource(R.string.directions_origin) }
    val destinationName =
        planner.destinationText.ifBlank { stringResource(R.string.directions_destination) }
    Column(
        modifier
            .imePadding()
            .onSizeChanged { if (planner.details && !forceInputs) onDetailsHeight(it.height) }) {
        if (planner.details && !forceInputs) {
            JourneySummary(
                planner,
                streetUsUnits,
                collapseDetails,
                cardModifier,
                client = client,
                onHome = onHome
            )
        } else ElevatedCard(
            modifier = cardModifier
                .fillMaxWidth()
                .padding(8.dp)
                .then(Modifier.animateContentSize()),
            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 8.dp),
            colors = CardDefaults.elevatedCardColors(
                containerColor = TripPlannerColors.card,
                contentColor = TripPlannerColors.content
            )
        ) {
            if (collapsed) Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { inputsExpanded = true }
                    .padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(R.string.osm_back)
                    )
                }
                Text(
                    "$originName → $destinationName",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else Column(Modifier
                .onSizeChanged { onExpandedHeight(it.height) }
                .padding(
                    horizontal = if (compact) 4.dp else 12.dp,
                    vertical = if (compact) 0.dp else 4.dp
                )) {
                Row(
                    Modifier.height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .align(Alignment.Top)
                            .size(if (compact) 40.dp else 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.osm_back))
                    }
                    EndpointPearls(
                        planner.origin?.isCurrentLocation == true,
                        planner.destination?.isCurrentLocation == true
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        Column {
                            EndpointInput(
                                planner.originText,
                                stringResource(R.string.directions_start_placeholder),
                                stringResource(R.string.directions_origin),
                                { planner.edit(true, it) },
                                { planner.beginEditing(true) },
                                originFocus,
                                compact,
                                onFocusStateChange = { originFieldFocused = it })
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            EndpointInput(
                                planner.destinationText,
                                stringResource(R.string.directions_destination_placeholder),
                                stringResource(R.string.directions_destination),
                                { planner.edit(false, it) },
                                { planner.beginEditing(false) },
                                destinationFocus,
                                compact,
                                onFocusStateChange = { destinationFieldFocused = it })
                        }
                        Surface(
                            modifier = Modifier.align(Alignment.CenterEnd),
                            shape = CircleShape,
                            color = TripPlannerColors.card,
                            contentColor = TripPlannerColors.content,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            IconButton(onClick = { focus.clearFocus(); planner.swap() }) {
                                Icon(
                                    Icons.Default.SwapVert,
                                    stringResource(R.string.directions_swap)
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    Modifier.padding(start = 32.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                JourneyTimeControls(planner, Modifier.padding(start = 32.dp))
            }
        }
        if (planner.editing != null) {
            Surface(Modifier
                .fillMaxWidth()
                .weight(1f), color = MaterialTheme.colorScheme.surface) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    item {
                        TextButton(onClick = { planner.editing = null; focus.clearFocus() }) {
                            Text(stringResource(R.string.cancel))
                        }
                        if (query.isBlank()) {
                            SearchResultRow(
                                stringResource(R.string.directions_my_location),
                                icon = Icons.Default.MyLocation,
                                iconTint = Color(0xFF1976D2),
                                enabled = currentLocation != null,
                                onClick = {
                                    currentLocation?.let {
                                        select(
                                            planner.editing ?: true,
                                            DirectionsLocation(
                                                context.getString(R.string.directions_my_location),
                                                it.first,
                                                it.second,
                                                isCurrentLocation = true
                                            ), false
                                        )
                                    }
                                })
                            SearchResultRow(
                                stringResource(R.string.directions_choose_on_map),
                                icon = Icons.Default.LocationOn,
                                onClick = {
                                    planner.mapPicking = planner.editing; planner.editing =
                                    null; focus.clearFocus()
                                })
                        }
                    }
                    val reference = currentLocation ?: (mapCenter.latitude to mapCenter.longitude)
                    if (query.isNotBlank()) {
                        // These rows do not depend on the search request and appear while typing.
                        items(matchingRecent, key = {
                            "recent:${it.name}:${it.lat}:${it.lon}"
                        }) { location ->
                            SearchResultRow(
                                location.name,
                                icon = Icons.Default.AccessTime,
                                distance = plannerDistance(
                                    haversineDistance(
                                        reference.first,
                                        reference.second,
                                        location.lat,
                                        location.lon
                                    ),
                                    streetUsUnits
                                ),
                                onClick = { select(planner.editing ?: true, location) }
                            )
                        }
                        item {
                            parseDirectionsCoordinate(query)?.let { coordinate ->
                                SearchResultRow(
                                    coordinate.name, icon = Icons.Default.GridOn,
                                    distance = plannerDistance(
                                        haversineDistance(
                                            reference.first,
                                            reference.second,
                                            coordinate.lat,
                                            coordinate.lon
                                        ), streetUsUnits
                                    ),
                                    onClick = { select(planner.editing ?: true, coordinate) })
                            }
                            if (searchLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                    if (query.isBlank()) {
                        val suggestions =
                            rankedRecent.distinctBy { Triple(it.name, it.lat, it.lon) }
                        items(suggestions.take(12)) { location ->
                            SearchResultRow(
                                location.name, icon = Icons.Default.AccessTime,
                                distance = plannerDistance(
                                    haversineDistance(
                                        reference.first,
                                        reference.second,
                                        location.lat,
                                        location.lon
                                    ), streetUsUnits
                                ),
                                onClick = { select(planner.editing ?: true, location) })
                        }
                    } else {
                        // Retain the source row so addresses and location type icons match regular search.
                        val suggestions = withoutMatchingDirectionsResults(
                            filterRoutingSearchRows(rows), matchingRecent
                        ).mapNotNull { row -> row.directionsLocation()?.let { row to it } }
                            .distinctBy { (_, location) ->
                                Triple(
                                    location.name,
                                    location.lat,
                                    location.lon
                                )
                            }
                        items(suggestions.take(12)) { (row, location) ->
                            val distance = plannerDistance(
                                haversineDistance(
                                    reference.first,
                                    reference.second,
                                    location.lat,
                                    location.lon
                                ), streetUsUnits
                            )
                            val onClick = { select(planner.editing ?: true, location) }
                            when (row) {
                                is SearchRow.CypressRow -> CypressResultItem(
                                    row.item,
                                    distance,
                                    onClick
                                )

                                is SearchRow.OsmStationRow -> OsmStationResultItem(
                                    row.result,
                                    distance,
                                    onClick,
                                    false
                                )

                                is SearchRow.StopRow -> StopResultItem(
                                    row.stopInfo,
                                    row.ranking,
                                    row.routes,
                                    row.agencyNames,
                                    distanceMetres = null,
                                    distance = distance,
                                    onClick = onClick,
                                    false
                                )

                                is SearchRow.RouteRow -> Unit
                            }
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Compact whole-row targets with a consistent divider and optional straight-line distance. */
@Composable
private fun SearchResultRow(
    name: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    assetIcon: String? = null,
    distance: String? = null, enabled: Boolean = true,
    iconTint: Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color.LightGray else Color.DarkGray,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
                onClick = onClick
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (assetIcon != null) SearchTypeIcon(
            assetIcon,
            Modifier.then(if (enabled) Modifier else Modifier.alpha(0.38f))
        )
        else if (icon != null) Icon(
            icon, null, modifier = Modifier.size(24.dp),
            tint = iconTint.copy(alpha = if (enabled) 1f else 0.38f)
        )
        Text(
            name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
        )
        if (distance != null) Text(
            distance,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun RowScope.EndpointPearls(originIsCurrent: Boolean, destinationIsCurrent: Boolean) {
    val rail = MaterialTheme.colorScheme.onSurface
    val surface = TripPlannerColors.card
    Box(Modifier
        .width(24.dp)
        .fillMaxHeight()) {
        Canvas(Modifier.matchParentSize()) {
            val x = size.width / 2
            drawLine(
                rail, androidx.compose.ui.geometry.Offset(x, size.height / 4),
                androidx.compose.ui.geometry.Offset(x, size.height * 3 / 4), 2.dp.toPx()
            )
        }
        Column(Modifier.fillMaxSize()) {
            listOf(originIsCurrent, destinationIsCurrent).forEach { current ->
                Box(Modifier
                    .weight(1f)
                    .fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (current) Icon(
                        Icons.Default.MyLocation,
                        stringResource(R.string.directions_my_location),
                        tint = Color(0xFF2196F3),
                        modifier = Modifier
                            .size(20.dp)
                            .background(surface, CircleShape)
                    )
                    else Canvas(Modifier.size(16.dp)) {
                        drawCircle(surface, 6.dp.toPx())
                        drawCircle(rail, 6.dp.toPx(), style = Stroke(2.dp.toPx()))
                        drawCircle(rail, 2.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                    }
                }
            }
        }
    }
}

/** Borderless fields retain a 48 dp touch target with just 4 dp of input padding. */
@Composable
private fun EndpointInput(
    value: String, placeholder: String, label: String, onChange: (String) -> Unit,
    onFocus: () -> Unit, requester: FocusRequester, compact: Boolean = false,
    onFocusStateChange: (Boolean) -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(end = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = if (compact) 36.dp else 48.dp)
                .focusRequester(requester)
                .semantics { contentDescription = label }
                .onFocusChanged {
                    focused =
                        it.isFocused; onFocusStateChange(it.isFocused); if (it.isFocused) onFocus()
                },
            decorationBox = { input ->
                Box(Modifier.padding(4.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    input()
                }
            })
        if (focused) IconButton(onClick = { onChange(""); requester.requestFocus() }) {
            Icon(Icons.Default.Close, stringResource(R.string.directions_clear_endpoint, label))
        }
    }
}

@Composable
private fun JourneyTimeControls(planner: TripPlannerViewModel, modifier: Modifier = Modifier) {
    var showOptions by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier
            .weight(1f)
            .horizontalScroll(rememberScrollState())) {
            TimeSelectorButton(
                epochSeconds = planner.time, timezoneId = ZoneId.systemDefault().id,
                isNow = planner.now, onTimeChange = { planner.invalidate(); planner.time = it },
                onIsNowChange = {
                    planner.invalidate(); planner.now = it; if (it) planner.arriveBy = false
                },
                arriveBy = planner.arriveBy,
                onArriveByChange = {
                    planner.invalidate(); planner.arriveBy = it; if (it) planner.now = false
                },
                labelPrefix = stringResource(if (planner.arriveBy) R.string.directions_arrival else R.string.directions_departure)
            )
        }
        VerticalDivider(Modifier.height(40.dp), color = MaterialTheme.colorScheme.outlineVariant)
        IconButton(onClick = { showOptions = true }) {
            BadgedBox(badge = { if (planner.options != DirectionsOptions()) Badge() }) {
                Icon(Icons.Default.Tune, stringResource(R.string.directions_speed_options))
            }
        }
    }
    if (showOptions) JourneyOptionsPopup(planner, onDismiss = { showOptions = false })
}

/** A swipeable, scrim-backed bottom sheet on phones and a bounded dialog on large displays. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JourneyOptionsPopup(planner: TripPlannerViewModel, onDismiss: () -> Unit) {
    val width = LocalConfiguration.current.screenWidthDp
    val largeDisplay = width >= 1000
    if (!largeDisplay) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            modifier = Modifier.fillMaxWidth(),
            containerColor = TripPlannerColors.card,
            contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            JourneyOptionsContent(planner, onDismiss, Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f))
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(0.72f)
                    .fillMaxHeight(0.82f),
                shape = RoundedCornerShape(24.dp),
                color = TripPlannerColors.card,
                tonalElevation = 6.dp
            ) {
                JourneyOptionsContent(planner, onDismiss, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun JourneyOptionsContent(
    planner: TripPlannerViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.directions_advanced_search),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                color = TripPlannerColors.content
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, stringResource(R.string.directions_done))
            }
        }
        HorizontalDivider()
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StreetOptions(planner)
            HorizontalDivider()
            TransportModeOptions(planner)
        }
        HorizontalDivider()
        // Fixed footer stays accessible even while the settings scroll.
        Button(
            onClick = { planner.updateOptions(DirectionsOptions()) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(stringResource(R.string.directions_reset))
        }
    }
}

@Composable
private fun TransportModeOptions(planner: TripPlannerViewModel) {
    val options = planner.options
    fun update(value: DirectionsOptions) = planner.updateOptions(value)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable {
                update(options.copy(filterTransportModes = !options.filterTransportModes))
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.directions_filter_transport), Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, color = TripPlannerColors.content
        )
        Switch(
            checked = options.filterTransportModes,
            onCheckedChange = { update(options.copy(filterTransportModes = it)) })
    }
    Column(Modifier
        .fillMaxWidth()
        .alpha(if (options.filterTransportModes) 1f else 0.38f)) {
        val labels = listOf(
            PublicTransportMode.TRAIN to R.string.directions_mode_train,
            PublicTransportMode.BUS to R.string.directions_mode_bus,
            PublicTransportMode.METRO to R.string.directions_mode_metro,
            PublicTransportMode.TRAM to R.string.directions_mode_tram,
            PublicTransportMode.BOAT to R.string.directions_mode_boat,
            PublicTransportMode.FUNICULAR to R.string.directions_mode_funicular,
            PublicTransportMode.AERIAL_TRAMWAY to R.string.directions_mode_aerial_tramway,
            PublicTransportMode.COACH to R.string.directions_mode_coach
        )
        labels.forEach { (mode, label) ->
            val checked = mode in options.transportModes
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = options.filterTransportModes) {
                        update(
                            options.copy(
                                transportModes = if (checked)
                                    options.transportModes - mode else options.transportModes + mode
                            )
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checked,
                    enabled = options.filterTransportModes,
                    onCheckedChange = {
                        update(
                            options.copy(
                                transportModes = if (it)
                                    options.transportModes + mode else options.transportModes - mode
                            )
                        )
                    })
                Spacer(Modifier.width(8.dp))
                Text(stringResource(label), color = TripPlannerColors.content)
            }
        }
    }
}

@Composable
private fun StreetOptions(planner: TripPlannerViewModel) {
    val options = planner.options
    fun update(value: DirectionsOptions) = planner.updateOptions(value)
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !options.cycling,
                onClick = {
                    update(
                        options.copy(
                            cycling = false,
                            accessSeconds = 900f,
                            egressSeconds = 900f
                        )
                    )
                },
                label = { Text(stringResource(R.string.directions_walk)) },
                leadingIcon = { Icon(Icons.Default.DirectionsWalk, null) })
            FilterChip(
                selected = options.cycling,
                onClick = {
                    update(
                        options.copy(
                            cycling = true,
                            accessSeconds = 1800f,
                            egressSeconds = 1800f
                        )
                    )
                },
                label = { Text(stringResource(R.string.directions_cycle)) },
                leadingIcon = { Icon(Icons.Default.DirectionsBike, null) })
        }
        Text(
            stringResource(
                R.string.directions_walk_pace,
                (options.walkingPace / 60).toInt(),
                (options.walkingPace % 60).toInt(),
                3600 / options.walkingPace
            )
        )
        Slider(
            value = 1440 - options.walkingPace,
            onValueChange = { update(options.copy(walkingPace = 1440 - it)) },
            valueRange = 240f..1200f
        )
        Text(stringResource(R.string.directions_cycle_speed, options.cyclingKmh))
        Slider(
            value = options.cyclingKmh,
            onValueChange = { update(options.copy(cyclingKmh = it)) },
            valueRange = 5f..40f
        )
        Text(
            stringResource(
                R.string.directions_access_limit,
                directionsDuration(options.accessSeconds.toDouble())
            )
        )
        Slider(
            value = options.accessSeconds,
            onValueChange = { update(options.copy(accessSeconds = it)) },
            valueRange = 60f..3600f
        )
        Text(
            stringResource(
                R.string.directions_egress_limit,
                directionsDuration(options.egressSeconds.toDouble())
            )
        )
        Slider(
            value = options.egressSeconds,
            onValueChange = { update(options.copy(egressSeconds = it)) },
            valueRange = 60f..3600f
        )
        Text(
            stringResource(
                R.string.directions_direct_limit,
                directionsDuration(options.directSeconds.toDouble())
            )
        )
        Slider(
            value = options.directSeconds,
            onValueChange = { update(options.copy(directSeconds = it)) },
            valueRange = 60f..3600f
        )
    }
}

/** Android ICU supplies translated distance units for the app's selected language. */
@Composable
internal fun plannerDistance(meters: Double, imperial: Boolean): String {
    val locale = LocalConfiguration.current.locales[0]
    val (value, unit, decimals) = when {
        imperial && meters >= 1609.344 -> Triple(
            meters / 1609.344,
            android.icu.util.MeasureUnit.MILE,
            1
        )

        imperial -> Triple(
            (meters / 0.3048).roundToInt().toDouble(),
            android.icu.util.MeasureUnit.FOOT,
            0
        )

        meters >= 1000 -> Triple(meters / 1000, android.icu.util.MeasureUnit.KILOMETER, 1)
        else -> Triple(meters.roundToInt().toDouble(), android.icu.util.MeasureUnit.METER, 0)
    }
    val numberFormat = android.icu.text.NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
    }
    return android.icu.text.MeasureFormat.getInstance(
        locale, android.icu.text.MeasureFormat.FormatWidth.SHORT, numberFormat
    ).format(android.icu.util.Measure(value, unit))
}

@Composable
internal fun directionsDuration(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(0)
    return if (minutes >= 60) stringResource(
        R.string.directions_hours_minutes,
        minutes / 60,
        minutes % 60
    )
    else stringResource(R.string.directions_minutes, minutes)
}

private fun legColor(leg: DirectionsLeg) = parseColor(leg.routeColor ?: "", Color(0xFF2563EB))

@Composable
private fun legModeLabel(leg: DirectionsLeg): String = stringResource(
    when {
        leg.mode.uppercase() in setOf("WALK") -> R.string.directions_walk
        leg.mode.uppercase() in setOf("BIKE", "BICYCLE") -> R.string.directions_cycle
        leg.mode.uppercase() in setOf("BUS", "COACH") || leg.routeType == 3 -> R.string.heading_bus
        leg.mode.uppercase() in setOf(
            "SUBWAY",
            "METRO"
        ) || leg.routeType == 1 -> R.string.heading_metro

        leg.mode.uppercase() in setOf(
            "TRAM",
            "LIGHT_RAIL"
        ) || leg.routeType == 0 -> R.string.heading_tram

        leg.mode.uppercase() == "FERRY" || leg.routeType == 4 -> R.string.directions_ferry
        leg.mode.uppercase() in setOf(
            "RAIL",
            "TRAIN",
            "REGIONAL_RAIL",
            "HIGH_SPEED_RAIL"
        ) || leg.routeType == 2 -> R.string.heading_intercity_rail

        else -> R.string.heading_other
    }
)

@Composable
private fun LegModeIcon(leg: DirectionsLeg, preview: Boolean = false) {
    val modeLabel = legModeLabel(leg)
    val icon = when {
        leg.street -> null
        leg.mode.uppercase() in setOf("BUS", "COACH") || leg.routeType == 3 -> "bus"
        leg.mode.uppercase() in setOf("SUBWAY", "METRO") || leg.routeType == 1 -> "metro"
        leg.mode.uppercase() in setOf("TRAM", "LIGHT_RAIL") || leg.routeType == 0 -> "tram"
        leg.mode.uppercase() in setOf(
            "RAIL",
            "TRAIN",
            "REGIONAL_RAIL",
            "HIGH_SPEED_RAIL"
        ) || leg.routeType == 2 -> "train"

        else -> null
    }
    if (icon != null) {
        val context = LocalContext.current
        val loader = remember(context) {
            ImageLoader.Builder(context).components { add(SvgDecoder.Factory()) }.build()
        }
        AsyncImage(
            model = "file:///android_asset/directions/$icon.svg",
            imageLoader = loader,
            contentDescription = modeLabel,
            colorFilter = ColorFilter.tint(LocalContentColor.current),
            modifier = Modifier.size(if (preview) 16.dp else 24.dp)
        )
    } else Icon(
        when (leg.mode.uppercase()) {
            "BIKE", "BICYCLE" -> Icons.Default.DirectionsBike
            "WALK" -> Icons.Default.DirectionsWalk
            "FERRY" -> Icons.Default.DirectionsBoat
            else -> Icons.Default.Train
        },
        modeLabel,
        modifier = Modifier.size(if (preview) 14.dp else if (leg.street) 18.dp else 24.dp)
    )
}

@Composable
private fun LegBadge(leg: DirectionsLeg, preview: Boolean = false) {
    if (!leg.routingShowsRouteName()) {
        val label = leg.routingOperatorLabel() ?: legModeLabel(leg)
        if (preview) {
            FadingBadgeText(label, fontSize = 10.sp, fontWeight = FontWeight.Normal)
        } else {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Normal,
                color = TripPlannerColors.secondaryContent
            )
        }
        return
    }
    val (shortName, longName) = leg.routingRouteNames(preview)
    val label = shortName ?: longName ?: leg.routeId ?: legModeLabel(leg)
    key(leg.chateau, leg.routeId, shortName, longName, leg.routeColor, leg.routeTextColor) {
        SelectionRouteBadges(
            routeIds = listOf(leg.routeId ?: label),
            textSize = if (preview) 10.sp else 12.sp,
            compact = preview,
            resolveRouteInfo = {
                ResolvedRouteBadgeInfo(
                    leg.routeId ?: label,
                    shortName ?: longName?.takeIf { leg.chateau == "nationalrailuk" }
                    ?: label.takeIf { longName == null && leg.routeId == null },
                    longName,
                    leg.routeColor ?: "2563EB",
                    leg.routeTextColor ?: "FFFFFF",
                    chateauId = leg.chateau
                )
            })
    }
}

/** Give the operational headcode priority over the potentially long operator name. */
@Composable
private fun JourneyPreviewLegBadge(leg: DirectionsLeg) {
    val trainNumber = leg.routingNationalRailTrainNumber()
    val agency = leg.routingNationalRailLogo()
    if (trainNumber == null && agency == null) {
        LegBadge(leg, preview = true)
        return
    }
    // A recognized logo replaces the operator text, but never a named line.
    val showLabel = agency == null || leg.routingShowsRouteName()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            agency?.let { info ->
                info.icon?.let { icon ->
                    AgencyIcon(
                        iconName = icon,
                        contentDescription = info.name,
                        modifier = Modifier.width(22.dp).height(12.dp)
                    )
                }
            }
            if (trainNumber != null) {
                FadingBadgeText(trainNumber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            } else if (showLabel) LegBadge(leg, preview = true)
        }
        if (showLabel && trainNumber != null && trainNumber != leg.routingOperatorLabel()) {
            LegBadge(leg, preview = true)
        }
    }
}

@Composable
private fun JourneyPreview(
    journey: DirectionsItinerary,
    streetUsUnits: Boolean,
    onClick: (() -> Unit)?,
    clock: State<Instant>,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null)
                    Modifier
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClick = onClick
                        ) else Modifier
            ),
        colors = CardDefaults.cardColors(
            containerColor = TripPlannerColors.card,
            contentColor = TripPlannerColors.content
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        JourneyPreviewContent(journey, streetUsUnits, clock = clock, dimDepartedText = true)
    }
}

@Composable
internal fun JourneyPreviewContent(
    journey: DirectionsItinerary,
    streetUsUnits: Boolean,
    stableIdentity: String = journey.identity(),
    clock: State<Instant> = rememberJourneyClock(),
    dimDepartedText: Boolean = false,
    journeyEnded: Boolean = false
) {
    val firstDeparture = remember(journey) { journey.firstTransitDeparture() }
    val departed by remember(firstDeparture, clock, dimDepartedText) {
        derivedStateOf { dimDepartedText && firstDeparture.hasDepartedAt(clock.value) }
    }
    val timelineAlpha = if (journeyEnded) COMPLETED_JOURNEY_ALPHA else 1f
    val textAlpha = if (departed || journeyEnded) COMPLETED_JOURNEY_ALPHA else 1f
    val preview = rememberRetainedBackgroundValue(stableIdentity, journey, null as Pair<List<DirectionsLeg>, PreviewTimeGroups>?) {
        it.previewLegs() to it.previewTimeGroups()
    }
    val visible = preview?.first ?: journey.legs
    val segmentTimings = remember(visible) { visible.map { it.journeySegmentTiming() } }
    // Recompose the summary only when the active leg changes. The current dot
    // still reads the clock in Canvas to move along the rail every second.
    val activeSegmentIndex by remember(segmentTimings, clock) {
        derivedStateOf { activeJourneySegmentIndex(segmentTimings, clock.value) }
    }
    val times = preview?.second ?: PreviewTimeGroups(
        listOf(PreviewTimeMarker(journey.startTime, true, journey.departureTimezone)),
        listOf(PreviewTimeMarker(journey.endTime, true, journey.arrivalTimezone))
    )
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PreviewTimeRow(times, directionsDuration(journey.seconds), Modifier.alpha(textAlpha))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Keep icons and their labels in the same segment column even on long journeys.
            val timelineWidth = maxOf(maxWidth, timelineSegmentMinimums(visible).sum().dp)
            val weights = timelineWeights(visible, timelineWidth.value)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.width(timelineWidth)) {
                    visible.forEachIndexed { index, leg ->
                        val surface = TripPlannerColors.card
                        val rawColor = legColor(leg)
                        val color = if (leg.street) TripPlannerColors.secondaryContent
                        else if (kotlin.math.abs(rawColor.luminance() - surface.luminance()) < 0.15f)
                            TripPlannerColors.content else rawColor
                        Column(Modifier
                            .weight(weights[index])
                            .clipToBounds()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(24.dp)
                                    .alpha(timelineAlpha),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val trailingStreet =
                                    leg.street && index == visible.lastIndex && index > 0
                                if (!trailingStreet) LegModeIcon(leg, preview = true)
                                val railModifier = Modifier.weight(1f).fillMaxHeight()
                                if (leg.street) {
                                    Canvas(railModifier) {
                                        val radius = 1.dp.toPx()
                                        val spacing = 6.dp.toPx()
                                        var x = radius
                                        while (x + radius <= size.width) {
                                            drawCircle(color, radius, Offset(x, size.height / 2))
                                            x += spacing
                                        }
                                    }
                                } else {
                                    JourneySegmentProgress(
                                        leg, color, surface, clock, railModifier,
                                        markerVisible = !journeyEnded && index == activeSegmentIndex
                                    )
                                }
                                if (trailingStreet) LegModeIcon(leg, preview = true)
                            }
                            if (leg.street) {
                                val minutes = (leg.seconds / 60).roundToInt().coerceAtLeast(0)
                                Text(
                                    "$minutes'", fontSize = 10.sp,
                                    modifier = Modifier.alpha(textAlpha).padding(top = 2.dp, end = 4.dp),
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Clip
                                )
                            } else {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .alpha(textAlpha)
                                        .padding(top = 2.dp, end = 4.dp)
                                ) { JourneyPreviewLegBadge(leg) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewTimeRow(times: PreviewTimeGroups, duration: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = LocalTextStyle.current
    fun groupWidth(markers: List<PreviewTimeMarker>): Int = markers.sumOf { marker ->
        measurer.measure(
            directionsTime(marker.time, marker.timezone), style.copy(
                fontSize = if (marker.endpoint) 16.sp else 14.sp,
                fontWeight = if (marker.endpoint) FontWeight.Bold else FontWeight.Normal
            ), maxLines = 1
        ).size.width
    } + with(density) {
        ((8.dp * (markers.size - 1).coerceAtLeast(0)) +
                (44.dp * markers.count { it.delaySeconds != null })).roundToPx()
    }

    val sides = maxOf(groupWidth(times.departure), groupWidth(times.arrival))
    val durationWidth =
        measurer.measure(duration, style.copy(fontSize = 14.sp), maxLines = 1).size.width
    val requiredWidth = with(density) { (sides * 2 + durationWidth).toDp() } + 16.dp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Scroll only when narrow screens or large fonts cannot fit all times on one row.
        val width = maxOf(maxWidth, requiredWidth)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Row(Modifier.width(width), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { PreviewTimes(times.departure) }
                Text(
                    duration,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    fontSize = 14.sp,
                    maxLines = 1
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    PreviewTimes(
                        times.arrival
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewTimes(markers: List<PreviewTimeMarker>) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        markers.forEach { marker ->
            Text(
                directionsTime(marker.time, marker.timezone),
                fontWeight = if (marker.endpoint) FontWeight.Bold else FontWeight.Normal,
                fontSize = if (marker.endpoint) 16.sp else 14.sp,
                maxLines = 1
            )
            marker.delaySeconds?.let { delay ->
                DelayDiff(
                    diff = delay, use_symbol_sign = true,
                    apostrophe_minutes = true, fontSizeOfPolarity = 12.sp
                )
            }
        }
    }
}

@Composable
private fun JourneyEndpoint(name: String, first: Boolean, journeyEnded: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = TripPlannerColors.card,
            contentColor = TripPlannerColors.content
        )
    ) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            ConnectionRow(
                rail = TripPlannerColors.content.copy(alpha = if (journeyEnded) COMPLETED_JOURNEY_ALPHA else 1f),
                pearl = true,
                first = first,
                last = !first
            ) {
                Text(name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Each row owns a stretching rail, so wrapped names and expanded stops cannot leave gaps. */
@Composable
private fun ConnectionRow(
    rail: Color, time: String = "", platform: String = "", delaySeconds: Long? = null,
    platformTextStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    pearl: Boolean = false,
    first: Boolean = false, last: Boolean = false, dotted: Boolean = false,
    timeAlpha: Float = 1f,
    content: @Composable RowScope.() -> Unit
) {
    // Anchor the pearl to the clock's first line, not the combined clock + delay stack.
    // Untimed rows continue to center their rails and other content as before.
    val alignClock = pearl && time.isNotBlank()
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = if (alignClock) Alignment.Top else Alignment.CenterVertically
    ) {
        Column(Modifier.width(68.dp).alpha(timeAlpha), horizontalAlignment = Alignment.End) {
            Text(
                time, fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.End
            )
            delaySeconds?.let { diff ->
                DelayDiff(
                    diff = diff, use_symbol_sign = true, apostrophe_minutes = true,
                    fontSizeOfPolarity = 11.sp
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier
            .width(20.dp)
            .fillMaxHeight()) {
            Canvas(Modifier.matchParentSize()) {
                val x = size.width / 2
                // 20sp clock line height: its visual center is 10sp from the row's top.
                // This stays fixed when a realtime delay appears underneath the clock.
                val dotY =
                    if (alignClock) 10.sp.toPx().coerceAtMost(size.height) else size.height / 2
                drawLine(
                    rail,
                    androidx.compose.ui.geometry.Offset(x, if (first) dotY else 0f),
                    androidx.compose.ui.geometry.Offset(x, if (last) dotY else size.height),
                    2.dp.toPx(),
                    pathEffect = if (dotted) PathEffect.dashPathEffect(
                        floatArrayOf(
                            2.dp.toPx(),
                            4.dp.toPx()
                        )
                    ) else null
                )
                if (pearl) drawCircle(
                    rail,
                    4.dp.toPx(),
                    androidx.compose.ui.geometry.Offset(x, dotY)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 28.dp)
                .padding(vertical = if (alignClock) 0.dp else 2.dp),
            verticalAlignment = if (alignClock) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp), content = content
        )
        if (platform.isNotBlank()) Text(
            platform, modifier = Modifier
                .widthIn(max = 48.dp)
                .padding(start = 8.dp),
            style = platformTextStyle, textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun JourneyLegDetails(
    leg: DirectionsLeg,
    streetUsUnits: Boolean,
    onTripInfo: ((CatenaryStackEnum.SingleTrip) -> Unit)?,
    clock: State<Instant> = rememberJourneyClock(),
    transfer: JourneyTransferFocus? = null,
    onOpenTransfer: () -> Unit = {},
    journeyEnded: Boolean = false
) {
    var expanded by remember(leg.ramondaIdentity(), leg.from?.stopId, leg.to?.stopId) { mutableStateOf(false) }
    val shortenStationSuffix = remember(leg) {
        shouldShortenTrainStationStops(
            leg.routeType,
            listOf(leg.from?.name) + leg.intermediateStops.map { it.name } + listOf(leg.to?.name)
        )
    }
    val surface = TripPlannerColors.card
    val rawRail = legColor(leg)
    // Keep near-white/black route colors visible against the current card surface.
    val railColor = if (leg.street) TripPlannerColors.secondaryContent
    else if (kotlin.math.abs(rawRail.luminance() - surface.luminance()) < 0.15f) TripPlannerColors.content else rawRail
    val timelineAlpha = if (journeyEnded) COMPLETED_JOURNEY_ALPHA else 1f
    val rail = railColor.copy(alpha = railColor.alpha * timelineAlpha)
    Card(
        modifier = Modifier.fillMaxWidth().then(
            if (transfer != null) Modifier.clickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = stringResource(R.string.directions_open_transfer_map),
                onClick = onOpenTransfer
            ) else Modifier
        ),
        colors = CardDefaults.cardColors(
            containerColor = surface,
            contentColor = TripPlannerColors.content
        ),
        border = if (leg.street) BorderStroke(1.dp, TripPlannerColors.streetBorder) else null
    ) {
        // A 12dp top inset balances the pearl's first-row inset with the
        // 28dp final row's space below the arrival pearl (without a delay).
        Column(
            Modifier.padding(
                start = 12.dp, end = 12.dp,
                top = if (leg.street) 4.dp else 12.dp, bottom = 4.dp
            )
        ) {
            if (leg.street) {
                val distance = rememberRetainedBackgroundValue(Unit, leg to transfer, null as Result<Double?>?) { (streetLeg, focus) ->
                    Result.success(if (focus != null) focus.distanceMeters() else directionsDistance(streetLeg))
                }
                val samePlatform = transfer?.samePlatform == true
                ConnectionRow(
                    rail, time = if (samePlatform) "" else directionsDuration(leg.seconds),
                    dotted = true, timeAlpha = timelineAlpha
                ) {
                    LegModeIcon(leg)
                    Text(
                        if (samePlatform) stringResource(R.string.directions_change)
                        else if (distance == null) "" else distance.getOrNull()?.let { plannerDistance(it, streetUsUnits) }
                            ?: stringResource(
                                if (transfer != null) R.string.directions_change
                                else R.string.directions_distance_unavailable
                            ),
                        modifier = if (transfer != null) Modifier.weight(1f) else Modifier,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (transfer != null) Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                ConnectionRow(
                    rail, directionsTime(leg.departureCurrent, leg.from?.timezone),
                    leg.from?.estimatedQuay ?: leg.fromPlatform ?: leg.from?.plannedQuay
                    ?: leg.from?.platform ?: leg.from?.platformCode ?: "",
                    delaySeconds = leg.departureDelaySeconds,
                    pearl = true, first = true, timeAlpha = timelineAlpha
                ) {
                    Text(
                        displayTrainStationStopName(
                            leg.from?.name.orEmpty(),
                            shortenStationSuffix
                        ),
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                ConnectionRow(rail) {
                    LegModeIcon(leg)
                    val trainNumber = leg.routingNationalRailTrainNumber()
                    if (trainNumber != null) {
                        // Match the summary: reserve a line for the headcode before the
                        // potentially long operator name, even in a narrow map drawer.
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                leg.routingNationalRailLogo()?.let { info ->
                                    info.icon?.let { icon ->
                                        AgencyIcon(icon, info.name, Modifier.width(24.dp).height(14.dp))
                                    }
                                }
                                Text(
                                    trainNumber,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                            if (trainNumber != leg.routingOperatorLabel()) LegBadge(leg)
                        }
                    } else {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            leg.routingNationalRailLogo()?.let { info ->
                                info.icon?.let { icon ->
                                    AgencyIcon(icon, info.name, Modifier.align(Alignment.CenterVertically).width(24.dp).height(14.dp))
                                }
                            }
                            Box(Modifier.align(Alignment.CenterVertically)) { LegBadge(leg) }
                            leg.routingDetailTripNumber()?.let { tripShortName ->
                                Text(
                                    tripShortName,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
                val direction = leg.headsign?.takeIf { it.isNotBlank() }
                    ?: leg.routeLongName?.takeIf {
                        it.isNotBlank() && leg.routingShowsRouteName()
                    }
                if (direction != null) ConnectionRow(rail) {
                    Text(direction, style = MaterialTheme.typography.bodyMedium)
                }
                val tripInfo = remember(leg) { leg.singleTripInfo() }
                ConnectionRow(rail) {
                    val linkColor =
                        if (surface.luminance() < 0.5f) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
                    Column(Modifier.weight(1f)) {
                        TextButton(
                            onClick = { tripInfo?.let { onTripInfo?.invoke(it) } },
                            enabled = tripInfo != null && onTripInfo != null,
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = linkColor)
                        ) {
                            Text(stringResource(R.string.directions_trip_info))
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (remember(leg) { leg.journeySegmentTiming() } != null) {
                            JourneySegmentProgress(
                                leg, rail, surface, clock,
                                Modifier.fillMaxWidth().height(16.dp),
                                markerVisible = !journeyEnded
                            )
                        }
                    }
                }
                ConnectionRow(rail) {
                    val stopsDuration = stringResource(
                        R.string.directions_stops_duration,
                        leg.intermediateStops.size, directionsDuration(leg.seconds)
                    )
                    if (leg.intermediateStops.isEmpty()) {
                        Text(stopsDuration, style = MaterialTheme.typography.bodyMedium)
                    } else TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.height(32.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            stopsDuration,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Icon(
                            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            stringResource(if (expanded) R.string.directions_hide_stops else R.string.directions_show_stops)
                        )
                    }
                }
                if (expanded) leg.intermediateStops.forEach { stop ->
                    ConnectionRow(
                        rail, directionsTime(
                            stop.serviceDeparture?.effectiveTime
                                ?: stop.serviceArrival?.effectiveTime ?: stop.departure
                                ?: stop.arrival ?: stop.scheduledDeparture ?: stop.scheduledArrival,
                            stop.timezone
                        ),
                        platform = stop.estimatedQuay ?: stop.plannedQuay ?: "",
                        platformTextStyle = MaterialTheme.typography.bodyMedium,
                        delaySeconds = directionsDelaySeconds(
                            stop.serviceDeparture?.recordedAtTime
                                ?: stop.serviceDeparture?.estimatedTime
                                ?: stop.serviceArrival?.recordedAtTime
                                ?: stop.serviceArrival?.estimatedTime,
                            stop.serviceDeparture?.timetabledTime
                                ?: stop.serviceArrival?.timetabledTime
                        ), pearl = true, timeAlpha = timelineAlpha
                    ) {
                        Text(
                            displayTrainStationStopName(stop.name, shortenStationSuffix),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                ConnectionRow(
                    rail, directionsTime(leg.arrivalCurrent, leg.to?.timezone),
                    leg.to?.estimatedQuay ?: leg.toPlatform ?: leg.to?.plannedQuay
                    ?: leg.to?.platform ?: leg.to?.platformCode ?: "",
                    delaySeconds = leg.arrivalDelaySeconds,
                    pearl = true, last = true, timeAlpha = timelineAlpha
                ) {
                    Text(
                        displayTrainStationStopName(leg.to?.name.orEmpty(), shortenStationSuffix),
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }
    }
}

/** Combine consecutive street legs for presentation while retaining the original map geometry. */
internal fun DirectionsItinerary.detailLegs(): List<DirectionsLeg> =
    legs.fold(emptyList<DirectionsLeg>()) { result, leg ->
        val previous = result.lastOrNull()
        if (previous?.street == true && previous.mode == leg.mode && leg.street) {
            // A combined geometry would otherwise draw an artificial connector across missing paths.
            val a = directionsCoordinates(previous);
            val b = directionsCoordinates(leg)
            val geometry =
                if (a.isNotEmpty() && b.isNotEmpty()) DirectionsGeometry(encodeDirectionsPolyline(a + b)) else null
            result.dropLast(1) + previous.copy(
                to = leg.to,
                endTime = leg.endTime,
                duration = previous.seconds + leg.seconds,
                legGeometry = geometry
            )
        } else result + leg
    }

internal fun DirectionsItinerary.previewLegs(): List<DirectionsLeg> {
    val combined = detailLegs()
    return combined.filterIndexed { index, leg ->
        if (!leg.street) true
        else if (index == 0 || index == combined.lastIndex) directionsDistance(leg)?.let { it >= 25 }
            ?: true
        else leg.seconds > timelineTransferVisibilitySeconds(combined, index)
    }
}
