package com.jioenhance.mobile.data

/**
 * The one DNS name the STB must resolve to this phone, plus the exact NextDNS
 * endpoints the TV needs. Keeping these in one place stops the UI and the API
 * client from drifting apart.
 */
object NextDnsGuide {

    const val REWRITE_HOST = "acs.oss.jio.com"

    /** The TV's Private DNS field accepts a hostname, never a bare IP address. */
    fun privateDnsHost(profileId: String): String {
        val id = profileId.trim().lowercase()
        return if (id.isBlank()) "" else "$id.dns.nextdns.io"
    }

    /** Opens the profile's setup page on the phone, where the Linked IP DNS pair lives. */
    fun setupUrl(profileId: String): String {
        val id = profileId.trim()
        return if (id.isBlank()) "https://my.nextdns.io" else "https://my.nextdns.io/$id/setup"
    }

    /** Domains FerroSTB recommends blocking once ADB is open. */
    val heartbeatHosts: List<String> = listOf(
        "jiodeviceheartbeat-v4.jio.com",
        "jiodeviceheartbeat-v6.jio.com"
    )
}
