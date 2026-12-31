package app.tiinyremote

/**
 * Code coloured by what its parts are (5.8.160): the language's own words, texts in quotes, comments and numbers.
 * Shown in Code: in the model's answers, in 👁 Changes and in 👁 Compare.
 *
 * A plain reader of the app's own, not a compiler's: it knows where a comment or a quoted text begins and ends and
 * which words belong to the language, for the languages people mostly write (see [langOf]); it doesn't know what a
 * name means. A language it doesn't know stays in one colour, as all code was until now. Read line by line (a change
 * shows lines, not the file), a comment or text that runs over several lines is only coloured on its first.
 */
object CodeColours {
    enum class Kind { KEYWORD, STRING, COMMENT, NUMBER }

    /** [start] until [end] (not included) of the text is of [kind]. In order, never over one another. */
    data class Span(val start: Int, val end: Int, val kind: Kind)

    /** Longer code than this stays in one colour: it is read again with every piece of an answer that arrives. */
    const val MOST = 60_000

    private class Lang(
        /** What begins a comment that ends with its line ("//", "#", "--"). */
        val line: List<String> = emptyList(),
        /** What begins and ends a comment that may run over lines. */
        val block: Pair<String, String>? = null,
        /** The characters a quoted text begins and ends with. */
        val quotes: String = "\"'",
        /** A text may also stand between three quotes and run over lines. */
        val triple: Boolean = false,
        /** Quotes whose text may run over lines (JavaScript's and Go's backtick). */
        val longQuotes: String = "",
        val words: Set<String> = emptySet(),
        /** The words count in any case (SQL). */
        val anyCase: Boolean = false,
        /** HTML and XML: tags, not words. */
        val markup: Boolean = false,
    )

    private fun words(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()
    private val C_BLOCK = "/*" to "*/"

    private val LANGS: Map<String, Lang> = mapOf(
        "kotlin" to Lang(listOf("//"), C_BLOCK, triple = true, words = words(
            "abstract annotation as break by catch class companion const constructor continue data do else enum false final finally for fun if import in " +
                "init interface internal is lateinit null object open operator override package private protected public return sealed super suspend this throw " +
                "true try typealias val var when while")),
        "java" to Lang(listOf("//"), C_BLOCK, triple = true, words = words(
            "abstract assert boolean break byte case catch char class const continue default do double else enum extends false final finally float for if " +
                "implements import instanceof int interface long native new null package private protected public record return short static super switch " +
                "synchronized this throw throws transient true try var void volatile while")),
        "js" to Lang(listOf("//"), C_BLOCK, quotes = "\"'`", longQuotes = "`", words = words(
            "any as async await boolean break case catch class const continue debugger declare default delete do else enum export extends false finally for " +
                "from function if implements import in instanceof interface let namespace never new null number of private protected public readonly return " +
                "static string super switch this throw true try type typeof undefined unknown var void while yield")),
        "c" to Lang(listOf("//"), C_BLOCK, words = words(
            "auto bool break case catch char class const constexpr continue default define delete do double else endif enum explicit extern false float for " +
                "friend goto if ifdef ifndef include inline int long namespace new noexcept nullptr NULL operator pragma private protected public register " +
                "return short signed sizeof static struct switch template this throw true try typedef typename union unsigned using virtual void volatile while")),
        "cs" to Lang(listOf("//"), C_BLOCK, words = words(
            "abstract as async await base bool break byte case catch char class const continue decimal default delegate do double else enum event explicit " +
                "extern false finally float for foreach get if implicit in int interface internal is lock long namespace new null object operator out override " +
                "params private protected public readonly record ref return sbyte sealed set short static string struct switch this throw true try typeof uint " +
                "ulong using var virtual void while yield")),
        "go" to Lang(listOf("//"), C_BLOCK, quotes = "\"'`", longQuotes = "`", words = words(
            "break case chan const continue default defer else fallthrough false for func go goto if import interface map nil package range return select " +
                "struct switch true type var")),
        // No single quote: 'a is a lifetime there, far more often than a character.
        "rust" to Lang(listOf("//"), C_BLOCK, quotes = "\"", words = words(
            "as async await break const continue crate dyn else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self " +
                "static struct super trait true type unsafe use where while")),
        "swift" to Lang(listOf("//"), C_BLOCK, quotes = "\"", triple = true, words = words(
            "as associatedtype break case catch class continue default defer deinit do else enum extension fallthrough false fileprivate final for func guard " +
                "if import in init inout internal is let nil open operator private protocol public repeat rethrows return self static struct subscript super " +
                "switch throw throws true try typealias var where while")),
        "php" to Lang(listOf("//", "#"), C_BLOCK, words = words(
            "abstract and array as break case catch class clone const continue declare default do echo else elseif empty enum extends false final finally fn " +
                "for foreach function global if implements include instanceof interface isset list match namespace new null or print private protected public " +
                "readonly require return static switch throw trait true try use var while yield")),
        "dart" to Lang(listOf("//"), C_BLOCK, triple = true, words = words(
            "abstract as assert async await break case catch class const continue default do dynamic else enum export extends extension external factory " +
                "false final finally for get if implements import in is late library mixin new null on operator part required rethrow return set static super " +
                "switch this throw true try typedef var void while with yield")),
        "python" to Lang(listOf("#"), triple = true, words = words(
            "False None True and as assert async await break case class continue def del elif else except finally for from global if import in is lambda " +
                "match nonlocal not or pass raise return self try while with yield")),
        "shell" to Lang(listOf("#"), quotes = "\"'`", words = words(
            "alias case do done echo elif else esac exit export fi for function if in local return set source then unset until while")),
        "ruby" to Lang(listOf("#"), words = words(
            "alias and begin break case class def defined do else elsif end ensure false for if in module next nil not or redo require rescue retry return " +
                "self super then true undef unless until when while yield")),
        "sql" to Lang(listOf("--"), C_BLOCK, anyCase = true, words = words(
            "add all alter and as asc begin between by case check column commit constraint create cross database default delete desc distinct drop else end " +
                "exists foreign from full group having if in index inner insert into is join key left like limit not null offset on or order outer primary " +
                "references right rollback select set table then union unique update values view when where with")),
        "css" to Lang(block = C_BLOCK),
        "json" to Lang(quotes = "\"", words = words("false null true")),
        "yaml" to Lang(listOf("#"), words = words("false no null off on true yes")),
        "toml" to Lang(listOf("#"), triple = true, words = words("false true")),
        "markup" to Lang(block = "<!--" to "-->", markup = true),
    )

    private val NAMES: Map<String, String> = buildMap {
        fun all(lang: String, names: String) = names.split(' ').forEach { put(it, lang) }
        all("kotlin", "kotlin kt kts gradle groovy")
        all("java", "java scala")
        all("js", "js javascript jsx mjs cjs ts typescript tsx")
        all("c", "c h cpp c++ cc cxx hpp hh objc m mm ino")
        all("cs", "cs c# csharp")
        all("go", "go golang")
        all("rust", "rust rs")
        all("swift", "swift")
        all("php", "php")
        all("dart", "dart")
        all("python", "python py py3 pyw")
        all("shell", "shell sh bash zsh fish console dockerfile makefile make mk ps1 powershell bat cmd")
        all("ruby", "ruby rb perl pl r")
        all("sql", "sql sqlite mysql postgres postgresql psql")
        all("css", "css scss less")
        all("json", "json jsonc json5 jsonl")
        all("yaml", "yaml yml")
        all("toml", "toml ini cfg conf properties env")
        all("markup", "html htm xhtml xml svg vue")
    }

    /**
     * The language of a code block's own word ("python", "kt") or of a file's name ("src/app.py", "Dockerfile"), as
     * this reader knows it; "" for one it doesn't know, which stays in one colour.
     */
    fun langOf(name: String): String {
        fun known(n: String): String? {
            val last = n.substringAfterLast('/')
            return NAMES[n] ?: NAMES[last] ?: NAMES[last.substringAfterLast('.', "")]
        }
        val n = name.trim().lowercase()
        // Whole first (a file's name may hold spaces), then its first word (a block's word may be followed by more).
        return known(n) ?: known(n.substringBefore(' ')) ?: ""
    }

    private fun wordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    /** The coloured parts of [code] in [lang] (a word of [langOf]); none for a language not known or code too long. */
    fun spans(code: String, lang: String): List<Span> {
        val l = LANGS[lang] ?: return emptyList()
        if (code.length > MOST) return emptyList()
        val out = ArrayList<Span>()
        val n = code.length
        var i = 0
        fun lineEnd(from: Int) = code.indexOf('\n', from).let { if (it < 0) n else it }
        while (i < n) {
            val c = code[i]
            // A comment over lines.
            if (l.block != null && code.startsWith(l.block.first, i)) {
                val end = code.indexOf(l.block.second, i + l.block.first.length).let { if (it < 0) n else it + l.block.second.length }
                out += Span(i, end, Kind.COMMENT); i = end; continue
            }
            // A comment to the line's end. "#" only at a line's start or after a space: "$#" and "a#b" are no comments.
            val mark = l.line.firstOrNull { code.startsWith(it, i) && (it != "#" || i == 0 || code[i - 1].isWhitespace()) }
            if (mark != null) {
                val end = lineEnd(i)
                out += Span(i, end, Kind.COMMENT); i = end; continue
            }
            if (l.markup && c == '<' && i + 1 < n && (code[i + 1].isLetter() || code[i + 1] == '/' || code[i + 1] == '!' || code[i + 1] == '?')) {
                i = tag(code, i, out); continue
            }
            if (!l.markup && c in l.quotes) {
                val end = quoted(code, i, l)
                if (end > i) { out += Span(i, end, Kind.STRING); i = end; continue }
                i++; continue
            }
            if (!l.markup && c.isDigit() && (i == 0 || !wordChar(code[i - 1]))) {
                var j = i + 1
                while (j < n && (wordChar(code[j]) || (code[j] == '.' && j + 1 < n && code[j + 1].isDigit()))) j++
                out += Span(i, j, Kind.NUMBER); i = j; continue
            }
            if (!l.markup && (c.isLetter() || c == '_')) {
                var j = i + 1
                while (j < n && wordChar(code[j])) j++
                val word = code.substring(i, j)
                if ((if (l.anyCase) word.lowercase() else word) in l.words) out += Span(i, j, Kind.KEYWORD)
                i = j; continue
            }
            i++
        }
        return out
    }

    /** Where the quoted text beginning at [at] ends (after its closing quote); [at] itself when it never closes on its line. */
    private fun quoted(code: String, at: Int, l: Lang): Int {
        val q = code[at]
        val n = code.length
        if (l.triple && code.startsWith("$q$q$q", at)) {
            val end = code.indexOf("$q$q$q", at + 3)
            return if (end < 0) n else end + 3
        }
        val long = q in l.longQuotes
        var j = at + 1
        while (j < n) {
            val c = code[j]
            if (c == '\\' && j + 1 < n) { j += 2; continue }
            if (c == q) return j + 1
            // Not closed on its line: an apostrophe in a sentence, not a text. Left as it is.
            if (c == '\n' && !long) return at
            j++
        }
        return if (long) n else at
    }

    /** A tag from its "<" at [at] to its ">": the tag in the colour of the language's words, the texts in it as texts. */
    private fun tag(code: String, at: Int, out: MutableList<Span>): Int {
        val n = code.length
        var from = at
        var j = at + 1
        while (j < n && code[j] != '>') {
            val c = code[j]
            if (c == '"' || c == '\'') {
                val end = code.indexOf(c, j + 1)
                if (end < 0) break
                if (j > from) out += Span(from, j, Kind.KEYWORD)
                out += Span(j, end + 1, Kind.STRING)
                j = end + 1
                from = j
                continue
            }
            j++
        }
        val end = if (j < n && code[j] == '>') j + 1 else j
        if (end > from) out += Span(from, end, Kind.KEYWORD)
        return maxOf(end, at + 1)
    }
}
