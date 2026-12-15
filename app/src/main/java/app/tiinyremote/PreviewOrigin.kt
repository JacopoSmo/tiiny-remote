package app.tiinyremote

import java.io.File

/**
 * The in-app preview's own address per project folder (5.8.44). Pages were opened as files, and every file page
 * shares one browser storage: a page of one project could read what a page of another had saved. Now each folder's
 * pages come from an address of their own (a name that exists nowhere; the app answers it itself from the folder),
 * so what a page saves stays with its project.
 */
object PreviewOrigin {
    /** The name: the same for the same folder every time, different for every other. */
    fun host(root: File): String {
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(root.canonicalPath.toByteArray(Charsets.UTF_8))
        return "p" + d.take(8).joinToString("") { "%02x".format(it) } + ".preview.invalid"
    }

    fun url(root: File, page: File): String {
        val rel = page.canonicalFile.relativeTo(root.canonicalFile).invariantSeparatorsPath
        return "https://${host(root)}/" + rel.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    }

    /**
     * The file of [root] a path of that address names; null: outside the folder, a name that starts with a dot
     * (.tiiny, .git: the app's own), or a secret file. A folder means its index.html.
     */
    fun fileFor(root: File, encodedPath: String?): File? {
        val base = root.canonicalFile
        var f = base
        for (raw in (encodedPath ?: "").split('/')) {
            if (raw.isEmpty()) continue
            val seg = runCatching { java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
            if (seg == "." || seg == ".." || seg.startsWith(".") || '/' in seg || '\\' in seg || '\u0000' in seg) return null
            f = File(f, seg)
        }
        val c = runCatching { f.canonicalFile }.getOrNull() ?: return null
        if (c != base && !c.path.startsWith(base.path + File.separator)) return null
        if (SecretFiles.secretName(c.path)) return null
        return if (c.isDirectory) File(c, "index.html") else c
    }
}
