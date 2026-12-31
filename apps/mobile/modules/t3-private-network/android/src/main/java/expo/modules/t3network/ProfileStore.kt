package expo.modules.t3network

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

internal class NetworkProfile(
  val id: String, val label: String, val provider: String,
  val target: String, val address: String, val config: String,
  @Volatile var enabled: Boolean
) {
  val busy = AtomicBoolean()
  @Volatile var process: Process? = null
  @Volatile var route: Route? = null
  var saved = true
  var backup = false
  fun folder(root: File) = File(root, if (id == "legacy") "t3-network" else "t3-network-$id")
  fun stop() {
    route = null
    process?.destroy()
    process = null
  }
}

internal class ProfileStore(private val root: File) {
  private val file = AtomicFile(File(root, "t3-profiles"))
  private val key: SecretKey by lazy {
    val name = "t3-profile-key"
    val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    keys.getKey(name, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
      init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
      generateKey()
    }
  }

  fun load(): List<NetworkProfile> {
    if (!file.baseFile.exists()) {
      val legacy = File(root, "t3-tail-target")
      if (!legacy.isFile) return emptyList()
      val target = legacy.readText().lowercase()
      return listOf(NetworkProfile("legacy", "Tailscale", "tailscale", target, target, "", true))
    }
    val bytes = file.readFully()
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
    val array = JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
    return List(array.length()) { i ->
      val obj = array.getJSONObject(i)
      NetworkProfile(obj.getString("id"), obj.getString("label"), obj.getString("provider"),
        obj.getString("target"), obj.getString("address"), obj.getString("config"), obj.getBoolean("enabled")).also { it.backup = obj.optBoolean("backup") }
    }
  }

  fun save(profiles: Collection<NetworkProfile>) {
    val items = JSONArray()
    for (p in profiles.filter { it.saved }) {
      items.put(JSONObject().put("id", p.id).put("label", p.label).put("provider", p.provider)
        .put("target", p.target).put("address", p.address).put("config", p.config).put("enabled", p.enabled).put("backup", p.backup))
    }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val bytes = cipher.iv + cipher.doFinal(items.toString().toByteArray())
    val stream = file.startWrite()
    try {
      stream.write(bytes)
      file.finishWrite(stream)
    } catch (e: Exception) {
      file.failWrite(stream)
      throw e
    }
    File(root, "t3-tail-target").delete()
  }
}
