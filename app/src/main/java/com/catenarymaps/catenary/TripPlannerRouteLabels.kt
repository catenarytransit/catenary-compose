package com.catenarymaps.catenary

private val timelineRouteSuffix = Regex("""(?:\s+\b(?:line|branch))+$""", RegexOption.IGNORE_CASE)

/** Trim complete trailing words only; preserve names such as Branchville and Skyline. */
internal fun timelineRouteName(name: String): String =
    name.trim().replace(timelineRouteSuffix, "")

/** National Rail uses operator names except for networks with named lines. */
private fun DirectionsLeg.routingRailAgencyId(): String? =
    NationalRailUtils.normalizeAgencyId(agencyId)
        ?.takeIf { it in NationalRailUtils.KNOWN_AGENCIES || it in setOf("TW", "ME", "HX") }
        ?: NationalRailUtils.normalizeAgencyId(routeId?.substringAfterLast(':')?.substringBefore('-')?.substringBefore('_'))
            ?.takeIf { it in NationalRailUtils.KNOWN_AGENCIES || it in setOf("TW", "ME", "HX") }

internal fun DirectionsLeg.routingShowsRouteName(): Boolean =
    NationalRailUtils.showsRouteName(chateau, routingRailAgencyId()) ||
        agencyName?.trim()?.lowercase(java.util.Locale.ROOT) in setOf(
            "london overground", "elizabeth line", "merseyrail", "tyne and wear metro", "heathrow express"
        )

internal fun DirectionsLeg.routingOperatorLabel(): String? =
    if (routingShowsRouteName()) null else
        agencyName?.trim()?.takeIf { it.isNotEmpty() }
            ?: NationalRailUtils.getAgencyInfo(routingRailAgencyId(), null)?.name
            // The headcode is shown separately; it is not an operator name.

/** GTFS permits an empty short name (notably every named Overground line). */
internal fun DirectionsLeg.routingRouteNames(preview: Boolean): Pair<String?, String?> {
    fun name(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { if (preview) timelineRouteName(it) else it }?.takeIf { it.isNotEmpty() }
    return name(routeShortName) to name(routeLongName)
}

/** Metro-like National Rail services use their line names instead of operational headcodes. */
private val metroLikeRailAgencies = setOf("TW", "ME", "LO", "XR")
private val metroLikeRailAgencyNames = setOf(
    "tyne and wear metro", "merseyrail", "london overground", "elizabeth line"
)

internal fun DirectionsLeg.routingNationalRailTrainNumber(): String? =
    if (street || chateau != "nationalrailuk" ||
        routingRailAgencyId() in metroLikeRailAgencies ||
        agencyName?.trim()?.lowercase(java.util.Locale.ROOT) in metroLikeRailAgencyNames
    ) null else tripShortName?.trim()?.takeIf { it.isNotEmpty() }

internal fun DirectionsLeg.routingNationalRailLogo(): NationalRailUtils.AgencyInfo? =
    if (street || chateau != "nationalrailuk") null else
        NationalRailUtils.getAgencyInfo(routingRailAgencyId(), agencyName)?.takeIf { it.icon != null }

/** Keep existing trip-short-name behavior outside the National Rail feed. */
internal fun DirectionsLeg.routingDetailTripNumber(): String? =
    (if (chateau == "nationalrailuk") routingNationalRailTrainNumber()
    else tripShortName?.trim()?.takeIf { it.isNotEmpty() })
        ?.takeUnless { it == routingOperatorLabel() }
