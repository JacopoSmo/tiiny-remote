package app.tiinyremote

import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.foundation.layout.navigationBarsPadding
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

// Code's preview of a web page.

/**
 * A web page of the project, shown as it would be in a browser (its CSS, JavaScript and pictures from the project
 * folder; the internet too, for libraries it loads from a CDN).
 */
@Composable
internal fun WebPreview(file: java.io.File, onToBox: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    // What the page's JavaScript wrote (5.8.68): kept while the preview is open, shown under the page on 📟 Console.
    val console = remember { androidx.compose.runtime.mutableStateListOf<ConsoleLine>() }
    var consoleDropped by remember { mutableStateOf(0) }
    var consoleOpen by remember { mutableStateOf(false) }
    val ownHost = remember(file) { PreviewOrigin.host(file.parentFile!!.canonicalFile) }
    // A page's <input type="file">: the phone's picker (the page's accept types), its choice handed back to the page.
    var chooser by remember { mutableStateOf<android.webkit.ValueCallback<Array<android.net.Uri>>?>(null) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        // Several files (<input multiple>) come as a list; one as the plain result.
        val many = r.data?.clipData?.takeIf { r.resultCode == android.app.Activity.RESULT_OK }?.let { cd -> Array(cd.itemCount) { cd.getItemAt(it).uri } }
        chooser?.onReceiveValue(many ?: android.webkit.WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        chooser = null
    }
    // Closed with the picker open: the page is told nothing was picked (else its file field stays stuck).
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { chooser?.onReceiveValue(null); chooser = null } }
    // A plain full-screen window: an alert dialog measures its content in a way a web view can't answer, and showed nothing.
    FullScreenDialog(onClose) {
            Column(Modifier.fillMaxSize()) {
                // The title on a line of its own (5.8.71): beside the buttons, with their words shown on a narrow
                // phone, it was squeezed to three letters a line.
                Text("Preview: ${file.name}", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    val consoleErrors = ConsoleMath.errors(console)
                    TextButton(onClick = { consoleOpen = !consoleOpen }) {
                        BtnLabel("Console", symbol = SIGN_CONSOLE, note = "What the page's JavaScript wrote: console.log, warnings, errors and uncaught exceptions with file and line. The red number counts the errors. Tap again to hide it")
                        if (consoleErrors > 0) Text(" $consoleErrors", color = MaterialTheme.colorScheme.error, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    }
                    // Everything a browser offers (the camera, the microphone…): the page in Chrome, served only to this phone.
                    TextButton(onClick = {
                        try {
                            val url = PreviewServer.urlFor(ctx, file.parentFile!!, file)
                            val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                            // Chrome when it's there (asked directly: the app may not see other apps), else the default browser.
                            try { ctx.startActivity(android.content.Intent(view).setPackage("com.android.chrome")) }
                            catch (e: android.content.ActivityNotFoundException) { ctx.startActivity(view) }
                        } catch (e: Exception) {
                            otherAppFailed(e)
                            ApiLog.add("Code: couldn't open the page in the browser: ${e.message}", "Code", isProblem = true)
                        }
                    }) { BtnLabel("Open in Chrome", symbol = "🌐", tag = "Chrome", note = "The page in Chrome, served only to this phone: camera, microphone and the rest work there. It loads from the sites you allowed for previews, as in here") }
                    androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.hint("Close")) { Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Close") }
                }
                // Sites the page tried to load from, not allowed yet: allowed here once, then the page loads again.
                val waiting by SiteConsent.waiting.collectAsState()
                var reload by remember { mutableStateOf(0) }
                DisposableEffect(Unit) { SiteConsent.clearWaiting(); onDispose { SiteConsent.clearWaiting() } }
                if (waiting.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text("This page wants to load from or connect to: ${waiting.sorted().joinToString(", ")}. Nothing is loaded from a site, and no live connection opened to it, until you allow it (once per site).",
                        style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { SiteConsent.allow(ctx, "preview", waiting); SiteConsent.clearWaiting(); console.clear(); consoleDropped = 0; reload++ }) { BtnLabel("Allow these", symbol = "✓", note = "Let the preview load from these sites; asked once per site") }
                        TextButton(onClick = { SiteConsent.clearWaiting() }) { BtnLabel("Not now", symbol = "✕", note = "Nothing is loaded from them") }
                    }
                }
                androidx.compose.runtime.key(reload) { AndroidView(
                    factory = { c ->
                        android.webkit.WebView(c).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            // No file of the phone's (5.9.4): the project's own come from the address below, answered by the app.
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            // This folder's pages come from an address of their own (5.8.44), so what a page saves
                            // in the browser stays with its project: opened as files, all projects shared one store.
                            val root = file.parentFile!!.canonicalFile
                            val own = PreviewOrigin.host(root)
                            // Plain http from an https page: fetched by the app itself below, as before.
                            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            webChromeClient = object : android.webkit.WebChromeClient() {
                                // The page's console (5.8.68): console.log and its kin, and what the browser view
                                // reports itself (an uncaught exception). Called on the main thread; true: taken here.
                                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                    // A live connection the rule refused: its site is asked about, as for a load (5.8.85).
                                    blockedLiveSite(m.message() ?: "")?.let { SiteConsent.asked(it) }
                                    consoleDropped += ConsoleMath.add(console, ConsoleLine(
                                        ConsoleMath.level(m.messageLevel()?.name ?: ""), ConsoleMath.cut(m.message() ?: ""), m.sourceId() ?: "", m.lineNumber()))
                                    return true
                                }
                                override fun onShowFileChooser(
                                    view: android.webkit.WebView, callback: android.webkit.ValueCallback<Array<android.net.Uri>>, params: FileChooserParams,
                                ): Boolean {
                                    chooser?.onReceiveValue(null)
                                    chooser = callback
                                    return try {
                                        pick.launch(params.createIntent())
                                        true
                                    } catch (e: Exception) {
                                        chooser = null
                                        callback.onReceiveValue(null)
                                        false
                                    }
                                }
                            }
                            webViewClient = object : android.webkit.WebViewClient() {
                                // Everything the page loads (images, scripts, frames), not only where it navigates: any file
                                // but this project's own is refused, so a page can't show the app's own data.
                                override fun shouldInterceptRequest(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                                    val u = request.url
                                    // The project's own address: answered from its folder, nothing from the network.
                                    if (u.host.equals(own, true)) {
                                        fun no(code: Int, why: String) = android.webkit.WebResourceResponse("text/plain", "utf-8", code, why, emptyMap(), "".byteInputStream())
                                        if (!request.method.equals("GET", true)) return no(403, "Only GET in the preview")
                                        val pf = PreviewOrigin.fileFor(root, u.encodedPath) ?: return no(403, "Not this project's")
                                        if (!pf.isFile) return no(404, "Not found")
                                        val ext = pf.extension.lowercase()
                                        val mime = if (ext in setOf("html", "htm")) "text/html" else android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                                            ?: when (ext) { "js", "mjs" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "svg" -> "image/svg+xml"; "wasm" -> "application/wasm"; else -> "application/octet-stream" }
                                        val text = mime.startsWith("text/") || mime in setOf("application/json", "image/svg+xml", "application/javascript")
                                        // The rule the page can't lift, as for the files before (sealed files are opened here).
                                        return runCatching {
                                            android.webkit.WebResourceResponse(mime, if (text) "utf-8" else null, 200, "OK", mapOf("Content-Security-Policy" to previewCsp(SiteConsent.all(c, "preview"))), CodeSeal.read(pf).inputStream())
                                        }.getOrElse { no(404, "Not found") }
                                    }
                                    // The web, yes (libraries from a CDN), but not the home network: a page from GitHub,
                                    // or one a model wrote, mustn't send anything to the Tiiny or the NAS. The app fetches
                                    // it itself, from the address it checked (a second DNS answer pointing home can't
                                    // redirect it); only GETs: a page posting to the web isn't previewed.
                                    if (u.scheme.equals("http", true) || u.scheme.equals("https", true)) {
                                        if (!request.method.equals("GET", true)) {
                                            return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Only GET in the preview", emptyMap(), "".byteInputStream())
                                        }
                                        // Asked once per site (5.8.21): nothing loads from a site you haven't allowed.
                                        val site = SiteConsent.host(u.toString())
                                        if (!SiteConsent.allowed(c, "preview", site)) {
                                            SiteConsent.asked(site)
                                            return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Not allowed yet", emptyMap(), "".byteInputStream())
                                        }
                                        return try {
                                            val (code, type, bytes) = WebSearch.previewGet(u.toString())
                                            val mime = type.substringBefore(';').trim().ifBlank { "application/octet-stream" }
                                            val charset = Regex("(?i)charset=([\\w-]+)").find(type)?.groupValues?.get(1)
                                            android.webkit.WebResourceResponse(mime, charset, if (code in 100..599) code else 502, if (code in 200..299) "OK" else "Error",
                                                mapOf("Access-Control-Allow-Origin" to "*"), bytes.inputStream())
                                        } catch (e: Exception) {
                                            android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Not from the web", emptyMap(), "".byteInputStream())
                                        }
                                    }
                                    // No file of the phone's under any other address either, the app's own assets included.
                                    if (u.scheme.equals("file", true) || u.scheme.equals("content", true)) {
                                        return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Not this project's", emptyMap(), "".byteInputStream())
                                    }
                                    return null
                                }
                                override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
                                    val u = request.url
                                    return when (u.scheme?.lowercase()) {
                                        // A link to the web opens in the phone's browser: a page from elsewhere doesn't
                                        // carry the rule above, and could reach the home network from in here.
                                        // Only a link you tapped, and never to the home network: a script on the page
                                        // can't make your browser (with its sign-ins) call your router.
                                        "http", "https" -> {
                                            // The project's own pages stay in here.
                                            if (u.host.equals(own, true)) return false
                                            if (request.hasGesture()) Thread {
                                                val ok = runCatching { WebSearch.checkPublic(java.net.URL(u.toString())) }.isSuccess
                                                if (ok) view.post { runCatching { view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u)) } }
                                            }.start()
                                            true
                                        }
                                        "about" -> false
                                        else -> true
                                    }
                                }
                            }
                            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                            // Loaded once the view has its size: loaded at once, a page sized to the screen's height
                            // (100vh) saw almost none and was cut off at the top.
                            var loaded = false
                            addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
                                if (!loaded && bottom - top > 0) {
                                    loaded = true
                                    (v as android.webkit.WebView).loadUrl(PreviewOrigin.url(root, file))
                                }
                            }
                        }
                    },
                    // With the console open under it, the console keeps clear of the navigation bar instead.
                    modifier = Modifier.fillMaxWidth().weight(1f).then(if (consoleOpen) Modifier else Modifier.navigationBarsPadding()),
                    // Closed: the page stops (its timers, sounds and fetches), and the view is let go.
                    onRelease = { it.stopLoading(); it.destroy() },
                ) }
                if (consoleOpen) PreviewConsole(console, consoleDropped, ownHost, file.name, onToBox)
            }
    }
}

/**
 * The preview's rule for a project's pages: fetches to the project and the web (http, https; asked per site and
 * refused for the home network where the page loads); live connections (WebSockets) only encrypted (wss) and only to
 * [sites] you allowed for previews; frames and workers only from the project. Scripts, styles and pictures from a CDN
 * still load. 5.8.85: until then a wss connection could go to any site unasked, as it doesn't pass the app's check.
 */
internal fun previewCsp(sites: Collection<String>): String {
    val live = sites.map { it.lowercase() }.filter { Regex("[a-z0-9]([a-z0-9.-]*[a-z0-9])?").matches(it) }.sorted().joinToString("") { " wss://$it:* wss://www.$it:*" } // any port, as a load from the site
    return "connect-src 'self' data: blob: http: https:$live; frame-src 'self' blob:; worker-src 'self' blob:"
}

/**
 * The site of a live connection the preview's rule refused, from the browser's own console line ("Refused to connect
 * to 'wss://host/…' because it violates … Content Security Policy …"); null for any other line. It is then asked
 * about like a site the page wants to load from.
 */
internal fun blockedLiveSite(consoleLine: String): String? {
    if (!consoleLine.contains("Content Security Policy", ignoreCase = true)) return null
    // Only the address the browser names as refused, the first in quotes: the line also quotes the rule, which lists
    // the sites already allowed (a refused plain ws:// then asked about one of those, again after each Allow).
    val url = Regex("'([^']+)'").find(consoleLine)?.groupValues?.get(1)?.takeIf { it.startsWith("wss://", ignoreCase = true) } ?: return null
    return SiteConsent.host("https://" + url.substring(6)).ifBlank { null }
}
