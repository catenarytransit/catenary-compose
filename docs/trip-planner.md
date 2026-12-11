# Android trip planner

Ported from catenary-web `routing`, commit `e32f0bcd684ef508e7856243eaf29e29c860eac0`:
`TripPlanner.svelte`, `TripItineraryDetails.svelte`, and `lib/features/directions/`.
The four bundled mode SVGs come from that revision's `static/icons/` directory.

The directions FAB above geolocate opens the planner. GTFS stop, OSM station,
and OSM item details expose **As origin** and **As destination**. These actions
retain the opposite endpoint, and both endpoints can also be dragged on the map.
When a location field has focus, a map tap chooses the named GTFS stop, OSM
station or POI at that point, with plain coordinates as the fallback.

The screen reuses Android's Birch/Cypress search, station history, route badges,
and date/time picker. It posts to Edelweiss `/v1/route`, requests detailed legs,
and keeps the server's transit ranking followed by direct alternatives.
Walking pace is seconds/km; cycling is km/h; the request converts both to m/s.
Time budgets are seconds. “Now” is resolved when sending the request.
The time picker and displayed timestamps use the device timezone.

Journey cards show compact times, proportional transit/walking segments,
route badges and walking distance. Details combine successive street legs and
expand intermediate stops. Map geometry is decoded at the supplied precision;
transit shapes are trimmed to the boarding/alighting stops. Alternatives are grey,
selected transit uses route colors, and street sections are dashed. Interchange
markers appear after selecting a journey. Dedicated directions overlays are
removed on exit and previous context overlays are emptied on entry.

## Validation

`TripPlannerTest` covers the request/time contract, speed and budget units,
coordinate parsing, malformed geometry, polyline precision, full-shape trimming,
and transit/direct response decoding. Run with:

```
./gradlew :app:testDebugUnitTest :app:compileDebugKotlin
```

Manual device checks:

1. Open the FAB on phone and tablet layouts; verify it sits above geolocate.
2. Choose each endpoint using search, GPS, recent places, coordinates, and map
   taps on a GTFS stop, OSM station, POI, and empty ground. Swap endpoints.
3. Open each of the three detail screens and exercise both directions actions.
4. Drag both endpoint markers; verify the old response is replaced by a new query.
5. Try Now, a future departure, and arrive-by; change walking/cycling speed and
   all three budgets. Check loading, empty results, errors, and retry.
6. Select alternatives and open details; expand stops and check platforms,
   walking distances, and map paths. Check light/dark themes.
7. Leave while routing or searching, then reopen. Check that stale responses do
   not replace new choices and directions paths disappear on Back/Home.

## Compact planner and connection cards

The floating input card has borderless, single-line fields with 4 dp inner
padding and 48 dp minimum touch targets. A pearl string joins the endpoints;
the swap control overlays the divider between them. The third row contains
the existing date/time picker, departure/arrival mode label, and speed options button.
On narrow screens the time controls scroll horizontally while options stay visible.
Speed options open a scrollable dialog, preserving the current values on dismissal.

Journey previews use neutral cards with an outline on the selected alternative.
Details follow the web connection-card layout: separate origin/destination cards,
solid route-colored rails in transit cards, expandable intermediate stops, platform
labels on the right, and outlined walking/cycling cards with dotted rails. Rail
height follows each row, including wrapped stop names and expanded stops.

For device review, check long endpoint names, large system fonts, dark/light
mode, narrow screens, the swap control, Now/future/arrive-by searches, popup
scrolling and dismissal, expanded stop lists, and metric/imperial distances.

## Summary navigation and travel-date mode

Tap anywhere on a result card to select the route and open its details. The floating
endpoint card becomes the selected journey timeline summary while details are open;
Back or All journeys restores the endpoint fields. There are no Show details or
Find journeys buttons; endpoint and option changes trigger routing automatically.

The shared TimeSelectorButton accepts optional arriveBy/onArriveByChange values.
When supplied, the time dialog shows a rounded Departure/Arrival sliding selector.
Mode and wheel changes are staged until confirmation; Cancel discards them. Arrival
clears Now, while choosing Now selects Departure. Existing callers omit these
parameters and keep their existing time-only picker.

Current-location selections carry an explicit flag, allowing either endpoint to
show a blue location icon even after swapping. Editing or dragging to a new place
clears that identity. Both map themes query poi_named, poi_r1, poi_r7 and poi_transit
for POI taps, including restaurant labels; transit features retain click priority.

Device checks: tap result cards and return from details; confirm that the summary
replaces the endpoint card and occurs only once. Select My location for each endpoint,
swap, edit and drag it. Apply and cancel both time modes, including Arrival then Now.
Open a restaurant and other named POIs in both map themes, then select those POIs
as routing endpoints while a field has focus.

## Map selection and compact search rows

The Current location action is a full-width row with a 12 dp icon/text gap. Regular
endpoint pearls have a smaller outlined circle inside; GPS selections retain the
blue location icon.

An empty focused endpoint search starts with Choose on map. This hides the search
and journey sheet, disables POI click navigation and endpoint dragging, and displays
a fixed centre pin above the interactive map. Pan/zoom to align the pin and press OK
to select that endpoint. The pin tip and projected viewport centre use the same
screen position, including when the map has camera padding. Cancel or Back restores
the search without changing either selected endpoint.

Search rows have 6 dp vertical padding, a 48 dp minimum touch target and thin grey
separators. Straight-line (haversine) distances use the current device position,
falling back to the map centre when GPS is unavailable, and respect metric/imperial
settings.

Device review: select Current location by tapping blank space on its row; verify
icon spacing and double-ring pearls. Choose on map for each endpoint, pan and zoom,
then confirm/cancel/back; check both portrait and wide layouts and that a POI tap
does not navigate away while selecting. Compare nearby/far search distances with
GPS available/unavailable and metric/imperial settings.

## Independent connection pagination

Scrolling toward earlier and later departures can start one request in each
direction at the same time. Each direction has its own cursor, loading and retry state. The planner offers
`edelweiss.multiplex.v1` on its primary WebSocket. When selected, the initial
search and both pagination directions share that socket, and a new initial
search uses `replaceAll:true` to cancel obsolete server requests. If the server
does not select the protocol, pagination uses the original separate lazy
WebSocket lanes, and an abandoned legacy route reconnects rather than stacking
replacements. The existing HTTP fallback remains available per request.
Completed pages are merged chronologically by stable itinerary ID; intermediate
page snapshots remain unpublished to preserve the list position. A failed page
can be retried at its edge without interrupting the opposite direction. Leaving
or changing the search cancels both paging jobs.

`TripPlannerPaginationTest` exercises overlapping requests in both completion
orders, independent cursors, same-direction duplicate protection, failed-edge
retry, cancellation, and preservation of the selected journey. On a device,
rapidly scroll up and down while both edges are loading, and verify neither
spinner disappears until its own page completes. Repeat on a slow connection
and while switching to a new origin/destination.
