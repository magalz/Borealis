package io.github.magalz.borealis.nvhttp

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.limelight.nvstream.http.NvHTTP
import java.io.IOException
import java.io.StringReader
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParserException

/**
 * An answer of a host that cannot be read ends as a failed request, an `IOException` or an
 * `XmlPullParserException`, and never as an exception that no caller catches.
 */
@RunWith(RobolectricTestRunner::class)
class MalformedAnswerTest {
    private val http = parsingClient()

    private fun answer(inner: String) = """<root status_code="200">$inner</root>"""

    private fun busy(game: String) =
        answer("<state>SUNSHINE_SERVER_BUSY</state><currentgame>$game</currentgame>")

    private fun refused(what: String, request: () -> Any?) {
        assertWithMessage(what)
            .that(runCatching { request() }.exceptionOrNull())
            .isInstanceOf(IOException::class.java)
    }

    @Test
    fun `a status code that cannot be read fails the request`() {
        for (code in listOf("ok", "", "99999999999999999999")) {
            val body = """<root status_code="$code"></root>"""
            refused("version, status '$code'") { http.getServerVersion(body) }
            refused("HTTPS port, status '$code'") { http.getHttpsPort(body) }
            refused("external port, status '$code'") { http.getExternalPort(body) }
            refused("app list, status '$code'") {
                NvHTTP.getAppListByReader(StringReader(body))
            }
        }
        refused("a root without a status") { http.getHttpsPort("<root></root>") }
    }

    @Test
    fun `a port that is not a port fails the request and is not replaced by the default`() {
        for (port in listOf("https", " 47984", "99999999999999999999", "65536", "-1")) {
            refused("HttpsPort '$port'") {
                http.getHttpsPort(answer("<HttpsPort>$port</HttpsPort>"))
            }
            refused("ExternalPort '$port'") {
                http.getExternalPort(answer("<ExternalPort>$port</ExternalPort>"))
            }
        }
        refused("HttpsPort 0") { http.getHttpsPort(answer("<HttpsPort>0</HttpsPort>")) }
    }

    @Test
    fun `an external port of 0 is taken until an external address needs it`() {
        assertThat(http.getExternalPort(answer("<ExternalPort>0</ExternalPort>"))).isEqualTo(0)

        val details =
            serverInfoBody()
                .replace(
                    "<currentgame>",
                    "<ExternalPort>0</ExternalPort><ExternalIP>203.0.113.5</ExternalIP><currentgame>",
                )
        refused("ExternalIP at port 0") { http.getComputerDetails(details) }
    }

    @Test
    fun `a running game, a codec mask and a luma limit that are not numbers fail the request`() {
        for (number in listOf("x", "99999999999999999999")) {
            refused("currentgame '$number'") { http.getCurrentGame(busy(number)) }
            refused("ServerCodecModeSupport '$number'") {
                http.getServerCodecModeSupport(
                    answer("<ServerCodecModeSupport>$number</ServerCodecModeSupport>")
                )
            }
            refused("MaxLumaPixelsH264 '$number'") {
                http.getMaxLumaPixelsH264(answer("<MaxLumaPixelsH264>$number</MaxLumaPixelsH264>"))
            }
            refused("MaxLumaPixelsHEVC '$number'") {
                http.getMaxLumaPixelsHEVC(answer("<MaxLumaPixelsHEVC>$number</MaxLumaPixelsHEVC>"))
            }
        }
        refused("currentgame above an int") { http.getCurrentGame(busy("4294967295")) }
    }

    @Test
    fun `an app version that is not four numbers fails the request`() {
        for (version in listOf("7.1.x.0", "7.1.431.99999999999", "7.1", "7.1.431.0.1")) {
            refused("appversion '$version'") {
                http.getServerAppVersionQuad(answer("<appversion>$version</appversion>"))
            }
        }
    }

    @Test
    fun `the failure names the field and keeps the text of the host out`() {
        val error =
            assertThrows(IOException::class.java) { http.getCurrentGame(busy("hostile-text")) }

        assertThat(error).hasMessageThat().contains("currentgame")
        assertThat(error.stackTraceToString()).doesNotContain("hostile-text")
    }

    @Test
    fun `a prefix that the XML does not declare fails the request as malformed XML`() {
        val body = answer("""<x a:b="1"/>""")

        for (read in
            listOf<() -> Any?>(
                { http.getGpuType(body) },
                { NvHTTP.getAppListByReader(StringReader(body)) },
            )) {
            assertThat(assertThrows(IOException::class.java) { read() })
                .hasMessageThat()
                .isEqualTo("Malformed XML in host response")
        }
    }

    @Test
    fun `a header that the HTTP client cannot read fails the request, and unpair says no`() {
        NvFakeHost().use { host ->
            host.answer("/serverinfo", HostReply.raw(UNREADABLE_RETRY_AFTER))
            host.answer("/unpair", HostReply.raw(UNREADABLE_RETRY_AFTER))
            val client = clientOf(host)

            refused("serverinfo") { client.getServerInfo(true) }
            assertThat(client.unpair()).isFalse()
        }
    }

    @Test
    fun `a document that the XML parser cannot take ends as a result or a failed request`() {
        val app = "<App><ID>1</ID></App>"
        for (body in
            listOf(
                answer("""<x a:b="1"/>$app"""),
                """<root status_code="200" a:b="1">$app</root>""",
                """<root status_code="200">$app</root><![CDATA[x]]>""",
                """<![CDATA[x]]><root status_code="200">$app</root>""",
                """&amp;<root status_code="200">$app</root>""",
                """<root status_code="200">$app</root>&amp;""",
            )) {
            for ((what, read) in
                listOf<Pair<String, () -> Any?>>(
                    "a field" to { http.getGpuType(body) },
                    "the app list" to { NvHTTP.getAppListByReader(StringReader(body)) },
                )) {
                val error = runCatching { read() }.exceptionOrNull()

                assertWithMessage("$what of $body: $error")
                    .that(error == null || error is IOException || error is XmlPullParserException)
                    .isTrue()
            }
        }
    }
}
