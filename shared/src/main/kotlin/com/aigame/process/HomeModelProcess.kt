package com.aigame.process

import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.LlmClient
import com.aiagent.lib.llm.LlmSendException
import com.aiagent.lib.llm.ModelTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import kotlin.time.measureTimedValue

private val log = LoggerFactory.getLogger("HomeModelProcess")

// ============================================================
//  בהפעלה: שואל את המודל הביתי (LOCAL_LLM_URL) שאלה אחת קצרה, וכותב ביומן
//  אם הוא עונה. ה-IP שלו משתנה והמחשב לפעמים כבוי — עדיף לדעת בהתחלה.
//
//  שאלה אמיתית, ולא רק "השרת חי": ככה נבדקים גם הכתובת, גם ההרשאות של
//  אנדרואיד וגם שם המודל — והמודל כבר נטען לכרטיס המסך (יכול לקחת חצי דקה).
//
//  לא עונה — המשחק ממשיך כרגיל בלעדיו.
// ============================================================

class HomeModelProcess(scope: CoroutineScope, private val model: LlmClient?) : AppProcess(scope) {

    override fun CoroutineScope.onStart() {
        launch { answers() }
    }

    internal suspend fun answers(): Boolean {
        if (model == null) return false
        return try {
            val (_, took) = measureTimedValue {
                model.sendMessage("home-check", "ענה במילה אחת.", listOf(AgentHistory.UserInput("אתה כאן?")), emptyList(), ModelTier.FAST)
            }
            log.info("המודל הביתי עונה ({}, {} ms)", model.modelNameFor(ModelTier.FAST), took.inWholeMilliseconds)
            true
        } catch (e: LlmSendException) {
            log.warn("המודל הביתי לא עונה — לבדוק ש-Ollama פועל ושהכתובת ב-.env נכונה: {}", e.errorMessage)
            false
        }
    }
}
