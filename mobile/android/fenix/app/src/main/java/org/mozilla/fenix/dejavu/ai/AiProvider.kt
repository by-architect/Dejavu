/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import android.content.Context
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.lib.dataprotect.SecureAbove22Preferences
import org.json.JSONArray
import org.json.JSONObject

internal enum class AiProvider(
    val label: String,
    val endpoint: String,
    val model: String = "",
    val editable: Boolean = false,
) {
    OPENAI("OpenAI · ChatGPT models", "https://api.openai.com/v1/chat/completions", "gpt-4.1-mini"),
    CLAUDE("Anthropic · Claude", "https://api.anthropic.com/v1/messages", "claude-sonnet-4-6"),
    PROXY("CLIProxyAPI", "http://127.0.0.1:8317/v1/chat/completions", editable = true),
    COMPATIBLE("OpenAI compatible", "", editable = true),
    OLLAMA("Ollama", "http://127.0.0.1:11434/api/chat", "llama3.2", true),
    ANYTHING("AnythingLLM", "http://127.0.0.1:3001/api/v1/openai/chat/completions", editable = true),
    STUDIO("LM Studio", "http://127.0.0.1:1234/v1/chat/completions", editable = true),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1/chat/completions"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"),
    GITHUB("GitHub Models", "https://models.github.ai/inference/chat/completions", "openai/gpt-4.1-mini"),
    ;

    val deviceLogin get() = this == GITHUB || this == COMPATIBLE || this == PROXY
}

internal data class AiConnection(
    val provider: AiProvider,
    val id: String = UUID.randomUUID().toString(),
    val endpoint: String = provider.endpoint,
    val model: String = provider.model,
    val key: String = "",
    val clientId: String = "",
    val deviceUrl: String = if (provider == AiProvider.GITHUB) "https://github.com/login/device/code" else "",
    val tokenUrl: String = if (provider == AiProvider.GITHUB) "https://github.com/login/oauth/access_token" else "",
    val scope: String = if (provider == AiProvider.GITHUB) "models:read" else "",
) {
    override fun toString() = provider.label

    val chatEndpoint: String
        get() {
            if (provider != AiProvider.PROXY) return endpoint
            return when (URI(endpoint).rawPath) {
                "", "/" -> endpoint.trimEnd('/') + "/v1/chat/completions"
                "/v1", "/v1/" -> endpoint.trimEnd('/') + "/chat/completions"
                else -> endpoint
            }
        }

    fun validate() {
        require(provider.editable || endpoint == provider.endpoint)
        require(validEndpoint(endpoint))
        require(model.isNotBlank() && model.length <= 200)
        require(key.none { it.isWhitespace() || it.isISOControl() })
        require(key.isNotBlank() || provider.editable)
    }

    fun changeEndpoint(url: String) = if (url == endpoint) this else copy(endpoint = url, key = "")

    fun json(): JSONObject = JSONObject().put("provider", provider.name).put("id", id)
        .put("endpoint", endpoint).put("model", model).put("key", key)
        .put("client", clientId).put("device", deviceUrl).put("token", tokenUrl).put("scope", scope)

    companion object {
        fun read(doc: JSONObject) = AiConnection(
            AiProvider.valueOf(doc.getString("provider")), doc.getString("id"), doc.getString("endpoint"),
            doc.getString("model"), doc.getString("key"), doc.optString("client"), doc.optString("device"),
            doc.optString("token"), doc.optString("scope"),
        )
    }
}

internal fun validEndpoint(address: String, httpsOnly: Boolean = false): Boolean = runCatching {
    val uri = URI(address)
    val host = requireNotNull(uri.host)
    require(uri.userInfo == null && uri.rawQuery == null && uri.fragment == null)
    require(uri.port == -1 || uri.port in 1..65535)
    if (uri.scheme == "https") return@runCatching true
    require(uri.scheme == "http" && !httpsOnly)
    if (host == "localhost" || host == "[::1]") return@runCatching true
    val ip = host.split('.').map { part ->
        part.toInt().also { require(it in 0..255 && part == it.toString()) }
    }
    ip.size == 4 && (ip[0] == 127 || ip[0] == 10 || ip[0] == 192 && ip[1] == 168 ||
        ip[0] == 172 && ip[1] in 16..31)
}.getOrDefault(false)

internal class AiConnections(context: Context) {
    private val app = context.applicationContext
    private val secrets by lazy { SecureAbove22Preferences(app, SECRETS_NAME) }

    suspend fun load(): List<AiConnection> = withContext(Dispatchers.IO) {
        val entries = JSONArray(secrets.getString("connections") ?: "[]")
        List(entries.length()) { AiConnection.read(entries.getJSONObject(it)) }
    }

    suspend fun save(entries: List<AiConnection>) = withContext(Dispatchers.IO) {
        entries.forEach { it.validate() }
        val json = JSONArray(entries.map { it.json() }).toString()
        check(secrets.putStringAndCommit("connections", json))
        check(secrets.getString("connections") == json)
    }

    companion object {
        private const val SECRETS_NAME = "dejavu_ai"
    }
}
