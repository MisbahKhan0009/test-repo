package com.misbahkhan.grab.media

/** A reader for the common parts of EasyList syntax. No Android classes, so it can be tested. */
class Filters {

    enum class Type { SCRIPT, IMAGE, STYLE, FRAME, FONT, MEDIA, OTHER }

    private class Rule(
        val pattern: String,
        val thirdParty: Boolean?,
        val types: Set<Type>?,
        val notTypes: Set<Type>,
        val on: List<String>,
        val notOn: List<String>,
    ) {
        private val regex: Regex by lazy { toRegex(pattern) }

        fun matches(url: String, pageHost: String, third: Boolean, type: Type): Boolean {
            if (thirdParty != null && thirdParty != third) return false
            if (types != null && type !in types) return false
            if (type in notTypes) return false
            if (on.isNotEmpty() && on.none { under(pageHost, it) }) return false
            if (notOn.any { under(pageHost, it) }) return false
            return regex.containsMatchIn(url)
        }
    }

    private class Index {
        private val byToken = HashMap<String, MutableList<Rule>>()
        private val rest = ArrayList<Rule>()

        fun add(rule: Rule) {
            val token = indexToken(rule.pattern)
            if (token == null) rest.add(rule) else byToken.getOrPut(token) { ArrayList(1) }.add(rule)
        }

        fun matches(url: String, tokens: List<String>, pageHost: String, third: Boolean, type: Type): Boolean {
            for (token in tokens) {
                if (byToken[token]?.any { it.matches(url, pageHost, third, type) } == true) return true
            }
            return rest.any { it.matches(url, pageHost, third, type) }
        }
    }

    private val block = Index()
    private val allow = Index()
    private val popups = Index()
    private val genericHide = LinkedHashSet<String>()
    private val siteHide = HashMap<String, MutableList<String>>()
    private val siteShow = HashMap<String, MutableList<String>>()

    fun add(line: String) {
        val hide = line.indexOf("##")
        val show = line.indexOf("#@#")
        when {
            show >= 0 -> cosmetic(line.substring(0, show), line.substring(show + 3), siteShow, null)
            hide >= 0 -> cosmetic(line.substring(0, hide), line.substring(hide + 2), siteHide, genericHide)
            "#?#" in line || "#$#" in line -> return
            else -> network(line)
        }
    }

    private fun cosmetic(
        sites: String, selector: String, into: HashMap<String, MutableList<String>>, generic: MutableSet<String>?,
    ) {
        // Selectors that only ad blocker extensions understand would break the style sheet.
        if (selector.isEmpty() || ":-abp-" in selector || ":has-text(" in selector || selector.startsWith("+js")) return
        val names = sites.split(',').filter { it.isNotEmpty() && !it.startsWith("~") }
        if (names.isEmpty()) generic?.add(selector)
        else names.forEach { into.getOrPut(it.lowercase()) { ArrayList(1) }.add(selector) }
    }

    private fun network(line: String) {
        var text = line
        val exception = text.startsWith("@@")
        if (exception) text = text.substring(2)
        // Regular expression rules are rare and costly, so they are skipped.
        if (text.length > 1 && text.startsWith("/") && text.endsWith("/")) return
        var thirdParty: Boolean? = null
        var types: MutableSet<Type>? = null
        val notTypes = HashSet<Type>()
        var on = emptyList<String>()
        var notOn = emptyList<String>()
        var popup = false
        val dollar = text.lastIndexOf('$')
        if (dollar >= 0) {
            for (option in text.substring(dollar + 1).split(',')) {
                val name = option.removePrefix("~")
                val negated = option.startsWith("~")
                when {
                    name == "third-party" -> thirdParty = !negated
                    name.startsWith("domain=") -> {
                        val list = name.substring(7).split('|')
                        on = list.filter { !it.startsWith("~") }
                        notOn = list.filter { it.startsWith("~") }.map { it.substring(1) }
                    }
                    name == "popup" -> if (!negated) popup = true
                    name == "match-case" -> Unit
                    name in typeNames -> {
                        val type = typeNames.getValue(name)
                        if (negated) notTypes.add(type) else (types ?: HashSet<Type>().also { types = it }).add(type)
                    }
                    else -> return
                }
            }
            text = text.substring(0, dollar)
        }
        if (text.length < 3) return
        val rule = Rule(text.lowercase(), thirdParty, types, notTypes, on, notOn)
        when {
            exception -> allow.add(rule)
            popup -> popups.add(rule)
            else -> block.add(rule)
        }
    }

    /** True if a request made by [pageHost] should be stopped. */
    fun blocks(url: String, host: String, pageHost: String, type: Type): Boolean {
        val address = url.lowercase()
        val tokens = tokens(address)
        val third = pageHost.isNotEmpty() && MediaUrls.baseDomain(host) != MediaUrls.baseDomain(pageHost)
        return block.matches(address, tokens, pageHost, third, type) &&
            !allow.matches(address, tokens, pageHost, third, type)
    }

    /** True if the address is a known popup or popunder page. */
    fun isPopup(url: String, host: String, pageHost: String): Boolean {
        val address = url.lowercase()
        val third = MediaUrls.baseDomain(host) != MediaUrls.baseDomain(pageHost)
        return popups.matches(address, tokens(address), pageHost, third, Type.OTHER)
    }

    fun allowed(url: String, host: String, pageHost: String, type: Type): Boolean {
        val address = url.lowercase()
        val third = pageHost.isNotEmpty() && MediaUrls.baseDomain(host) != MediaUrls.baseDomain(pageHost)
        return allow.matches(address, tokens(address), pageHost, third, type)
    }

    /** Selectors for the boxes to hide on a page of [host]. */
    fun selectors(host: String): List<String> {
        val names = generateSequence(host.lowercase()) { if ('.' in it) it.substringAfter('.') else null }.toList()
        val shown = names.flatMapTo(HashSet()) { siteShow[it].orEmpty() }
        val result = ArrayList<String>(genericHide.size + 16)
        genericHide.filterTo(result) { it !in shown }
        names.forEach { name -> siteHide[name]?.filterTo(result) { it !in shown } }
        return result
    }

    private companion object {
        val typeNames = mapOf(
            "script" to Type.SCRIPT, "image" to Type.IMAGE, "stylesheet" to Type.STYLE,
            "subdocument" to Type.FRAME, "font" to Type.FONT, "media" to Type.MEDIA,
            "xmlhttprequest" to Type.OTHER, "other" to Type.OTHER, "ping" to Type.OTHER,
            "websocket" to Type.OTHER, "object" to Type.OTHER,
        )
        val common = setOf("http", "https", "www", "com")

        fun under(host: String, domain: String) = host == domain || host.endsWith(".$domain")

        fun isWord(c: Char) = c in 'a'..'z' || c in '0'..'9' || c == '%'

        fun tokens(url: String): List<String> {
            val result = ArrayList<String>()
            var start = -1
            for (i in 0..url.length) {
                if (i < url.length && isWord(url[i])) {
                    if (start < 0) start = i
                } else if (start >= 0) {
                    if (i - start >= 3) result.add(url.substring(start, i))
                    start = -1
                }
            }
            return result
        }

        /** Longest word of the pattern that must appear whole in any matching address. */
        fun indexToken(pattern: String): String? {
            var best: String? = null
            var i = 0
            while (i < pattern.length) {
                if (!isWord(pattern[i])) {
                    i++
                    continue
                }
                val start = i
                while (i < pattern.length && isWord(pattern[i])) i++
                val before = if (start == 0) null else pattern[start - 1]
                val after = if (i == pattern.length) null else pattern[i]
                if (before == null || before == '*' || after == null || after == '*') continue
                val word = pattern.substring(start, i)
                if (word.length >= 3 && word !in common && word.length > (best?.length ?: 0)) best = word
            }
            return best
        }

        fun toRegex(pattern: String): Regex {
            var text = pattern
            val out = StringBuilder()
            if (text.startsWith("||")) {
                out.append("^[a-z-]+://(?:[^/?#]*\\.)?")
                text = text.substring(2)
            } else if (text.startsWith("|")) {
                out.append('^')
                text = text.substring(1)
            }
            val anchoredEnd = text.endsWith("|")
            if (anchoredEnd) text = text.dropLast(1)
            for (c in text) {
                when {
                    c == '*' -> out.append(".*")
                    c == '^' -> out.append("(?:[^a-z0-9_.%-]|$)")
                    isWord(c) -> out.append(c)
                    else -> out.append('\\').append(c)
                }
            }
            if (anchoredEnd) out.append('$')
            return Regex(out.toString().replace("\\_", "_"))
        }
    }
}
