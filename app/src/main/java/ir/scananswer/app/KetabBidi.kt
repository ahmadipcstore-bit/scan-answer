package ir.scananswer.app

/**
 * Reading-order conversion ported from ketab-ocr's bidi.py (Apache-2.0,
 * https://github.com/iw4p/ketab-ocr). The OCR reader outputs a line in visual
 * left-to-right order; [logicalFromVisual] turns it back into Unicode logical
 * order (UAX #9 rules, sufficient for single-line Persian/Latin/number text).
 */
object KetabBidi {

    private val MIRROR = mapOf(
        '(' to ')', ')' to '(',
        '[' to ']', ']' to '[',
        '{' to '}', '}' to '{',
        '<' to '>', '>' to '<',
        '«' to '»', '»' to '«',
        '‹' to '›', '›' to '‹'
    )
    private val BRACKETS = mapOf('(' to ')', '[' to ']', '{' to '}')

    fun logicalFromVisual(visual: String): String {
        if (!hasRtl(visual)) return visual
        val candidates = listOf(
            islands(visual, digitsJoin = true),
            reverseRuns(visual),
            islands(visual, digitsJoin = false)
        )
        for (base in intArrayOf(1, 0)) {
            for (candidate in candidates) {
                if (visualLabel(candidate, base) == visual) return candidate
            }
        }
        return candidates[0]
    }

    fun visualLabel(text: String, base: Int = 1): String {
        val levels = bidiLevels(text, base)
        val order = visualOrder(levels.toList())
        val sb = StringBuilder(order.size)
        for (i in order) {
            val c = text[i]
            sb.append(if (levels[i] % 2 != 0) MIRROR[c] ?: c else c)
        }
        return sb.toString()
    }

    private fun bidiType(c: Char): String = when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT -> "R"
        Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> "AL"
        Character.DIRECTIONALITY_EUROPEAN_NUMBER -> "EN"
        Character.DIRECTIONALITY_ARABIC_NUMBER -> "AN"
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> "L"
        Character.DIRECTIONALITY_EUROPEAN_NUMBER_SEPARATOR -> "ES"
        Character.DIRECTIONALITY_EUROPEAN_NUMBER_TERMINATOR -> "ET"
        Character.DIRECTIONALITY_COMMON_NUMBER_SEPARATOR -> "CS"
        Character.DIRECTIONALITY_NONSPACING_MARK -> "NSM"
        Character.DIRECTIONALITY_BOUNDARY_NEUTRAL -> "BN"
        Character.DIRECTIONALITY_PARAGRAPH_SEPARATOR -> "B"
        Character.DIRECTIONALITY_SEGMENT_SEPARATOR -> "S"
        Character.DIRECTIONALITY_WHITESPACE -> "WS"
        else -> "ON"
    }

    private fun hasRtl(s: String): Boolean = s.any {
        val t = bidiType(it)
        t == "R" || t == "AL"
    }

    private fun bidiLevels(text: String, base: Int): IntArray {
        val n = text.length
        val types = List(n) { bidiType(text[it]) }
        val real = (0 until n).filter { types[it] != "BN" }
        val t = real.map { types[it] }.toMutableList()
        val sos = if (base % 2 != 0) "R" else "L"
        val embedding = sos

        // W1
        for (k in t.indices) {
            if (t[k] == "NSM") t[k] = if (k > 0) t[k - 1] else sos
        }
        // W2
        var last = sos
        for (k in t.indices) {
            val x = t[k]
            if (x == "R" || x == "L" || x == "AL") last = x
            else if (x == "EN" && last == "AL") t[k] = "AN"
        }
        // W3
        for (k in t.indices) if (t[k] == "AL") t[k] = "R"
        // W4
        for (k in 1 until t.size - 1) {
            if (t[k] == "ES" && t[k - 1] == "EN" && t[k + 1] == "EN") {
                t[k] = "EN"
            } else if (t[k] == "CS" && t[k - 1] == t[k + 1] && (t[k - 1] == "EN" || t[k - 1] == "AN")) {
                t[k] = t[k - 1]
            }
        }
        // W5
        for ((start, end) in runs(t) { it == "ET" }) {
            if ((start > 0 && t[start - 1] == "EN") || (end < t.size && t[end] == "EN")) {
                for (k in start until end) t[k] = "EN"
            }
        }
        // W6
        for (k in t.indices) if (t[k] == "ES" || t[k] == "ET" || t[k] == "CS") t[k] = "ON"
        // W7
        last = sos
        for (k in t.indices) {
            val x = t[k]
            if (x == "R" || x == "L") last = x
            else if (x == "EN" && last == "L") t[k] = "L"
        }

        // N0
        val chars = real.map { text[it] }
        val pairs = bracketPairs(chars, t)
        for ((open, close) in pairs) {
            val inside = (open + 1 until close).mapNotNull { strong(t[it]) }.toSet()
            if (inside.isEmpty()) continue
            val direction = if (inside.contains(embedding)) {
                embedding
            } else {
                var before = sos
                for (q in open - 1 downTo 0) {
                    val s = strong(t[q])
                    if (s != null) {
                        before = s
                        break
                    }
                }
                before
            }
            t[open] = direction
            t[close] = direction
        }
        // N1, N2
        for ((start, end) in runs(t) { it == "B" || it == "S" || it == "WS" || it == "ON" }) {
            val before = if (start > 0) asStrong(t[start - 1]) else sos
            val after = if (end < t.size) asStrong(t[end]) else sos
            val fill = if (before == after) before else embedding
            for (k in start until end) t[k] = fill
        }
        // I1, I2
        val resolved = t.map { x ->
            if (base % 2 == 0) {
                base + if (x == "R") 1 else if (x == "AN" || x == "EN") 2 else 0
            } else {
                base + if (x == "L" || x == "EN" || x == "AN") 1 else 0
            }
        }
        val levels = IntArray(n) { base }
        for ((i, level) in real.zip(resolved)) levels[i] = level
        for (i in 0 until n) {
            if (types[i] == "BN") {
                levels[i] = when {
                    i > 0 -> levels[i - 1]
                    i + 1 < n -> levels[i + 1]
                    else -> base
                }
            }
        }
        // L1
        var i = n - 1
        while (i >= 0 && (types[i] == "WS" || types[i] == "BN")) {
            levels[i] = base
            i--
        }
        return levels
    }

    private fun visualOrder(levels: List<Int>): List<Int> {
        val order = MutableList(levels.size) { it }
        val odd = levels.filter { it % 2 != 0 }
        if (odd.isEmpty()) return order
        val minOdd = odd.min()
        val maxLevel = levels.max()
        var level = maxLevel
        while (level >= minOdd) {
            var start = 0
            while (start < order.size) {
                if (levels[order[start]] >= level) {
                    var end = start + 1
                    while (end < order.size && levels[order[end]] >= level) end++
                    var a = start
                    var b = end - 1
                    while (a < b) {
                        val tmp = order[a]
                        order[a] = order[b]
                        order[b] = tmp
                        a++
                        b--
                    }
                    start = end
                } else {
                    start++
                }
            }
            level--
        }
        return order
    }

    private fun strong(x: String): String? = when (x) {
        "R", "EN", "AN" -> "R"
        "L" -> "L"
        else -> null
    }

    private fun asStrong(x: String): String =
        if (x == "R" || x == "EN" || x == "AN") "R" else x

    private inline fun runs(items: List<String>, test: (String) -> Boolean): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var start = -1
        for (k in items.indices) {
            if (test(items[k])) {
                if (start < 0) start = k
            } else if (start >= 0) {
                out.add(start to k)
                start = -1
            }
        }
        if (start >= 0) out.add(start to items.size)
        return out
    }

    private fun bracketPairs(chars: List<Char>, types: List<String>): List<Pair<Int, Int>> {
        val stack = ArrayList<Pair<Char, Int>>()
        val pairs = ArrayList<Pair<Int, Int>>()
        for (k in chars.indices) {
            if (types[k] != "ON") continue
            val ch = chars[k]
            if (BRACKETS.containsKey(ch)) {
                if (stack.size < 63) stack.add((BRACKETS[ch] ?: continue) to k)
            } else if (BRACKETS.containsValue(ch)) {
                for (depth in stack.indices.reversed()) {
                    if (stack[depth].first == ch) {
                        pairs.add(stack[depth].second to k)
                        while (stack.size > depth) stack.removeAt(stack.size - 1)
                        break
                    }
                }
            }
        }
        return pairs.sortedWith(compareBy({ it.first }, { it.second }))
    }

    private fun reverseRuns(visual: String): String {
        val reversed = visual.reversed().map { MIRROR[it] ?: it }
        val levels = bidiLevels(String(reversed.toCharArray()), 1)
        val out = StringBuilder()
        var i = 0
        while (i < reversed.size) {
            if (levels[i] % 2 == 0) {
                var j = i
                while (j < reversed.size && levels[j] % 2 == 0) j++
                for (k in j - 1 downTo i) out.append(MIRROR[reversed[k]] ?: reversed[k])
                i = j
            } else {
                out.append(reversed[i])
                i++
            }
        }
        return out.toString()
    }

    private fun islands(visual: String, digitsJoin: Boolean): String {
        fun kind(c: Char): String {
            val b = bidiType(c)
            if (b == "L" || (digitsJoin && (b == "EN" || b == "AN"))) return "ltr"
            if (b == "R" || b == "AL") return "rtl"
            return if (b == "EN" || b == "AN") "digit" else "neutral"
        }
        val kinds = visual.map { kind(it) }
        val tokens = ArrayList<String>()
        var i = 0
        while (i < visual.length) {
            if (kinds[i] == "ltr" || kinds[i] == "digit") {
                val k = kinds[i]
                var j = i
                var last = i
                while (j < visual.length && kinds[j] != "rtl" &&
                    !(kinds[j] != k && (kinds[j] == "ltr" || kinds[j] == "digit"))
                ) {
                    if (kinds[j] == k) last = j
                    j++
                }
                while (last + 1 < visual.length && visual[last + 1] in ")]}" &&
                    openBrackets(visual.substring(i, last + 1)) > 0
                ) {
                    last++
                }
                tokens.add(visual.substring(i, last + 1))
                i = last + 1
            } else {
                val c = visual[i]
                tokens.add(MIRROR[c]?.toString() ?: c.toString())
                i++
            }
        }
        return tokens.reversed().joinToString("")
    }

    private fun openBrackets(s: String): Int {
        var count = 0
        for (o in "([{") count += s.count { it == o }
        for (c in ")]}") count -= s.count { it == c }
        return count
    }
}
