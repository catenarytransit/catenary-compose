package com.catenarymaps.catenary

/** A reused vehicle label must not place a different GTFS trip on the journey map. */
internal fun VehicleRealtimeData.matchesJourneyTrip(identity: RamondaTripIdentity): Boolean {
    val reported = trip ?: return true
    return (reported.trip_id == null || reported.trip_id == identity.trip_id) &&
            (reported.route_id == null || identity.route_id == null || reported.route_id == identity.route_id) &&
            (reported.start_date == null || identity.start_date == null || reported.start_date == identity.start_date) &&
            (reported.start_time == null || identity.start_time == null || reported.start_time == identity.start_time)
}

/** Spruce fallback requires an explicit matching trip and compatible run metadata. */
internal fun VehiclePosition.matchesSelectedJourneyTrip(identity: RamondaTripIdentity): Boolean {
    val reported = trip ?: return false
    val point = position ?: return false
    return reported.trip_id == identity.trip_id &&
            (identity.route_id == null || reported.route_id == identity.route_id) &&
            (identity.start_date == null || reported.start_date == identity.start_date) &&
            (identity.start_time == null || reported.start_time == identity.start_time) &&
            point.latitude.isFinite() && point.longitude.isFinite() &&
            point.latitude in -90.0..90.0 && point.longitude in -180.0..180.0
}
