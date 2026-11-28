package com.immich.tv.data.remote

import com.immich.tv.domain.model.AccountProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
data class PairingPayload(
    val token: String = "",
    val mode: String = "api_key",
    val serverUrl: String = "",
    val label: String = "",
    val email: String = "",
    val password: String = "",
    val apiKey: String = "",
    val pin: String = "",
    val isHidden: Boolean = false
)

@Serializable
private data class PairingResponse(
    val ok: Boolean,
    val message: String
)

data class PairingSessionInfo(
    val pairingUrl: String,
    val localIp: String,
    val port: Int,
    val expiresAtMs: Long
)

class QrPairingServer(
    private val knownServers: List<String>,
    private val onSubmit: suspend (PairingPayload) -> Result<AccountProfile>
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var token: String = ""
    private var expiresAtMs: Long = 0L

    fun start(scope: CoroutineScope, ttlMs: Long = 5 * 60 * 1000L): Result<PairingSessionInfo> = runCatching {
        stop()
        val ip = findLocalIpv4Address()
            ?: error("No se detectó una IP local (Wi-Fi / Ethernet) en esta TV.")

        val socket = ServerSocket(0)
        serverSocket = socket
        token = generateToken()
        expiresAtMs = System.currentTimeMillis() + ttlMs
        running.set(true)

        val port = socket.localPort
        val url = "http://$ip:$port/pair?token=$token"

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                launch(Dispatchers.IO) {
                    handleClient(client)
                }
            }
        }

        PairingSessionInfo(
            pairingUrl = url,
            localIp = ip,
            port = port,
            expiresAtMs = expiresAtMs
        )
    }

    fun stop() {
        running.set(false)
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val requestLine = readLineCrlf(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0].uppercase()
            val fullPath = parts[1]
            val path = fullPath.substringBefore("?")
            val query = fullPath.substringAfter("?", "")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineCrlf(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase()
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            if (System.currentTimeMillis() > expiresAtMs) {
                sendText(
                    output,
                    status = "410 Gone",
                    contentType = "text/plain; charset=utf-8",
                    body = "Este código QR expiró. Genera uno nuevo en tu TV."
                )
                return
            }

            when {
                method == "GET" && path == "/pair" -> {
                    val queryToken = parseQueryParam(query, "token")
                    if (!isValidToken(queryToken)) {
                        sendText(
                            output,
                            status = "403 Forbidden",
                            contentType = "text/plain; charset=utf-8",
                            body = "Token inválido. Escanea nuevamente el QR en tu TV."
                        )
                        return
                    }
                    sendText(
                        output,
                        status = "200 OK",
                        contentType = "text/html; charset=utf-8",
                        body = buildPairingHtml(token, knownServers)
                    )
                }

                method == "POST" && path == "/pair" -> {
                    val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 32_768) ?: 0
                    val bodyBytes = readExactBytes(input, contentLength)
                    val bodyText = bodyBytes.toString(Charsets.UTF_8)

                    val payload = runCatching {
                        json.decodeFromString<PairingPayload>(bodyText)
                    }.getOrNull()

                    if (payload == null || !isValidToken(payload.token)) {
                        sendJson(
                            output,
                            status = "403 Forbidden",
                            response = PairingResponse(false, "Token inválido o solicitud mal formada.")
                        )
                        return
                    }

                    val result = onSubmit(payload)
                    result.onSuccess { account ->
                        sendJson(
                            output,
                            status = "200 OK",
                            response = PairingResponse(true, "Cuenta '${account.displayName}' conectada en tu TV.")
                        )
                        stop()
                    }.onFailure { err ->
                        sendJson(
                            output,
                            status = "400 Bad Request",
                            response = PairingResponse(
                                false,
                                err.localizedMessage ?: "No se pudo conectar. Verifica la URL y credenciales."
                            )
                        )
                    }
                }

                else -> {
                    sendText(
                        output,
                        status = "404 Not Found",
                        contentType = "text/plain; charset=utf-8",
                        body = "Not Found"
                    )
                }
            }
        }
    }

    private fun isValidToken(candidate: String?): Boolean {
        if (candidate.isNullOrBlank() || token.isBlank()) return false
        return MessageDigest.isEqual(
            candidate.toByteArray(Charsets.UTF_8),
            token.toByteArray(Charsets.UTF_8)
        )
    }

    private fun readLineCrlf(input: BufferedInputStream): String? {
        val buffer = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buffer.size() == 0) null else buffer.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = buffer.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            buffer.write(b)
            prev = b
        }
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray {
        val result = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(result, offset, length - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == length) result else result.copyOf(offset)
    }

    private fun parseQueryParam(query: String, key: String): String? {
        if (query.isBlank()) return null
        return query.split("&").firstNotNullOfOrNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@firstNotNullOfOrNull null
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            if (k == key) URLDecoder.decode(pair.substring(idx + 1), "UTF-8") else null
        }
    }

    private fun sendJson(output: OutputStream, status: String, response: PairingResponse) {
        sendText(output, status, "application/json; charset=utf-8", json.encodeToString(response))
    }

    private fun sendText(output: OutputStream, status: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun generateToken(): String {
        val bytes = ByteArray(12)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun findLocalIpv4Address(): String? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return null
        var fallback: String? = null
        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement()
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val addresses = iface.inetAddresses
            while (addresses.hasMoreElements()) {
                val addr = addresses.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                    val host = addr.hostAddress ?: continue
                    if (addr.isSiteLocalAddress) {
                        return host
                    }
                    if (fallback == null) {
                        fallback = host
                    }
                }
            }
        }
        return fallback
    }

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    private fun buildPairingHtml(sessionToken: String, servers: List<String>): String {
        val chipsHtml = if (servers.isEmpty()) {
            ""
        } else {
            val buttons = servers.joinToString("") { url ->
                val safe = escapeHtml(url)
                "<button type=\"button\" class=\"chip\" onclick=\"setServer('$safe')\">$safe</button>"
            }
            "<div class=\"chips-wrap\"><div class=\"hint\">Servidores guardados:</div><div class=\"chips\">$buttons</div></div>"
        }

        val defaultUrl = escapeHtml(servers.firstOrNull() ?: "http://")

        return """
<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Conectar Immich TV</title>
<style>
  * { box-sizing: border-box; }
  body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #0f1115; color: #f3f4f6; padding: 20px; }
  .card { max-width: 460px; margin: 0 auto; background: #1a1d24; border-radius: 16px; padding: 22px; box-shadow: 0 12px 32px rgba(0,0,0,.45); }
  h1 { margin: 0 0 6px; font-size: 22px; }
  p.sub { margin: 0 0 18px; color: #9ca3af; font-size: 14px; }
  .tabs { display: flex; gap: 8px; margin-bottom: 16px; }
  .tab { flex: 1; padding: 10px; border-radius: 10px; border: 1px solid #374151; background: #111318; color: #d1d5db; font-weight: 600; cursor: pointer; }
  .tab.active { background: #5b6cff; border-color: #5b6cff; color: #fff; }
  label { display: block; font-size: 13px; font-weight: 600; margin: 12px 0 6px; color: #e5e7eb; }
  input { width: 100%; padding: 12px; border-radius: 10px; border: 1px solid #374151; background: #0f1115; color: #f9fafb; font-size: 15px; }
  input:focus { outline: none; border-color: #5b6cff; }
  .chips-wrap { margin-top: 8px; }
  .hint { font-size: 12px; color: #9ca3af; margin-bottom: 6px; }
  .chips { display: flex; flex-wrap: wrap; gap: 6px; }
  .chip { padding: 6px 10px; border-radius: 999px; border: 1px solid #374151; background: #252a34; color: #e5e7eb; font-size: 12px; cursor: pointer; }
  .btn { width: 100%; margin-top: 20px; padding: 14px; border: none; border-radius: 12px; background: #5b6cff; color: #fff; font-size: 16px; font-weight: 700; cursor: pointer; }
  .btn:disabled { opacity: .6; }
  .msg { margin-top: 14px; padding: 12px; border-radius: 10px; font-size: 14px; display: none; }
  .msg.ok { display: block; background: rgba(16,185,129,.18); color: #6ee7b7; border: 1px solid #10b981; }
  .msg.err { display: block; background: rgba(239,68,68,.18); color: #fca5a5; border: 1px solid #ef4444; }
  .hidden { display: none; }
</style>
</head>
<body>
<div class="card">
  <h1>Immich Google TV</h1>
  <p class="sub">Envía tus credenciales directo a la TV por tu red local.</p>
  <div class="tabs">
    <button type="button" id="tab-api" class="tab active" onclick="setMode('api_key')">API Key (Recomendado)</button>
    <button type="button" id="tab-pass" class="tab" onclick="setMode('password')">Email y Contraseña</button>
  </div>
  <form id="pair-form">
    <label for="serverUrl">URL del servidor</label>
    <input id="serverUrl" type="url" autocomplete="url" required value="$defaultUrl" placeholder="http://192.168.0.150:2283">
    $chipsHtml

    <label for="label">Nombre del perfil (opcional)</label>
    <input id="label" type="text" placeholder="Casa / Personal">

    <div id="api-fields">
      <label for="apiKey">Immich API Key (solo lectura recomendado)</label>
      <input id="apiKey" type="password" autocomplete="off" placeholder="Pega tu API Key de Immich">
    </div>

    <div id="pass-fields" class="hidden">
      <label for="email">Correo electrónico</label>
      <input id="email" type="email" autocomplete="email" placeholder="tu@correo.com">
      <label for="password">Contraseña</label>
      <input id="password" type="password" autocomplete="current-password" placeholder="••••••••">
    </div>

    <label for="pin">PIN del perfil en la TV (opcional, 4 dígitos)</label>
    <input id="pin" type="password" inputmode="numeric" pattern="[0-9]{4}" maxlength="4" placeholder="Ej. 1234 (déjalo vacío si no quieres PIN)">

    <label style="display:flex;align-items:center;gap:10px;margin-top:14px;cursor:pointer;font-weight:500;">
      <input id="isHidden" type="checkbox" style="width:18px;height:18px;">
      <span>Cuenta oculta (no mostrar al iniciar; solo en icono de info)</span>
    </label>

    <button id="submitBtn" class="btn" type="submit">Conectar TV</button>
    <div id="status" class="msg"></div>
  </form>
</div>
<script>
  var currentMode = 'api_key';
  var sessionToken = '$sessionToken';
  function setMode(mode) {
    currentMode = mode;
    document.getElementById('tab-api').className = 'tab' + (mode === 'api_key' ? ' active' : '');
    document.getElementById('tab-pass').className = 'tab' + (mode === 'password' ? ' active' : '');
    document.getElementById('api-fields').className = mode === 'api_key' ? '' : 'hidden';
    document.getElementById('pass-fields').className = mode === 'password' ? '' : 'hidden';
  }
  function setServer(url) {
    document.getElementById('serverUrl').value = url;
  }
  document.getElementById('pair-form').addEventListener('submit', function(e) {
    e.preventDefault();
    var btn = document.getElementById('submitBtn');
    var status = document.getElementById('status');
    var pinVal = document.getElementById('pin').value.trim();
    if (pinVal.length > 0 && !/^[0-9]{4}$/.test(pinVal)) {
      status.className = 'msg err';
      status.textContent = 'El PIN debe ser de exactamente 4 dígitos numéricos.';
      return;
    }
    btn.disabled = true;
    btn.textContent = 'Conectando...';
    status.className = 'msg';
    fetch('/pair', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        token: sessionToken,
        mode: currentMode,
        serverUrl: document.getElementById('serverUrl').value.trim(),
        label: document.getElementById('label').value.trim(),
        apiKey: document.getElementById('apiKey').value.trim(),
        email: document.getElementById('email').value.trim(),
        password: document.getElementById('password').value,
        pin: pinVal,
        isHidden: document.getElementById('isHidden').checked
      })
    }).then(function(res) {
      return res.json().then(function(data) { return { ok: res.ok && data.ok, message: data.message }; });
    }).then(function(r) {
      if (r.ok) {
        status.className = 'msg ok';
        status.textContent = r.message + ' Ya puedes cerrar esta pestaña.';
        btn.textContent = 'Conectado';
      } else {
        status.className = 'msg err';
        status.textContent = r.message || 'Error al conectar.';
        btn.disabled = false;
        btn.textContent = 'Conectar TV';
      }
    }).catch(function() {
      status.className = 'msg err';
      status.textContent = 'No se pudo comunicar con la TV. Verifica que sigas en la pantalla de QR.';
      btn.disabled = false;
      btn.textContent = 'Conectar TV';
    });
  });
</script>
</body>
</html>
        """.trimIndent()
    }
}
