package com.aigame.speech

import com.aiagent.lib.llm.Ipv4FirstDns
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.slf4j.LoggerFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

// ============================================================
//  לקוח קטן ל-Gemini API (המפתח מ-Google AI Studio). משרת גם את
//  ההקראה וגם את השמיעה.
//
//  OkHttp ולא java.net.http: הוא רץ גם באנדרואיד, ו-java.net.http לא.
//  (אותה גרסה ש-anthropic-java כבר מביא.)
//
//  המפתח עובר ב-header ולא ב-?key= בכתובת: כתובות נכתבות ללוגים,
//  headers לא.
// ============================================================

private val log = LoggerFactory.getLogger("GeminiApi")

private val JSON = "application/json; charset=utf-8".toMediaType()

class GeminiApi(
    private val apiKey: String,
    private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta/models",
) {

    private val http = OkHttpClient.Builder()
        // רשת עם IPv6 שבור: בלי זה כל חיבור חדש מאנדרואיד מחכה 5 שניות לכתובת שלא עונה.
        .dns(Ipv4FirstDns)
        .connectTimeout(5, TimeUnit.SECONDS)
        // מודל Pro מפיק משפט ארוך בעד כמה עשרות שניות. ברירת המחדל של OkHttp
        // לקריאה היא 10 שניות — קצרה מדי.
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    /** generateContent של [model]. */
    suspend fun generate(model: String, body: JsonObject): JsonObject = generate(model, body.toString())

    /** אותו דבר, עם גוף שכבר נכתב כטקסט JSON — לבקשה גדולה, שלא תעבור שוב תו אחרי תו (ראו GeminiSpeechToText). */
    suspend fun generate(model: String, body: String): JsonObject {
        val request = Request.Builder()
            .url("$baseUrl/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toRequestBody(JSON))
            .build()
        val (status, text) = send(request)
        if (status !in 200..299) throw GeminiException(status, errorMessage(text))
        return Json.parseToJsonElement(text).jsonObject
    }

    /**
     * enqueue: OkHttp מחכה לתשובה ב-thread משלו, והקורוטינה לא תופסת thread בינתיים.
     * ביטול הקורוטינה מבטל גם את הקריאה. תשובה שמגיעה אחרי הביטול — נזרקת.
     */
    private suspend fun send(request: Request): Pair<Int, String> = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resumeWith(runCatching { response.use { it.code to it.body?.string().orEmpty() } })
            }
        })
    }

    /** גוגל עוטפת שגיאות ב-{"error":{"message":...}}. */
    private fun errorMessage(body: String): String =
        runCatching { Json.parseToJsonElement(body).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.content }
            .getOrDefault(body.take(300))
}

class GeminiException(val status: Int, message: String) : Exception("Gemini $status: $message")

/**
 * לכל מודל יש מכסות משלו — לדקה וליום (בחינם, ב-gemini-3.8-flash-tts: 100 בקשות ביום).
 * נגמרה אחת מהן — 429 — מנסים את הבא. הדחייה לוקחת רבע שנייה, אז לא שווה לזכור
 * מי נגמר. שגיאה אחרת עוצרת מיד: היא לא תיפתר במודל אחר.
 */
internal suspend fun <T> withQuotaFallback(models: List<String>, call: suspend (model: String) -> T): T {
    var exhausted: GeminiException? = null
    for (model in models) {
        try {
            return call(model)
        } catch (e: GeminiException) {
            if (e.status != 429) throw e
            log.warn("{}: יותר מדי בקשות, לדקה או ליום — עוברים למודל הבא", model)
            exhausted = e
        }
    }
    throw checkNotNull(exhausted) { "אין מודלים לנסות" }
}

/** החלקים של התשובה הראשונה — שם נמצא הטקסט או האודיו. */
internal fun partsOf(response: JsonObject): List<JsonObject> =
    response["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
        ?.get("content")?.jsonObject
        ?.get("parts")?.jsonArray
        ?.map { it.jsonObject }
        .orEmpty()
