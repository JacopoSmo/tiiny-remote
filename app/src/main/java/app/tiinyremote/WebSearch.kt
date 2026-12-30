package app.tiinyremote

import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Web search through the user's own SearXNG (on the NAS), and reading a page, for the chat's "Web search". */
object WebSearch {
    class Hit(val title: String, val url: String, val snippet: String)

    /** Only web addresses: a result pointing at intent:// or another app's scheme would open that app when tapped. */
    private fun web(url: String) = url.startsWith("https://", true) || url.startsWith("http://", true)

    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Mobile Safari/537.36"

    private fun get(
        url: String, timeoutSec: Int, max: Int, post: String? = null, postType: String = "application/x-www-form-urlencoded",
        headers: Map<String, String> = emptyMap(), connectSec: Int = 10, publicOnly: Boolean = false,
        /** Redirects only within the first site (a site allowed once can't pass a read on to another, 5.8.21). */
        sameHost: Boolean = false,
    ): Pair<Int, Pair<String, ByteArray>> {
        var u = URL(url)
        var body = post
        val firstHost = u.host
        repeat(5) {
            if (sameHost && !u.host.equals(firstHost, true)) throw MediaException("$firstHost sends it on to ${u.host}, which wasn't allowed: not followed.")
            if (publicOnly) checkPublic(u)
            // Not a page read from the web (a search engine, a key's service): plain http only at home (Net).
            else Net.check(u, "This address")
            // Plain http from the web: fetched by hand from the address just checked (a name that points at the home
            // network a moment later, DNS rebinding, can't redirect it). https: below, the connection's address is
            // checked before anything is sent.
            if (publicOnly && u.protocol == "http" && body == null) {
                val r = plainGet(u, connectSec, timeoutSec, max)
                if (r.code in 300..399) {
                    u = URL(u, r.headers["location"] ?: return r.code to ("" to ByteArray(0)))
                    return@repeat
                }
                return r.code to ((r.headers["content-type"] ?: "") to r.body)
            }
            val c = u.openConnection() as HttpURLConnection
            if (publicOnly && c is javax.net.ssl.HttpsURLConnection) c.sslSocketFactory = PublicOnlySsl
            c.connectTimeout = connectSec * 1000
            c.readTimeout = timeoutSec * 1000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "application/json, text/html;q=0.9, */*;q=0.5")
            c.setRequestProperty("Accept-Language", "en,de;q=0.8")
            // Keys (Tavily's) go only to the site they're for, never to where it redirects.
            if (u.host.equals(firstHost, true)) for ((k, v) in headers) c.setRequestProperty(k, v)
            try {
                body?.let { b ->
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", postType)
                    c.outputStream.use { it.write(b.toByteArray()) }
                }
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: return code to ("" to ByteArray(0))
                    u = URL(u, loc)
                    body = null
                    return@repeat
                }
                val stream = if (code >= 400) c.errorStream else c.inputStream
                val bytes = stream?.use { s ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (out.size() < max) {
                        val n = s.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: ByteArray(0)
                return code to ((c.contentType ?: "") to bytes)
            } finally {
                c.disconnect()
            }
        }
        throw MediaException("Too many redirects.")
    }

    /** An answer fetched by hand: status, headers (lower-case names), body. */
    class Plain(val code: Int, val headers: Map<String, String>, val body: ByteArray)

    /** The checked public address of [u]'s host (DNS looked up once, here). */
    private fun publicAddress(u: URL): java.net.InetAddress = checkPublic(u)

    /**
     * A plain-http GET to exactly the address [checkPublic] found (HTTP/1.0: no chunks, the server closes at the end),
     * so a second, different DNS answer can't send it into the home network.
     */
    private fun plainGet(u: URL, connectSec: Int, timeoutSec: Int, max: Int): Plain {
        val addr = publicAddress(u)
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress(addr, if (u.port > 0) u.port else 80), connectSec * 1000)
            s.soTimeout = timeoutSec * 1000
            val path = (u.path.ifEmpty { "/" }) + (u.query?.let { "?$it" } ?: "")
            s.getOutputStream().write(("GET $path HTTP/1.0\r\nHost: ${u.host}${if (u.port > 0) ":${u.port}" else ""}\r\nUser-Agent: $UA\r\n" +
                "Accept: application/json, text/html;q=0.9, */*;q=0.5\r\nAccept-Language: en,de;q=0.8\r\nAccept-Encoding: identity\r\n" +
                "Connection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
            val inp = java.io.BufferedInputStream(s.getInputStream())
            fun line(): String {
                val b = java.io.ByteArrayOutputStream()
                while (true) {
                    val c = inp.read()
                    if (c < 0 || c == '\n'.code) break
                    if (c != '\r'.code && b.size() < 8192) b.write(c)
                }
                return b.toString("ISO-8859-1")
            }
            val code = line().split(' ').getOrNull(1)?.toIntOrNull() ?: throw MediaException("The page didn't answer in HTTP.")
            val headers = HashMap<String, String>()
            while (true) {
                val h = line()
                if (h.isEmpty()) break
                val i = h.indexOf(':')
                if (i > 0 && headers.size < 100) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (out.size() < max) {
                val n = inp.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
            return Plain(code, headers, out.toByteArray())
        }
    }

    /**
     * TLS for pages from the web: the socket the connection made is checked to lead to a public address before the
     * handshake, so nothing is sent if the name pointed into the home network a moment after [checkPublic].
     */
    private object PublicOnlySsl : javax.net.ssl.SSLSocketFactory() {
        private val base get() = javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory()
        private fun guard(a: java.net.InetAddress?) {
            if (a == null || isLocal(a)) throw java.io.IOException("Pages on your own network can't be opened from the chat.")
        }
        override fun createSocket(s: java.net.Socket, host: String, port: Int, autoClose: Boolean): java.net.Socket {
            guard(s.inetAddress)
            return base.createSocket(s, host, port, autoClose)
        }
        override fun createSocket(host: String, port: Int) = base.createSocket(host, port).also { guard(it.inetAddress) }
        override fun createSocket(host: String, port: Int, la: java.net.InetAddress, lp: Int) = base.createSocket(host, port, la, lp).also { guard(it.inetAddress) }
        override fun createSocket(a: java.net.InetAddress, port: Int): java.net.Socket { guard(a); return base.createSocket(a, port) }
        override fun createSocket(a: java.net.InetAddress, port: Int, la: java.net.InetAddress, lp: Int): java.net.Socket { guard(a); return base.createSocket(a, port, la, lp) }
        override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites
    }

    /** Hits and where they came from. */
    class Found(val hits: List<Hit>, val via: String, val skipped: List<String> = emptyList())

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /**
     * Searches with what's set up: your SearXNG when it answers (at home or on the VPN), otherwise straight from the
     * phone: Tavily if you added a key, else Bing, DuckDuckGo, then Wikipedia. mode: auto, searx (only SearXNG) or phone.
     */
    fun search(s: AppSettings, query: String, count: Int = 6): Found {
        // How long real queries are (5.8.159), never what they say: the limit of 200 characters (Safety.QUERY_MOST)
        // was chosen, not measured, and this is what it will be judged by.
        ApiLog.add("web search: a query of ${query.length} characters", "Search")
        val errors = ArrayList<String>()
        val useSearx = s.searchMode != "phone" && s.searxUrl.isNotBlank()
        if (useSearx) {
            try {
                return Found(searx(s.searxUrl, query, count, if (s.searchMode == "searx") 10 else 4), "SearXNG", errors)
            } catch (e: Exception) {
                if (s.searchMode == "searx") throw e
                errors.add("SearXNG: ${e.message}")
            }
        }
        if (s.searchMode == "searx") throw MediaException("Set your SearXNG address in Settings → Web search first.")
        if (s.tavilyKey.isNotBlank()) {
            try {
                // Nothing found isn't the end: the engines without a key are asked next (5.8.28).
                val hits = tavily(s.tavilyKey, query, count, false)
                if (hits.isNotEmpty()) return Found(hits, "Tavily")
                errors.add("Tavily: no results")
            } catch (e: Exception) {
                errors.add("Tavily: ${e.message}")
            }
        }
        for ((name, fn) in listOf<Pair<String, () -> List<Hit>>>(
            "Bing" to { bingRss("https://www.bing.com/search?format=rss&setlang=en&q=${enc(query)}", count) },
            "DuckDuckGo" to { duckDuckGo(query, count) },
            "DuckDuckGo Lite" to { duckLite(query, count) },
        )) {
            try {
                val hits = fn()
                if (hits.isNotEmpty()) return Found(hits, name, errors)
                errors.add("$name: no results")
            } catch (e: Exception) {
                errors.add("$name: ${e.message}")
            }
        }
        try {
            return Found(wikipedia(query, count), "Wikipedia", errors)
        } catch (e: Exception) {
            errors.add("Wikipedia: ${e.message}")
        }
        throw MediaException("Web search failed (${errors.joinToString("; ")}). Is the phone online?")
    }

    /**
     * Current news: SearXNG's news category when reachable, Tavily's news search with a key, else Bing News and
     * Google News feeds. topic blank = top stories; region "ch", "de", "us", "uk" or blank for world (English).
     */
    fun news(s: AppSettings, topic: String, region: String, count: Int = 10): Found {
        if (topic.isNotBlank()) ApiLog.add("news: a topic of ${topic.length} characters", "Search")
        val errors = ArrayList<String>()
        val q = topic.trim()
        // SearXNG's news of the day, else of the week; only a handful (2 stray items, say) goes on to the other sources.
        var few: List<Hit> = emptyList()
        // Where and in which language: the region asked for, else the phone's own country and language, for a topic too
        // (5.8.31; only for headlines without a topic since 5.8.28: a topic's news always came from the US edition).
        // No location is read for it: it is the phone's region setting.
        val (hl, gl, world) = edition(region, headlines = true)
        // Headlines without a topic: with "Only SearXNG" its news category is asked for today's news in that language
        // (5.8.28: it was asked for the words "top news", which found pages with those words in them, lists of "Top
        // 10 news sites" among them). With the phone's sources allowed, their own headline feeds are better and stay first.
        val sq = q.ifEmpty { if (s.searchMode == "searx") TODAY[hl] ?: TODAY.getValue("en") else "" }
        if (s.searchMode != "phone" && s.searxUrl.isNotBlank() && sq.isNotEmpty()) {
            try {
                for (range in listOf("day", "week")) {
                    val lang = if (q.isEmpty()) "&language=$hl-$gl" else ""
                    val hits = searx(s.searxUrl, sq, count + 6, if (s.searchMode == "searx") 10 else 4, "&categories=news&time_range=$range$lang")
                        .let { if (q.isEmpty()) headlines(it) else it }.take(count)
                    if (hits.size >= 4) return Found(hits, "SearXNG news", errors)
                    if (hits.size > few.size) few = hits
                }
                errors.add("SearXNG: only ${few.size} news items")
            } catch (e: Exception) {
                errors.add("SearXNG: ${e.message}")
            }
        }
        if (s.searchMode == "searx") {
            if (few.isNotEmpty()) return Found(few, "SearXNG news", errors)
            throw MediaException("SearXNG had no news (${errors.joinToString("; ").ifBlank { if (s.searxUrl.isBlank()) "no SearXNG address is set: Settings → Web search" else "it returned nothing" }}).")
        }
        if (s.tavilyKey.isNotBlank()) {
            try {
                val hits = tavily(s.tavilyKey, q.ifEmpty { TODAY[hl] ?: TODAY.getValue("en") }, count, true)
                if (hits.isNotEmpty()) return Found(hits, "Tavily news", errors)
            } catch (e: Exception) {
                errors.add("Tavily: ${e.message}")
            }
        }
        for ((name, fn) in listOfNotNull<Pair<String, () -> List<Hit>>>(
            "Google News" to {
                val base = if (q.isEmpty()) "https://news.google.com/rss" + (if (world) "/headlines/section/topic/WORLD" else "")
                else "https://news.google.com/rss/search"
                val qs = (if (q.isEmpty()) "" else "q=${enc("$q when:1d")}&") + "hl=$hl-$gl&gl=$gl&ceid=$gl:$hl"
                val own = rss("$base?$qs", count, google = true)
                // A topic with fewer than three items in the phone's edition: the world's (English) is asked as well,
                // the region's own items first.
                if (q.isEmpty() || world || own.size >= 3) own else {
                    val more = try {
                        rss("https://news.google.com/rss/search?q=${enc("$q when:1d")}&hl=en-US&gl=US&ceid=US:en", count, google = true)
                    } catch (_: Exception) {
                        emptyList()
                    }
                    (own + more.filter { m -> own.none { it.url == m.url || it.title.trim().equals(m.title.trim(), ignoreCase = true) } }).take(count)
                }
            },
            "Bing News" to {
                bingRss("https://www.bing.com/news/search?format=rss&cc=$gl&setlang=$hl&q=${enc(q.ifEmpty { TODAY[hl] ?: TODAY.getValue("en") })}", count + 6)
                    .let { if (q.isEmpty()) headlines(it) else it }.take(count)
            },
            // The phone's own edition gave nothing (a language and country Google has no edition for): the world's, in English.
            ("Google News (world)" to { rss("https://news.google.com/rss/headlines/section/topic/WORLD?hl=en-US&gl=US&ceid=US:en", count, google = true) })
                .takeIf { q.isEmpty() && !world },
        )) {
            try {
                val hits = fn()
                if (hits.isNotEmpty()) return Found(hits, name, errors)
                errors.add("$name: no results")
            } catch (e: Exception) {
                errors.add("$name: ${e.message}")
            }
        }
        if (few.isNotEmpty()) return Found(few, "SearXNG news", errors)
        throw MediaException("Couldn't get news (${errors.joinToString("; ")}). Is the phone online?")
    }

    /** "Today's news" as one would search for it, by language: for a news search without a topic. */
    internal val TODAY = mapOf("en" to "news today", "de" to "Nachrichten heute", "fr" to "actualités du jour", "it" to "notizie di oggi",
        "es" to "noticias de hoy", "pt" to "notícias de hoje", "nl" to "nieuws vandaag")

    /** Google News' editions by country: the languages each has (the first is the usual one). */
    private val EDITIONS = mapOf("CH" to listOf("de", "fr", "it"), "DE" to listOf("de"), "AT" to listOf("de"), "FR" to listOf("fr"), "IT" to listOf("it"),
        "GB" to listOf("en"), "US" to listOf("en"), "ES" to listOf("es"), "PT" to listOf("pt"), "NL" to listOf("nl"), "BE" to listOf("nl", "fr"),
        "IE" to listOf("en"), "CA" to listOf("en", "fr"), "AU" to listOf("en"), "NZ" to listOf("en"), "IN" to listOf("en"), "SG" to listOf("en"))

    /**
     * Language, country and "the world's news" for a news request: the [region] asked for ("ch", "de", "uk"…); with
     * none and [headlines] (no topic), the phone's own language and country, where Google News has that edition
     * (a phone set to English in Switzerland gets the Swiss edition in German: there's no English one).
     */
    internal fun edition(region: String, headlines: Boolean, locale: java.util.Locale = java.util.Locale.getDefault()): Triple<String, String, Boolean> {
        val named = when (region.trim().lowercase()) {
            "ch", "switzerland", "schweiz" -> "CH"
            "de", "germany" -> "DE"
            "at", "austria" -> "AT"
            "uk", "gb" -> "GB"
            "us", "usa" -> "US"
            "fr", "france" -> "FR"
            "it", "italy" -> "IT"
            else -> null
        }
        val country = named ?: locale.country.uppercase().takeIf { headlines && region.isBlank() && it in EDITIONS }
            ?: return Triple("en", "US", true)
        val langs = EDITIONS.getValue(country)
        return Triple(locale.language.lowercase().takeIf { named == null && it in langs } ?: langs[0], country, false)
    }

    private val LISTICLE = Regex("(?i)\\b(?:top|best|die besten|les meilleurs)\\s+\\d+\\b|^\\s*\\d+\\s+(?:best|top)\\b")
    private val HUB = Regex("(?i)^\\s*(?:top[- ]?news|latest news|breaking news|news today|today'?s news|aktuelle nachrichten|nachrichten(?: heute)?|schlagzeilen|news|actualités|notizie)\\b\\s*(?:[-–|:]\\s*(?:\\S+\\s*){1,2})?$")

    /**
     * Headlines only: no lists ("Top 10 news sites"), no front pages and news portals (a site's start page, a title
     * that is only "Top News | Site"). When that leaves fewer than three, the list as it came.
     */
    internal fun headlines(hits: List<Hit>): List<Hit> {
        val kept = hits.filter { h ->
            val path = runCatching { URL(h.url).path.trimEnd('/') }.getOrDefault("x")
            path.isNotEmpty() && !Regex("(?i)/(?:news|nachrichten|aktuell|top-?news|schlagzeilen)$").containsMatchIn(path) &&
                !LISTICLE.containsMatchIn(h.title) && !HUB.matches(h.title)
        }
        return if (kept.size >= 3) kept else hits
    }

    /**
     * A Google News link ("…/rss/articles/CBMi…", some hundreds of characters) as the article's own address where
     * the link carries it (the older form does, base64 inside); else as it came. Nothing is looked up.
     */
    internal fun googleLink(link: String): String {
        val token = Regex("news\\.google\\.com/(?:rss/)?articles/([A-Za-z0-9_-]{20,})").find(link)?.groupValues?.get(1) ?: return link
        val bytes = runCatching { java.util.Base64.getUrlDecoder().decode(token.trimEnd('=')) }.getOrNull() ?: return link
        val text = String(bytes, Charsets.ISO_8859_1)
        val url = Regex("https?://[\\x21-\\x7e]+").find(text)?.value ?: return link
        // The address ends where the next field begins (a control byte); a second copy (the AMP one) may follow.
        return url.takeIf { web(it) && runCatching { URL(it).host.contains('.') }.getOrDefault(false) } ?: link
    }

    private fun tag(item: String, name: String): String {
        val m = Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(item) ?: return ""
        return m.groupValues[1].replace(Regex("^\\s*<!\\[CDATA\\[|]]>\\s*$"), "").trim()
    }

    /** An RSS feed's items. Google News titles end in " - Source"; its links are redirects, so the source goes in the snippet. */
    private fun rss(url: String, count: Int, google: Boolean = false): List<Hit> {
        val (code, res) = get(url, 20, 2_000_000)
        if (code != 200) throw MediaException("HTTP $code")
        val xml = String(res.second)
        if (!xml.contains("<rss") && !xml.contains("<feed")) throw MediaException("no feed came back")
        return Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(xml).take(count).map { m ->
            val it = m.groupValues[1]
            var link = htmlText(tag(it, "link"))
            Regex("[?&]url=([^&]+)").find(link)?.let { u -> link = java.net.URLDecoder.decode(u.groupValues[1], "UTF-8") }
            if (google) link = googleLink(link)
            val date = tag(it, "pubDate")
            val src = htmlText(tag(it, "source")).ifEmpty { htmlText(tag(it, "News:Source")) }
            val desc = if (google) "" else htmlText(tag(it, "description"))
            Hit(htmlText(tag(it, "title")), link, listOf(src, date, desc).filter { s -> s.isNotBlank() }.joinToString(" · "))
        }.filter { it.title.isNotBlank() && web(it.url) }.toList()
    }

    /** Bing's RSS answers (web or news); news links are click-redirects carrying the real address. */
    private fun bingRss(url: String, count: Int) = rss(url, count)

    /** DuckDuckGo Lite: a second, simpler page to try. */
    fun duckLite(query: String, count: Int): List<Hit> {
        val (code, res) = get("https://lite.duckduckgo.com/lite/", 20, 1_500_000, "q=${enc(query)}&kl=wt-wt")
        if (code != 200) throw MediaException("HTTP $code")
        val html = String(res.second)
        if (html.contains("anomaly") || html.contains("challenge")) throw MediaException("it asked for a captcha")
        val links = Regex("<a[^>]+href=\"([^\"]+)\"[^>]+class=['\"]result-link['\"][^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).toList()
        val snippets = Regex("<td[^>]+class=['\"]result-snippet['\"][^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { htmlText(it.groupValues[1]) }.toList()
        val out = ArrayList<Hit>()
        for ((i, m) in links.withIndex()) {
            var href = Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
            Regex("[?&]uddg=([^&]+)").find(href)?.let { href = java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }
            if (href.startsWith("//")) href = "https:$href"
            if (!web(href) || href.contains("duckduckgo.com/y.js")) continue
            out.add(Hit(htmlText(m.groupValues[2]), href, snippets.getOrElse(i) { "" }))
            if (out.size >= count) break
        }
        return out
    }

    fun tavily(key: String, query: String, count: Int, news: Boolean): List<Hit> {
        val o = JSONObject().put("query", query).put("max_results", count).put("search_depth", "basic")
        if (news) o.put("topic", "news").put("time_range", "day")
        val body = o.toString()
        val (code, res) = get("https://api.tavily.com/search", 30, 2_000_000, body, "application/json", mapOf("Authorization" to "Bearer ${key.trim()}"))
        if (code == 401 || code == 403) throw MediaException("the key was refused")
        if (code == 432 || code == 429) throw MediaException("this month's free searches are used up")
        if (code != 200) throw MediaException("HTTP $code")
        val list = JSONObject(String(res.second)).optJSONArray("results") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val r = list.optJSONObject(i) ?: return@mapNotNull null
            Hit(r.optString("title").ifBlank { r.optString("url") }, r.optString("url"),
                listOf(r.optString("published_date"), r.optString("content").trim()).filter { it.isNotBlank() && it != "null" }.joinToString(" · "))
        }.filter { web(it.url) }
    }

    private fun htmlText(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().trim()

    /** DuckDuckGo's plain HTML results page (no key; unofficial, so it can stop working or ask for a captcha). */
    fun duckDuckGo(query: String, count: Int): List<Hit> {
        val (code, res) = get("https://html.duckduckgo.com/html/", 20, 1_500_000, "q=${enc(query)}&kl=wt-wt")
        if (code == 202) throw MediaException("it refused the app (HTTP 202, a bot check)")
        if (code != 200) throw MediaException("HTTP $code")
        val html = String(res.second)
        if (html.contains("anomaly-modal") || html.contains("challenge-form")) throw MediaException("it asked for a captcha")
        val links = Regex("<a[^>]+class=\"result__a\"[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).toList()
        val snippets = Regex("<a[^>]+class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { htmlText(it.groupValues[1]) }.toList()
        val out = ArrayList<Hit>()
        for ((i, m) in links.withIndex()) {
            var href = Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
            Regex("[?&]uddg=([^&]+)").find(href)?.let { href = java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }
            if (href.startsWith("//")) href = "https:$href"
            if (!web(href) || href.contains("duckduckgo.com/y.js")) continue // ads
            out.add(Hit(htmlText(m.groupValues[2]), href, snippets.getOrElse(i) { "" }))
            if (out.size >= count) break
        }
        return out
    }

    /** Wikipedia's search API: always free, a last resort for facts. */
    fun wikipedia(query: String, count: Int): List<Hit> {
        val out = ArrayList<Hit>()
        for (lang in listOf("en", "de")) {
            val (code, res) = get("https://$lang.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=$count&srsearch=${enc(query)}", 20, 1_000_000)
            if (code != 200) continue
            val list = JSONObject(String(res.second)).optJSONObject("query")?.optJSONArray("search") ?: continue
            for (i in 0 until list.length()) {
                val r = list.optJSONObject(i) ?: continue
                val t = r.optString("title")
                out.add(Hit("$t – Wikipedia", "https://$lang.wikipedia.org/wiki/${enc(t.replace(' ', '_'))}", htmlText(r.optString("snippet"))))
            }
            if (out.isNotEmpty()) break
        }
        if (out.isEmpty()) throw MediaException("no results")
        return out.take(count)
    }

    /** The general category in any language: its hits (maybe none), for [searx]'s second try. */
    private fun searxRetry(base: String, query: String, count: Int, connectSec: Int) =
        searx(base, query, count, connectSec, "&categories=general&language=all")

    fun searx(base: String, query: String, count: Int = 6, connectSec: Int = 10, extra: String = ""): List<Hit> {
        if (base.isBlank()) throw MediaException("Set your SearXNG address in Settings → Web search first.")
        val root = base.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
        val (code, res) = try {
            get("$root/search?q=${enc(query)}&format=json&safesearch=0$extra", 25, 2_000_000, connectSec = connectSec)
        } catch (e: Exception) {
            throw MediaException("can't be reached at $root (${e.message}); at home or on the VPN?")
        }
        if (code == 403) throw MediaException("it refused JSON answers: add json under search → formats in its settings.yml")
        if (code != 200) throw MediaException("HTTP $code")
        val o = try {
            JSONObject(String(res.second))
        } catch (e: Exception) {
            throw MediaException("no JSON came back: is this the right address?")
        }
        val list = o.optJSONArray("results") ?: JSONArray()
        val seen = HashSet<String>()
        val out = ArrayList<Hit>()
        for (i in 0 until list.length()) {
            val r = list.optJSONObject(i) ?: continue
            val url = r.optString("url")
            if (!web(url) || !seen.add(url)) continue
            out.add(Hit(r.optString("title").ifBlank { url }, url, r.optString("content").trim()))
            if (out.size >= count) break
        }
        // News ranges (day, then week) take an empty answer as it is: the caller tries the next range.
        if (out.isNotEmpty() || extra.isNotEmpty()) return out
        // Nothing: once more in the general category in any language (the instance's defaults may narrow a JSON
        // search more than the browser's), then say which of its engines didn't answer, instead of an empty list.
        runCatching { searxRetry(base, query, count, connectSec) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val engines = o.optJSONArray("unresponsive_engines")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { e -> "${e.optString(0)} (${e.optString(1)})" } }
        }.orEmpty()
        throw MediaException(
            "reachable, but no results came back" + (if (engines.isNotEmpty()) "; engines that didn't answer: " + engines.take(6).joinToString(", ") +
                " (they may block or rate-limit your SearXNG; turn them off or add others in its settings.yml)" else
                " (${list.length()} raw results); check its engines in settings.yml")
        )
    }

    /**
     * Whether [a] is in a home, local or special network (not the internet). The chat model chooses which pages to
     * open, and a web page could talk it into trying addresses on your home network (the router, the NAS, the Tiiny):
     * such addresses are refused, at every redirect too. A home network's public IPv6 addresses count as local: any
     * address in the same /64 as one of the phone's own.
     */
    internal fun isLocal(a: java.net.InetAddress): Boolean {
        if (a is java.net.Inet6Address && ownPrefixes().any { p -> a.address.copyOfRange(0, 8).contentEquals(p) }) return true
        val b = a.address
        val ula = b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC // IPv6 fc00::/7
        val cgnat = b.size == 4 && (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64 // 100.64/10
        // NAT64 (64:ff9b::/96) carries an IPv4 address inside: check that one too, so 64:ff9b::192.168.1.1 can't pass.
        val nat64 = b.size == 16 && b[0].toInt() == 0 && b[1].toInt() == 0x64 && (b[2].toInt() and 0xFF) == 0xFF &&
            (b[3].toInt() and 0xFF) == 0x9B && (4..11).all { b[it].toInt() == 0 }
        val inner = if (nat64) java.net.InetAddress.getByAddress(b.copyOfRange(12, 16)) else null
        val innerLocal = inner != null && (inner.isLoopbackAddress || inner.isSiteLocalAddress || inner.isLinkLocalAddress || inner.isAnyLocalAddress ||
            (inner.address[0].toInt() and 0xFF) == 100 && (inner.address[1].toInt() and 0xC0) == 64) // 100.64/10 (Tailscale) inside too
        return a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress || ula || cgnat || innerLocal
    }

    /** The /64 prefixes of the phone's own global IPv6 addresses (the home network's, on its Wi-Fi). */
    private fun ownPrefixes(): List<ByteArray> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet6Address>()
            .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isSiteLocalAddress }
            .map { it.address.copyOfRange(0, 8) }
    }.getOrDefault(emptyList())

    /**
     * A link in a model's answer that points into your own network (a router's page, say, by IP or a local name):
     * shown as text, not opened with a tap. Checked without looking the name up (it runs while drawing).
     */
    fun linkIntoHome(url: String): Boolean {
        val host = runCatching { URL(url).host.trim('[', ']') }.getOrNull() ?: return true
        if (host.isBlank() || host.equals("localhost", true) || host.endsWith(".local", true) || host.endsWith(".lan", true) ||
            host.endsWith(".home", true) || host.endsWith(".internal", true) || (!host.contains('.') && !host.contains(':'))) return true
        val literal = Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host) || host.contains(':')
        return literal && runCatching { isLocal(java.net.InetAddress.getByName(host)) }.getOrDefault(true)
    }

    /** SearXNG's age in days and its version (it's a date, 2025.3.14+…), from its /config; null when it doesn't say. */
    fun searxAgeDays(base: String): Pair<Long, String>? = runCatching {
        Net.check(URL(base.trimEnd('/') + "/config"), "SearXNG's address")
        val c = URL(base.trimEnd('/') + "/config").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 8_000
        val v = try { org.json.JSONObject(c.inputStream.use { String(it.readBytes().take(500_000).toByteArray()) }).optString("version") } finally { c.disconnect() }
        val m = Regex("""(\d{4})\.(\d{1,2})\.(\d{1,2})""").find(v) ?: return null
        val built = java.time.LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        java.time.temporal.ChronoUnit.DAYS.between(built, java.time.LocalDate.now()) to v.take(40)
    }.getOrNull()

    /** A web address whose site is public (looked up): may be asked about (the chat's open_page, 5.8.21). */
    fun isPublicUrl(url: String): Boolean = runCatching { checkPublic(URL(url)) }.isSuccess

    /** The host's address when every address it has is public (the first); else refused. */
    internal fun checkPublic(u: URL): java.net.InetAddress {
        if (u.protocol != "http" && u.protocol != "https") throw MediaException("Only web addresses (http/https) can be opened.")
        val host = u.host.trim('[', ']')
        if (host.isBlank() || host.endsWith(".local", true) || host.equals("localhost", true) || !host.contains('.') && !host.contains(':')) {
            throw MediaException("Pages on your own network can't be opened from the chat.")
        }
        val addrs = try {
            java.net.InetAddress.getAllByName(host)
        } catch (e: Exception) {
            throw MediaException("Couldn't find $host.")
        }
        if (addrs.isEmpty() || addrs.any { isLocal(it) }) throw MediaException("Pages on your own network can't be opened from the chat.")
        return addrs.first()
    }

    /**
     * A GET for the Code preview from the web: through the same checked connection as the chat's pages (status,
     * content type, body), so the preview can't be led into the home network by a second DNS answer either.
     */
    fun previewGet(url: String, max: Int = 15_000_000): Triple<Int, String, ByteArray> {
        val (code, res) = get(url, 30, max, publicOnly = true, sameHost = true)
        return Triple(code, res.first, res.second)
    }

    /** A public address's answer as it is (JSON, markdown: lines kept), cut to `max` bytes. */
    fun raw(url: String, max: Int = 400_000): String {
        val (code, res) = get(url, 20, max, publicOnly = true)
        if (code != 200) throw MediaException("The page answered HTTP $code.")
        return String(res.second, Charsets.UTF_8)
    }

    // Not <form> or <header>: some sites wrap the whole page in one form, and an article's title and date sit in its
    // header, so such pages came back empty or without their headline (5.8.28).
    private val BLOCK_OPEN = Regex("(?i)<(script|style|noscript|svg|head|nav|footer)\\b[^>]{0,4000}>")

    /**
     * Script, style, navigation and the like left out, in one pass (time in step with the page's size). The regex it
     * replaces went back to the end of the page for every tag left open, so a hostile page could keep it busy for minutes.
     */
    internal fun stripBlocks(raw: String): String {
        val out = StringBuilder(raw.length)
        val noClose = HashSet<String>() // no closing tag after here: none further on either
        var at = 0
        while (at < raw.length) {
            val m = BLOCK_OPEN.find(raw, at) ?: break
            out.append(raw, at, m.range.first).append(' ')
            val name = m.groupValues[1].lowercase()
            val end = if (name in noClose) -1 else raw.indexOf("</$name", m.range.last + 1, ignoreCase = true)
            if (end < 0) {
                noClose += name
                at = m.range.last + 1 // only the opening tag goes
            } else {
                val close = raw.indexOf('>', end)
                at = if (close < 0) raw.length else close + 1
            }
        }
        if (at < raw.length) out.append(raw, at, raw.length)
        return out.toString()
    }

    private val TAG_OPEN = Regex("<([a-zA-Z][a-zA-Z0-9-]*)(\\s[^>]{0,4000})>")
    private val ATTR = Regex("([^\\s=/>\"']+)(?:\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]*))?")
    private val HIDING = Regex("(?i)(?:^|;)\\s*(?:display\\s*:\\s*none|visibility\\s*:\\s*hidden)\\b")
    private val VOID = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr")

    /** Whether a tag's attributes hide it from a reader: the hidden attribute, or display:none / visibility:hidden in its own style. */
    internal fun hides(attrs: String): Boolean = ATTR.findAll(attrs).any { a ->
        val name = a.groupValues[1].lowercase()
        name == "hidden" || (name == "style" && HIDING.containsMatchIn(a.groupValues[2].trim('"', '\'')))
    }

    /**
     * Elements a page hides from its reader left out, with all inside them (5.8.157): their text reached the model,
     * though no person reading the page sees it, which is where a page puts instructions meant for a model. Only what
     * the element says of itself counts; text hidden by a style sheet, or coloured like its background, isn't found.
     * An element never closed loses its tag only, as in [stripBlocks], and is looked for once per name.
     */
    internal fun dropHidden(raw: String): String {
        if (!raw.contains("hidden", true) && !raw.contains("display", true)) return raw
        val out = StringBuilder(raw.length)
        val noClose = HashSet<String>()
        var at = 0
        while (at < raw.length) {
            val m = TAG_OPEN.find(raw, at) ?: break
            val after = m.range.last + 1
            val name = m.groupValues[1].lowercase()
            // Never the page itself: some pages hide their <body> until a script has run, and a reader does see it.
            if (name == "html" || name == "body" || !hides(m.groupValues[2])) { out.append(raw, at, after); at = after; continue }
            out.append(raw, at, m.range.first).append(' ')
            at = if (name in VOID || m.groupValues[2].trimEnd().endsWith("/") || name in noClose) after
            else closeOf(raw, name, after).also { if (it < 0) noClose += name }.let { if (it < 0) after else it }
        }
        if (at < raw.length) out.append(raw, at, raw.length)
        return out.toString()
    }

    /**
     * A page for reading: its hidden elements left out ([dropHidden]), unless that would leave under a fifth of a
     * page of some length. Such a page shows itself by script (its content sits in an element hidden at first), and what a reader sees
     * after that is all of it: it is kept whole, as before 5.8.157. [said] gets a line for the log either way, when
     * more than a little went.
     */
    internal fun shownPart(open: String, said: (String) -> Unit = {}): String {
        val shown = dropHidden(open)
        val gone = open.length - shown.length
        return when {
            open.length >= 2000 && shown.length < open.length / 5 -> open.also { said("nearly all of it is in elements hidden at first (it shows itself by script): read whole") }
            else -> shown.also { if (gone >= 2000) said("$gone characters in elements the page hides from its reader left out") }
        }
    }

    /** Where the element [name] opened just before [from] ends (after its closing tag), counting the same element nested in it; -1: never. */
    private fun closeOf(raw: String, name: String, from: Int): Int {
        var depth = 1
        for (t in Regex("(?i)<(/?)" + Regex.escape(name) + "\\b[^>]{0,4000}>").findAll(raw, from)) {
            if (t.groupValues[1].isEmpty()) { if (!t.value.trimEnd('>').trimEnd().endsWith("/")) depth++ } else depth--
            if (depth == 0) return t.range.last + 1
        }
        return -1
    }

    /**
     * A line in Activity when text from the web or an email looks as if it gives a model instructions (5.8.157). The
     * text still goes along, marked as source material; this only says so. [what] names the source, never its text.
     */
    fun watch(what: String, text: String, type: String) {
        val odd = Safety.screenWeb(text)
        if (odd.isNotEmpty()) ApiLog.add("$what holds text that looks like instructions to a model (${odd.joinToString("; ")}): it went along as source material only", type)
    }

    /** A web page as plain text: part [part] of parts of [max] characters (5.8.22: a long page could be read only to its first 8,000). Public addresses only. */
    fun read(url: String, max: Int = 8000, sameHost: Boolean = false, part: Int = 1): String {
        if (!url.startsWith("http://") && !url.startsWith("https://")) throw MediaException("Only web addresses (http/https) can be opened.")
        val (code, res) = get(url, 25, 3_000_000, publicOnly = true, sameHost = sameHost)
        if (code != 200) throw MediaException("The page answered HTTP $code.")
        val (type, bytes) = res
        val charset = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(type)?.groupValues?.get(1) ?: "UTF-8"
        val raw = try {
            String(bytes, charset(charset))
        } catch (e: Exception) {
            String(bytes)
        }
        val text = when {
            type.contains("html", true) || raw.trimStart().startsWith("<") -> {
                val body = shownPart(stripBlocks(raw)) { ApiLog.add("Web page from ${runCatching { URL(url).host }.getOrDefault("a site")}: $it", "Search") }
                Html.fromHtml(body, Html.FROM_HTML_MODE_LEGACY).toString().replace('￼', ' ')
            }
            type.startsWith("text/") || type.contains("json") || type.contains("xml") -> raw
            else -> throw MediaException("That isn't a web page (${type.substringBefore(';')}).")
        }
        val clean = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (clean.length <= max) return clean
        val parts = (clean.length + max - 1) / max
        val k = part.coerceIn(1, parts)
        val piece = clean.substring((k - 1) * max, minOf(clean.length, k * max))
        return piece + if (k < parts) "\n[… part $k of $parts of the page: read on with part=${k + 1}, or the part you need]" else "\n[part $k of $parts: the end of the page]"
    }
}
