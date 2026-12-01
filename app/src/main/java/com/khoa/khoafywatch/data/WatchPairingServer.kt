package com.khoa.khoafywatch.data

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.random.Random

/**
 * Tiny zero-dependency embedded HTTP server for instant Phone-to-Watch pairing over local Wi-Fi.
 * Works identically on Huawei Watch 3 Pro (HarmonyOS) and Wear OS with ZERO Google Play Services.
 */
class WatchPairingServer(
    private val scope: CoroutineScope,
    private val onCredentialsReceived: suspend (WatchServerConfig) -> Result<Unit>
) {
    val pin: String = Random.nextInt(1000, 9999).toString()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptJob: Job? = null

    var activePort: Int = 8765
        private set

    fun start(): String? {
        stop()
        val ip = findLocalIpv4() ?: return null
        val sock = openAvailableSocket() ?: return null
        serverSocket = sock
        activePort = sock.localPort

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !sock.isClosed) {
                val client = runCatching { sock.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    handleClient(client)
                }
            }
        }
        return "http://$ip:$activePort/?pin=$pin"
    }

    fun shortAddress(): String? {
        val ip = findLocalIpv4() ?: return null
        return "$ip:$activePort"
    }

    fun stop() {
        runCatching { acceptJob?.cancel() }
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun openAvailableSocket(): ServerSocket? {
        for (port in 8765..8775) {
            val s = runCatching { ServerSocket(port) }.getOrNull()
            if (s != null) return s
        }
        return runCatching { ServerSocket(0) }.getOrNull()
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val inp = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()

            val headerBytes = ByteArrayOutputStream()
            var prev3 = 0; var prev2 = 0; var prev1 = 0
            while (headerBytes.size() < 16384) {
                val b = inp.read()
                if (b == -1) break
                headerBytes.write(b)
                if (prev3 == 13 && prev2 == 10 && prev1 == 13 && b == 10) break
                prev3 = prev2; prev2 = prev1; prev1 = b
            }
            val headerText = headerBytes.toString("UTF-8")
            val lines = headerText.split("\r\n")
            val reqLine = lines.firstOrNull().orEmpty()
            val parts = reqLine.split(" ")
            val method = parts.getOrNull(0).orEmpty().uppercase()
            val path = parts.getOrNull(1).orEmpty()

            var contentLength = 0
            for (i in 1 until lines.size) {
                val ln = lines[i]
                val colon = ln.indexOf(':')
                if (colon > 0 && ln.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                    contentLength = ln.substring(colon + 1).trim().toIntOrNull() ?: 0
                }
            }

            if (method == "GET") {
                val html = buildPairingHtml(pin)
                writeResponse(out, 200, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
                return
            }

            if (method == "POST" && path.startsWith("/pair")) {
                val bodyBuf = ByteArray(contentLength.coerceIn(0, 16384))
                var read = 0
                while (read < bodyBuf.size) {
                    val n = inp.read(bodyBuf, read, bodyBuf.size - read)
                    if (n <= 0) break
                    read += n
                }
                val bodyStr = String(bodyBuf, 0, read, Charsets.UTF_8)
                val parsed = parseFormOrJson(bodyStr)
                val reqPin = parsed["pin"].orEmpty().trim()
                val rawUrl = parsed["url"].orEmpty().trim()
                val user = parsed["user"].orEmpty().trim()
                val pass = parsed["pass"].orEmpty()

                if (reqPin != pin) {
                    val json = JSONObject().put("ok", false).put("error", "Sai mã PIN 4 số trên đồng hồ!").toString()
                    writeResponse(out, 403, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                    return
                }

                val normUrl = if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) {
                    rawUrl.trimEnd('/')
                } else {
                    "https://${rawUrl.trimEnd('/')}"
                }

                val cfg = WatchServerConfig(normUrl, user, pass)
                if (!cfg.isValid) {
                    val json = JSONObject().put("ok", false).put("error", "Vui lòng điền đủ Server, Tài khoản và Mật khẩu.").toString()
                    writeResponse(out, 400, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                    return
                }

                val res = onCredentialsReceived(cfg)
                if (res.isSuccess) {
                    val json = JSONObject().put("ok", true).put("message", "Đăng nhập KhoaFy Watch thành công!").toString()
                    writeResponse(out, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                } else {
                    val errMsg = res.exceptionOrNull()?.message ?: "Không kết nối được tới máy chủ Mirasonic/Navidrome."
                    val json = JSONObject().put("ok", false).put("error", errMsg).toString()
                    writeResponse(out, 400, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                }
                return
            }

            writeResponse(out, 404, "text/plain; charset=utf-8", "Not Found".toByteArray(Charsets.UTF_8))
        }
    }

    private fun parseFormOrJson(body: String): Map<String, String> {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            return runCatching {
                val obj = JSONObject(trimmed)
                mapOf(
                    "pin" to obj.optString("pin"),
                    "url" to obj.optString("url"),
                    "user" to obj.optString("user"),
                    "pass" to obj.optString("pass")
                )
            }.getOrDefault(emptyMap())
        }
        val map = mutableMapOf<String, String>()
        trimmed.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[k] = v
            }
        }
        return map
    }

    private fun writeResponse(out: java.io.OutputStream, code: Int, contentType: String, body: ByteArray) {
        val status = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            else -> "Not Found"
        }
        val headers = "HTTP/1.1 $code $status\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun buildPairingHtml(defaultPin: String): String = """<!DOCTYPE html>
<html lang="vi">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width, initial-scale=1"/>
<title>KhoaFy Watch - Đăng nhập nhanh</title>
<style>
  body { background:#0B1014; color:#F2F6F8; font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif; margin:0; padding:20px; display:flex; justify-content:center; }
  .card { width:100%; max-width:420px; background:#141C22; border:1px solid #24333D; border-radius:20px; padding:22px; box-sizing:border-box; }
  h1 { margin:0 0 6px; font-size:21px; color:#26C6DA; }
  p { margin:0 0 18px; font-size:13px; color:#9FB2BF; line-height:1.45; }
  label { display:block; font-size:12px; font-weight:600; color:#B9CBD6; margin:12px 0 6px; }
  input { width:100%; box-sizing:border-box; padding:12px 14px; border-radius:12px; border:1px solid #2D3F4C; background:#0B1014; color:#FFF; font-size:15px; outline:none; }
  input:focus { border-color:#26C6DA; }
  button { width:100%; margin-top:20px; padding:13px; border:none; border-radius:24px; background:#26C6DA; color:#00161A; font-size:15px; font-weight:700; cursor:pointer; }
  button:disabled { opacity:0.6; }
  #msg { margin-top:14px; font-size:13px; font-weight:600; min-height:20px; }
  .ok { color:#4ADE80; }
  .err { color:#F87171; }
</style>
</head>
<body>
<div class="card">
  <h1>KhoaFy Watch</h1>
  <p>Nhập thông tin máy chủ Mirasonic / Navidrome để gửi trực tiếp sang đồng hồ qua Wi-Fi nội bộ.</p>
  <form id="f">
    <label>Địa chỉ Server (URL)</label>
    <input id="url" type="url" placeholder="https://nhac.nhacuakhoa.online" required autocomplete="url"/>
    <label>Tên đăng nhập</label>
    <input id="user" type="text" placeholder="admin" required autocomplete="username"/>
    <label>Mật khẩu</label>
    <input id="pass" type="password" placeholder="••••••••" required autocomplete="current-password"/>
    <label>Mã PIN trên đồng hồ</label>
    <input id="pin" type="text" inputmode="numeric" value="$defaultPin" required/>
    <button id="btn" type="submit">Gửi sang Đồng hồ</button>
    <div id="msg"></div>
  </form>
</div>
<script>
  const qp = new URLSearchParams(location.search);
  if (qp.get('pin')) document.getElementById('pin').value = qp.get('pin');
  document.getElementById('f').addEventListener('submit', async (e) => {
    e.preventDefault();
    const btn = document.getElementById('btn');
    const msg = document.getElementById('msg');
    btn.disabled = true;
    msg.className = '';
    msg.textContent = 'Đang kiểm tra kết nối tới máy chủ...';
    try {
      const resp = await fetch('/pair', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          url: document.getElementById('url').value.trim(),
          user: document.getElementById('user').value.trim(),
          pass: document.getElementById('pass').value,
          pin: document.getElementById('pin').value.trim()
        })
      });
      const data = await resp.json();
      if (data.ok) {
        msg.className = 'ok';
        msg.textContent = '✓ ' + (data.message || 'Thành công! Bạn có thể đóng trang này.');
      } else {
        msg.className = 'err';
        msg.textContent = '✕ ' + (data.error || 'Đăng nhập thất bại');
        btn.disabled = false;
      }
    } catch (err) {
      msg.className = 'err';
      msg.textContent = '✕ Mất kết nối tới đồng hồ. Đảm bảo điện thoại và đồng hồ dùng chung Wi-Fi.';
      btn.disabled = false;
    }
  });
</script>
</body>
</html>"""

    companion object {
        fun findLocalIpv4(): String? {
            return runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
                var fallback: String? = null
                while (ifaces.hasMoreElements()) {
                    val nif = ifaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (nif.name.startsWith("wlan", ignoreCase = true) ||
                                nif.name.startsWith("eth", ignoreCase = true)
                            ) {
                                return host
                            }
                            if (fallback == null) fallback = host
                        }
                    }
                }
                fallback
            }.getOrNull()
        }

        fun generateQrBitmap(content: String, sizePx: Int = 320): Bitmap? {
            return runCatching {
                val hints = mapOf(EncodeHintType.MARGIN to 2)
                val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
                val w = matrix.width
                val h = matrix.height
                val pixels = IntArray(w * h)
                for (y in 0 until h) {
                    val offset = y * w
                    for (x in 0 until w) {
                        pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                    }
                }
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                    setPixels(pixels, 0, w, 0, 0, w, h)
                }
            }.getOrNull()
        }
    }
}
