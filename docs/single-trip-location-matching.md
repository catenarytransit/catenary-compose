# Single-trip user location matching

The preview used to perform an exhaustive projection over the shape for the GPS
fix and then repeat the same shape scan for every scheduled stop. In the worst
case, a single fix could require O(mn) segment evaluations (m stops, n segments),
including repeated geodesic length calculations, on the Compose thread.

The Rust implementation caches a trip-local index:

- In O(n) time and O(n) storage, compute each nonzero segment's length and prefix
  distance, then build a balanced bounding-volume hierarchy over contiguous
  route-order ranges. The original route order is also the tie-break order.
- In a nearest-segment query, use a conservative lower bound in the haversine
  domain for every node. The minimum latitude and circular longitude separations
  bound the two nonnegative haversine terms; the minimum cosine of latitude in
  the node bounds the longitude term. Visit the lower-bound-nearest child first,
  and prune a node only if its bound exceeds the best candidate (with a numeric
  rounding allowance). Stop projections additionally prune subtrees whose last
  cumulative measure is before the preceding stop.
- The first eligible between-stop fix lazily computes the ordered stop measures
  once; subsequent GPS and realtime updates reuse them. Search the positive
  stop intervals by binary search, preserving the earlier interval at a shared
  endpoint. Stops are latitude sorted, so the 5 m stop check only examines the
  candidates in the corresponding latitude band.
- Runtime is O(n + m log m) to initialize; the initial ordered projections cost
  O(mn) in the worst case, but usually visit a small fraction of the segments.
  Each subsequent fix costs O(v + log m + k), with v visited BVH nodes/segments
  (O(n) worst case) and k stops in the 5 m latitude band (O(m) worst case).
  Overlapping or pathological geometry does not admit a general logarithmic
  nearest-segment guarantee. Geometry storage is O(n + m).
- Decode the map shape and build/query the index off Main. A screen-scoped
  coroutine owns a native handle and releases it when the geometry changes or
  the screen is removed. No realtime-engine lock or JSON conversion occurs in
  matching; a GPS fix sends only the handle, coordinates, and route type.

The equirectangular segment projection, haversine distance, 100/200 m route
thresholds, 5 m stop priority, missing-coordinate handling and route-order
semantics are retained. This is a spatial matcher, not a probabilistic
vehicle-position estimator; a self-crossing still selects the earliest
equally-near segment. Journey shape highlighting and optional distance labels
are separate from this matcher.

## Verification

Run the native tests and a release-mode synthetic benchmark:

```sh
cargo test --manifest-path native/realtime/Cargo.toml
cargo test --release --manifest-path native/realtime/Cargo.toml \
  trip_location::tests::benchmark_long_route -- --ignored --nocapture
```

The deterministic 100,000-segment test asserts fewer than 128 projected
segments for a representative non-overlapping route; this is a work-count
regression test, not a claim about device latency. Android instrumentation
test `NativeTripLocationMatcherTest` checks the JNI contract on-device.
