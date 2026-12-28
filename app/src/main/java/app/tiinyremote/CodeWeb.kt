package app.tiinyremote

/** Web search in Code (5.8.137): the parts that need no phone, so they can be tested. */
object CodeWeb {
    val TOOLS = setOf("web_search", "open_page")

    /** Told to the model while Web search is on. */
    const val PROMPT = "You can search the web with web_search and read a result with open_page: use them for the documentation of a " +
        "library, an API or an error you don't know well enough, not for what you know. Search with names and versions only; never " +
        "put the project's code, keys or anything private into a query. Only pages from your own search results can be read."

    /** The same address, written slightly differently (no #part, no trailing /, any case in the scheme and host). */
    fun same(u: String): String {
        val plain = u.trim().substringBefore('#').trimEnd('/')
        val head = plain.substringBefore("://", "")
        if (head.isEmpty()) return plain
        val rest = plain.substringAfter("://")
        return head.lowercase() + "://" + rest.substringBefore('/').lowercase() + (if ('/' in rest) "/" + rest.substringAfter('/') else "")
    }

    /** Why [url] isn't read, as the model is told; null: it is one of [found], this request's search results. */
    fun whyNot(url: String, found: Set<String>): String? = when {
        url.isBlank() -> "Give the address of a page from web_search's results."
        !url.startsWith("http://", true) && !url.startsWith("https://", true) -> "Only web addresses (http or https) can be read."
        same(url) !in found -> "That address can't be read: only pages from this request's web_search results can. Search first, then open one of the results."
        else -> null
    }
}
