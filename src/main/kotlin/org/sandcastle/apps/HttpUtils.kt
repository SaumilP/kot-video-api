package org.sandcastle.apps

object HttpUtils {
    fun accepts(acceptHeader: String, toAccept: String): Boolean {
        val acceptValues = acceptHeader.split("\\s*(,|;)\\s*".toRegex()).map { it.trim() }.toSet()
        return toAccept in acceptValues
                || toAccept.replace("/.*$".toRegex(), "/*") in acceptValues
                || "*/*" in acceptValues
    }

    /**
     * True when an If-Match / If-None-Match / If-Range header lists [etag] or `*`.
     * Entity tags are compared without quotes and without a weak `W/` prefix.
     */
    fun matches(matchHeader: String, etag: String): Boolean {
        val wanted = normalizeEtag(etag)
        return matchHeader.split(",").map { it.trim() }.any { it == "*" || normalizeEtag(it) == wanted }
    }

    private fun normalizeEtag(value: String): String = value.trim().removePrefix("W/").trim('"')
}
