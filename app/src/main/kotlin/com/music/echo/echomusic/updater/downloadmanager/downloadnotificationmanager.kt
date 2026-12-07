package echo.music.iad1tya.echomusic.updater.downloadmanager

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import echo.music.iad1tya.R
import echo.music.iad1tya.echomusic.updater.resolveInstallApkUri
import java.io.File

object DownloadNotificationManager {
  private var notificationManager: NotificationManager? = null
  private var appContext: Context? = null

  const val CHANNEL_ID = "download_progress_channel"
  const val NOTIFICATION_ID = 5678

  fun initialize(context: Context) {
    val applicationContext = context.applicationContext
    appContext = applicationContext
    val nm =
      applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    notificationManager = nm

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel =
        NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.download_progress_channel),
            NotificationManager.IMPORTANCE_HIGH,
          )
          .apply {
            description = applicationContext.getString(R.string.download_progress_description)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(false)
            enableLights(false)
          }
      nm.createNotificationChannel(channel)
    }
  }

  private fun canPostNotifications(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
  }

  fun notifySafely(notification: Notification) {
    val ctx = appContext ?: return
    val nm = notificationManager ?: return
    if (!canPostNotifications(ctx)) return
    runCatching { nm.notify(NOTIFICATION_ID, notification) }
  }

  fun getDownloadStartingNotification(version: String, fileSize: String): Notification {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
      runCatching { buildDownloadStartingModern(version, fileSize) }
        .getOrElse { buildDownloadStartingLegacy(version, fileSize) }
    } else {
      buildDownloadStartingLegacy(version, fileSize)
    }
  }

  fun getDownloadProgressNotification(progress: Int, version: String): Notification {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
      runCatching { buildDownloadProgressModern(progress, version) }
        .getOrElse { buildDownloadProgressLegacy(progress, version) }
    } else {
      buildDownloadProgressLegacy(progress, version)
    }
  }

  fun showDownloadComplete(version: String, filePath: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
      runCatching { showDownloadCompleteModern(version, filePath) }
        .onFailure { runCatching { showDownloadCompleteLegacy(version, filePath) } }
    } else {
      runCatching { showDownloadCompleteLegacy(version, filePath) }
    }
  }

  fun showDownloadFailed(version: String, errorMessage: String) {
    val ctx = appContext ?: return
    val notification =
      NotificationCompat.Builder(ctx, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_warning)
        .setContentTitle(ctx.getString(R.string.update_failed))
        .setContentText(ctx.getString(R.string.failed_to_download_version, version))
        .setStyle(
          NotificationCompat.BigTextStyle()
            .bigText(
              ctx.getString(
                R.string.failed_to_download_version_error,
                version,
                errorMessage,
              ),
            ),
        )
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(true)
        .build()

    notifySafely(notification)
  }

  fun cancelNotification() {
    runCatching { notificationManager?.cancel(NOTIFICATION_ID) }
  }

  private fun buildInstallPendingIntent(ctx: Context, filePath: String): PendingIntent? {
    val uri = runCatching { resolveInstallApkUri(ctx, File(filePath)) }.getOrNull() ?: return null
    val installIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        clipData = ClipData.newRawUri("", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    return PendingIntent.getActivity(
      ctx,
      0,
      installIntent,
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
  }

  @RequiresApi(Build.VERSION_CODES.BAKLAVA)
  private fun buildDownloadStartingModern(version: String, fileSize: String): Notification {
    val ctx = requireNotNull(appContext)
    val progressStyle =
      Notification.ProgressStyle()
        .also {
          for (i in 0 until 4) {
            it.addProgressSegment(
              Notification.ProgressStyle.Segment(25)
                .setColor(
                  if (i % 2 == 0) {
                    "#4285F4".toColorInt()
                  } else {
                    "#8E24AA".toColorInt()
                  },
                ),
            )
          }
        }
        .setProgress(0)

    val builder =
      Notification.Builder(ctx, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(ctx.getString(R.string.downloading_update))
        .setContentText(ctx.getString(R.string.version_file_size, version, fileSize))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setStyle(progressStyle)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setCategory(Notification.CATEGORY_PROGRESS)
        .setWhen(System.currentTimeMillis())

    setRequestPromotedOngoingSafely(builder, true)
    setShortCriticalTextSafely(builder, ctx.getString(R.string.starting))

    return builder.build()
  }

  @RequiresApi(Build.VERSION_CODES.BAKLAVA)
  private fun buildDownloadProgressModern(progress: Int, version: String): Notification {
    val ctx = requireNotNull(appContext)
    val progressStyle =
      Notification.ProgressStyle()
        .also {
          for (i in 0 until 4) {
            it.addProgressSegment(
              Notification.ProgressStyle.Segment(25)
                .setColor(
                  if (i % 2 == 0) {
                    "#4285F4".toColorInt()
                  } else {
                    "#8E24AA".toColorInt()
                  },
                ),
            )
          }
        }
        .setProgress(progress)

    val builder =
      Notification.Builder(ctx, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(ctx.getString(R.string.downloading_update))
        .setContentText(ctx.getString(R.string.version_progress, version, progress))
        .setOngoing(progress < 100)
        .setOnlyAlertOnce(true)
        .setStyle(progressStyle)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setCategory(Notification.CATEGORY_PROGRESS)
        .setWhen(System.currentTimeMillis())

    setRequestPromotedOngoingSafely(builder, progress < 100)
    setShortCriticalTextSafely(builder, "$progress%")

    return builder.build()
  }

  @RequiresApi(Build.VERSION_CODES.BAKLAVA)
  private fun showDownloadCompleteModern(version: String, filePath: String) {
    val ctx = appContext ?: return
    val pendingIntent = buildInstallPendingIntent(ctx, filePath)

    val progressStyle =
      Notification.ProgressStyle()
        .also {
          for (i in 0 until 4) {
            it.addProgressSegment(
              Notification.ProgressStyle.Segment(25)
                .setColor(
                  if (i % 2 == 0) {
                    "#4285F4".toColorInt()
                  } else {
                    "#8E24AA".toColorInt()
                  },
                ),
            )
          }
        }
        .setProgress(100)

    val builder =
      Notification.Builder(ctx, CHANNEL_ID)
        .setSmallIcon(R.drawable.updated)
        .setContentTitle(ctx.getString(R.string.update_ready))
        .setContentText(ctx.getString(R.string.tap_to_install_version, version))
        .setAutoCancel(true)
        .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
        .setStyle(progressStyle)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setCategory(Notification.CATEGORY_STATUS)
        .setWhen(System.currentTimeMillis())

    setRequestPromotedOngoingSafely(builder, false)
    setShortCriticalTextSafely(builder, ctx.getString(R.string.done))

    notifySafely(builder.build())
  }

  private fun setShortCriticalTextSafely(builder: Notification.Builder, text: String) {
    try {
      val method =
        Notification.Builder::class.java.getMethod("setShortCriticalText", CharSequence::class.java)
      method.invoke(builder, text)
    } catch (_: Exception) {
      builder.extras.putCharSequence("android.shortCriticalText", text)
    }
  }

  private fun setRequestPromotedOngoingSafely(builder: Notification.Builder, promoted: Boolean) {
    builder.extras.putBoolean("android.requestPromotedOngoing", promoted)

    try {
      val methodNames =
        arrayOf("setRequestPromotedOngoing", "setPromotedOngoing", "setOngoingActivity")
      for (name in methodNames) {
        try {
          val method =
            Notification.Builder::class.java.getMethod(name, Boolean::class.javaPrimitiveType)
          method.invoke(builder, promoted)
          break
        } catch (_: Exception) {}
      }
    } catch (_: Exception) {}
  }

  private fun buildDownloadStartingLegacy(version: String, fileSize: String): Notification {
    val ctx = requireNotNull(appContext)
    return NotificationCompat.Builder(ctx, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_launcher_foreground)
      .setContentTitle(ctx.getString(R.string.downloading_update))
      .setContentText(ctx.getString(R.string.version_file_size, version, fileSize))
      .setProgress(100, 0, false)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setCategory(NotificationCompat.CATEGORY_PROGRESS)
      .build()
  }

  private fun buildDownloadProgressLegacy(progress: Int, version: String): Notification {
    val ctx = requireNotNull(appContext)
    return NotificationCompat.Builder(ctx, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_launcher_foreground)
      .setContentTitle(ctx.getString(R.string.downloading_update))
      .setContentText(ctx.getString(R.string.version_progress, version, progress))
      .setProgress(100, progress, false)
      .setOngoing(progress < 100)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setCategory(NotificationCompat.CATEGORY_PROGRESS)
      .build()
  }

  private fun showDownloadCompleteLegacy(version: String, filePath: String) {
    val ctx = appContext ?: return
    val pendingIntent = buildInstallPendingIntent(ctx, filePath)

    val notification =
      NotificationCompat.Builder(ctx, CHANNEL_ID)
        .setSmallIcon(R.drawable.updated)
        .setContentTitle(ctx.getString(R.string.update_ready))
        .setContentText(ctx.getString(R.string.tap_to_install_version, version))
        .setProgress(0, 0, false)
        .setAutoCancel(true)
        .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .build()

    notifySafely(notification)
  }
}
