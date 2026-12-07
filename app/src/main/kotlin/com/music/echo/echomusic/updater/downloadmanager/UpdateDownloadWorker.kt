package echo.music.iad1tya.echomusic.updater.downloadmanager

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import echo.music.iad1tya.R
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class UpdateDownloadWorker(private val context: Context, workerParams: WorkerParameters) :
  CoroutineWorker(context, workerParams) {

  companion object {
    private const val TAG = "UpdateDownloadWorker"
    private const val MAX_REDIRECTS = 6
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 60_000
    const val KEY_FILE_PATH = "file_path"
    const val KEY_ERROR_MESSAGE = "error_message"
  }

  private fun openDownloadConnection(initialUrl: String): HttpURLConnection {
    var currentUrl = initialUrl
    var redirects = 0

    while (true) {
      val connection =
        (URL(currentUrl).openConnection() as HttpURLConnection).apply {
          requestMethod = "GET"
          instanceFollowRedirects = false
          connectTimeout = CONNECT_TIMEOUT_MS
          readTimeout = READ_TIMEOUT_MS
          setRequestProperty("User-Agent", "Echo-Music")
          setRequestProperty("Accept", "application/octet-stream, application/vnd.android.package-archive, */*")
        }

      connection.connect()
      val code = connection.responseCode
      if (
        code == HttpURLConnection.HTTP_MOVED_PERM ||
          code == HttpURLConnection.HTTP_MOVED_TEMP ||
          code == HttpURLConnection.HTTP_SEE_OTHER ||
          code == 307 ||
          code == 308
      ) {
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
          throw IOException("Invalid or too many redirects (HTTP $code)")
        }
        currentUrl = URL(URL(currentUrl), location).toString()
        redirects++
        continue
      }

      return connection
    }
  }

  private fun isValidZipOrApk(file: File): Boolean {
    if (!file.exists() || file.length() < 4L) return false
    return try {
      val header = ByteArray(4)
      FileInputStream(file).use { fis ->
        if (fis.read(header) < 4) return false
      }
      header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
    } catch (_: Exception) {
      false
    }
  }

  private fun resolveDownloadDir(): File {
    val externalDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
    val baseDir = externalDownloads ?: context.cacheDir
    return File(baseDir, "echo_updates").apply { if (!exists()) mkdirs() }
  }

  override suspend fun doWork(): Result =
    withContext(Dispatchers.IO) {
      val apkUrl = inputData.getString("apk_url")
      if (apkUrl.isNullOrBlank()) {
        return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to "Missing APK download URL"))
      }
      val version = inputData.getString("version") ?: "unknown"
      val fileSize = inputData.getString("file_size") ?: ""

      DownloadNotificationManager.initialize(context.applicationContext)

      try {
        val startingNotification =
          DownloadNotificationManager.getDownloadStartingNotification(version, fileSize)
        val foregroundInfo =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
              DownloadNotificationManager.NOTIFICATION_ID,
              startingNotification,
              ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
          } else {
            ForegroundInfo(DownloadNotificationManager.NOTIFICATION_ID, startingNotification)
          }
        setForeground(foregroundInfo)
      } catch (e: Exception) {
        Log.w(TAG, "Unable to promote download worker to foreground: ${e.message}")
      }

      var connection: HttpURLConnection? = null
      var tempFile: File? = null

      try {
        connection = openDownloadConnection(apkUrl)
        val responseCode = connection.responseCode

        if (responseCode != HttpURLConnection.HTTP_OK) {
          val msg = context.getString(R.string.server_error, responseCode)
          runCatching { DownloadNotificationManager.showDownloadFailed(version, msg) }
          if (responseCode >= 500) {
            return@withContext Result.retry()
          }
          return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
        }

        val fileLength = connection.contentLengthLong
        val downloadDir = resolveDownloadDir()

        val isZip = apkUrl.contains("nightly.link") || apkUrl.endsWith(".zip", ignoreCase = true)
        val targetFile =
          if (isZip) File(downloadDir, "echo_temp.zip") else File(downloadDir, "echomusic.apk")
        tempFile = File(downloadDir, "${targetFile.name}.part")
        if (tempFile.exists()) tempFile.delete()

        var totalBytesRead = 0L
        var lastProgress = -1
        var lastNotificationTime = 0L

        connection.inputStream.use { inputStream ->
          FileOutputStream(tempFile).use { outputStream ->
            val buffer = ByteArray(16_384)
            var bytesRead: Int

            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
              if (isStopped) {
                tempFile.delete()
                return@withContext Result.retry()
              }

              outputStream.write(buffer, 0, bytesRead)
              totalBytesRead += bytesRead

              if (fileLength > 0L) {
                val progress =
                  ((totalBytesRead.toDouble() / fileLength.toDouble()) * 100.0)
                    .toInt()
                    .coerceIn(0, 100)
                val currentTime = System.currentTimeMillis()

                if (progress > lastProgress && (currentTime - lastNotificationTime >= 500 || progress == 100)) {
                  lastProgress = progress
                  lastNotificationTime = currentTime

                  runCatching {
                    val progressNotification =
                      DownloadNotificationManager.getDownloadProgressNotification(progress, version)
                    DownloadNotificationManager.notifySafely(progressNotification)
                  }

                  setProgress(workDataOf("progress" to (progress.toFloat() / 100f)))
                }
              }
            }
            outputStream.flush()
          }
        }

        connection.disconnect()
        connection = null

        if (totalBytesRead <= 0L || (fileLength > 0L && totalBytesRead < fileLength)) {
          tempFile.delete()
          val msg = "Download was interrupted before finishing ($totalBytesRead/$fileLength bytes)"
          runCatching { DownloadNotificationManager.showDownloadFailed(version, msg) }
          return@withContext Result.retry()
        }

        if (!isValidZipOrApk(tempFile)) {
          tempFile.delete()
          val msg = "Downloaded file is not a valid APK package"
          runCatching { DownloadNotificationManager.showDownloadFailed(version, msg) }
          return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
          tempFile.copyTo(targetFile, overwrite = true)
          tempFile.delete()
        }
        tempFile = null

        val finalFile =
          if (isZip) {
            val targetApkFile = File(downloadDir, "echomusic.apk")
            var extracted = false
            try {
              ZipInputStream(targetFile.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                  if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                    FileOutputStream(targetApkFile).use { fos -> zis.copyTo(fos) }
                    extracted = true
                    break
                  }
                  entry = zis.nextEntry
                }
              }
            } catch (e: Exception) {
              val msg = e.message ?: "Failed to extract zip file"
              runCatching { DownloadNotificationManager.showDownloadFailed(version, msg) }
              return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
            } finally {
              if (targetFile.exists()) targetFile.delete()
            }
            if (!extracted || !isValidZipOrApk(targetApkFile)) {
              val msg = "Could not find a valid APK in zip"
              runCatching { DownloadNotificationManager.showDownloadFailed(version, msg) }
              return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
            }
            targetApkFile
          } else {
            targetFile
          }

        if (version.startsWith("nightly-r")) {
          val runNumber = version.removePrefix("nightly-r").toIntOrNull()
          if (runNumber != null) {
            context
              .getSharedPreferences("update_settings", Context.MODE_PRIVATE)
              .edit()
              .putInt("last_installed_nightly_run", runNumber)
              .apply()
          }
        }

        // Never fail a completed download if posting the completion notification throws
        runCatching {
          DownloadNotificationManager.showDownloadComplete(version, finalFile.absolutePath)
        }.onFailure { e ->
          Log.w(TAG, "Download succeeded but completion notification failed: ${e.message}")
        }

        Result.success(workDataOf(KEY_FILE_PATH to finalFile.absolutePath))
      } catch (e: IOException) {
        tempFile?.delete()
        val msg = e.message ?: context.getString(R.string.download_failed)
        Log.e(TAG, "I/O error downloading update: $msg", e)
        runCatching { DownloadNotificationManager.showDownloadFailed(version, msg) }
        if (runAttemptCount < 2) {
          return@withContext Result.retry()
        }
        return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
      } catch (e: Exception) {
        tempFile?.delete()
        val msg = e.message ?: context.getString(R.string.download_failed)
        Log.e(TAG, "Failed downloading update: $msg", e)
        runCatching { DownloadNotificationManager.showDownloadFailed(version, msg) }
        Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
      } finally {
        connection?.disconnect()
      }
    }
}
