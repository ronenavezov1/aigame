package com.aigame

import com.aigame.speech.GeminiApi
import com.aigame.speech.GeminiSpeechToText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** מה שנשלח למודל התמלול. */
class GeminiSpeechToTextTest {

    private val stt = GeminiSpeechToText(GeminiApi("לא בשימוש"))

    private fun sent(model: String, instruction: String, wav: ByteArray): JsonObject =
        Json.parseToJsonElement(stt.request(model, instruction, wav)).jsonObject

    @Test
    fun `generation 3 thinks low - the backup model gets no thinking level it does not know`() {
        val new = sent("gemini-3.8-flash", "תמלל", byteArrayOf(1))
        val backup = sent("gemini-2.5-flash", "תמלל", byteArrayOf(1))

        assertEquals("{\"thinkingConfig\":{\"thinkingLevel\":\"low\"}}", new["generationConfig"].toString())
        assertFalse("generationConfig" in backup)
    }

    @Test
    fun `the instruction and the recording arrive intact`() {
        val instruction = "תמלל \"במדויק\"\nשמות: רוני\\דנה"
        val wav = ByteArray(1000) { it.toByte() }

        val parts = sent("gemini-3.8-flash", instruction, wav)["contents"]!!.jsonArray.single().jsonObject["parts"]!!.jsonArray

        assertEquals(instruction, parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        val audio = parts[1].jsonObject["inlineData"]!!.jsonObject
        assertEquals("audio/wav", audio["mimeType"]!!.jsonPrimitive.content)
        assertEquals(Base64.getEncoder().encodeToString(wav), audio["data"]!!.jsonPrimitive.content)
    }
}
