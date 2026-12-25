package enterprises.legitimate.rabbitears.server

import org.json.JSONObject

/** What the server's health answer says of it; name and id are absent before its first run. */
data class Health(val version: String, val name: String?, val id: String?)

fun parseHealth(json: String): Health {
    val o = JSONObject(json)
    return Health(o.getString("version"), o.text("serverName"), o.text("serverId"))
}

// Android's optString gives "null" for a JSON null, where the JVM's org.json gives "".
private fun JSONObject.text(key: String): String? =
    if (isNull(key)) null else getString(key).ifBlank { null }

/** The longest a DNS-SD instance name may be, in UTF-8 bytes. */
private const val MAX_INSTANCE = 63

/**
 * The DNS-SD instance name the server itself advertises for [name]: line breaks as spaces, trimmed,
 * "Rabbit Ears" when blank, cut to whole characters within 63 bytes.
 */
fun instanceName(name: String?): String {
    var n = name.orEmpty().replace('\r', ' ').replace('\n', ' ').trim()
    if (n.isEmpty()) return "Rabbit Ears"
    while (n.toByteArray().size > MAX_INSTANCE) n =
        n.dropLast(if (n.last().isLowSurrogate()) 2 else 1)
    return n
}
