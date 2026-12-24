package com.byeonggon.latent.enhance

/**
 * Reads the text of a `.lrtemplate`, the preset file of Lightroom Classic before 7.3: a Lua table written out,
 * `s = { title = "…", type = "Develop", value = { settings = { Exposure2012 = 0.4, … } } }`. Only that much of
 * Lua is read (tables, strings, numbers, `true`, `false` and `nil`); a file that is anything else is not a preset.
 */
internal object LightroomTemplate {
    /** A value of the file: a [String], a [Number] as it was written ([Raw]), a [Boolean], a [Table], or null for `nil`. */
    class Raw(val text: String)

    class Table(val named: Map<String, Any?>, val listed: List<Any?>)

    class NotATemplate : Exception()

    /** Tables inside tables no deeper than this: a preset's own go four deep (a mask's points). */
    private const val DEEPEST = 16

    /**
     * No more values than this in one file. A preset has a few hundred, one with brushed masks some thousands more;
     * the bound is there so that a file of nothing but commas and digits cannot be turned into millions of objects.
     */
    private const val MOST_VALUES = 100_000

    /** Whether [text] starts as a template does, so that what is not one is left to the other reader. */
    fun looksLikeOne(text: String): Boolean = Regex("^\\uFEFF?\\s*s\\s*=\\s*\\{").containsMatchIn(text)

    /** The table the file assigns to `s`. */
    @Throws(NotATemplate::class)
    fun read(text: String): Table {
        val reader = Reader(text)
        reader.skipBlank()
        if (reader.peek() == '\uFEFF') reader.position++
        reader.skipBlank()
        if (reader.name() != "s") throw NotATemplate()
        reader.expect('=')
        val table = reader.value(0) as? Table ?: throw NotATemplate()
        reader.skipBlank()
        if (reader.position < text.length) throw NotATemplate()
        return table
    }

    private class Reader(val text: String) {
        var position = 0
        private var values = 0

        fun peek(): Char = if (position < text.length) text[position] else '\u0000'

        /** Past spaces, line breaks and `--` comments to the end of their line. */
        fun skipBlank() {
            while (position < text.length) {
                val char = text[position]
                if (char.isWhitespace()) {
                    position++
                } else if (char == '-' && text.startsWith("--", position)) {
                    val end = text.indexOf('\n', position)
                    position = if (end < 0) text.length else end
                } else {
                    return
                }
            }
        }

        fun expect(char: Char) {
            skipBlank()
            if (peek() != char) throw NotATemplate()
            position++
        }

        /** A name as Lua has them: letters, digits and underscores, not starting with a digit. None gives "". */
        fun name(): String {
            skipBlank()
            val start = position
            while (position < text.length && (text[position].isLetterOrDigit() || text[position] == '_')) position++
            return if (start < position && !text[start].isDigit()) text.substring(start, position) else "".also { position = start }
        }

        fun value(depth: Int): Any? {
            if (++values > MOST_VALUES) throw NotATemplate()
            skipBlank()
            val char = peek()
            return when {
                char == '{' -> table(depth + 1)
                char == '"' || char == '\'' -> string()
                char == '-' || char == '+' || char == '.' || char.isDigit() -> number()
                else -> when (name()) {
                    "true" -> true
                    "false" -> false
                    "nil" -> null
                    else -> throw NotATemplate()
                }
            }
        }

        private fun number(): Raw {
            val start = position
            // Up to a comment put right after it: "0.4-- a little".
            while (position < text.length && (text[position].isLetterOrDigit() || text[position] in "+-.") && !text.startsWith("--", position)) position++
            return Raw(text.substring(start, position))
        }

        private fun string(): String {
            val quote = text[position++]
            val out = StringBuilder()
            while (true) {
                if (position >= text.length) throw NotATemplate()
                val char = text[position++]
                when {
                    char == quote -> return out.toString()
                    char == '\n' -> throw NotATemplate()
                    char != '\\' -> out.append(char)
                    else -> {
                        if (position >= text.length) throw NotATemplate()
                        val escaped = text[position++]
                        when {
                            escaped == 'n' || escaped == '\n' -> out.append('\n')
                            escaped == 't' -> out.append('\t')
                            escaped == 'r' -> out.append('\r')
                            escaped.isDigit() -> {
                                // Up to three decimal digits name one byte; Lightroom writes what is not ASCII as it is, so this is rare.
                                var code = escaped - '0'
                                var digits = 1
                                while (digits < 3 && position < text.length && text[position].isDigit()) {
                                    code = code * 10 + (text[position++] - '0')
                                    digits++
                                }
                                if (code > 255) throw NotATemplate()
                                out.append(code.toChar())
                            }
                            // A quote, a backslash, and whatever else was escaped without need.
                            else -> out.append(escaped)
                        }
                    }
                }
            }
        }

        private fun table(depth: Int): Table {
            if (depth > DEEPEST) throw NotATemplate()
            expect('{')
            val named = LinkedHashMap<String, Any?>()
            val listed = ArrayList<Any?>()
            while (true) {
                skipBlank()
                if (peek() == '}') {
                    position++
                    return Table(named, listed)
                }
                val start = position
                var key: String? = null
                if (peek() == '[') {
                    position++
                    skipBlank()
                    key = when (val inside = value(depth)) {
                        is String -> inside
                        is Raw -> inside.text
                        else -> throw NotATemplate()
                    }
                    expect(']')
                    expect('=')
                } else {
                    val word = name()
                    skipBlank()
                    // `name = value`, but not `name == …`, which a table of values has no use for anyway.
                    if (word.isNotEmpty() && peek() == '=') {
                        position++
                        key = word
                    } else {
                        position = start
                    }
                }
                val value = value(depth)
                if (key != null) named[key] = value else listed += value
                skipBlank()
                when (peek()) {
                    ',', ';' -> position++
                    '}' -> Unit
                    else -> throw NotATemplate()
                }
            }
        }
    }
}
