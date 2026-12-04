package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** iOS's platform-free readers give what Android's JDK and OkHttp ones give. */
class UsenetPortableTest {

    @Test
    fun latinLettersMatchTheJdk() {
        for (code in 0..0xFFFF) {
            val c = code.toChar()
            assertEquals(isLatinScriptLetter(c), PortableLatinLetters.contains(c), "U+${code.toString(16)}")
        }
    }

    @Test
    fun rfc1123DatesMatchTheJdk() {
        val samples = listOf(
            "Tue, 03 Jun 2025 10:15:30 GMT",
            "Tue, 3 Jun 2025 10:15:30 GMT",
            "3 Jun 2025 10:15:30 GMT",
            "Tue, 03 Jun 2025 10:15 GMT",
            "Tue, 03 Jun 2025 10:15:30 +0200",
            "Tue, 03 Jun 2025 10:15:30 -0530",
            "Wed, 03 Jun 2025 10:15:30 GMT",
            "Sat, 29 Feb 2020 23:59:59 GMT",
            "Thu, 01 Jan 1970 00:00:00 GMT",
            "Tue, 03 Jun 2025 10:15:30",
            "Tue, 03 Jun 2025 10:15:30 UTC",
            "2025-06-03T10:15:30Z",
            "",
            "Tue, 03 Foo 2025 10:15:30 GMT",
            "Tue, 03 Jun 2025 25:15:30 GMT",
        )
        for (sample in samples) assertEquals(parseRfc1123Date(sample), PortableDates.rfc1123(sample), sample)
    }

    @Test
    fun httpUrlsMatchOkHttp() {
        val samples = listOf(
            "https://indexer.example/api?apikey=k&t=caps",
            "http://indexer.example:8080/newznab/api",
            "https://user:p%40ss@indexer.example/api",
            "https://indexer.example/a/b/?q=x%20y&r=1+2#frag",
            "https://indexer.example",
            "HTTPS://Indexer.Example/api",
            "ftp://indexer.example/api",
            "indexer.example/api",
            "https:///api",
            "",
        )
        for (sample in samples) {
            val expected = sample.toUsenetHttpUrlOrNull()
            val actual = PortableHttpUrl.parse(sample)
            if (expected == null) {
                assertNull(actual, sample)
                continue
            }
            assertNotNull(actual, sample)
            assertEquals(expected.nonEmptyPathSegments, actual.nonEmptyPathSegments, sample)
            assertEquals(expected.username, actual.username, sample)
            assertEquals(expected.password, actual.password, sample)
            assertEquals(expected.fragment, actual.fragment, sample)
            for (name in listOf("apikey", "t", "q", "r", "missing")) {
                assertEquals(expected.queryParameter(name), actual.queryParameter(name), "$sample $name")
            }
            val withQuery = expected.withQueryParameter("q", "a b&c")
            val actualWithQuery = actual.withQueryParameter("q", "a b&c")
            assertEquals(withQuery.queryParameter("q"), actualWithQuery.queryParameter("q"), sample)
            assertEquals(withQuery.queryParameter("apikey"), actualWithQuery.queryParameter("apikey"), sample)
            assertEquals(
                expected.withPathSegments("api").nonEmptyPathSegments,
                actual.withPathSegments("api").nonEmptyPathSegments,
                sample,
            )
            for (link in listOf("/getnzb/1.nzb?i=2", "details/3", "https://other.example/x?y=z", "?t=get", "../up/4?i=5",
                "./same?i=6", "//cdn.example/n.nzb?i=7", "#part", "", "ftp://other.example/x")) {
                val resolved = expected.resolve(link)
                val actualResolved = actual.resolve(link)
                assertEquals(resolved?.nonEmptyPathSegments, actualResolved?.nonEmptyPathSegments, "$sample $link")
                assertEquals(resolved?.queryParameter("i"), actualResolved?.queryParameter("i"), "$sample $link")
                assertEquals(resolved?.queryParameter("y"), actualResolved?.queryParameter("y"), "$sample $link")
            }
        }
    }

    @Test
    fun xmlMatchesTheDomParser() {
        val samples = listOf(
            """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:newznab="http://www.newznab.com/DTD/2010/feeds/attributes/">
<channel>
  <newznab:response offset="0" total="2"/>
  <item>
    <title>Show.S01E02.1080p &amp; More &#233;&#x41;</title>
    <pubDate>Tue, 03 Jun 2025 10:15:30 +0000</pubDate>
    <enclosure url="https://indexer.example/getnzb/1.nzb?i=1&amp;r=k" length="123" type="application/x-nzb"/>
    <newznab:attr name="size" value="123"/>
    <description><![CDATA[<b>bold</b> & raw]]></description>
  </item>
</channel>
</rss>""",
            """<caps><server title="t&quot;s&apos;" /><limits max="100" default="50"/><!-- note --><searching><tv-search available="yes" supportedParams="q,season,ep"/></searching></caps>""",
            "<error code=\"100\" description=\"Incorrect\tuser\ncredentials\"/>",
            "<a>\r\nline\rtwo</a>",
        )
        for (sample in samples) assertEquals(describe(parseUsenetXml(sample)), describe(UsenetXmlParser.parse(sample)), sample)
    }

    private fun describe(element: UsenetXmlElement): String = buildString {
        append('<').append(element.name).append('|').append(element.localName)
        element.attributes.toSortedMap().forEach { (name, value) -> append(' ').append(name).append("=[").append(value).append(']') }
        append('>')
        val text = StringBuilder()
        fun flushText() {
            if (text.isNotEmpty()) append("text[").append(text).append(']')
            text.clear()
        }
        for (child in element.children) {
            if (child is UsenetXmlElement) {
                flushText()
                append(describe(child))
            } else {
                text.append(child as String)
            }
        }
        flushText()
        append("</>")
    }

    @Test
    fun serverUrisMatchJavaNetUri() {
        val samples = listOf(
            "nntps://news.example:563",
            "nntp://news.example",
            "nntps://user:secret@news.example:563",
            "nntps://us%40er:p%2Bw+d@news.example:443",
            "nntps://[2001:db8::1]:563",
            "nntps://news.example:563/",
            "not a uri",
        )
        for (sample in samples) {
            val expected = parseServerUri(sample)
            val actual = PortableServerUri.parse(sample)
            assertEquals(expected?.scheme, actual?.scheme, sample)
            assertEquals(expected?.host, actual?.host, sample)
            assertEquals(expected?.port, actual?.port, sample)
            assertEquals(expected?.rawUserInfo, actual?.rawUserInfo, sample)
            expected?.rawUserInfo?.let { assertEquals(decodeServerUserInfo(it), PortableServerUri.decode(it), sample) }
        }
    }
}
