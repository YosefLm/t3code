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

// A socket client can predate Expo module initialization. Look up the router at dial time.
fun okhttp3.OkHttpClient.withPrivateRoutes(): okhttp3.OkHttpClient {
  val router = PrivateNetworkModule.socketRoute ?: return this
  return newBuilder().also { router.apply(it) }.build()
}

class PrivateNetworkModule : Module() {
  companion object {
    @Volatile var socketRoute: CustomClientBuilder? = null
      private set
  }

  private val profiles = java.util.concurrent.ConcurrentHashMap<String, NetworkProfile>()
  private val executor = java.util.concurrent.ScheduledThreadPoolExecutor(4)
  private val directory get() = requireNotNull(appContext.reactContext).noBackupFilesDir
  private val store by lazy { ProfileStore(directory) }
  @Volatile private var closed = false

  private fun route(host: String, port: Int) =
    profiles.forAddress("$host:$port".lowercase())

  private fun publish() {
    val router = ProfileRouter(profiles)
    socketRoute = router
    NetworkingModule.setCustomClientBuilder(router)
    RNCWebViewClient.privateAssetLoader = java.util.function.Function { request ->
      val url = request.url
      val port = if (url.port > 0) url.port else if (url.scheme == "https") 443 else 80
      route(url.host ?: "", port)?.let {
        it.route?.assets?.intercept(request) ?: if (url.path?.startsWith("/api/assets/") == true)
          android.webkit.WebResourceResponse("text/plain", "UTF-8", 503, "Offline", emptyMap(), null)
        else null
      }
    }
  }

  override fun definition() = ModuleDefinition {
    Name("T3PrivateNetwork")
    OnCreate {
      store.load().forEach { profiles[it.id] = it }
      publish()
      OkHttpClientProvider.setOkHttpClientFactory {
        OkHttpClientProvider.createClientBuilder().addInterceptor { chain ->
          val request = chain.request()
          val entry = route(request.url.host, request.url.port)
          if (entry != null && request.url.encodedPath.startsWith("/api/assets/")) {
            val assets = entry.route?.assets ?: throw IOException("Private network offline")
            if (!assets.accepts(request.url, request.method)) throw IOException("Invalid asset")
            assets.execute(request)
          } else chain.proceed(request)
        }.build()
      }
      executor.scheduleWithFixedDelay({ restore() }, 1, 15, java.util.concurrent.TimeUnit.SECONDS)
    }
    AsyncFunction("restore") { restore() }
    Function("profiles") {
      profiles.values.filter { it.saved }.sortedBy { it.label }.map {
        mapOf("id" to it.id, "label" to it.label, "provider" to it.provider,
          "address" to it.address, "target" to it.target, "enabled" to it.enabled,
          "selected" to (it.route != null && profiles.forAddress(it.address) === it),
          "state" to when {
            !it.enabled -> "Paused"
            it.route != null -> "Ready"
            it.busy.get() -> "Connecting"
            else -> "Offline"
          })
      }
    }
    Function("usesRoute") { address: String -> profiles.values.any { it.address.equals(address, true) } }
    AsyncFunction("connect") { provider: String, target: String, profile: String, label: String, address: String, backup: Boolean ->
      add(provider, target, profile, label, address, backup)
    }
    AsyncFunction("configure") { id: String, action: String ->
      val item = requireNotNull(profiles[id])
      synchronized(this@PrivateNetworkModule) {
        if (action == "remove") {
          profiles.remove(id)
          item.enabled = false
        } else item.enabled = action == "resume"
        store.save(profiles.values)
        if (!item.enabled) item.stop()
        if (action == "remove") item.folder(directory).deleteRecursively()
      }
      restore()
    }
    AsyncFunction("connectFile") { target: String, location: String, label: String, address: String, backup: Boolean ->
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
      add("wireguard", target, profile, label, address, backup)
    }
    OnDestroy {
      synchronized(this@PrivateNetworkModule) {
        closed = true
        executor.shutdownNow()
        profiles.values.forEach { it.stop() }
        OkHttpClientProvider.setOkHttpClientFactory(null)
        NetworkingModule.setCustomClientBuilder(null)
        RNCWebViewClient.privateAssetLoader = null
        socketRoute = null
      }
    }
  }

  @Synchronized private fun restore() {
    if (closed) return
    for (item in profiles.values) {
      if (!item.enabled || !item.busy.compareAndSet(false, true)) continue
      if (item.process?.let { runCatching { it.exitValue() }.isFailure } == true) {
        item.busy.set(false)
        continue
      }
      item.stop()
      executor.execute {
        try { runCatching { start(item, item.config, true) } }
        finally { item.busy.set(false) }
      }
    }
  }

  private fun add(provider: String, target: String, profile: String, label: String, address: String, backup: Boolean) {
    require(provider in setOf("wireguard", "tailscale"))
    val actual = endpoint(target)
    val binding = endpoint(address.ifBlank { target })
    require(backup || binding.host.equals(actual.host, true))
    val item = NetworkProfile(UUID.randomUUID().toString(), label.ifBlank { provider }, provider,
      actual.authority.lowercase(), binding.authority.lowercase(), if (provider == "wireguard") profile else "", true)
    item.backup = backup
    item.saved = false
    item.busy.set(true)
    synchronized(this) {
      require(profiles.values.any { it.address == item.address && it.saved } == backup && profiles.values.none { it.address == item.address && !it.saved }) { "Address already assigned" }
      profiles[item.id] = item
    }
    try {
      start(item, profile, false)
      synchronized(this) { item.saved = true; store.save(profiles.values) }
    } catch (e: Exception) {
      synchronized(this) {
        profiles.remove(item.id)
        item.stop()
        item.folder(directory).deleteRecursively()
      }
      throw e
    } finally { item.busy.set(false) }
  }

  private fun start(item: NetworkProfile, profile: String, restoring: Boolean) {
    val provider = item.provider
    val target = item.target
    val context = requireNotNull(appContext.reactContext)
    val uri = endpoint(target)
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
    val child = synchronized(this) {
      check(!closed && item.enabled && profiles[item.id] === item)
      val dir = item.folder(directory).apply { mkdirs() }
      ProcessBuilder(executable.path).directory(dir).redirectError(File("/dev/null")).start()
        .also { item.process = it }
    }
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
      synchronized(this) {
        check(!closed && item.enabled && item.process === child)
        val binding = endpoint(item.address)
        item.route = Route(binding.host, binding.port, port, secret, if (item.backup) binding.port else uri.port)
      }
    } catch (e: Exception) {
      synchronized(this) { if (item.process === child) item.stop() }
      throw e
    }
  }
}

internal fun Map<String, NetworkProfile>.forAddress(address: String): NetworkProfile? =
  values.filter { it.address == address }.minWithOrNull(
    compareBy<NetworkProfile> { it.route == null }.thenBy { it.backup }.thenBy { it.id }
  )

internal fun endpoint(value: String): URI {
  val uri = URI("https://$value")
  require(uri.host != null && uri.userInfo == null && uri.rawAuthority == value &&
    uri.port in 1..65535 && value == "${uri.host}:${uri.port}")
  return uri
}

// Keep the original HTTPS/WSS authority for certificate checks. Only the TCP
// connection is redirected, after matching the configured hostname and port.
internal class Route(
  val host: String, val port: Int, val local: Int, val secret: String, val actual: Int = port
) : CustomClientBuilder {
  val assets by lazy { PrivateAssets(this, host, port) }
  override fun apply(builder: okhttp3.OkHttpClient.Builder) {
    ProfileRouter(emptyMap(), this).apply(builder)
  }
}

// OkHttp can connect on a different worker from the interceptor. Pin the
// destination in the builder's socket factory, including for IP literals
// which bypass DNS entirely.
internal class ProfileRouter(
  private val profiles: Map<String, NetworkProfile>, private val fixed: Route? = null
) : CustomClientBuilder, SocketFactory() {
  private val markers = java.util.concurrent.ConcurrentHashMap<String, InetAddress>()

  private fun matches(host: String) = fixed?.host.equals(host, true) ||
    profiles.values.any { it.address.substringBeforeLast(':').equals(host, true) }

  private fun resolve(host: String, port: Int): Route? {
    fixed?.let {
      if (!it.host.equals(host, true) || it.port != port) throw IOException("Wrong private destination")
      return it
    }
    val entry = profiles.forAddress("${host.lowercase()}:$port") ?: return null
    return entry.route ?: throw IOException("Private network offline")
  }

  private val previous = ProxySelector.getDefault()
  override fun apply(builder: okhttp3.OkHttpClient.Builder) {
    builder.socketFactory(this)
    builder.connectionPool(okhttp3.ConnectionPool())
    builder.addNetworkInterceptor { chain ->
      val r = chain.request()
      val route = r.tag(Route::class.java)
      if (route != null && (!r.url.host.equals(route.host, true) || r.url.port != route.port))
        throw IOException("Private redirect blocked")
      chain.proceed(r)
    }
    builder.addInterceptor { chain ->
      val request = chain.request()
      val url = request.url
      val route = resolve(url.host, url.port) ?: return@addInterceptor chain.proceed(request)
      val authority = if (route.actual == (if (url.isHttps) 443 else 80)) url.host else "${url.host}:${route.actual}"
      chain.proceed(request.newBuilder().tag(Route::class.java, route).header("Host", authority).build())
    }
    builder.dns(object : Dns {
      override fun lookup(hostname: String) =
        if (matches(hostname))
          listOf(markers.computeIfAbsent(hostname) {
            InetAddress.getByAddress(it, byteArrayOf(192.toByte(), 0, 2, 1))
          })
        else Dns.SYSTEM.lookup(hostname)
    })
    builder.proxySelector(object : ProxySelector() {
      override fun select(uri: URI): List<Proxy> =
        if (uri.host?.let(::matches) == true) listOf(Proxy.NO_PROXY)
        else previous?.select(uri) ?: listOf(Proxy.NO_PROXY)
      override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) {
        previous?.connectFailed(uri, sa, ioe)
      }
    })
  }
  override fun createSocket(): Socket = object : Socket() {
    override fun connect(endpoint: SocketAddress, timeout: Int) {
      if (endpoint !is InetSocketAddress) throw IOException("Missing destination")
      val marker = markers.entries.firstOrNull { it.value === endpoint.address }
      val host = marker?.key ?: endpoint.address?.hostAddress ?: throw IOException("Unresolved destination")
      val route = resolve(host, endpoint.port)
      if (route == null) {
        if (marker != null) throw IOException("Port outside private route")
        super.connect(endpoint, timeout)
        return
      }
      super.connect(InetSocketAddress("127.0.0.1", route.local), timeout)
      val original = soTimeout
      soTimeout = 20000
      getOutputStream().write(route.secret.toByteArray())
      if (getInputStream().read() != 1) throw IOException("Private route unavailable")
      soTimeout = original
    }
  }
  override fun createSocket(h: String, p: Int) = throw IOException()
  override fun createSocket(h: InetAddress, p: Int) = throw IOException()
  override fun createSocket(h: String, p: Int, a: InetAddress, b: Int) = throw IOException()
  override fun createSocket(h: InetAddress, p: Int, a: InetAddress, b: Int) = throw IOException()
}
