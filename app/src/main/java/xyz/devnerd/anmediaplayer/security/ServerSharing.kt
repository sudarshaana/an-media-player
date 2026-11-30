package xyz.devnerd.anmediaplayer.security

/**
 * Which servers may ever be submitted to the public suggestions catalog. Applied on top of
 * the user's opt-in, so even with sharing on, these never leave the device:
 *  - servers that need a sign-in (or carry credentials in the URL)
 *  - home-network / loopback / link-local addresses and local-only hostnames.
 *
 * ISP-hosted (BDIX) servers commonly sit on 10.x / 172.16–31.x inside the ISP's network,
 * which is exactly what the catalog is for, so those ranges stay shareable.
 */
object ServerSharing {
    enum class Block(val reason: String) {
        SIGN_IN("Servers that need a sign-in are never shared."),
        HOME_NETWORK("Home-network addresses are never shared."),
        INVALID("Enter a valid address to share."),
    }

    /** Null = eligible; otherwise why it can't be shared. */
    fun blockReason(url: String, needsAuth: Boolean): Block? {
        if (needsAuth) return Block.SIGN_IN
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return Block.INVALID
        if (!uri.rawUserInfo.isNullOrEmpty()) return Block.SIGN_IN
        val host = uri.host?.lowercase()?.trim('[', ']') ?: return Block.INVALID
        return if (isPersonalHost(host)) Block.HOME_NETWORK else null
    }

    private fun isPersonalHost(host: String): Boolean {
        if (host == "localhost" || !host.contains('.') && !host.contains(':')) return true // single-label LAN names
        if (LOCAL_SUFFIXES.any { host.endsWith(it) }) return true
        if (host.contains(':')) { // IPv6 literal
            return host == "::1" || host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")
        }
        val o = host.split('.').map { it.toIntOrNull() ?: return false }
        if (o.size != 4) return false
        return o[0] == 127 ||                       // loopback
            (o[0] == 192 && o[1] == 168) ||        // home routers
            (o[0] == 169 && o[1] == 254) ||        // link-local
            o[0] == 0
    }

    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain")
}
