/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.Header
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import org.json.JSONArray
import org.json.JSONObject

internal data class AiTurn(val prompt: String, val reply: String)
internal data class AiReply(val message: String, val actions: JSONArray)
internal data class DeviceLogin(val url: String, val code: String)
internal class AiHttpError(val status: Int) : IOException()

internal class AiClient(
    private val client: Client,
    private val waitForPoll: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun test(connection: AiConnection) {
        val response = request(connection, "Reply with OK.", "Connection test")
        require(response.isNotBlank())
    }

    suspend fun chat(
        connection: AiConnection,
        context: AiContext,
        history: List<AiTurn>,
        prompt: String,
    ): AiReply {
        val input = JSONObject()
            .put("browser", context.data())
            .put("conversation", JSONArray(history.takeLast(6).map {
                JSONObject().put("user", it.prompt).put("assistant", it.reply.take(1500))
            }))
            .put("userRequest", prompt)
        val answer = request(connection, AiContext.instructions, input.toString()).trim()
        val text = answer.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        if (!text.startsWith("{")) return AiReply(answer, JSONArray())
        val doc = JSONObject(text)
        val message = doc.get("message") as String
        require(message.isNotBlank())
        return AiReply(message, doc.getJSONArray("actions"))
    }

    internal suspend fun request(connection: AiConnection, system: String, user: String): String {
        connection.validate()
        val headers = mutableListOf<Header>()
        val messages = JSONArray()
        val body = JSONObject().put("model", connection.model).put("stream", false)
        if (connection.provider == AiProvider.CLAUDE) {
            headers.add(Header("x-api-key", connection.key))
            headers.add(Header("anthropic-version", "2023-06-01"))
            body.put("system", system).put("max_tokens", 4096)
        } else {
            if (connection.key.isNotEmpty()) headers.add(Header("Authorization", "Bearer ${connection.key}"))
            messages.put(JSONObject().put("role", "system").put("content", system))
        }
        messages.put(JSONObject().put("role", "user").put("content", user))
        body.put("messages", messages)
        val response = post(connection.chatEndpoint, body.toString(), headers)
        return when (connection.provider) {
            AiProvider.CLAUDE -> {
                val content = response.getJSONArray("content")
                (0 until content.length()).map { content.getJSONObject(it) }
                    .filter { it.optString("type") == "text" }.joinToString("") { it.getString("text") }
            }
            AiProvider.OLLAMA -> response.getJSONObject("message").get("content") as String
            else -> response.getJSONArray("choices").getJSONObject(0).getJSONObject("message").get("content") as String
        }.also { require(it.isNotBlank()) }
    }

    suspend fun signIn(connection: AiConnection, show: (DeviceLogin) -> Unit): AiConnection {
        require(connection.provider.deviceLogin && connection.clientId.isNotBlank())
        require(validEndpoint(connection.endpoint, httpsOnly = true))
        require(validEndpoint(connection.deviceUrl, httpsOnly = true) && validEndpoint(connection.tokenUrl, httpsOnly = true))
        val device = form(connection.deviceUrl, "client_id" to connection.clientId, "scope" to connection.scope)
        val url = device.optString("verification_uri").ifEmpty { device.getString("verification_url") }
        require(validEndpoint(url, httpsOnly = true))
        val code = device.getString("device_code")
        val deadline = SystemClock.elapsedRealtime() + device.getLong("expires_in").coerceIn(1, 1800) * 1000
        var interval = device.optLong("interval", 5).coerceAtLeast(5)
        show(DeviceLogin(url, device.getString("user_code")))
        while (SystemClock.elapsedRealtime() < deadline) {
            waitForPoll(interval.coerceAtMost(1800) * 1000)
            if (SystemClock.elapsedRealtime() >= deadline) break
            val response = form(
                connection.tokenUrl,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                "client_id" to connection.clientId,
                "device_code" to code,
            )
            when (response.optString("error")) {
                "authorization_pending" -> continue
                "slow_down" -> interval += 5
                "" -> {
                    val key = response.get("access_token") as String
                    require(key.isNotBlank() && response.optString("token_type", "bearer").equals("bearer", true))
                    return connection.copy(key = key)
                }
                else -> throw IOException()
            }
        }
        throw IOException()
    }

    private suspend fun form(url: String, vararg fields: Pair<String, String>): JSONObject {
        val data = fields.joinToString("&") { (key, value) -> key + "=" + URLEncoder.encode(value, "UTF-8") }
        return post(url, data, emptyList(), oauth = true)
    }

    private suspend fun post(
        url: String,
        data: String,
        headers: List<Header>,
        oauth: Boolean = false,
    ): JSONObject = withContext(Dispatchers.IO) {
        require(data.length <= 2_000_000)
        val type = if (oauth) "application/x-www-form-urlencoded" else "application/json"
        val request = Request(
            url = url,
            method = Request.Method.POST,
            headers = MutableHeaders(headers + Header("Accept", "application/json") + Header("Content-Type", type)),
            body = Request.Body.fromString(data),
            connectTimeout = 15L to TimeUnit.SECONDS,
            readTimeout = 120L to TimeUnit.SECONDS,
            redirect = Request.Redirect.MANUAL,
            cookiePolicy = Request.CookiePolicy.OMIT,
            useCaches = false,
            private = true,
        )
        client.fetch(request).use { response ->
            if (response.status !in 200..299 && !(oauth && response.status == 400)) throw AiHttpError(response.status)
            val doc = response.body.useStream { stream ->
                val result = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val length = stream.read(buffer)
                    if (length < 0) break
                    require(result.size() + length <= 512 * 1024)
                    result.write(buffer, 0, length)
                }
                JSONObject(result.toString("UTF-8"))
            }
            if (response.status == 400 && !doc.has("error")) throw AiHttpError(response.status)
            doc
        }
    }
}
