package echo.music.iad1tya.listentogether

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class ListenTogetherServer(
  val name: String,
  val url: String,
  val location: String,
  val operator: String,
)

object ListenTogetherServers {
  private const val SERVER_JSON_URL =
    "https://raw.githubusercontent.com/EchoMusicApp/Echo-Music/refs/heads/main/app/server.json"

  private val builtInServers: List<ListenTogetherServer> =
    listOf(
      ListenTogetherServer(
        name = "Metrolist Primary",
        url = "wss://metroserverx.meowery.eu/ws",
        location = "Poland",
        operator = "Metrolist",
      ),
      ListenTogetherServer(
        name = "Metrolist Secondary",
        url = "wss://metroserver.meowery.eu/ws",
        location = "Europe",
        operator = "Metrolist",
      ),
      ListenTogetherServer(
        name = "Community Fallback",
        url = "wss://devilmi-vivi-music-listen-together.hf.space/ws",
        location = "Global",
        operator = "Hugging Face",
      ),
    )

  private val _servers = MutableStateFlow(builtInServers)

  val serversFlow: StateFlow<List<ListenTogetherServer>> = _servers

  val servers: List<ListenTogetherServer>
    get() = _servers.value

  init {
    GlobalScope.launch(Dispatchers.IO) {
      try {
        val client = okhttp3.OkHttpClient()
        val request = okhttp3.Request.Builder().url(SERVER_JSON_URL).build()
        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) return@use
          response.body?.string()?.let { jsonString ->
            val jsonObject = Json.parseToJsonElement(jsonString).jsonObject
            val rawUrl = jsonObject["serverUrl"]?.jsonPrimitive?.content?.trim()
            if (!rawUrl.isNullOrBlank()) {
              val normalizedUrl = normalizeServerUrl(rawUrl)
              val name = jsonObject["name"]?.jsonPrimitive?.content?.trim().orEmpty()
              val region = jsonObject["region"]?.jsonPrimitive?.content?.trim().orEmpty()
              val remoteServer =
                ListenTogetherServer(
                  name = name.ifBlank { "Echo Default Server" },
                  url = normalizedUrl,
                  location = region.ifBlank { "Global" },
                  operator = "Echo",
                )
              val merged =
                buildList {
                    add(remoteServer)
                    addAll(builtInServers)
                  }
                  .distinctBy { normalizeServerUrl(it.url) }
              _servers.value = merged
            }
          }
        }
      } catch (_: Exception) {
        // Built-in primary and fallback servers remain available
      }
    }
  }

  val defaultServerUrl: String
    get() = servers.first().url

  fun normalizeServerUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return defaultServerUrl
    val withScheme =
      when {
        trimmed.startsWith("wss://", ignoreCase = true) ||
          trimmed.startsWith("ws://", ignoreCase = true) -> trimmed
        trimmed.startsWith("https://", ignoreCase = true) -> "wss://${trimmed.substring(8)}"
        trimmed.startsWith("http://", ignoreCase = true) -> "ws://${trimmed.substring(7)}"
        else -> "wss://$trimmed"
      }
    val withoutTrailingSlash = withScheme.trimEnd('/')
    val schemeEnd = withoutTrailingSlash.indexOf("://")
    val firstPathSlash =
      if (schemeEnd >= 0) withoutTrailingSlash.indexOf('/', startIndex = schemeEnd + 3) else -1
    return if (firstPathSlash == -1) {
      "$withoutTrailingSlash/ws"
    } else {
      withoutTrailingSlash
    }
  }

  fun getFailoverCandidates(preferredUrl: String): List<String> {
    val normalizedPreferred = normalizeServerUrl(preferredUrl)
    return buildList {
        add(normalizedPreferred)
        servers.forEach { add(normalizeServerUrl(it.url)) }
      }
      .distinct()
  }

  fun buildInviteBaseUrl(wsUrl: String): String {
    val normalized = normalizeServerUrl(wsUrl)
    val httpUrl =
      when {
        normalized.startsWith("wss://", ignoreCase = true) -> "https://${normalized.substring(6)}"
        normalized.startsWith("ws://", ignoreCase = true) -> "http://${normalized.substring(5)}"
        else -> "https://$normalized"
      }
    return httpUrl.removeSuffix("/ws").trimEnd('/')
  }

  fun findByUrl(url: String): ListenTogetherServer? {
    val normalized = normalizeServerUrl(url)
    return servers.firstOrNull { normalizeServerUrl(it.url) == normalized }
  }
}
