package com.romandev.firetvcast.data

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface AdbClient {
  suspend fun testConnection(host: String, port: Int = 5555): Result<String>

  /** Manda a la tele el intent de reproducir [mediaUrl] (enlace directo a un archivo de video). */
  suspend fun launchVideo(host: String, mediaUrl: String, port: Int = 5555): Result<Unit>
}

/**
 * Cliente ADB por red hacia la tele. La llave RSA se genera y guarda en el almacenamiento
 * privado de la app (no en `~/.android/adbkey`: ese default de dadb asume un home de JVM de
 * escritorio que no existe en el sandbox de Android).
 */
class DefaultAdbClient(context: Context) : AdbClient {

  private val privateKeyFile = File(context.filesDir, "adbkey")
  private val publicKeyFile = File(context.filesDir, "adbkey.pub")

  private val keyPair: AdbKeyPair by lazy {
    if (!privateKeyFile.exists() || !publicKeyFile.exists()) {
      AdbKeyPair.generate(privateKeyFile, publicKeyFile)
    }
    AdbKeyPair.read(privateKeyFile, publicKeyFile)
  }

  override suspend fun testConnection(host: String, port: Int): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          val response = dadb.shell("echo ok")
          "exitCode=${response.exitCode} output=${response.output.trim()}"
        }
      }
    }

  override suspend fun launchVideo(host: String, mediaUrl: String, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          // Encierra la URL en comillas simples para el shell de la tele; escapa cualquier
          // comilla simple que la propia URL traiga (poco común, pero posible en query strings).
          val shellSafeUrl = mediaUrl.replace("'", "'\\''")
          val response =
            dadb.shell("am start -a android.intent.action.VIEW -d '$shellSafeUrl' -t video/*")
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
        }
      }
    }
}
