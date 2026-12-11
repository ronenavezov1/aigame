package com.aigame.orchestrator

import com.aigame.brain.HostOutput
import com.aigame.speech.SpeechStyle
import com.aigame.state.Expression

/** אוסף את מה שהפעולות של הסוכן ביקשו במהלך תור אחד. נבנה לכל תור ונזרק בסופו. */
class HostOutputBuilder {
    var expression: Expression = Expression.NEUTRAL
    var style: SpeechStyle = SpeechStyle()
    var speaker: String? = null

    fun build(speech: String) = HostOutput(speech, expression, style, speaker)
}
