package com.nuvio.app.features.usenet

/**
 * An element of an indexer's XML answer, read the way the Newznab code reads a DOM element:
 * [name] is its qualified name (newznab:attr), [localName] the part after any prefix.
 */
internal class UsenetXmlElement(
    val name: String,
    val localName: String,
    val attributes: Map<String, String>,
    /** Child elements and text, in document order: each is a [UsenetXmlElement] or a [String]. */
    val children: List<Any>,
) {
    /** The attribute's value by its qualified name; empty when it has none, as in the DOM. */
    fun attribute(name: String): String = attributes[name].orEmpty()

    /** The descendants named [name], in document order; never this element itself. */
    fun elementsByTagName(name: String): List<UsenetXmlElement> = descendants { it.name == name }

    /** The descendants whose local name is [localName], in any namespace. */
    fun elementsByLocalName(localName: String): List<UsenetXmlElement> = descendants { it.localName == localName }

    /** The text of every descendant, joined. */
    val textContent: String
        get() = buildString { appendText(this) }

    private fun appendText(out: StringBuilder) {
        for (child in children) {
            if (child is UsenetXmlElement) child.appendText(out) else out.append(child as String)
        }
    }

    private fun descendants(test: (UsenetXmlElement) -> Boolean): List<UsenetXmlElement> {
        val found = mutableListOf<UsenetXmlElement>()
        fun visit(element: UsenetXmlElement) {
            for (child in element.children) {
                if (child !is UsenetXmlElement) continue
                if (test(child)) found += child
                visit(child)
            }
        }
        visit(this)
        return found
    }
}

/** Reads an indexer's XML answer into its root element; throws for malformed XML. */
internal expect fun parseUsenetXml(xml: String): UsenetXmlElement

/**
 * A small non-validating XML reader for platforms without a DOM: elements, attributes, text,
 * CDATA and the predefined and numeric character references. Comments and processing
 * instructions are skipped; a document type is refused, as the Newznab code refuses it first.
 */
internal object UsenetXmlParser {
    private const val MAX_DEPTH = 256

    fun parse(xml: String): UsenetXmlElement = Reader(xml.replace("\r\n", "\n").replace('\r', '\n')).document()

    private class Reader(private val text: String) {
        private var pos = if (text.startsWith('\uFEFF')) 1 else 0

        fun document(): UsenetXmlElement {
            skipMisc()
            require(pos < text.length && text[pos] == '<') { "Invalid XML" }
            val root = element(0)
            skipMisc()
            require(pos == text.length) { "Invalid XML" }
            return root
        }

        /** Whitespace, comments and processing instructions outside the root. */
        private fun skipMisc() {
            while (true) {
                while (pos < text.length && text[pos].isXmlSpace()) pos++
                when {
                    text.startsWith("<?", pos) -> skipPast("?>")
                    text.startsWith("<!--", pos) -> skipPast("-->")
                    text.startsWith("<!", pos) -> throw IllegalArgumentException("Invalid XML")
                    else -> return
                }
            }
        }

        private fun skipPast(end: String) {
            val at = text.indexOf(end, pos)
            require(at >= 0) { "Invalid XML" }
            pos = at + end.length
        }

        private fun element(depth: Int): UsenetXmlElement {
            require(depth < MAX_DEPTH) { "Invalid XML" }
            pos++ // '<'
            val name = name()
            val attributes = LinkedHashMap<String, String>()
            while (true) {
                val spaced = skipSpace()
                require(pos < text.length) { "Invalid XML" }
                when {
                    text.startsWith("/>", pos) -> {
                        pos += 2
                        return UsenetXmlElement(name, localName(name), attributes, emptyList())
                    }
                    text[pos] == '>' -> { pos++; break }
                    else -> {
                        require(spaced) { "Invalid XML" }
                        val attribute = name()
                        skipSpace()
                        require(pos < text.length && text[pos] == '=') { "Invalid XML" }
                        pos++
                        skipSpace()
                        require(pos < text.length && (text[pos] == '"' || text[pos] == '\'')) { "Invalid XML" }
                        val quote = text[pos++]
                        val end = text.indexOf(quote, pos)
                        require(end >= 0) { "Invalid XML" }
                        val raw = text.substring(pos, end)
                        require('<' !in raw) { "Invalid XML" }
                        pos = end + 1
                        require(attributes.put(attribute, decode(normalizeAttribute(raw))) == null) { "Invalid XML" }
                    }
                }
            }
            val children = mutableListOf<Any>()
            val pending = StringBuilder()
            fun flush() {
                if (pending.isNotEmpty()) { children += pending.toString(); pending.setLength(0) }
            }
            while (true) {
                require(pos < text.length) { "Invalid XML" }
                when {
                    text.startsWith("</", pos) -> {
                        pos += 2
                        require(name() == name) { "Invalid XML" }
                        skipSpace()
                        require(pos < text.length && text[pos] == '>') { "Invalid XML" }
                        pos++
                        flush()
                        return UsenetXmlElement(name, localName(name), attributes, children)
                    }
                    text.startsWith("<![CDATA[", pos) -> {
                        val end = text.indexOf("]]>", pos + 9)
                        require(end >= 0) { "Invalid XML" }
                        pending.append(text, pos + 9, end)
                        pos = end + 3
                    }
                    text.startsWith("<!--", pos) -> skipPast("-->")
                    text.startsWith("<?", pos) -> skipPast("?>")
                    text.startsWith("<!", pos) -> throw IllegalArgumentException("Invalid XML")
                    text[pos] == '<' -> {
                        flush()
                        children += element(depth + 1)
                    }
                    else -> {
                        val end = text.indexOf('<', pos).let { if (it < 0) text.length else it }
                        pending.append(decode(text.substring(pos, end)))
                        pos = end
                    }
                }
            }
        }

        private fun skipSpace(): Boolean {
            val start = pos
            while (pos < text.length && text[pos].isXmlSpace()) pos++
            return pos > start
        }

        private fun name(): String {
            val start = pos
            while (pos < text.length && !text[pos].isXmlSpace() && text[pos] !in NAME_END) pos++
            require(pos > start) { "Invalid XML" }
            return text.substring(start, pos)
        }
    }

    private const val NAME_END = "/>=<\"'"

    private fun Char.isXmlSpace() = this == ' ' || this == '\t' || this == '\n' || this == '\r'

    private fun localName(name: String) = name.substringAfter(':')

    /** Literal whitespace in an attribute value reads as spaces, as XML defines; references keep theirs. */
    private fun normalizeAttribute(raw: String) = raw.replace('\t', ' ').replace('\n', ' ')

    /** [raw] with its character and predefined entity references replaced. */
    private fun decode(raw: String): String {
        if ('&' !in raw) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c != '&') { out.append(c); i++; continue }
            val end = raw.indexOf(';', i)
            require(end > i + 1) { "Invalid XML" }
            val entity = raw.substring(i + 1, end)
            when {
                entity == "lt" -> out.append('<')
                entity == "gt" -> out.append('>')
                entity == "amp" -> out.append('&')
                entity == "quot" -> out.append('"')
                entity == "apos" -> out.append('\'')
                entity.startsWith("#x") -> appendCodePoint(out, entity.substring(2).toIntOrNull(16))
                entity.startsWith("#") -> appendCodePoint(out, entity.substring(1).toIntOrNull())
                else -> throw IllegalArgumentException("Invalid XML")
            }
            i = end + 1
        }
        return out.toString()
    }

    private fun appendCodePoint(out: StringBuilder, code: Int?) {
        require(code != null && code in 1..0x10FFFF && code !in 0xD800..0xDFFF) { "Invalid XML" }
        if (code < 0x10000) {
            out.append(code.toChar())
        } else {
            val offset = code - 0x10000
            out.append((0xD800 + (offset shr 10)).toChar()).append((0xDC00 + (offset and 0x3FF)).toChar())
        }
    }
}
