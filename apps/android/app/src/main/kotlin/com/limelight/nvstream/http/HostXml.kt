package com.limelight.nvstream.http

import com.limelight.LimeLog
import java.io.IOException
import java.io.Reader
import java.io.StringReader
import java.util.LinkedList
import java.util.Stack
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

internal object HostXml {
    private const val STATUS_OK = 200
    private const val STATUS_AUDIO_CAPTURE_ERROR = 418

    @JvmStatic
    @Throws(XmlPullParserException::class, IOException::class)
    private fun getXmlString(r: Reader, tagname: String, throwIfMissing: Boolean): String? {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val xpp = factory.newPullParser()

        xpp.setInput(r)
        var eventType = xpp.eventType
        val currentTag = Stack<String>()

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (xpp.name == "root") {
                        verifyResponseStatus(xpp)
                    }
                    currentTag.push(xpp.name)
                }
                XmlPullParser.END_TAG -> {
                    currentTag.pop()
                }
                XmlPullParser.TEXT -> {
                    if (currentTag.peek() == tagname) {
                        return xpp.text
                    }
                }
            }
            eventType = xpp.nextFromHost()
        }

        if (throwIfMissing) {
            // We throw an XmlPullParserException here for ease of handling in all the various
            // callers.
            // We could also throw an IOException, but some callers expect those in cases where
            // the
            // host may not be reachable. We want to distinguish unreachable hosts vs. hosts
            // that
            // are returning garbage XML to us, so we use XmlPullParserException instead.
            throw XmlPullParserException("Missing mandatory field in host response: $tagname")
        }

        return null
    }

    @JvmStatic
    @Throws(XmlPullParserException::class, IOException::class)
    internal fun getXmlString(str: String, tagname: String, throwIfMissing: Boolean): String? =
        getXmlString(StringReader(str), tagname, throwIfMissing)

    // Kept (BORE-187): the parser throws a bare RuntimeException for an undefined prefix.
    @Suppress("TooGenericExceptionCaught")
    @Throws(XmlPullParserException::class, IOException::class)
    private fun XmlPullParser.nextFromHost(): Int =
        try {
            next()
        } catch (e: RuntimeException) {
            throw MalformedAnswerException("Malformed XML in host response", e)
        }

    fun malformedValue(field: String) =
        MalformedAnswerException("Malformed value in host response: $field")

    fun hostLong(field: String, text: String): Long =
        text.toLongOrNull() ?: throw malformedValue(field)

    fun hostInt(
        field: String,
        text: String,
        range: IntRange = Int.MIN_VALUE..Int.MAX_VALUE,
    ): Int = text.toIntOrNull()?.takeIf { it in range } ?: throw malformedValue(field)

    /** A field that the host must send: [getXmlString] with `throwIfMissing` set. */
    @Throws(XmlPullParserException::class, IOException::class)
    fun requireXmlString(str: String, tagname: String): String =
        checkNotNull(getXmlString(str, tagname, true))

    @Throws(IOException::class)
    private fun verifyResponseStatus(xpp: XmlPullParser) {
        // We use Long.parseLong() because in rare cases GFE can send back a status code of
        // 0xFFFFFFFF, which will cause Integer.parseInt() to throw a NumberFormatException due
        // to exceeding Integer.MAX_VALUE. We'll get the desired error code of -1 by just
        // casting
        // the resulting long into an int. A missing attribute fails the request too.
        var statusCode =
            xpp.getAttributeValue(XmlPullParser.NO_NAMESPACE, "status_code")
                ?.toLongOrNull()
                ?.toInt() ?: throw malformedValue("status_code")
        if (statusCode != STATUS_OK) {
            var statusMsg: String? =
                xpp.getAttributeValue(XmlPullParser.NO_NAMESPACE, "status_message")
            if (statusCode == -1 && "Invalid" == statusMsg) {
                // Special case handling an audio capture error which GFE doesn't
                // provide any useful status message for.
                statusCode = STATUS_AUDIO_CAPTURE_ERROR
                statusMsg = "Missing audio capture device. Reinstall GeForce Experience."
            }
            throw HostHttpResponseException(statusCode, statusMsg)
        }
    }

    private fun readAppText(app: NvApp, tag: String, text: String?) {
        if (tag == "AppTitle") {
            app.appName = text
        } else if (tag == "ID") {
            app.setAppId(text)
        } else if (tag == "IsHdrSupported") {
            app.isHdrSupported = text == "1"
        }
    }

    @JvmStatic
    @Throws(XmlPullParserException::class, IOException::class)
    fun getAppListByReader(r: Reader): LinkedList<NvApp> {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val xpp = factory.newPullParser()

        xpp.setInput(r)
        var eventType = xpp.eventType
        val appList = LinkedList<NvApp>()
        val currentTag = Stack<String>()
        var rootTerminated = false

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (xpp.name == "root") {
                        verifyResponseStatus(xpp)
                    }
                    currentTag.push(xpp.name)
                    if (xpp.name == "App") {
                        appList.addLast(NvApp())
                    }
                }
                XmlPullParser.END_TAG -> {
                    currentTag.pop()
                    if (xpp.name == "root") {
                        rootTerminated = true
                    }
                }
                // Text before the first app belongs to no app and is ignored.
                XmlPullParser.TEXT ->
                    appList.lastOrNull()?.let { readAppText(it, currentTag.peek(), xpp.text) }
            }
            eventType = xpp.nextFromHost()
        }

        // Throw a malformed XML exception if we've not seen the root tag ended
        if (!rootTerminated) {
            throw XmlPullParserException("Malformed XML: Root tag was not terminated")
        }

        // Ensure that all apps in the list are initialized
        val i = appList.listIterator()
        while (i.hasNext()) {
            val app = i.next()

            // Remove uninitialized apps
            if (!app.isInitialized) {
                LimeLog.warning("GFE returned incomplete app: " + app.appId + " " + app.appName)
                i.remove()
            }
        }

        return appList
    }
}
