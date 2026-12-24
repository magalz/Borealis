package io.github.magalz.borealis.computerstore

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.computers.ComputerDatabaseManager
import com.limelight.nvstream.http.ComputerDetails
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.lines
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The records that the saved host list writes for a certificate that it cannot save or read: only
 * the class of the exception, because a certificate identifies the host.
 */
@RunWith(RobolectricTestRunner::class)
class ComputerStoreLogTest {
    @get:Rule val records = RecordingLog()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = ComputerDatabaseManager(context)

    @After
    fun closeManager() {
        manager.close()
    }

    private fun host() =
        ComputerDetails().apply {
            uuid = "u-1"
            name = "DEN-PC"
        }

    @Test
    fun `a certificate that cannot be encoded is logged and the host is saved without it`() {
        val saved = manager.updateComputer(host().also { it.serverCert = UnencodableCertificate() })

        assertThat(saved).isTrue()
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "WARN HOST could not encode a host certificate, saving the host without it " +
                    "[(error, CertificateEncodingException)] null"
            )
    }

    @Test
    fun `a certificate that cannot be read is logged and the host is read without it`() {
        val garbage = byteArrayOf(1, 2, 3)
        manager.updateComputer(host())
        SQLiteDatabase.openDatabase(
                context.computerDatabase().path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            .use { it.execSQL("UPDATE Computers SET ServerCert = ?", arrayOf(garbage)) }
        val thrown = runCatching {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(garbage))
        }
            .exceptionOrNull()

        val read = manager.getAllComputers()

        assertThat(read.single().uuid).isEqualTo("u-1")
        assertThat(read.single().serverCert).isNull()
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "WARN HOST could not read a host certificate, reading the host without it " +
                    "[(error, ${checkNotNull(thrown).javaClass.simpleName})] null"
            )
    }
}
