package com.graphium.documentui.core.data.tools

import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

data class LocalShareState(
    val isRunning: Boolean = false,
    val url: String = "",
    val sharedFiles: List<File> = emptyList(),
    val servedRequests: Int = 0,
    val errorMessage: String? = null
)

/**
 * Offline-first local Wi-Fi HTTP file sharing server.
 * Zero internet access or external dependencies: serves selected files directly over LAN.
 */
class LocalShareServer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _state = MutableStateFlow(LocalShareState())
    val state: StateFlow<LocalShareState> = _state.asStateFlow()

    fun addFiles(paths: List<String>) {
        val current = _state.value.sharedFiles.associateBy { it.absolutePath }.toMutableMap()
        paths.map { File(it) }.filter { it.exists() && it.isFile }.forEach {
            current[it.absolutePath] = it
        }
        _state.value = _state.value.copy(sharedFiles = current.values.toList())
    }

    fun removeFile(path: String) {
        _state.value = _state.value.copy(
            sharedFiles = _state.value.sharedFiles.filterNot { it.absolutePath == path }
        )
    }

    fun clearFiles() {
        _state.value = _state.value.copy(sharedFiles = emptyList())
    }

    fun start(port: Int = 8089) {
        if (_state.value.isRunning) return
        acceptJob = scope.launch {
            runCatching {
                val socket = runCatching { ServerSocket(port) }.getOrElse { ServerSocket(0) }
                serverSocket = socket
                val ip = resolveLocalIpAddress() ?: "127.0.0.1"
                val boundPort = socket.localPort
                _state.value = _state.value.copy(
                    isRunning = true,
                    url = "http://$ip:$boundPort",
                    errorMessage = null
                )

                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    isRunning = false,
                    errorMessage = err.message ?: "Unable to start local share server"
                )
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        _state.value = _state.value.copy(isRunning = false, url = "")
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2 || parts[0] != "GET") {
                sendText(client.getOutputStream(), 405, "Method Not Allowed", "text/plain")
                return
            }
            val path = parts[1]
            val files = _state.value.sharedFiles

            if (path == "/" || path.isBlank()) {
                val html = buildIndexHtml(files)
                sendText(client.getOutputStream(), 200, html, "text/html; charset=utf-8")
                incrementServed()
            } else if (path.startsWith("/download/")) {
                val idx = path.removePrefix("/download/").substringBefore('/').toIntOrNull()
                val file = idx?.let { files.getOrNull(it) }
                if (file == null || !file.exists()) {
                    sendText(client.getOutputStream(), 404, "File not found", "text/plain")
                } else {
                    sendFile(client.getOutputStream(), file)
                    incrementServed()
                }
            } else {
                val decoded = runCatching { URLDecoder.decode(path.trimStart('/'), "UTF-8") }.getOrDefault("")
                val match = files.firstOrNull { it.name == decoded }
                if (match != null && match.exists()) {
                    sendFile(client.getOutputStream(), match)
                    incrementServed()
                } else {
                    sendText(client.getOutputStream(), 404, "Not found", "text/plain")
                }
            }
        }
    }

    private fun incrementServed() {
        _state.value = _state.value.copy(servedRequests = _state.value.servedRequests + 1)
    }

    private fun sendText(out: OutputStream, status: Int, body: String, contentType: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $status OK\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun sendFile(out: OutputStream, file: File) {
        val ext = FileTypeRegistry.extensionFromName(file.name)
        val mime = FileTypeRegistry.mimeTypeForExtension(ext)
        val safeName = file.name.replace("\"", "_")
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Content-Length: ${file.length()}\r\n")
            append("Content-Disposition: attachment; filename=\"$safeName\"\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        FileInputStream(file).use { fis ->
            fis.copyTo(out, bufferSize = 32 * 1024)
        }
        out.flush()
    }

    private fun buildIndexHtml(files: List<File>): String = buildString {
        append("<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>")
        append("<title>GraphiumOS Local Share</title>")
        append("<style>body{font-family:system-ui,sans-serif;background:#111318;color:#e2e2e9;max-width:720px;margin:24px auto;padding:0 16px}")
        append(".card{background:#1d2027;border-radius:16px;padding:16px;margin:12px 0;display:flex;justify-content:space-between;align-items:center}")
        append("a.btn{background:#b1c5ff;color:#002d70;padding:8px 16px;border-radius:99px;text-decoration:none;font-weight:600}</style></head><body>")
        append("<h2>GraphiumOS Local File Share</h2>")
        if (files.isEmpty()) {
            append("<p>No files currently shared. Add files from GraphiumOS DocumentUI on your phone.</p>")
        } else {
            files.forEachIndexed { idx, file ->
                append("<div class='card'><div><strong>${escapeHtml(file.name)}</strong><br><small>${FormatUtils.formatFileSize(file.length())}</small></div>")
                append("<a class='btn' href='/download/$idx'>Download</a></div>")
            }
        }
        append("</body></html>")
    }

    private fun escapeHtml(raw: String): String =
        raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun resolveLocalIpAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()
}
