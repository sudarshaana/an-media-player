package xyz.devnerd.anmediaplayer.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Resolved network identity used to match against the backend server catalog. */
data class IspInfo(
    val org: String,      // human ISP/ASN org name, e.g. "Carnival Internet"
    val asn: String?,     // "AS138296" if known
    val ip: String?,      // public IP
    val raw: String,      // full org/isp string as returned
)

/**
 * Resolves the user's public-IP → ISP org/ASN. BDIX servers are on-net only, so
 * [asn] is the stable key sent as `isp_asn` to [xyz.devnerd.anmediaplayer.data.ServerApi].
 * Tries ipinfo.io first, falls back to ipapi.co (both HTTPS).
 */
object IspDetector {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun detect(): IspInfo? = withContext(Dispatchers.IO) {
        ipinfo() ?: ipApi()
    }

    private fun get(url: String): String? = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", "AnMediaPlayer").build())
            .execute().use { if (it.isSuccessful) it.body?.string() else null }
    }.getOrNull()

    /** ipinfo.io/json → { "ip": "...", "org": "AS138296 Carnival Internet Ltd" } */
    private fun ipinfo(): IspInfo? {
        val body = get("https://ipinfo.io/json") ?: return null
        return runCatching {
            val o = JSONObject(body)
            val raw = o.optString("org")
            if (raw.isBlank()) return null
            val asn = Regex("^AS\\d+", RegexOption.IGNORE_CASE).find(raw)?.value
            val org = raw.removePrefix(asn ?: "").trim()
            IspInfo(org = org.ifBlank { raw }, asn = asn, ip = o.optString("ip").ifBlank { null }, raw = raw)
        }.getOrNull()
    }

    /**
     * ipapi.co/json (HTTPS) → { "ip": "...", "asn": "AS138296", "org": "Carnival Internet" }.
     * Replaces ip-api.com, whose free tier is plain HTTP only (IP + ISP would travel unencrypted).
     */
    private fun ipApi(): IspInfo? {
        val body = get("https://ipapi.co/json/") ?: return null
        return runCatching {
            val o = JSONObject(body)
            if (o.optBoolean("error")) return null
            val org = o.optString("org")
            if (org.isBlank()) return null
            val asn = Regex("^AS\\d+", RegexOption.IGNORE_CASE).find(o.optString("asn"))?.value
            IspInfo(org = org, asn = asn, ip = o.optString("ip").ifBlank { null }, raw = listOfNotNull(asn, org).joinToString(" "))
        }.getOrNull()
    }
}
