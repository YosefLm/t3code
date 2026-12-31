package expo.modules.t3network

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Keep the original page origin and server policy. Only signed asset paths use this client. */
internal class PrivateAssets(route: Route, private val host: String, private val port: Int) {
  private val client = OkHttpClient.Builder().also { route.apply(it) }
    .followRedirects(false).followSslRedirects(false).build()

  fun accepts(url: HttpUrl, method: String): Boolean =
    (method == "GET" || method == "HEAD") && url.host.equals(host, true) &&
      url.port == port && url.username.isEmpty() && url.password.isEmpty() &&
      url.encodedPath.startsWith("/api/assets/") && url.pathSegments.size >= 4

  fun execute(request: Request): Response = client.newCall(request).execute()

  fun intercept(request: WebResourceRequest): WebResourceResponse? {
    val url = request.url.toString().toHttpUrlOrNull() ?: return null
    if (!accepts(url, request.method)) return null
    try {
      val builder = Request.Builder().url(url).method(request.method, null)
      for ((name, value) in request.requestHeaders) {
        if (name.lowercase() in forwarded) builder.header(name, value)
      }
      val response = execute(builder.build())
      if (response.code in 300..399) {
        response.close()
        return unavailable()
      }
      val body = response.body ?: return unavailable()
      val type = body.contentType()
      val headers = response.headers.toMultimap().filterKeys {
        it.lowercase() !in excluded
      }.mapValues { it.value.joinToString(", ") }
      return WebResourceResponse(
        type?.let { it.type + "/" + it.subtype } ?: "application/octet-stream",
        type?.charset()?.name(), response.code, response.message.ifBlank { "HTTP " + response.code },
        headers, body.byteStream()
      )
    } catch (_: IOException) {
      return unavailable()
    } catch (_: IllegalArgumentException) {
      return unavailable()
    }
  }

  private fun unavailable() = WebResourceResponse("text/plain", "UTF-8", 502,
    "Private asset unavailable", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))

  private companion object {
    val forwarded = setOf("accept", "range", "if-range", "origin", "accept-language")
    val excluded = setOf("connection", "transfer-encoding", "set-cookie", "keep-alive")
  }
}
