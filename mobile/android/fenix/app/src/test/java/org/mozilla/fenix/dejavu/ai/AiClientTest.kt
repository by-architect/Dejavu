/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import kotlinx.coroutines.runBlocking
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.Response
import mozilla.components.support.test.robolectric.testContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AiClientTest {
    private class FakeClient(private val reply: String, private val status: Int = 200) : Client() {
        lateinit var last: Request
        lateinit var body: JSONObject
        override fun fetch(request: Request): Response {
            last = request
            body = JSONObject(requireNotNull(request.body).useStream { it.bufferedReader().readText() })
            return Response(request.url, status, MutableHeaders(), Response.Body(reply.byteInputStream()))
        }
    }

    @Test
    fun `compatible providers use bearer auth and never forward credentials on redirects`() = runBlocking {
        val fake = FakeClient("""{"choices":[{"message":{"content":"OK"}}]}""")
        for (provider in AiProvider.entries - setOf(AiProvider.CLAUDE, AiProvider.OLLAMA)) {
            val connection = AiConnection(
                provider,
                endpoint = provider.endpoint.ifEmpty { "https://example.org/v1/chat/completions" },
                model = "model",
                key = "sample",
            )
            AiClient(fake).test(connection)
            assertEquals(connection.endpoint, fake.last.url)
            assertEquals(Request.Redirect.MANUAL, fake.last.redirect)
            assertEquals(Request.CookiePolicy.OMIT, fake.last.cookiePolicy)
            assertTrue(fake.last.private)
            assertFalse(fake.last.useCaches)
            assertEquals("Bearer sample", fake.last.headers?.get("Authorization"))
            assertEquals("model", fake.body.getString("model"))
            assertFalse("sample" in fake.body.toString())
            assertFalse("browser" in fake.body.toString())
        }
    }

    @Test
    fun `CLIProxyAPI accepts a server address or version root and preserves custom paths`() = runBlocking {
        val fake = FakeClient("""{"choices":[{"message":{"content":"OK"}}]}""")
        val server = "http://192.168.0.10:8317"
        val connection = AiConnection(AiProvider.PROXY, model = "test", key = "sample")
        for (suffix in listOf("", "/", "/v1", "/v1/", "/v1/chat/completions")) {
            AiClient(fake).test(connection.copy(endpoint = server + suffix))
            assertEquals("$server/v1/chat/completions", fake.last.url)
        }
        val custom = "https://example.org/custom/chat"
        AiClient(fake).test(connection.copy(endpoint = custom))
        assertEquals(custom, fake.last.url)
        for (url in listOf("http://example.org", "http://local-proxy:8317/", "$server?secret=bad")) {
            assertTrue(runCatching { AiClient(fake).test(connection.copy(endpoint = url)) }.isFailure)
            assertEquals(custom, fake.last.url)
        }
    }

    @Test
    fun `Claude uses Messages and its own auth headers`() = runBlocking {
        val fake = FakeClient("""{"content":[{"type":"text","text":"OK"}]}""")
        val answer = AiClient(fake).request(AiConnection(AiProvider.CLAUDE, key = "sample"), "rules", "ask")
        assertEquals("OK", answer)
        assertEquals("sample", fake.last.headers?.get("x-api-key"))
        assertEquals("2023-06-01", fake.last.headers?.get("anthropic-version"))
        assertNull(fake.last.headers?.get("Authorization"))
        assertEquals("rules", fake.body.getString("system"))
        assertEquals(1, fake.body.getJSONArray("messages").length())
    }

    @Test
    fun `Ollama can run without a key and a reply is only a proposal`() = runBlocking {
        val fake = FakeClient(
            """{"message":{"content":"{\"message\":\"Group?\",\"actions\":[{\"op\":\"createFolder\",\"workspace\":\"w0\",\"name\":\"Books\"}]}"}}""",
        )
        val state = WorkspaceState(
            listOf(Workspace("home", "Home", createdAt = 1, updatedAt = 1)), emptyList(), "home", emptyMap(),
        )
        val snapshot = AiSnapshot(state, emptyList(), emptyList(), emptyMap(), null)
        val context = AiContext(snapshot, emptyMap())
        val reply = AiClient(fake).chat(AiConnection(AiProvider.OLLAMA), context, emptyList(), "Organize")
        assertNull(fake.last.headers?.get("Authorization"))
        assertFalse(fake.body.getBoolean("stream"))
        assertEquals("Group?", reply.message)
        val preview = AiPreview(context, testContext::getString)
        assertEquals("Books", preview.plan(reply.actions)?.after?.state?.pins?.single()?.title)
        assertTrue(snapshot.state.pins.isEmpty())
    }

    @Test
    fun `a changed address never inherits an existing credential`() {
        val saved = AiConnection(AiProvider.PROXY, model = "test", key = "sample")
        assertEquals(saved, AiConnection.read(saved.json()))
        assertEquals("", saved.changeEndpoint("https://elsewhere.example/chat").key)
        assertTrue(validEndpoint("http://192.168.0.123:1234/api/chat"))
        assertFalse(validEndpoint("http://192.168.0.123:1234/api/chat", httpsOnly = true))
        listOf("http://example.com", "file:///local", "https://user:pass@server.com", "https://server.com?key=bad")
            .forEach { assertFalse(it, validEndpoint(it)) }
    }

    @Test
    fun `invalid responses and redirects fail before a plan can be built`() = runBlocking {
        for (status in listOf(200, 302, 401, 429, 500)) {
            val fake = FakeClient("bad", status)
            val result = runCatching { AiClient(fake).test(AiConnection(AiProvider.OLLAMA)) }
            assertTrue(result.isFailure)
            if (status != 200) assertEquals(status, (result.exceptionOrNull() as AiHttpError).status)
        }
    }

    @Test
    fun `OAuth waits for the user and respects device login slow down replies`() = runBlocking {
        val profile = AiConnection(AiProvider.GITHUB, clientId = "registered")
        val replies = ArrayDeque(
            listOf(
                """{"verification_uri":"https://github.com/login/device","user_code":"ABCD","device_code":"code","expires_in":900}""",
                """{"error":"authorization_pending"}""",
                """{"error":"slow_down"}""",
                """{"access_token":"sample","token_type":"bearer"}""",
            ),
        )
        val fake = object : Client() {
            override fun fetch(request: Request): Response {
                val initial = replies.size == 4
                assertEquals(if (initial) profile.deviceUrl else profile.tokenUrl, request.url)
                val form = requireNotNull(request.body).useStream { it.bufferedReader().readText() }
                assertTrue("client_id=registered" in form)
                assertEquals(!initial, "device_code=code" in form)
                assertNull(request.headers?.get("Authorization"))
                val status = if (replies.size in 2..3) 400 else 200
                return Response(request.url, status, MutableHeaders(), Response.Body(replies.removeFirst().byteInputStream()))
            }
        }
        val waits = mutableListOf<Long>()
        val signedIn = AiClient(fake) { waits.add(it) }.signIn(profile) {
            assertEquals(DeviceLogin("https://github.com/login/device", "ABCD"), it)
        }
        assertEquals(listOf(5000L, 5000L, 10000L), waits)
        assertEquals("sample", signedIn.key)
        assertTrue(replies.isEmpty())
    }
}
