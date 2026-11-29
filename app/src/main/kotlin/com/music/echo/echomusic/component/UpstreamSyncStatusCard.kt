package echo.music.iad1tya.echomusic.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import echo.music.iad1tya.R
import echo.music.iad1tya.echomusic.updater.GITHUB_ACTIONS_URL
import echo.music.iad1tya.echomusic.updater.UpstreamSyncHealth
import echo.music.iad1tya.echomusic.updater.fetchLastUpstreamMergeStatus
import echo.music.iad1tya.echomusic.updater.getCachedUpstreamSyncStatus
import echo.music.iad1tya.ui.utils.safeOpenUri
import kotlinx.coroutines.launch

@Composable
fun UpstreamSyncStatusCard(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()

  var syncStatus by remember { mutableStateOf(getCachedUpstreamSyncStatus(context)) }
  var isRefreshing by remember { mutableStateOf(false) }

  fun refreshStatus() {
    if (isRefreshing) return
    isRefreshing = true
    coroutineScope.launch {
      try {
        syncStatus = fetchLastUpstreamMergeStatus(context)
      } finally {
        isRefreshing = false
      }
    }
  }

  LaunchedEffect(Unit) { refreshStatus() }

  val indicatorColor by
    animateColorAsState(
      targetValue =
        when {
          isRefreshing -> MaterialTheme.colorScheme.tertiary
          syncStatus.health == UpstreamSyncHealth.FRESH -> MaterialTheme.colorScheme.primary
          syncStatus.health == UpstreamSyncHealth.STALE -> MaterialTheme.colorScheme.tertiary
          syncStatus.health == UpstreamSyncHealth.OFFLINE_CACHED ->
            MaterialTheme.colorScheme.secondary
          else -> MaterialTheme.colorScheme.outline
        },
      label = "upstream_sync_indicator_color",
    )

  val badgeLabel =
    when {
      isRefreshing -> "Checking"
      syncStatus.health == UpstreamSyncHealth.FRESH -> "Healthy"
      syncStatus.health == UpstreamSyncHealth.STALE -> "Synced"
      syncStatus.health == UpstreamSyncHealth.OFFLINE_CACHED -> "Cached"
      else -> "Pending"
    }

  Surface(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(24.dp))
        .clickable { context.safeOpenUri(GITHUB_ACTIONS_URL) }
        .testTag("upstream_sync_status_card"),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier =
            Modifier.size(20.dp)
              .clip(CircleShape)
              .background(indicatorColor.copy(alpha = 0.18f)),
          contentAlignment = Alignment.Center,
        ) {
          Box(
            modifier =
              Modifier.size(9.dp)
                .clip(CircleShape)
                .background(indicatorColor),
          )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Text(
          text = "Upstream Sync Pipeline",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )

        Surface(
          shape = RoundedCornerShape(10.dp),
          color = indicatorColor.copy(alpha = 0.14f),
        ) {
          Text(
            text = badgeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = indicatorColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }

        IconButton(
          onClick = { refreshStatus() },
          enabled = !isRefreshing,
          modifier = Modifier.size(48.dp).testTag("upstream_sync_refresh_button"),
        ) {
          if (isRefreshing) {
            CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              strokeWidth = 2.dp,
              color = MaterialTheme.colorScheme.primary,
            )
          } else {
            Icon(
              painter = painterResource(R.drawable.refresh),
              contentDescription = "Refresh upstream sync status",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "Last successful upstream merge",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (syncStatus.formattedDateTime.isNotBlank()) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = syncStatus.formattedDateTime,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false),
            )
            if (syncStatus.relativeTime.isNotBlank()) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
              ) {
                Text(
                  text = syncStatus.relativeTime,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  fontWeight = FontWeight.Medium,
                  modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
              }
            }
          }
        } else {
          Text(
            text =
              if (isRefreshing) "Checking GitHub Actions…"
              else "No automated upstream merge recorded yet",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Spacer(modifier = Modifier.height(2.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            painter = painterResource(R.drawable.sync),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(15.dp),
          )
          val metaText =
            buildString {
              if (syncStatus.upstreamSha.isNotBlank()) {
                append("Upstream ")
                append(syncStatus.upstreamSha)
                append(" · ")
              }
              append("Daily 02:00 UTC")
            }
          Text(
            text = metaText,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Text(
          text = "View CI",
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}
