package io.github.magalz.borealis.nvhttp

import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.lines
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * The records of the `NvHTTP` fallbacks, which answer with a default: only the class of the
 * exception. A record is DEBUG, because every poll of a host that does not give a port writes one.
 */
@RunWith(RobolectricTestRunner::class)
class HostFallbackLogTest {
    @get:Rule val records = RecordingLog()

    private val previousVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

    @After
    fun restoreVerifier() {
        HttpsURLConnection.setDefaultHostnameVerifier(previousVerifier)
    }

    private val defaultHttpsPort = 47984
    private val unreadable = """<root status_code="401"/>"""
    private val withoutPorts = """<root status_code="200"></root>"""

    @Test
    fun `a session without certificates is logged and the default verifier answers`() {
        val asked = mutableListOf<String>()
        HttpsURLConnection.setDefaultHostnameVerifier { name, _ ->
            asked += name
            true
        }
        val client =
            ReflectionHelpers.getField<OkHttpClient>(
                parsingClient(),
                "httpClientLongConnectTimeout",
            )
        val session =
            java.lang.reflect.Proxy.newProxyInstance(
                SSLSession::class.java.classLoader,
                arrayOf(SSLSession::class.java),
            ) { _, method, _ ->
                if (method.name == "getPeerCertificates")
                    throw SSLPeerUnverifiedException("no peer")
                null
            } as SSLSession

        val verified = client.hostnameVerifier.verify("host.invalid", session)

        assertThat(verified).isTrue()
        assertThat(asked).containsExactly("host.invalid")
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "DEBUG HOST could not read the certificate of the TLS peer " +
                    "[(error, SSLPeerUnverifiedException)] null"
            )
    }

    @Test
    fun `an HTTPS port that the answer does not hold is logged and the default is used`() {
        val port = parsingClient().getHttpsPort(withoutPorts)

        assertThat(port).isEqualTo(defaultHttpsPort)
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "DEBUG HOST could not read the HTTPS port, using the default " +
                    "[(error, XmlPullParserException)] null"
            )
    }

    @Test
    fun `an HTTPS port in a refused answer is logged and the default is used`() {
        val port = parsingClient().getHttpsPort(unreadable)

        assertThat(port).isEqualTo(defaultHttpsPort)
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "DEBUG HOST could not read the HTTPS port, using the default " +
                    "[(error, HostHttpResponseException)] null"
            )
    }

    @Test
    fun `an external port in a refused answer is logged and the HTTP port is used`() {
        val port = parsingClient().getExternalPort(unreadable)

        assertThat(port).isEqualTo(HTTP_PORT)
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "DEBUG HOST could not read the external port, using the HTTP port " +
                    "[(error, HostHttpResponseException)] null"
            )
    }
}
