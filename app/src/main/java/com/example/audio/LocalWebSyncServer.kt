package com.example.audio

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Embedded lightweight HTTP & WebRTC LAN signaling server running inside AudioBridge.
 * Serves the Universal Web Sync webpage (`assets/web/index.html`) so both a Windows Desktop
 * browser and Android Phone browser can sync audio over Wi-Fi or Mobile Hotspot with zero
 * external servers, while enforcing 4-digit Room Code validation.
 *
 * Security PINs are never stored or verified on this signaling relay — PIN verification runs
 * peer-to-peer over the WebRTC / PeerJS DataChannel.
 */
class LocalWebSyncServer(private val context: Context) {
    companion object {
        private const val MAX_BODY_BYTES = 64 * 1024
        private const val MAX_ROOMS = 32
        private const val ROOM_TTL_MS = 10 * 60 * 1000L
        private val ROOM_CODE_REGEX = Regex("^\\d{4}$")
    }

    private data class WebRoomSession(
        val roomCode: String,
        var offerSdp: String? = null,
        var answerSdp: String? = null,
        val senderIce: MutableList<JSONObject> = mutableListOf(),
        val receiverIce: MutableList<JSONObject> = mutableListOf(),
        var updatedAtMs: Long = System.currentTimeMillis(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rooms = ConcurrentHashMap<String, WebRoomSession>()
    private val _state = MutableStateFlow(WebSyncServerState())
    val state: StateFlow<WebSyncServerState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val cachedHtmlBytes: ByteArray by lazy {
        context.assets.open("web/index.html").use { it.readBytes() }
    }

    fun start(preferredPort: Int = 8080) {
        if (_state.value.isRunning) return
        val boundSocket = bindAvailablePort(preferredPort)
        if (boundSocket == null) {
            _state.update {
                it.copy(
                    isRunning = false,
                    errorMessage = "Could not bind Web Sync HTTP port ($preferredPort–${preferredPort + 5}).",
                )
            }
            return
        }
        serverSocket = boundSocket
        _state.update {
            it.copy(
                isRunning = true,
                port = boundSocket.localPort,
                activeRoomsCount = rooms.size,
                errorMessage = null,
            )
        }

        acceptJob =
            scope.launch {
                while (isActive && _state.value.isRunning) {
                    try {
                        val client = boundSocket.accept()
                        launch { handleClient(client) }
                    } catch (_: Exception) {
                        if (!isActive || boundSocket.isClosed) break
                    }
                }
            }
    }

    fun stop() {
        _state.update { it.copy(isRunning = false) }
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        rooms.clear()
    }

    private fun bindAvailablePort(preferredPort: Int): ServerSocket? {
        for (port in preferredPort..(preferredPort + 5)) {
            val socket =
                runCatching {
                    ServerSocket(port, 32, InetAddress.getByName("0.0.0.0")).apply {
                        reuseAddress = true
                    }
                }.getOrNull()
            if (socket != null) return socket
        }
        return null
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 5_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val headerBytes = readUntilHeadersEnd(input) ?: return
            val headerText = String(headerBytes, Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore("?")
            val query = parseQuery(fullTarget.substringAfter("?", ""))

            var contentLength = 0
            for (line in lines.drop(1)) {
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim().lowercase()
                    if (key == "content-length") {
                        contentLength = line.substring(idx + 1).trim().toIntOrNull() ?: 0
                    }
                }
            }

            if (contentLength > MAX_BODY_BYTES) {
                writeJsonResponse(output, 413, JSONObject().put("error", "Payload too large"))
                return
            }

            val bodyBytes =
                if (contentLength > 0) {
                    readExact(input, contentLength) ?: return
                } else {
                    ByteArray(0)
                }
            val bodyString = String(bodyBytes, Charsets.UTF_8)

            pruneExpiredRooms()

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    writeHttpResponse(
                        output = output,
                        statusCode = 200,
                        contentType = "text/html; charset=utf-8",
                        body = cachedHtmlBytes,
                    )
                }

                method == "GET" && path == "/api/info" -> {
                    val info =
                        JSONObject()
                            .put("service", "AudioBridgeWebSync")
                            .put("port", _state.value.port)
                            .put("activeRooms", rooms.size)
                    writeJsonResponse(output, 200, info)
                }

                method == "POST" && path == "/api/room/create" -> {
                    val json = runCatching { JSONObject(bodyString) }.getOrNull()
                    val code = json?.optString("roomCode")?.trim().orEmpty()
                    if (!ROOM_CODE_REGEX.matches(code)) {
                        writeJsonResponse(output, 400, JSONObject().put("error", "Invalid 4-digit roomCode"))
                        return
                    }
                    if (rooms.size >= MAX_ROOMS && !rooms.containsKey(code)) {
                        val oldestKey = rooms.entries.minByOrNull { it.value.updatedAtMs }?.key
                        if (oldestKey != null) rooms.remove(oldestKey)
                    }
                    rooms[code] = WebRoomSession(roomCode = code)
                    _state.update { it.copy(activeRoomsCount = rooms.size) }
                    writeJsonResponse(output, 200, JSONObject().put("ok", true).put("roomCode", code))
                }

                method == "POST" && path == "/api/room/offer" -> {
                    val json = runCatching { JSONObject(bodyString) }.getOrNull()
                    val code = json?.optString("roomCode")?.trim().orEmpty()
                    val sdp = json?.optString("sdp").orEmpty()
                    if (!ROOM_CODE_REGEX.matches(code) || sdp.isBlank()) {
                        writeJsonResponse(output, 400, JSONObject().put("error", "Invalid offer payload"))
                        return
                    }
                    val room = rooms.getOrPut(code) { WebRoomSession(roomCode = code) }
                    synchronized(room) {
                        room.offerSdp = sdp
                        room.answerSdp = null
                        room.senderIce.clear()
                        room.receiverIce.clear()
                        room.updatedAtMs = System.currentTimeMillis()
                    }
                    _state.update { it.copy(activeRoomsCount = rooms.size) }
                    writeJsonResponse(output, 200, JSONObject().put("ok", true))
                }

                method == "GET" && path == "/api/room/offer" -> {
                    val code = query["roomCode"]?.trim().orEmpty()
                    if (!ROOM_CODE_REGEX.matches(code)) {
                        writeJsonResponse(output, 400, JSONObject().put("error", "Invalid roomCode"))
                        return
                    }
                    val room = rooms[code]
                    val sdp = room?.let { synchronized(it) { it.offerSdp } }
                    val res = JSONObject().put("roomCode", code).put("sdp", sdp ?: JSONObject.NULL)
                    writeJsonResponse(output, 200, res)
                }

                method == "POST" && path == "/api/room/answer" -> {
                    val json = runCatching { JSONObject(bodyString) }.getOrNull()
                    val code = json?.optString("roomCode")?.trim().orEmpty()
                    val sdp = json?.optString("sdp").orEmpty()
                    val room = rooms[code]
                    if (room == null || sdp.isBlank()) {
                        writeJsonResponse(output, 404, JSONObject().put("error", "Room not found"))
                        return
                    }
                    synchronized(room) {
                        room.answerSdp = sdp
                        room.updatedAtMs = System.currentTimeMillis()
                    }
                    writeJsonResponse(output, 200, JSONObject().put("ok", true))
                }

                method == "GET" && path == "/api/room/answer" -> {
                    val code = query["roomCode"]?.trim().orEmpty()
                    val room = rooms[code]
                    val sdp = room?.let { synchronized(it) { it.answerSdp } }
                    val res = JSONObject().put("roomCode", code).put("sdp", sdp ?: JSONObject.NULL)
                    writeJsonResponse(output, 200, res)
                }

                method == "POST" && path == "/api/room/ice" -> {
                    val json = runCatching { JSONObject(bodyString) }.getOrNull()
                    val code = json?.optString("roomCode")?.trim().orEmpty()
                    val role = json?.optString("role")?.trim().orEmpty()
                    val cand = json?.optJSONObject("candidate")
                    val room = rooms[code]
                    if (room == null || cand == null || (role != "sender" && role != "receiver")) {
                        writeJsonResponse(output, 400, JSONObject().put("error", "Invalid ICE payload"))
                        return
                    }
                    synchronized(room) {
                        if (role == "sender") room.senderIce.add(cand) else room.receiverIce.add(cand)
                        room.updatedAtMs = System.currentTimeMillis()
                    }
                    writeJsonResponse(output, 200, JSONObject().put("ok", true))
                }

                method == "GET" && path == "/api/room/ice" -> {
                    val code = query["roomCode"]?.trim().orEmpty()
                    val role = query["role"]?.trim().orEmpty()
                    val room = rooms[code]
                    val arr = JSONArray()
                    if (room != null) {
                        synchronized(room) {
                            val list = if (role == "sender") room.senderIce else room.receiverIce
                            list.forEach { arr.put(it) }
                        }
                    }
                    writeJsonResponse(output, 200, JSONObject().put("candidates", arr))
                }

                else -> {
                    writeJsonResponse(output, 404, JSONObject().put("error", "Not found"))
                }
            }
        }
    }

    private fun pruneExpiredRooms() {
        val now = System.currentTimeMillis()
        var removed = false
        val iter = rooms.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now - entry.value.updatedAtMs > ROOM_TTL_MS) {
                iter.remove()
                removed = true
            }
        }
        if (removed) {
            _state.update { it.copy(activeRoomsCount = rooms.size) }
        }
    }

    private fun readUntilHeadersEnd(input: BufferedInputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var state = 0
        while (baos.size() < 16_384) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            state =
                when {
                    state == 0 && b == '\r'.code -> 1
                    state == 1 && b == '\n'.code -> 2
                    state == 2 && b == '\r'.code -> 3
                    state == 3 && b == '\n'.code -> return baos.toByteArray()
                    b == '\r'.code -> 1
                    else -> 0
                }
        }
        return null
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray? {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read == -1) return null
            offset += read
        }
        return buffer
    }

    private fun parseQuery(queryString: String): Map<String, String> {
        if (queryString.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in queryString.split("&")) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault("")
                val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
                map[key] = value
            }
        }
        return map
    }

    private fun writeJsonResponse(output: OutputStream, statusCode: Int, json: JSONObject) {
        writeHttpResponse(
            output = output,
            statusCode = statusCode,
            contentType = "application/json; charset=utf-8",
            body = json.toString().toByteArray(Charsets.UTF_8),
        )
    }

    private fun writeHttpResponse(
        output: OutputStream,
        statusCode: Int,
        contentType: String,
        body: ByteArray,
    ) {
        val statusText =
            when (statusCode) {
                200 -> "OK"
                400 -> "Bad Request"
                404 -> "Not Found"
                413 -> "Payload Too Large"
                else -> "Error"
            }
        val headers =
            buildString {
                append("HTTP/1.1 $statusCode $statusText\r\n")
                append("Content-Type: $contentType\r\n")
                append("Content-Length: ${body.size}\r\n")
                append("Cache-Control: no-store\r\n")
                append("X-Content-Type-Options: nosniff\r\n")
                append("Connection: close\r\n\r\n")
            }
        output.write(headers.toByteArray(Charsets.UTF_8))
        output.write(body)
        output.flush()
    }
}
