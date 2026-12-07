package com.jioenhance.mobile.network

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

data class CwmpHttpResponse(
    val status: Int,
    val body: ByteArray = ByteArray(0),
    val contentType: String? = null,
    val sessionCookie: String? = null
) {
    val reason: String
        get() = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            500 -> "Internal Server Error"
            else -> "OK"
        }
}

/**
 * TR-069 session state machine ported from adb_unlock/cwmp_acs.py.
 *
 * One session per Set-Cookie value. The RPC queue is:
 *   DISCOVER -> SET_USB -> SET_DATE -> SET_FOTA
 * Each SetParameterValues is a separate RPC so a 9007 fault on the date never
 * blocks USBDebugging (the behaviour of the upstream script).
 *
 * When the first discovery returns no parameters the engine retries the other
 * USB branch (Device.JSTB.* / Device.JioSTB.*) once, matching
 * jiostb/mock_acs_universal.py.
 */
interface CwmpListener {
    fun onInform() = Unit
    fun onUsbDebuggingSet() = Unit
    fun onSessionComplete() = Unit
}

class CwmpEngine(
    preferredRoot: String = ROOT_JIOSTB,
    private val log: (String) -> Unit = {},
    private val listener: CwmpListener = object : CwmpListener {}
) {
    private enum class Rpc { DISCOVER, SET_USB, SET_DATE, SET_FOTA }

    private class Session(
        var namespace: String,
        var root: String,
        val queue: ArrayDeque<Rpc>
    ) {
        var sequence: Int = 1
        var alternateTried: Boolean = false
        var rootResolved: Boolean = false
        var usbType: String = "xsd:boolean"
        var dateType: String = "xsd:dateTime"
        var dateValue: String = DEFAULT_DATE
        var fotaType: String = "xsd:boolean"
        var lastAction: String = "inform"
    }

    private val random = SecureRandom()
    private val sessions = ConcurrentHashMap<String, Session>()

    private val initialRoot: String =
        if (preferredRoot == ROOT_JSTB) ROOT_JSTB else ROOT_JIOSTB

    val activeSessions: Int get() = sessions.size

    fun reset() {
        sessions.clear()
    }

    fun handle(
        method: String,
        path: String,
        headers: Map<String, String>,
        body: ByteArray
    ): CwmpHttpResponse {
        if (method.equals("GET", ignoreCase = true)) {
            return CwmpHttpResponse(204)
        }

        val cookie = cookieOf(headers["cookie"] ?: headers["Cookie"])
        val text = body.toString(Charsets.UTF_8)

        if (path.contains("network/check", ignoreCase = true)) {
            val payload = CwmpXml.networkCheckBody().toByteArray(Charsets.UTF_8)
            log("[CWMP] network/check -> 200 FTTH spoof")
            return CwmpHttpResponse(200, payload, "application/json")
        }

        if (isInform(text)) {
            val namespace = CwmpXml.extractNamespace(text)
            val messageId = CwmpXml.extractMessageId(text)
            val sessionId = cookie ?: newCookie()
            val session = Session(
                namespace = namespace,
                root = initialRoot,
                queue = ArrayDeque(
                    listOf(Rpc.DISCOVER, Rpc.SET_USB, Rpc.SET_DATE, Rpc.SET_FOTA)
                )
            )
            sessions[sessionId] = session
            listener.onInform()
            log(
                "[CWMP] Inform from STB (ns=$namespace, id=$messageId, " +
                    "session=$sessionId, root=Device.${session.root}.)"
            )
            return CwmpHttpResponse(
                status = 200,
                body = CwmpXml.informResponse(namespace, messageId),
                contentType = XML_CONTENT_TYPE,
                sessionCookie = sessionId
            )
        }

        if (isTransferComplete(text)) {
            val namespace = CwmpXml.extractNamespace(text)
            val messageId = CwmpXml.extractMessageId(text)
            log("[CWMP] TransferComplete acknowledged")
            return CwmpHttpResponse(
                status = 200,
                body = CwmpXml.transferCompleteResponse(namespace, messageId),
                contentType = XML_CONTENT_TYPE
            )
        }

        if (body.isEmpty()) {
            return advance(cookie)
        }

        if (text.contains("GetParameterValuesResponse")) {
            val session = sessionFor(cookie)
            if (session != null) {
                applyParameterTypes(session, CwmpXml.parseParameters(text))
                log(
                    "[CWMP] Device.${session.root}. discovered " +
                        "(USBDebugging=${session.usbType}, date=${session.dateType}, " +
                        "FOTA=${session.fotaType})"
                )
                if (!session.rootResolved && !session.alternateTried) {
                    session.alternateTried = true
                    session.root = otherBranch(session.root)
                    session.queue.addFirst(Rpc.DISCOVER)
                    log("[CWMP] No USB parameters, retrying Device.${session.root}.")
                }
            }
            return advance(cookie)
        }

        if (text.contains("SetParameterValuesResponse")) {
            val session = sessionFor(cookie)
            if (session != null) {
                log("[CWMP] SUCCESS: ${session.lastAction}")
                if (session.lastAction == Rpc.SET_USB.name) listener.onUsbDebuggingSet()
            } else {
                log("[CWMP] SUCCESS: SetParameterValuesResponse")
            }
            return advance(cookie)
        }

        if (text.contains("Fault")) {
            val session = sessionFor(cookie)
            val faultCode = Regex("<FaultCode>(\\d+)</FaultCode>").find(text)?.groupValues?.get(1)
            val faultString = Regex("<FaultString>([^<]*)</FaultString>").find(text)?.groupValues?.get(1)
            val action = session?.lastAction ?: "unknown"
            log("[CWMP] FAULT on $action (code=${faultCode ?: "?"}, ${faultString ?: "no text"})")
            if (session != null && session.lastAction == Rpc.DISCOVER.name) {
                if (!session.alternateTried) {
                    session.alternateTried = true
                    session.root = otherBranch(session.root)
                    session.queue.addFirst(Rpc.DISCOVER)
                    log("[CWMP] Discovery fault, trying Device.${session.root}.")
                }
            }
            return advance(cookie)
        }

        log("[CWMP] Unhandled ${body.size}-byte POST, answering 204")
        return advance(cookie)
    }

    private fun advance(cookie: String?): CwmpHttpResponse {
        val session = sessionFor(cookie)
        if (session == null) {
            log("[CWMP] No session for cookie=${cookie ?: "-"}, 204")
            return CwmpHttpResponse(204)
        }

        val rpc = session.queue.removeFirstOrNull()
        if (rpc == null) {
            if (cookie != null) sessions.remove(cookie)
            listener.onSessionComplete()
            log("[CWMP] Queue complete, 204")
            return CwmpHttpResponse(204)
        }

        session.lastAction = rpc.name
        val messageId = "rpc_${session.sequence}"
        session.sequence += 1
        val namespace = session.namespace

        val body = when (rpc) {
            Rpc.DISCOVER -> {
                log("[CWMP] -> GetParameterValues(Device.${session.root}.)")
                CwmpXml.buildGetParameterValues(
                    namespace,
                    messageId,
                    listOf("Device.${session.root}.")
                )
            }

            Rpc.SET_USB -> {
                val value = booleanValue(session.usbType)
                log("[CWMP] -> SetParameterValues(USBDebugging=$value, type=${session.usbType})")
                CwmpXml.buildSetParameterValues(
                    namespace,
                    messageId,
                    listOf(
                        CwmpParameter(
                            name = "Device.${session.root}.USB.USBDebugging",
                            type = session.usbType,
                            value = value
                        )
                    )
                )
            }

            Rpc.SET_DATE -> {
                log(
                    "[CWMP] -> SetParameterValues(DebugValidityDate=" +
                        "${session.dateValue}, type=${session.dateType})"
                )
                CwmpXml.buildSetParameterValues(
                    namespace,
                    messageId,
                    listOf(
                        CwmpParameter(
                            name = "Device.${session.root}.USB.DebugValidityDate",
                            type = session.dateType,
                            value = session.dateValue
                        )
                    )
                )
            }

            Rpc.SET_FOTA -> {
                val value = booleanValue(session.fotaType)
                log("[CWMP] -> SetParameterValues(FOTA.Disable=$value, type=${session.fotaType})")
                CwmpXml.buildSetParameterValues(
                    namespace,
                    messageId,
                    listOf(
                        CwmpParameter(
                            name = "Device.${session.root}.FOTA.Disable",
                            type = session.fotaType,
                            value = value
                        )
                    )
                )
            }
        }

        return CwmpHttpResponse(
            status = 200,
            body = body,
            contentType = XML_CONTENT_TYPE
        )
    }

    private fun applyParameterTypes(session: Session, params: Map<String, CwmpParameter>) {
        if (params.isEmpty()) return

        val usb = params.entries.firstOrNull {
            it.key.endsWith(".USB.USBDebugging", ignoreCase = true)
        }?.value
        val date = params.entries.firstOrNull {
            it.key.endsWith(".USB.DebugValidityDate", ignoreCase = true)
        }?.value
        val fota = params.entries.firstOrNull {
            it.key.endsWith(".FOTA.Disable", ignoreCase = true)
        }?.value

        val branch = params.keys.firstNotNullOfOrNull(::branchOf)
        if (branch != null) {
            session.root = branch
            session.rootResolved = true
        }

        if (usb != null) {
            session.usbType = usb.type
            session.rootResolved = true
        }
        if (date != null) {
            session.dateType = date.type
            session.dateValue = dateValueFor(date)
        }
        if (fota != null) {
            session.fotaType = fota.type
        }
    }

    private fun dateValueFor(param: CwmpParameter): String {
        val value = param.value
        return when {
            value.contains("+") -> "2037-01-01T00:00:00+05:30"
            value.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) -> "2037-01-01"
            value.contains("_") -> "2037-01-01_00:00:00"
            value.endsWith("Z") && !value.contains(".") -> "2037-01-01T00:00:00Z"
            value.contains("T") || param.type == "xsd:dateTime" -> "2037-12-31T23:59:59.000Z"
            param.type.endsWith("string") -> "2037-01-01_00:00:00"
            else -> DEFAULT_DATE
        }
    }

    private fun booleanValue(type: String): String =
        if (type.contains("int", ignoreCase = true)) "1" else "true"

    private fun branchOf(name: String): String? = when {
        name.contains(".JioSTB.", ignoreCase = true) -> ROOT_JIOSTB
        name.contains(".JSTB.", ignoreCase = true) -> ROOT_JSTB
        else -> null
    }

    private fun otherBranch(root: String): String =
        if (root == ROOT_JIOSTB) ROOT_JSTB else ROOT_JIOSTB

    private fun sessionFor(cookie: String?): Session? =
        if (cookie == null) null else sessions[cookie]

    private fun isInform(text: String): Boolean =
        (text.contains("cwmp:Inform") || text.contains("<Inform")) &&
            !text.contains("InformResponse")

    private fun isTransferComplete(text: String): Boolean =
        text.contains("TransferComplete") && !text.contains("TransferCompleteResponse")

    private fun cookieOf(header: String?): String? {
        if (header.isNullOrBlank()) return null
        return Regex("session=([0-9a-fA-F]+)").find(header)?.groupValues?.get(1)
    }

    private fun newCookie(): String {
        val alphabet = "0123456789abcdef"
        return buildString(16) {
            repeat(16) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
    }

    companion object {
        const val ROOT_JIOSTB = "JioSTB"
        const val ROOT_JSTB = "JSTB"
        const val DEFAULT_DATE = "2037-01-01T00:00:00.000Z"
        private const val XML_CONTENT_TYPE = "text/xml; charset=\"utf-8\""
    }
}
