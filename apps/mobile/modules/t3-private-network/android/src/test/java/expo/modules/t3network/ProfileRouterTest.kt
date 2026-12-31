package expo.modules.t3network

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class ProfileRouterTest {
  @Test fun overlappingDestinationsAndBackup() = exercise("10.42.0.1")
  @Test fun overlappingMagicDnsAndBackup() = exercise("server.test.ts.net")

  private fun exercise(host: String) {
    val profiles = mutableMapOf<String, NetworkProfile>()
    val client = OkHttpClient.Builder().also { ProfileRouter(profiles).apply(it) }.build()
    fun peer(name: String, port: Int, requests: Int, backup: Boolean = false): NetworkProfile {
      val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
      val token = name.repeat(64)
      val item = NetworkProfile(name, name, "wireguard", "$host:3783", "$host:$port", "", true)
      item.backup = backup
      item.route = Route(host, port, server.localPort, token, 3783)
      profiles[name] = item
      kotlin.concurrent.thread(isDaemon = true) {
        server.use {
          repeat(requests) {
            server.accept().use { socket ->
              val input = socket.getInputStream().bufferedReader()
              val output = socket.getOutputStream()
              val secret = CharArray(64)
              var n = 0
              while (n < 64) {
                val read = input.read(secret, n, 64 - n)
                check(read > 0)
                n += read
              }
              check(String(secret) == token)
              output.write(1)
              val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
              check(headers.any { it == "Host: $host:3783" })
              output.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: 1\r\n\r\n$name".toByteArray())
            }
          }
        }
      }
      return item
    }
    fun read(port: Int) = client.newCall(Request.Builder().url("http://$host:$port/").build())
      .execute().use { it.body!!.string() }
    val first = peer("A", 3783, 1)
    peer("B", 4783, 3)
    val backup = peer("C", 3783, 1, true)
    // OkHttp 5 runs connect on a worker separate from the interceptor.
    val destination = client.dns.lookup(host).first()
    val worker = CompletableFuture.supplyAsync {
      client.socketFactory.createSocket().use { socket ->
        socket.connect(java.net.InetSocketAddress(destination, 4783), 3000)
        socket.getOutputStream().write("GET / HTTP/1.1\r\nHost: $host:3783\r\n\r\n".toByteArray())
        socket.getInputStream().bufferedReader().readText().last()
      }
    }
    assertEquals('B', worker.get(5, TimeUnit.SECONDS))
    val a = CompletableFuture.supplyAsync { read(3783) }
    val b = CompletableFuture.supplyAsync { read(4783) }
    assertEquals("A", a.get(5, TimeUnit.SECONDS))
    assertEquals("B", b.get(5, TimeUnit.SECONDS))
    first.stop()
    assertEquals("C", read(3783))
    backup.stop()
    assertThrows(IOException::class.java) { read(3783) }
    assertEquals("B", read(4783))
  }
}
