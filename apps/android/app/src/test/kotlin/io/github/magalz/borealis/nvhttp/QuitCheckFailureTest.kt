package io.github.magalz.borealis.nvhttp

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.NvHTTP
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.crypto.TestIdentities
import io.github.magalz.borealis.host.pairing.CertificateMismatchException
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogRecord
import io.github.magalz.borealis.logging.LogTag
import java.io.Closeable
import java.io.FileNotFoundException
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParserException

/**
 * A quit that the host accepted is done, even when the check after it fails at the network level.
 * The answers of the host (a status, a changed certificate, an XML that cannot be read) are not
 * network failures and still end the quit with their own error.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowRecordingBridge::class])
class QuitCheckFailureTest {
    @get:Rule val log = RecordingLog()

    private val closeables = mutableListOf<Closeable>()

    @After fun tearDown() = closeables.reversed().forEach { it.close() }

    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)).hostAddress

    private fun host(): NvFakeHost =
        NvFakeHost().also {
            closeables += it
            it.answer("/cancel", HostReply.root("<cancel>1</cancel>"), "https")
        }

    private fun client(host: NvFakeHost): NvHTTP =
        clientOf(host, serverCert = TestIdentities.hostRsa.certificate)

    /** The client of the check, which is the one of `getServerInfo(true)`, changed by [edit]. */
    private fun NvHTTP.editCheckClient(edit: OkHttpClient.Builder.() -> Unit): NvHTTP = apply {
        val field = NvHTTP::class.java.getDeclaredField("httpClientLongConnectTimeout")
        field.isAccessible = true
        field.set(this, (field.get(this) as OkHttpClient).newBuilder().apply(edit).build())
    }

    private fun NvHTTP.failCheckWith(error: () -> IOException): NvHTTP = editCheckClient {
        addInterceptor(
            Interceptor { chain ->
                if (chain.request().url.encodedPath == "/serverinfo") throw error()
                chain.proceed(chain.request())
            }
        )
    }

    private fun warnings(): List<LogRecord> = log.records.filter { it.level == LogLevel.WARN }

    private fun assertNoWarning() = assertThat(warnings()).isEmpty()

    private fun assertOneWarningOfKind(kind: String, host: NvFakeHost) {
        val warning = warnings().single()
        assertThat(warning.tag).isEqualTo(LogTag.HOST)
        assertThat(warning.message).isEqualTo("quit check failed")
        assertThat(warning.fields).containsExactly("kind" to kind)
        assertThat(warning.stackTrace).isNull()
        val text = "${warning.message} ${warning.fields}"
        for (secret in
            listOf(
                loopback,
                host.httpPort.toString(),
                host.httpsPort.toString(),
                "localhost",
                UNIQUE_ID,
            )) {
            assertThat(text).doesNotContain(secret)
        }
    }

    @Test
    fun `a check that times out after an accepted cancel leaves the quit done, with one warning`() {
        val host = host()
        host.answer("/serverinfo", HostReply.HOLD, "https")
        val http =
            client(host).editCheckClient { readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS) }

        val quit = http.quitApp()

        assertThat(quit).isTrue()
        assertOneWarningOfKind("SocketTimeoutException", host)
    }

    @Test
    fun `a check that fails with an IOException after an accepted cancel leaves the quit done, with one warning`() {
        val host = host()
        val http =
            client(host).failCheckWith {
                IOException("failed to connect to /$loopback (port ${host.httpsPort})")
            }

        val quit = http.quitApp()

        assertThat(quit).isTrue()
        assertOneWarningOfKind("IOException", host)
    }

    @Test
    fun `a host that closes the check without an answer leaves the quit done, with one warning`() {
        val host = host()
        host.answer("/serverinfo", HostReply.raw(ByteArray(0)), "https")

        val quit = client(host).quitApp()

        assertThat(quit).isTrue()
        assertThat(warnings()).hasSize(1)
        assertThat(warnings().single().fields.single().first).isEqualTo("kind")
    }

    @Test
    fun `the warning names no address even when the message of the failure does`() {
        val host = host()
        val http =
            client(host).failCheckWith {
                SocketTimeoutException(
                    "failed to connect to /$loopback (port ${host.httpsPort}) from /$loopback"
                )
            }

        assertThat(http.quitApp()).isTrue()

        assertOneWarningOfKind("SocketTimeoutException", host)
    }

    @Test
    fun `a game of another client that still runs after the cancel is a host error, without a warning`() {
        val host = host()
        host.answer(
            "/serverinfo",
            HostReply.xml(serverInfoBody("SUNSHINE_SERVER_BUSY", currentGame = 9)),
            "https",
        )

        val error = assertThrows(HostHttpResponseException::class.java) { client(host).quitApp() }

        assertThat(error.errorCode).isEqualTo(599)
        assertNoWarning()
    }

    @Test
    fun `a cancel that the host refuses is not a quit, and no check follows`() {
        val host = host()
        host.answer("/cancel", HostReply.root("<cancel>0</cancel>"), "https")

        val quit = client(host).quitApp()

        assertThat(quit).isFalse()
        assertThat(host.requests.map { it.path }).containsExactly("/cancel")
        assertNoWarning()
    }

    @Test
    fun `a cancel request that fails is an IOException, and no check follows`() {
        val host = host()
        host.answer("/cancel", HostReply.raw(ByteArray(0)), "https")

        assertThrows(IOException::class.java) { client(host).quitApp() }

        assertThat(host.requests.map { it.path }.distinct()).containsExactly("/cancel")
        assertNoWarning()
    }

    @Test
    fun `a check that the host answers with 401 is a host error, not a network failure`() {
        val host = host()
        host.answer("/serverinfo", HostReply.failure("401", "denied"))

        val error = assertThrows(HostHttpResponseException::class.java) { client(host).quitApp() }

        assertThat(error.errorCode).isEqualTo(401)
        assertNoWarning()
    }

    @Test
    fun `a check that the host answers with another status is a host error, not a network failure`() {
        val host = host()
        host.answer(
            "/serverinfo",
            HostReply.status(503, "Service Unavailable", ByteArray(0)),
            "https",
        )

        val error = assertThrows(HostHttpResponseException::class.java) { client(host).quitApp() }

        assertThat(error.errorCode).isEqualTo(503)
        assertNoWarning()
    }

    @Test
    fun `a check that the host answers with 404 is an answer of the host, not a network failure`() {
        val host = host()
        host.answer("/serverinfo", HostReply.status(404, "Not Found", ByteArray(0)), "https")

        assertThrows(FileNotFoundException::class.java) { client(host).quitApp() }

        assertNoWarning()
    }

    @Test
    fun `a check that finds another certificate than the pinned one is a mismatch, not a network failure`() {
        val host = host()
        val http = client(host).failCheckWith { CertificateMismatchException() }

        assertThrows(CertificateMismatchException::class.java) { http.quitApp() }

        assertNoWarning()
    }

    @Test
    fun `a check answer that cannot be read is an XML error, not a network failure`() {
        val host = host()
        host.answer(
            "/serverinfo",
            HostReply.root("<appversion>7.1.431.-1</appversion>"),
            "https",
        )

        assertThrows(XmlPullParserException::class.java) { client(host).quitApp() }

        assertNoWarning()
    }

    private companion object {
        const val READ_TIMEOUT_MS = 200L
    }
}
