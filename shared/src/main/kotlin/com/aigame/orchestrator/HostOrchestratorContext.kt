package com.aigame.orchestrator

import com.aigame.brain.AgentMemory
import com.aigame.objects.HostExamples

/**
 * כל מה שהסוכן מקבל מבחוץ — ואין לו שום דבר אחר. הוא רץ כמו בארגז חול:
 * בלי גישה לקבצים, ל-state או לעולם. הזיכרון והכתיבה אליו — AgentMemory,
 * וה-LLM-ים והדוגמאות — הכל נותן HostProcess, שבונה את הסוכן בכל תור.
 */
interface HostOrchestratorContext : AgentMemory {
    val llms: Llms

    /** הדוגמאות שכתבת לו: השם שלו, משימות, ומשפטים וסלנג באופי שלו. */
    val examples: HostExamples
}
