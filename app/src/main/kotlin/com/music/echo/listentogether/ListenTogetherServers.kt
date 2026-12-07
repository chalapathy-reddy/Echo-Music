package echo.music.iad1tya.listentogether

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class ListenTogetherServer(
  val name: String,
  val url: String,
  val location: String,
  val operator: String,
)

class ListenTogetherServerStore(
  private val fetcher: suspend () -> ListenTogetherServer?,
) {
  private val _servers = MutableStateFlow(ListenTogetherServers.FALLBACK_SERVERS)

  val serversFlow: StateFlow<List<ListenTogetherServer>> = _servers

  val servers: List<ListenTogetherServer>
    get() = _servers.value

  val defaultServerUrl: String
    get() = servers.first().url

  fun findByUrl(url: String): ListenTogetherServer? {
    if (url.isBlank()) return null
    val normalized = ListenTogetherServers.normalizeServerUrl(url)
    return servers.firstOrNull {
      it.url == url || ListenTogetherServers.normalizeServerUrl(it.url) == normalized
    }
  }

  suspend fun refresh() {
    try {
      val remoteServer = fetcher()
      if (remoteServer != null) {
        _servers.value = listOf(remoteServer)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      // Keep fallback servers on refresh failure
    }
  }
}

object ListenTogetherServers {
  private const val SERVER_JSON_URL =
    "https://raw.githubusercontent.com/EchoMusicApp/Echo-Music/refs/heads/main/app/server.json"
  private const val DEFAULT_PARSED_NAME = "Hugging Face Sync"
  private const val DEFAULT_PARSED_URL = "wss://devilmi-vivi-music-listen-together.hf.space"
  private const val DEFAULT_PARSED_LOCATION = "Global - VIVIDH"

  val FALLBACK_SERVERS: List<ListenTogetherServer> =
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

  private val defaultHttpClient: OkHttpClient by lazy { OkHttpClient() }

  private val _servers = MutableStateFlow(FALLBACK_SERVERS)

  val serversFlow: StateFlow<List<ListenTogetherServer>> = _servers

  val servers: List<ListenTogetherServer>
    get() = _servers.value

  init {
    GlobalScope.launch(Dispatchers.IO) {
      try {
        val fetched = fetchServer() ?: return@launch
        val remoteServer =
          fetched.copy(
            url = normalizeServerUrl(fetched.url),
            operator = fetched.operator.ifBlank { "Echo" },
          )
        val merged =
          buildList {
              add(remoteServer)
              addAll(FALLBACK_SERVERS)
            }
            .distinctBy { normalizeServerUrl(it.url) }
        _servers.value = merged
      } catch (_: Exception) {
        // Built-in primary and fallback servers remain available
      }
    }
  }

  fun parseServer(jsonString: String): ListenTogetherServer? {
    val trimmed = jsonString.trim()
    if (trimmed.isEmpty()) return null
    val jsonObject =
      try {
        Json.parseToJsonElement(trimmed) as? JsonObject ?: return null
      } catch (_: Exception) {
        return null
      }

    val name =
      (jsonObject["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: DEFAULT_PARSED_NAME
    val url =
      (jsonObject["serverUrl"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: DEFAULT_PARSED_URL
    val location =
      (jsonObject["region"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: DEFAULT_PARSED_LOCATION

    return ListenTogetherServer(
      name = name,
      url = url,
      location = location,
      operator = "",
    )
  }

  fun fetchServer(
    client: OkHttpClient = defaultHttpClient,
    url: String = SERVER_JSON_URL,
  ): ListenTogetherServer? {
    val request = Request.Builder().url(url).build()
    return client.newCall(request).execute().use { response ->
      if (!response.isSuccessful) return@use null
      response.body?.string()?.let(::parseServer)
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
    if (url.isBlank()) return null
    val normalized = normalizeServerUrl(url)
    return servers.firstOrNull {
      it.url == url || normalizeServerUrl(it.url) == normalized
    }
  }
}
