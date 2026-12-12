package com.aigame.view

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aigame.viewmodel.EveningEvent
import com.aigame.viewmodel.EveningUi

/**
 * הערב (🌙 / F1): להקליד במקום לדבר, להעיר את המארח, לראות מי פה ומה קורה,
 * את השעון המעורר — ולהתחיל ערב חדש.
 */
@Composable
fun EveningPanel(state: EveningUi, onEvent: (EveningEvent) -> Unit, modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    val send = {
        if (text.isNotBlank()) onEvent(EveningEvent.Typed(text))
        text = ""
    }

    Surface(
        modifier = modifier.width(420.dp).fillMaxHeight().padding(16.dp),
        color = Color(0xF01A1A24),
        // טקסט בהיר: בלי זה הוא יוצא שחור על הרקע הכהה.
        contentColor = Color(0xFFE8EAF0),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("🌙 ערב · F1", style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("להגיד למארח") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                    if (e.key == Key.Enter && e.type == KeyEventType.KeyDown) { send(); true } else false
                },
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = send) { Text("שלח") }
                OutlinedButton(onClick = { onEvent(EveningEvent.WakeNow) }) { Text("העֵר אותו") }
            }

            Text("כאן הערב: " + state.present.ifEmpty { listOf("אף אחד עדיין") }.joinToString(", "))
            Text("התעוררות הבאה: ${state.nextWake ?: "—"}")
            WakeRange(state, onEvent)
            RoomListening(state, onEvent)

            // מה שהסוכן המקשיב שמר הערב — החדש למעלה. המארח רואה אותם, ויכול להזכיר.
            Text("רגעים", style = MaterialTheme.typography.titleSmall)
            if (state.moments.isEmpty()) {
                Text("עוד אין. מה ששווה לזכור מהחדר יופיע כאן.", fontSize = 13.sp, color = Color(0xFF7A7F8C))
            }
            state.moments.forEach { Text(it, fontSize = 13.sp, color = Color(0xFFB8BCC8)) }

            Text("יומן", style = MaterialTheme.typography.titleSmall)
            state.recent.forEach { Text(it, fontSize = 13.sp, color = Color(0xFFB8BCC8)) }

            NewEvening(onEvent)
        }
    }
}

/**
 * "מתעורר כל [ ] עד [ ] דקות [שמור]". השדות מתחילים מהטווח שפועל. "שמור" לחיץ רק כששניהם
 * מספרים (לפחות 1); הטווח נשמר ב-party.json ותופס מיד.
 */
@Composable
private fun WakeRange(state: EveningUi, onEvent: (EveningEvent) -> Unit) {
    var min by remember(state.wakeMinMinutes) { mutableStateOf(state.wakeMinMinutes.toString()) }
    var max by remember(state.wakeMaxMinutes) { mutableStateOf(state.wakeMaxMinutes.toString()) }
    val minMinutes = min.toIntOrNull()?.takeIf { it >= 1 }
    val maxMinutes = max.toIntOrNull()?.takeIf { it >= 1 }

    // צפוף בכוונה: הפאנל ברוחב 420dp, ובטאבלט "שמור" נשבר לשתי שורות.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("מתעורר כל")
        MinutesField(min) { min = it }
        Text("עד")
        MinutesField(max) { max = it }
        Text("דקות")
        Button(
            onClick = { if (minMinutes != null && maxMinutes != null) onEvent(EveningEvent.SetWakeRange(minMinutes, maxMinutes)) },
            enabled = minMinutes != null && maxMinutes != null,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) { Text("שמור", maxLines = 1, softWrap = false) }
    }
}

/**
 * "👂 הקשבה לחדר [מתג]", "סבב הקשבה כל [ ] דקות [שמור]", "השכמה מהחדר כל [ ] דקות [שמור]" ו"רגע לזכור
 * כל [ ] דקות [שמור]". המתג תופס מיד — כבוי: שום דבר נוסף לא יוצא מהמכשיר. הסבב — כל כמה זמן הסוכן המאזין
 * עובר על מה שנשמע, מהסבב הבא. ההשכמה — לכל היותר פעם בכמה דקות הוא מעיר את המארח (פנייה ישירה אליו — תמיד).
 * הרגע — כמה דקות לפחות בין רגע לרגע שהוא שומר, שהרגעים לא יתפוצצו. הכל נשמר ב-party.json.
 */
@Composable
private fun RoomListening(state: EveningUi, onEvent: (EveningEvent) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("👂 הקשבה לחדר")
        Switch(checked = state.roomListening, onCheckedChange = { onEvent(EveningEvent.SetRoomListening(it)) })
    }

    var minutes by remember(state.roomPassMinutes) { mutableStateOf(state.roomPassMinutes.toString()) }
    val passMinutes = minutes.toIntOrNull()?.takeIf { it >= 1 }
    // קצר בכוונה, כמו שורת ההתעוררות: הפאנל ברוחב 420dp.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("סבב הקשבה כל")
        MinutesField(minutes) { minutes = it }
        Text("דקות")
        Button(
            onClick = { passMinutes?.let { onEvent(EveningEvent.SetRoomPassMinutes(it)) } },
            enabled = passMinutes != null,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) { Text("שמור", maxLines = 1, softWrap = false) }
    }

    var wake by remember(state.roomWakeMinutes) { mutableStateOf(state.roomWakeMinutes.toString()) }
    val wakeMinutes = wake.toIntOrNull()?.takeIf { it >= 1 }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("השכמה מהחדר כל")
        MinutesField(wake) { wake = it }
        Text("דקות")
        Button(
            onClick = { wakeMinutes?.let { onEvent(EveningEvent.SetRoomWakeMinutes(it)) } },
            enabled = wakeMinutes != null,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) { Text("שמור", maxLines = 1, softWrap = false) }
    }

    var moment by remember(state.roomMomentMinutes) { mutableStateOf(state.roomMomentMinutes.toString()) }
    val momentMinutes = moment.toIntOrNull()?.takeIf { it >= 1 }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("רגע לזכור כל")
        MinutesField(moment) { moment = it }
        Text("דקות")
        Button(
            onClick = { momentMinutes?.let { onEvent(EveningEvent.SetRoomMomentMinutes(it)) } },
            enabled = momentMinutes != null,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) { Text("שמור", maxLines = 1, softWrap = false) }
    }
}

/** שדה של דקות: ספרות בלבד, עד שלוש. */
@Composable
private fun MinutesField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(3)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(52.dp),
    )
}

/**
 * "ערב חדש" — רק אחרי אישור: לחיצה אחת מחליפה את הכפתור בשאלה. השחקנים וטביעות
 * הקול נשארים; המשימות, ההגרלות, מי הגיע, השעון והשיחה מתאפסים.
 */
@Composable
private fun NewEvening(onEvent: (EveningEvent) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    if (!asking) {
        OutlinedButton(onClick = { asking = true }) { Text("🌙 ערב חדש") }
        return
    }
    Text("בטוח? המשימות, ההגרלות והשעון יתאפסו, וכולם יסומנו \"לא הגיע\". השחקנים וטביעות הקול נשארים.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onEvent(EveningEvent.NewEvening); asking = false }) { Text("כן, ערב חדש") }
        OutlinedButton(onClick = { asking = false }) { Text("לא") }
    }
}
