//! A trip-local, immutable index. All coordinates are (latitude, longitude).
//! Geometry and stop measures are independent of GPS fixes and realtime times.
use std::sync::OnceLock;

const EARTH_RADIUS: f64 = 6_371_000.0;
const AT_STOP_METERS: f64 = 5.0;
const LEAF_SIZE: usize = 8;
// Outward rounding allowance in the haversine domain. Uncertain bounds must
// cause extra visits, never suppress a possible nearest segment.
const BOUND_EPSILON: f64 = 1e-15;

#[derive(Clone, Copy, Debug)]
pub(crate) struct Point {
    lat: f64,
    lon: f64,
}

impl Point {
    pub(crate) fn new(lat: f64, lon: f64) -> Option<Self> {
        ((-90.0..=90.0).contains(&lat) && (-180.0..=180.0).contains(&lon))
            .then_some(Self { lat, lon })
    }

    fn haversine(self, other: Self) -> f64 {
        let lat = ((other.lat - self.lat).to_radians() * 0.5).sin();
        let lon = ((other.lon - self.lon).to_radians() * 0.5).sin();
        (lat * lat + self.lat.to_radians().cos() * other.lat.to_radians().cos() * lon * lon)
            .clamp(0.0, 1.0)
    }

    fn distance(self, other: Self) -> f64 {
        meters(self.haversine(other))
    }
}

fn meters(a: f64) -> f64 {
    2.0 * EARTH_RADIUS * a.sqrt().asin()
}

fn haversine_radius(distance: f64) -> f64 {
    (distance / (2.0 * EARTH_RADIUS)).sin().powi(2)
}

#[derive(Clone, Copy)]
struct Bounds {
    min_lat: f64,
    max_lat: f64,
    min_lon: f64,
    max_lon: f64,
}

impl Bounds {
    fn segment(a: Point, b: Point) -> Self {
        Self {
            min_lat: a.lat.min(b.lat),
            max_lat: a.lat.max(b.lat),
            min_lon: a.lon.min(b.lon),
            max_lon: a.lon.max(b.lon),
        }
    }

    fn union(self, other: Self) -> Self {
        Self {
            min_lat: self.min_lat.min(other.min_lat),
            max_lat: self.max_lat.max(other.max_lat),
            min_lon: self.min_lon.min(other.min_lon),
            max_lon: self.max_lon.max(other.max_lon),
        }
    }

    // Every projected point lies inside this lat/lon rectangle. In haversine
    // space the latitude term and the longitude term are nonnegative. Bound
    // each independently, including the minimum possible cos(latitude).
    // Longitude separation is circular, even though the legacy projection
    // interpolates raw longitude (including antimeridian-spanning segments).
    fn lower_bound(self, q: Point) -> f64 {
        let dlat = (q.lat - q.lat.clamp(self.min_lat, self.max_lat)).abs();
        let dlon = if (self.min_lon..=self.max_lon).contains(&q.lon) {
            0.0
        } else {
            let wrapped = |lon: f64| {
                let delta = (q.lon - lon).abs();
                delta.min(360.0 - delta)
            };
            wrapped(self.min_lon).min(wrapped(self.max_lon))
        };
        let min_cos = self.min_lat.to_radians().cos()
            .min(self.max_lat.to_radians().cos()).max(0.0);
        (dlat.to_radians() * 0.5).sin().powi(2)
            + q.lat.to_radians().cos().max(0.0) * min_cos
                * (dlon.to_radians() * 0.5).sin().powi(2)
    }
}

#[derive(Clone, Copy)]
struct Segment {
    start: Point,
    end: Point,
    along: f64,
    length: f64,
}

impl Segment {
    fn project(self, q: Point, min_along: f64, index: usize) -> Projection {
        // Same local equirectangular projection and geodesic distance used by
        // the Kotlin matcher. Clamp the first eligible segment to the suffix.
        let cos_lat = ((q.lat + self.start.lat + self.end.lat) / 3.0).to_radians().cos();
        let x = (self.start.lon - q.lon).to_radians() * EARTH_RADIUS * cos_lat;
        let y = (self.start.lat - q.lat).to_radians() * EARTH_RADIUS;
        let dx = (self.end.lon - q.lon).to_radians() * EARTH_RADIUS * cos_lat - x;
        let dy = (self.end.lat - q.lat).to_radians() * EARTH_RADIUS - y;
        let denominator = dx * dx + dy * dy;
        let fraction = if denominator > 0.0 {
            (-(x * dx + y * dy) / denominator).clamp(0.0, 1.0)
        } else {
            0.0
        };
        let fraction = fraction.max(((min_along - self.along) / self.length).clamp(0.0, 1.0));
        let projected = Point {
            lat: self.start.lat + (self.end.lat - self.start.lat) * fraction,
            lon: self.start.lon + (self.end.lon - self.start.lon) * fraction,
        };
        let score = q.haversine(projected);
        Projection {
            score,
            distance: meters(score),
            along: self.along + self.length * fraction,
            index,
        }
    }

    fn end_along(self) -> f64 {
        self.along + self.length
    }
}

#[derive(Clone, Copy, Debug)]
struct Projection {
    score: f64,
    distance: f64,
    along: f64,
    index: usize,
}

struct Node {
    bounds: Bounds,
    end_along: f64,
    first: usize,
    end: usize,
    children: Option<(usize, usize)>,
}

/// A balanced bounding-volume hierarchy over contiguous route segments.
/// Build bottom-up in O(n) time/space (no spatial sort). Keeping route order
/// allows whole subtrees before a previous stop's measure to be discarded.
struct ShapeIndex {
    segments: Vec<Segment>,
    nodes: Vec<Node>,
    root: usize,
}

impl ShapeIndex {
    fn new(shape: &[Point]) -> Option<Self> {
        let mut along = 0.0;
        let mut segments = Vec::with_capacity(shape.len().saturating_sub(1));
        for pair in shape.windows(2) {
            let length = pair[0].distance(pair[1]);
            if length > 0.0 {
                segments.push(Segment { start: pair[0], end: pair[1], along, length });
                along += length;
            }
        }
        if segments.is_empty() {
            return None;
        }
        let mut nodes = Vec::new();
        let root = Self::build(&segments, &mut nodes, 0, segments.len());
        Some(Self { segments, nodes, root })
    }

    fn build(segments: &[Segment], nodes: &mut Vec<Node>, first: usize, end: usize) -> usize {
        let (bounds, children) = if end - first <= LEAF_SIZE {
            let mut bounds = Bounds::segment(segments[first].start, segments[first].end);
            for s in &segments[first + 1..end] {
                bounds = bounds.union(Bounds::segment(s.start, s.end));
            }
            (bounds, None)
        } else {
            let mid = first + (end - first) / 2;
            let left = Self::build(segments, nodes, first, mid);
            let right = Self::build(segments, nodes, mid, end);
            (nodes[left].bounds.union(nodes[right].bounds), Some((left, right)))
        };
        let index = nodes.len();
        nodes.push(Node { bounds, end_along: segments[end - 1].end_along(), first, end, children });
        index
    }

    fn project(&self, q: Point, min_along: f64, max_distance: Option<f64>) -> Option<Projection> {
        let mut search = Search {
            q,
            min_along,
            limit: max_distance.map_or(1.0, haversine_radius),
            best: None,
            #[cfg(test)]
            evaluated: 0,
        };
        self.visit(self.root, self.nodes[self.root].bounds.lower_bound(q), &mut search);
        search.best.filter(|p| max_distance.map_or(true, |d| p.distance <= d))
    }

    fn visit(&self, index: usize, bound: f64, search: &mut Search) {
        let node = &self.nodes[index];
        let cutoff = search.best.map_or(search.limit, |p| p.score);
        if node.end_along < search.min_along || bound > cutoff + BOUND_EPSILON {
            return;
        }
        if let Some((left, right)) = node.children {
            let a = self.nodes[left].bounds.lower_bound(search.q);
            let b = self.nodes[right].bounds.lower_bound(search.q);
            // Visit the promising child first, tightening the bound for the
            // other child. Equal-distance results always use route order.
            if a <= b {
                self.visit(left, a, search);
                self.visit(right, b, search);
            } else {
                self.visit(right, b, search);
                self.visit(left, a, search);
            }
        } else {
            for i in node.first..node.end {
                let segment = self.segments[i];
                if segment.end_along() < search.min_along {
                    continue;
                }
                #[cfg(test)]
                { search.evaluated += 1; }
                let p = segment.project(search.q, search.min_along, i);
                if p.score <= search.limit + BOUND_EPSILON &&
                    search.best.map_or(true, |b| p.distance < b.distance ||
                        (p.distance == b.distance && p.index < b.index)) {
                    search.best = Some(p);
                }
            }
        }
    }
}

struct Search {
    q: Point,
    min_along: f64,
    limit: f64,
    best: Option<Projection>,
    #[cfg(test)]
    evaluated: usize,
}

#[derive(Debug, PartialEq)]
pub(crate) enum Marker {
    AtStop(usize),
    Between { index: usize, progress: f64 },
}

struct Interval {
    index: usize,
    start: f64,
    end: f64,
}

pub(crate) struct TripMatcher {
    shape: ShapeIndex,
    // Latitude-sorted stops retain the original timetable index for tie breaks.
    stops: Vec<(usize, Point)>,
    ordered_stops: Vec<Option<Point>>,
    intervals: OnceLock<Vec<Interval>>,
}

impl TripMatcher {
    pub(crate) fn new(shape: &[Point], stops: &[Option<Point>]) -> Option<Self> {
        if stops.is_empty() {
            return None;
        }
        let shape = ShapeIndex::new(shape)?;
        let mut indexed_stops: Vec<_> = stops.iter().enumerate()
            .filter_map(|(i, p)| p.map(|p| (i, p))).collect();
        indexed_stops.sort_unstable_by(|a, b| a.1.lat.total_cmp(&b.1.lat));

        Some(Self {
            shape,
            stops: indexed_stops,
            ordered_stops: stops.to_vec(),
            intervals: OnceLock::new(),
        })
    }

    fn intervals(&self) -> &[Interval] {
        // Defer the stop-to-shape projections until an on-route fix actually
        // needs a between-stop marker. Off-route users and at-stop users pay
        // only for building the linear-time shape index and sorting stops.
        self.intervals.get_or_init(|| {
            let stops = &self.ordered_stops;
            let mut intervals = Vec::with_capacity(stops.len().saturating_sub(1));
            let mut previous: Option<f64> = None;
            for (i, stop) in stops.iter().enumerate() {
                // A missing coordinate suppresses between-stop matching only.
                let Some(point) = *stop else { return Vec::new(); };
                let minimum = previous.unwrap_or(0.0);
                let Some(projection) = self.shape.project(point, minimum, None) else {
                    return Vec::new();
                };
                let along = projection.along.max(minimum);
                if let Some(start) = previous {
                    if along > start {
                        intervals.push(Interval { index: i - 1, start, end: along });
                    }
                }
                previous = Some(along);
            }
            intervals
        })
    }

    pub(crate) fn locate(&self, q: Point, route_type: i32) -> Option<Marker> {
        let threshold = match route_type {
            0 | 2 | 3 => 100.0,
            1 => 200.0,
            _ => return None,
        };
        let projection = self.shape.project(q, 0.0, Some(threshold))?;
        // A point <=5m away cannot have a latitude separation >5m/R.
        let delta = (AT_STOP_METERS / EARTH_RADIUS).to_degrees() + 1e-10;
        let start = self.stops.partition_point(|(_, p)| p.lat < q.lat - delta);
        let end = self.stops.partition_point(|(_, p)| p.lat <= q.lat + delta);
        let mut nearest: Option<(usize, f64)> = None;
        for &(i, stop) in &self.stops[start..end] {
            let d = q.distance(stop);
            if d <= AT_STOP_METERS && nearest.map_or(true, |(j, old)| d < old || (d == old && i < j)) {
                nearest = Some((i, d));
            }
        }
        if let Some((i, _)) = nearest {
            return Some(Marker::AtStop(i));
        }
        // End measures are monotonically increasing after removing zero-length
        // intervals. At a shared endpoint the earlier nonempty interval wins.
        let intervals = self.intervals();
        let i = intervals.partition_point(|interval| interval.end < projection.along);
        let interval = intervals.get(i)?;
        if projection.along < interval.start {
            return None;
        }
        Some(Marker::Between {
            index: interval.index,
            progress: ((projection.along - interval.start) / (interval.end - interval.start)).clamp(0.0, 1.0),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn p(lat: f64, lon: f64) -> Point {
        Point::new(lat, lon).unwrap()
    }

    fn brute(shape: &ShapeIndex, q: Point, min: f64) -> Option<Projection> {
        let mut best: Option<Projection> = None;
        for (i, &s) in shape.segments.iter().enumerate() {
            if s.end_along() < min {
                continue;
            }
            let candidate = s.project(q, min, i);
            if best.map_or(true, |b| candidate.distance < b.distance) {
                best = Some(candidate);
            }
        }
        best
    }

    fn check_projection(shape: &ShapeIndex, q: Point, min: f64) {
        let fast = shape.project(q, min, None);
        let slow = brute(shape, q, min);
        match (fast, slow) {
            (Some(a), Some(b)) => {
                assert_eq!(a.index, b.index);
                assert_eq!(a.along, b.along);
                assert_eq!(a.distance, b.distance);
            }
            (None, None) => {}
            pair => panic!("projection mismatch: {pair:?}"),
        }
    }

    #[test]
    fn spatial_index_matches_exhaustive_scan_on_curves_loops_and_suffixes() {
        let mut points = Vec::new();
        for i in 0..513 {
            let angle = i as f64 * std::f64::consts::TAU / 128.0;
            points.push(p(34.0 + 0.025 * angle.sin(), -118.0 + 0.025 * angle.cos()));
            if i % 31 == 0 {
                points.push(*points.last().unwrap()); // duplicate vertices
            }
        }
        let index = ShapeIndex::new(&points).unwrap();
        let total = index.segments.last().unwrap().end_along();
        for i in 0..160 {
            let q = p(34.0 + 0.03 * (i as f64 * 1.7).sin(), -118.0 + 0.03 * (i as f64 * 2.1).cos());
            for minimum in [0.0, total * 0.1, total * 0.67, total, total + 1.0] {
                check_projection(&index, q, minimum);
                let reference = brute(&index, q, minimum).filter(|p| p.distance <= 100.0);
                let actual = index.project(q, minimum, Some(100.0));
                assert_eq!(actual.map(|p| p.index), reference.map(|p| p.index));
            }
        }
    }

    #[test]
    fn conservative_bounds_across_dateline_and_near_poles() {
        for center in [0.0, 45.0, 89.9, -89.9] {
            let points: Vec<_> = (0..65).map(|i| {
                p(center + (i as f64 * 0.4).sin() * 0.05,
                    if i % 3 == 0 { -179.9 } else { 179.8 - i as f64 * 0.01 })
            }).collect();
            let shape = ShapeIndex::new(&points).unwrap();
            for lon in [-180.0, -179.95, 0.0, 179.5, 180.0] {
                let query = p(center, lon);
                check_projection(&shape, query, 0.0);
                check_projection(&shape, query, shape.segments[10].along + 1.0);
            }
        }
    }

    #[test]
    fn marker_preserves_thresholds_original_stop_indices_and_progress() {
        let points = [p(0.0, 0.0), p(0.0, 0.01), p(0.0, 0.02)];
        let stops = points.map(Some);
        let matcher = TripMatcher::new(&points, &stops).unwrap();
        assert_eq!(matcher.locate(points[1], 3), Some(Marker::AtStop(1)));
        assert!(matcher.intervals.get().is_none(), "at-stop lookup needs no projections");
        assert!(matches!(matcher.locate(p(0.0, 0.015), 3),
            Some(Marker::Between { index: 1, progress }) if (progress - 0.5).abs() < 1e-9));
        assert!(matcher.intervals.get().is_some());
        assert_eq!(matcher.locate(p(0.0014, 0.015), 3), None); // 156m
        assert!(matches!(matcher.locate(p(0.0014, 0.015), 1), Some(Marker::Between { index: 1, .. })));
        assert_eq!(matcher.locate(points[1], 700), None);
        let missing = TripMatcher::new(&points, &[Some(points[0]), None, Some(points[2])]).unwrap();
        assert_eq!(missing.locate(points[2], 2), Some(Marker::AtStop(2)));
        assert_eq!(missing.locate(points[1], 2), None);
        assert!(TripMatcher::new(&[points[0], points[0]], &stops).is_none());
        assert!(Point::new(f64::NAN, 0.0).is_none());
    }

    #[test]
    fn repeated_stops_follow_monotone_measures_and_ties_use_first_visit() {
        let a = p(0.0, 0.0);
        let b = p(0.0, 0.01);
        let c = p(0.01, 0.01);
        let d = p(0.0, -0.01);
        let shape = [a, b, c, a, d];
        let matcher = TripMatcher::new(&shape, &shape.map(Some)).unwrap();
        assert_eq!(matcher.locate(a, 3), Some(Marker::AtStop(0)));
        let marker = matcher.locate(p(0.0, -0.005), 3).unwrap();
        match marker {
            Marker::Between { index, progress } => {
                assert_eq!(index, 3);
                assert!((progress - 0.5).abs() < 1e-9);
            }
            _ => panic!("expected between stops"),
        }
        let repeated = TripMatcher::new(&shape, &[Some(a), Some(a), Some(b)]).unwrap();
        assert!(matches!(repeated.locate(p(0.0, 0.005), 3),
            Some(Marker::Between { index: 1, progress }) if (progress - 0.5).abs() < 1e-9));
    }

    #[test]
    fn long_route_prunes_most_segments_even_with_suffix_constraint() {
        let shape: Vec<_> = (0..100_001).map(|i| p(51.0, -2.0 + i as f64 * 0.00002)).collect();
        let index = ShapeIndex::new(&shape).unwrap();
        let q = p(51.0001, -0.5);
        let mut search = Search {
            q, min_along: index.segments[50_000].along, limit: 1.0, best: None, evaluated: 0,
        };
        index.visit(index.root, index.nodes[index.root].bounds.lower_bound(q), &mut search);
        let reference = brute(&index, q, search.min_along).unwrap();
        assert_eq!(search.best.unwrap().index, reference.index);
        // This is a structural regression test, not dependent on CPU speed.
        assert!(search.evaluated < 128, "visited {} of 100,000 segments", search.evaluated);
    }

    #[test]
    #[ignore = "manual release-mode microbenchmark"]
    fn benchmark_long_route() {
        use std::{hint::black_box, time::Instant};
        let points: Vec<_> = (0..100_001).map(|i| p(51.0, -2.0 + i as f64 * 0.00002)).collect();
        let stops: Vec<_> = points.iter().step_by(500).copied().map(Some).collect();
        let start = Instant::now();
        let matcher = TripMatcher::new(&points, &stops).unwrap();
        eprintln!("index build: {:?}", start.elapsed());
        let start = Instant::now();
        black_box(matcher.locate(p(51.0001, -1.999), 2));
        eprintln!("first between-stop fix (including stop projections): {:?}", start.elapsed());
        let start = Instant::now();
        for i in 0..1000 {
            black_box(matcher.locate(p(51.0001, -1.999 + i as f64 * 0.001), 2));
        }
        eprintln!("1000 warm fixes: {:?}", start.elapsed());
        // Linear reference performs a suffix scan for every stop on every fix.
        let start = Instant::now();
        let mut minimum = 0.0;
        for stop in stops.into_iter().flatten() {
            minimum = brute(&matcher.shape, stop, minimum).unwrap().along;
        }
        eprintln!("one exhaustive stop projection pass: {:?}", start.elapsed());
    }
}
