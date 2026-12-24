package com.aigame

import com.aigame.speech.GeminiApi
import com.aigame.speech.GeminiException
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * GeminiApi מול שרת מזויף על המחשב. runBlocking ולא runTest: כאן הזמן
 * צריך להיות אמיתי — רשת, ביטול, ושרת שלא עונה.
 */
class GeminiApiTest {

    @Test
    fun `sends the model path and the key header`() {
        var path = ""
        var key: String? = null
        var sent = ""
        FakeGemini { exchange ->
            path = exchange.requestURI.path
            key = exchange.requestHeaders.getFirst("x-goog-api-key")
            sent = exchange.requestBody.readBytes().decodeToString()
            exchange.reply(200, """{"candidates":[]}""")
        }.use { server ->
            val answer = runBlocking { GeminiApi("k", server.baseUrl).generate("m", buildJsonObject { put("a", 1) }) }

            assertEquals("/v1beta/models/m:generateContent", path)
            assertEquals("k", key)
            assertEquals("""{"a":1}""", sent)
            assertEquals("""{"candidates":[]}""", answer.toString())
        }
    }

    /** בקשה גדולה (דקה של קול) נבנית כטקסט מראש, ונשלחת כמו שהיא — בלי לעבור שוב תו אחרי תו. */
    @Test
    fun `a body given as text is sent as is`() {
        var sent = ""
        FakeGemini { exchange ->
            sent = exchange.requestBody.readBytes().decodeToString()
            exchange.reply(200, """{"candidates":[]}""")
        }.use { server ->
            val answer = runBlocking { GeminiApi("k", server.baseUrl).generate("m", """{"a":"שלום"}""") }

            assertEquals("""{"a":"שלום"}""", sent)
            assertEquals("""{"candidates":[]}""", answer.toString())
        }
    }

    @Test
    fun `an error status becomes GeminiException with the server's message`() {
        FakeGemini { it.reply(429, """{"error":{"message":"quota"}}""") }.use { server ->
            val error = assertFailsWith<GeminiException> {
                runBlocking { GeminiApi("k", server.baseUrl).generate("m", JsonObject(emptyMap())) }
            }

            assertEquals(429, error.status)
            assertTrue("quota" in error.message.orEmpty(), error.message)
        }
    }

    /**
     * השרת מתחיל לענות ולא גומר. לא מספיק שהקורוטינה נגמרת — היא נגמרת גם אם
     * הבקשה ממשיכה ברקע. לכן בודקים שהשרת רואה את הלקוח מנתק.
     */
    @Test
    fun `cancelling the coroutine cancels the request`() {
        val arrived = CountDownLatch(1)
        val hungUp = CountDownLatch(1)
        FakeGemini { exchange ->
            exchange.sendResponseHeaders(200, 0) // אורך לא ידוע: התשובה נשלחת בחתיכות
            arrived.countDown()
            try {
                repeat(500) { // עד 10 שניות
                    exchange.responseBody.write(' '.code)
                    exchange.responseBody.flush()
                    Thread.sleep(20)
                }
            } catch (_: IOException) {
                hungUp.countDown() // הלקוח סגר את החיבור
            }
        }.use { server ->
            runBlocking {
                val call = launch(Dispatchers.IO) { GeminiApi("k", server.baseUrl).generate("m", JsonObject(emptyMap())) }
                assertTrue(withContext(Dispatchers.IO) { arrived.await(5, TimeUnit.SECONDS) }, "הבקשה לא הגיעה לשרת")

                call.cancel()
                withTimeout(2_000) { call.join() }
            }
            assertTrue(hungUp.await(2, TimeUnit.SECONDS), "הקורוטינה בוטלה, אבל הבקשה ממשיכה לרוץ")
        }
    }

    @Test
    fun `a dead server - an exception, not a hang`() {
        val closedPort = ServerSocket(0).use { it.localPort }

        assertFailsWith<IOException> {
            runBlocking {
                withTimeout(6_000) { GeminiApi("k", "http://127.0.0.1:$closedPort/v1beta/models").generate("m", JsonObject(emptyMap())) }
            }
        }
    }
}

/** שרת HTTP אמיתי על פורט פנוי. כל בקשה רצה ב-thread משלה, כדי ששרת שלא עונה לא יתקע את הסגירה. */
internal class FakeGemini(handle: (HttpExchange) -> Unit) : AutoCloseable {
    private val threads = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = threads
        createContext("/") { exchange -> exchange.use(handle) }
        start()
    }

    val baseUrl = "http://127.0.0.1:${server.address.port}/v1beta/models"

    override fun close() {
        server.stop(0)
        threads.shutdownNow()
    }
}

internal fun HttpExchange.reply(status: Int, body: String) {
    val bytes = body.encodeToByteArray()
    sendResponseHeaders(status, bytes.size.toLong())
    responseBody.write(bytes)
}
