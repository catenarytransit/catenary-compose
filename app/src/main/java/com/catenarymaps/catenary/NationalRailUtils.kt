package com.catenarymaps.catenary

object NationalRailUtils {
    private val routeNameAgencies = setOf("TW", "ME", "LO", "XR", "HX")

    internal fun normalizeAgencyId(agencyId: String?): String? =
        agencyId?.trim()?.takeIf { it.isNotEmpty() }?.substringAfterLast(':')
            ?.trim()?.uppercase(java.util.Locale.ROOT)?.let { if (it == "EL") "XR" else it }

    fun showsRouteName(chateau: String?, agencyId: String?): Boolean =
        chateau != "nationalrailuk" || normalizeAgencyId(agencyId) in routeNameAgencies

    data class AgencyInfo(val name: String, val icon: String?)

    private val AGENCY_MAP =
        mapOf(
            "GW" to AgencyInfo("Great Western Railway", "GreaterWesternRailway.svg"),
            "GWR" to AgencyInfo("Great Western Railway", "GreaterWesternRailway.svg"),
            "SW" to AgencyInfo("South Western Railway", "SouthWesternRailway.svg"),
            "SN" to AgencyInfo("Southern", "SouthernIcon.svg"),
            "CC" to AgencyInfo("c2c", "c2c_logo.svg"),
            "LE" to AgencyInfo("Greater Anglia", null),
            "CH" to AgencyInfo("Chiltern Railways", null),
            "VT" to AgencyInfo("Avanti West Coast", null),
            "HT" to AgencyInfo("Hull Trains", null),
            "GN" to AgencyInfo("Great Northern", "GN-logo.svg"),
            "TL" to AgencyInfo("Thameslink", "ThamesLink.svg"),
            "LO" to AgencyInfo("London Overground", "uk-london-overground.svg"),
            "AW" to AgencyInfo("Transport for Wales", null),
            "SR" to AgencyInfo("ScotRail", null),
            "GR" to AgencyInfo("London North Eastern Railway", null),
            "EM" to AgencyInfo("East Midlands Railway", null),
            "LM" to AgencyInfo("West Midlands Railway", null),
            "SE" to AgencyInfo("Southeastern", null),
            "XC" to AgencyInfo("CrossCountry", null),
            "XR" to
                    AgencyInfo(
                        "Elizabeth Line",
                        "Elizabeth_line_roundel.png"
                    ) // Elizabeth Line usually XR or EL
        )

    private val NAME_MAP =
        mapOf(
            "gwr" to AgencyInfo("Great Western Railway", "GreaterWesternRailway.svg"),
            "first greater western" to AgencyInfo("Great Western Railway", "GreaterWesternRailway.svg"),
            "first greater western ltd" to AgencyInfo("Great Western Railway", "GreaterWesternRailway.svg"),
            "great western railway (gwr)" to AgencyInfo("Great Western Railway", "GreaterWesternRailway.svg"),
            "london overground" to
                    AgencyInfo("London Overground", "uk-london-overground.svg"),
            "c2c" to AgencyInfo("c2c", "c2c_logo.svg"),
            "elizabeth line" to AgencyInfo("Elizabeth Line", "Elizabeth_line_roundel.png")
        )

    fun getAgencyInfo(agencyId: String?, agencyName: String?): AgencyInfo? {
        normalizeAgencyId(agencyId)?.let { AGENCY_MAP[it] }?.let { return it }
        if (agencyName != null) {
            val name = agencyName.trim()
            NAME_MAP[name.lowercase()]?.let { return it }
            AGENCY_MAP.values.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { return it }
        }
        return null
    }

    internal fun logoFile(iconName: String, dark: Boolean): String =
        if (dark && iconName == "GreaterWesternRailway.svg") "GreaterWesternRailwayBrighter.svg" else iconName

    fun getAgencyIconUrl(agencyId: String?, agencyName: String?): String? {
        val info = getAgencyInfo(agencyId, agencyName)
        return info?.icon?.let { "https://maps.catenarymaps.org/agencyicons/$it" }
    }

    // List of agencies that should be consolidated/handled
    val KNOWN_AGENCIES = AGENCY_MAP.keys
}
