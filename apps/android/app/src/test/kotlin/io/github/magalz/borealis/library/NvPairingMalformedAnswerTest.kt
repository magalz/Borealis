package io.github.magalz.borealis.library

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.limelight.nvstream.http.ComputerDetails.AddressTuple
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.http.PairingManager.PairState
import io.github.magalz.borealis.crypto.FakePairingHost
import io.github.magalz.borealis.crypto.PairingReply
import io.github.magalz.borealis.crypto.TestIdentities
import io.github.magalz.borealis.crypto.TestIdentity
import io.github.magalz.borealis.crypto.providerOf
import io.github.magalz.borealis.crypto.upperHex
import io.github.magalz.borealis.host.pairing.PairingFailure
import io.github.magalz.borealis.library.domain.PairingOutcome
import io.github.magalz.borealis.logging.AuditType
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.logging.testing.WorkerDispatcherRule
import io.github.magalz.borealis.testing.lines
import java.io.Closeable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val UNREADABLE_RECORD =
    "WARN PAIR unreadable answer to the pairing [(error, MalformedAnswerException)] null"

/** The answer of the host to one phase, in place of the honest one. */
private class BadAnswer(
    val phase: String,
    val answer: String,
    val identity: TestIdentity = TestIdentities.hostRsa,
)

/**
 * A PC that answers the pairing with something that cannot be read: the pairing ends with its
 * error, with one record of the class, and nothing is thrown at the caller.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class NvPairingMalformedAnswerTest {
    @get:Rule val audit = RecordingAudit()
    @get:Rule val log = RecordingLog()
    @get:Rule val workers = WorkerDispatcherRule()

    private val closeables = mutableListOf<Closeable>()

    @After fun tearDown() = closeables.forEach { it.close() }

    private fun host(bad: BadAnswer): FakePairingHost =
        FakePairingHost(hostIdentity = bad.identity).also { host ->
            closeables += host
            host.intercept = { request, default ->
                if (request.phase == "/serverinfo") {
                    PairingReply.root(
                        "<appversion>7.1.431.0</appversion><PairStatus>0</PairStatus>"
                    )
                } else {
                    val honest = default()
                    if (request.phase == bad.phase) PairingReply.root(bad.answer) else honest
                }
            }
        }

    /** The certificate of [TestIdentities.hostRsa] with an algorithm of its key that is unknown. */
    private fun certificateWithUnknownKey(): String {
        val der = TestIdentities.hostRsa.certificate.encoded
        val rsaEncryption =
            byteArrayOf(
                0x2A,
                0x86.toByte(),
                0x48,
                0x86.toByte(),
                0xF7.toByte(),
                0x0D,
                0x01,
                0x01,
                0x01,
            )
        val at =
            (0..der.size - rsaEncryption.size).first { start ->
                rsaEncryption.indices.all { der[start + it] == rsaEncryption[it] }
            }
        der[at + rsaEncryption.lastIndex] = 0x63
        return upperHex(der)
    }

    private fun badAnswers(): Map<String, BadAnswer> =
        mapOf(
            "a certificate that cannot be read" to
                BadAnswer("getservercert", "<paired>1</paired><plaincert>0102030405</plaincert>"),
            "a certificate of odd hex" to
                BadAnswer("getservercert", "<paired>1</paired><plaincert>ABC</plaincert>"),
            "a certificate with a DSA key" to BadAnswer("none", "", TestIdentities.hostDsa),
            "a certificate with an unknown key" to
                BadAnswer(
                    "getservercert",
                    "<paired>1</paired><plaincert>${certificateWithUnknownKey()}</plaincert>",
                ),
            "a challenge that is not hex" to
                BadAnswer(
                    "clientchallenge",
                    "<paired>1</paired><challengeresponse>${"GG".repeat(48)}</challengeresponse>",
                ),
            "a challenge shorter than its hash" to
                BadAnswer(
                    "clientchallenge",
                    "<paired>1</paired><challengeresponse>${"00".repeat(16)}</challengeresponse>",
                ),
            "a secret shorter than 16 bytes" to
                BadAnswer(
                    "serverchallengeresp",
                    "<paired>1</paired><pairingsecret>${"00".repeat(8)}</pairingsecret>",
                ),
        )

    @Test
    fun `an answer that cannot be read ends the pairing with its error and one record`() = runTest {
        val binder = FakeCmsBinder()
        val io = UnconfinedTestDispatcher(testScheduler)
        for ((what, bad) in badAnswers()) {
            log.records.clear()
            audit.events.clear()
            val host = host(bad)
            val computer =
                details(uuid = "host-1", address = "127.0.0.1")
                    .reported(pairState = PairState.NOT_PAIRED)
            binder.computers["host-1"] = computer
            val service =
                NvPairingService(
                    connection = ComputerManagerConnection(FakeCmsConnector(binder), io),
                    clients = { _, _ ->
                        NvHostClient(
                            NvHTTP(
                                AddressTuple("127.0.0.1", host.httpPort),
                                host.httpsPort,
                                "id",
                                null,
                                providerOf(TestIdentities.clientRsa),
                            )
                        )
                    },
                    texts = FakeTexts(),
                    errors = { _, fallback, _, _ -> PairingFailure(fallback, restart = false) },
                    io = io,
                )

            val outcome = runCatching { service.pair("host-1", "1234", restarted = false) }

            assertWithMessage("$what: thrown").that(outcome.exceptionOrNull()).isNull()
            assertWithMessage(what)
                .that(outcome.getOrNull())
                .isInstanceOf(PairingOutcome.Failed::class.java)
            assertWithMessage(what)
                .that((outcome.getOrNull() as PairingOutcome.Failed).message)
                .isNotEmpty()
            assertWithMessage(what)
                .that(log.lines(LogTag.PAIR).filter { it.startsWith("WARN") })
                .containsExactly(UNREADABLE_RECORD)
            assertWithMessage(what)
                .that(audit.events.map { it.type })
                .containsExactly(AuditType.PAIRING_START, AuditType.PAIRING_FAILURE)
                .inOrder()
        }
        assertThat(binder.invalidated).isEmpty()
    }
}
