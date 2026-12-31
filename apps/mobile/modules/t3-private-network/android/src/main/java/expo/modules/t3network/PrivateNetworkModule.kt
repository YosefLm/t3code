package expo.modules.t3network

import android.content.Intent
import com.facebook.react.modules.network.OkHttpClientProvider
import com.reactnativecommunity.webview.RNCWebViewClient
import android.net.Uri
import android.net.ConnectivityManager
import com.facebook.react.modules.network.CustomClientBuilder
import com.facebook.react.modules.network.NetworkingModule
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.io.File
import java.io.IOException
import java.net.*
import java.util.UUID
import javax.net.SocketFactory
import okhttp3.Dns
import org.json.JSONObject

class PrivateNetworkModule : Module() {
  companion object {
    @Volatile var socketRoute: CustomClientBuilder? = null
      private set
  }

  private fun savedTarget() = File(requireNotNull(appContext.reactContext).noBackupFilesDir, "t3-tail-target")

  @Volatile private var engine: Process? = null
  @Volatile private var active = ""

  override fun definition() = ModuleDefinition {
    Name("T3PrivateNetwork")
    OnCreate {
      // Expo fetch creates a separate client once. Resolve the route per request.
      OkHttpClientProvider.setOkHttpClientFactory {
        OkHttpClientProvider.createClientBuilder().addInterceptor { chain ->
          val request = chain.request()
          val route = socketRoute as? Route
          if (route != null && route.assets.accepts(request.url, request.method)) {
            route.assets.execute(request)
          } else chain.proceed(request)
        }.build()
      }
    }
    AsyncFunction("connect") { provider: String, target: String, profile: String ->
      start(provider, target, profile)
    }
    AsyncFunction("restore") {
      synchronized(this@PrivateNetworkModule) {
        val file = savedTarget()
        if (status().isEmpty() && file.isFile) {
          start("tailscale", file.readText(), "", restoring = true)
        }
      }
    }
    AsyncFunction("disconnect") {
      synchronized(this@PrivateNetworkModule) {
        stop()
        val file = savedTarget()
        check(!file.exists() || file.delete())
      }
    }
    AsyncFunction("connectFile") { target: String, location: String ->
      val uri = Uri.parse(location)
      require(uri.scheme == "content")
      val resolver = requireNotNull(appContext.reactContext).contentResolver
      val profile = requireNotNull(resolver.openInputStream(uri)).bufferedReader().use { reader ->
        val buffer = CharArray(16385)
        var count = 0
        while (count < buffer.size) {
          val n = reader.read(buffer, count, buffer.size - count)
          if (n < 0) break
          count += n
        }
        require(count in 1..16384)
        String(buffer, 0, count).removePrefix("\uFEFF").trim()
      }
      require(profile.toByteArray().size <= 16384 && !profile.startsWith("{"))
      start("wireguard", target, profile)
    }
    Function("status") { status() }
    OnDestroy {
      OkHttpClientProvider.setOkHttpClientFactory(null)
      engine?.destroy()
      stop()
    }
  }

  private fun status() = if (engine?.let { runCatching { it.exitValue() }.isFailure } == true) active else ""

  @Synchronized
  private fun stop() {
    if (engine == null) return
    NetworkingModule.setCustomClientBuilder(null)
    RNCWebViewClient.privateAssetLoader = null
    socketRoute = null
    engine?.destroy()
    engine = null
    active = ""
  }

  @Synchronized
  private fun start(provider: String, target: String, profile: String, restoring: Boolean = false) {
    val context = requireNotNull(appContext.reactContext)
    val uri = URI("https://$target")
    val host = requireNotNull(uri.host)
    require(uri.rawAuthority == target && uri.userInfo == null && uri.port in 1..65535)
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val link = requireNotNull(cm.getLinkProperties(cm.activeNetwork))
    val name = requireNotNull(link.interfaceName)
    val addresses = link.linkAddresses.map {
      it.address.hostAddress!!.substringBefore('%') + "/" + it.prefixLength
    }
    val dns = link.dnsServers.firstOrNull()?.hostAddress
    val secret = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "")
    val input = JSONObject().put("provider", provider).put("host", host).put("port", uri.port)
      .put("link", name).put("mtu", link.mtu).put("index", NetworkInterface.getByName(name)?.index ?: 1)
      .put("addresses", org.json.JSONArray(addresses))
      .put("profile", profile).put("secret", secret).put("dns", dns)
    val executable = File(context.applicationInfo.nativeLibraryDir, "libt3network.so")
    check(executable.canExecute())
    val dir = File(context.noBackupFilesDir, "t3-network").apply { mkdirs() }
    stop()
    val child = ProcessBuilder(executable.path).directory(dir).redirectError(File("/dev/null")).start()
    engine = child
    try {
      child.outputStream.write("$input\n".toByteArray())
      child.outputStream.flush()
      val reader = child.inputStream.bufferedReader()
      var response = reader.readLine() ?: throw IOException()
      if (provider == "tailscale" && response.startsWith("LOGIN ")) {
        check(!restoring)
        val uri = Uri.parse(response.removePrefix("LOGIN "))
        require(uri.scheme == "https" && uri.host == "login.tailscale.com" && uri.userInfo == null)
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        response = reader.readLine() ?: throw IOException()
      }
      val port = response.toIntOrNull() ?: throw IOException()
      val route = Route(host, uri.port, port, secret)
      NetworkingModule.setCustomClientBuilder(route)
      socketRoute = route
      RNCWebViewClient.privateAssetLoader = java.util.function.Function { route.assets.intercept(it) }
      val file = savedTarget()
      if (provider == "tailscale") {
        if (!restoring) file.writeText(target)
      } else {
        check(!file.exists() || file.delete())
      }
      active = "$provider · $target"
    } catch (e: Exception) {
      stop()
      throw e
    }
  }
}

// Keep the original HTTPS/WSS authority for certificate checks. Only the TCP
// connection is redirected, after matching the configured hostname and port.
internal class Route(
  private val host: String, private val port: Int, private val local: Int, private val secret: String
) : CustomClientBuilder, SocketFactory() {
  val assets by lazy { PrivateAssets(this, host, port) }
  private val marker = InetAddress.getByAddress(host, byteArrayOf(192.toByte(), 0, 2, 1))
  private val previous = ProxySelector.getDefault()
  override fun apply(builder: okhttp3.OkHttpClient.Builder) {
    builder.socketFactory(this)
    builder.dns(object : Dns {
      override fun lookup(hostname: String) =
        if (hostname.equals(host, true)) listOf(marker) else Dns.SYSTEM.lookup(hostname)
    })
    builder.proxySelector(object : ProxySelector() {
      override fun select(uri: URI): List<Proxy> =
        if (uri.host.equals(host, true)) listOf(Proxy.NO_PROXY)
        else previous?.select(uri) ?: listOf(Proxy.NO_PROXY)
      override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) {
        previous?.connectFailed(uri, sa, ioe)
      }
    })
  }
  override fun createSocket(): Socket = object : Socket() {
    override fun connect(endpoint: SocketAddress, timeout: Int) {
      if (endpoint !is InetSocketAddress || (endpoint.address !== marker && endpoint.address?.hostAddress != host)) {
        super.connect(endpoint, timeout)
        return
      }
      // Socket.port is zero before connect. Compare against the configured server.
      if (endpoint.port != this@Route.port) throw IOException("Port outside private route")
      super.connect(InetSocketAddress("127.0.0.1", local), timeout)
      val original = soTimeout
      soTimeout = 20000
      getOutputStream().write(secret.toByteArray())
      if (getInputStream().read() != 1) throw IOException("Private route unavailable")
      soTimeout = original
    }
  }
  override fun createSocket(h: String, p: Int) = throw IOException()
  override fun createSocket(h: InetAddress, p: Int) = throw IOException()
  override fun createSocket(h: String, p: Int, a: InetAddress, b: Int) = throw IOException()
  override fun createSocket(h: InetAddress, p: Int, a: InetAddress, b: Int) = throw IOException()
}
