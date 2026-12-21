package com.romandev.firetvcast.data

import android.content.Context
import android.net.ConnectivityManager
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

interface AdbDeviceDiscovery {
  /** Escanea la red local y devuelve las IPs que responden en el puerto de depuración ADB (5555). */
  suspend fun discover(port: Int = 5555, connectTimeoutMs: Int = 300): List<String>
}

/**
 * Escanea el /24 del teléfono probando el puerto 5555 (el de depuración ADB por red) en cada
 * host. No completa el handshake ADB aquí (eso dispara el diálogo de autorización en la tele) —
 * solo detecta el puerto abierto; la conexión/autorización real ocurre al elegir el dispositivo.
 */
class DefaultAdbDeviceDiscovery(private val context: Context) : AdbDeviceDiscovery {

  override suspend fun discover(port: Int, connectTimeoutMs: Int): List<String> =
    withContext(Dispatchers.IO) {
      val subnetPrefix = localSubnetPrefix() ?: return@withContext emptyList()
      (1..254)
        .map { host -> async { probe("$subnetPrefix.$host", port, connectTimeoutMs) } }
        .awaitAll()
        .filterNotNull()
    }

  private fun probe(ip: String, port: Int, timeoutMs: Int): String? =
    try {
      Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
      ip
    } catch (_: IOException) {
      null
    }

  private fun localSubnetPrefix(): String? {
    val connectivityManager =
      context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
    val network = connectivityManager.activeNetwork ?: return null
    val linkProperties = connectivityManager.getLinkProperties(network) ?: return null
    val ipv4Address = linkProperties.linkAddresses
      .map { it.address }
      .filterIsInstance<Inet4Address>()
      .firstOrNull() ?: return null
    val octets = ipv4Address.hostAddress?.split(".") ?: return null
    if (octets.size != 4) return null
    return "${octets[0]}.${octets[1]}.${octets[2]}"
  }
}
