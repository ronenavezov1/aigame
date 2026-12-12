package com.aigame.view

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aigame.viewmodel.PlayerRow
import com.aigame.viewmodel.PlayersEvent
import com.aigame.viewmodel.PlayersUi
import kotlinx.coroutines.delay

// מה שכל שחקן מקריא באיתחול: כ-15 שניות, עם הרבה צלילים שונים — ככה הטביעה טובה יותר.
private fun enrollText(hostName: String) =
    "אני מצהיר בזאת, בפני השופט העליון של הבית, שאני כאן מרצוני החופשי. " +
        "אני יודע שכל משימה אפשר להמיר בצ'ייסר, ושכל צ'ייסר חייב להישתות. " +
        "אני מבטיח לדבר אל " + hostName + " בכבוד, לא להתחכם, ולא לבקש ממנו לעשות לי שיעורי בית. " +
        "ואם אשכח — שיזכיר לי."

/** מה שכפתורי האיתחול עושים: "איתחול" מתחיל להקליט, "שמור" עוצר ושולח, "ביטול" זורק. */
class EnrollActions(
    val start: (name: String) -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
    val cancel: () -> Unit,
)

/**
 * השחקנים (👥 או F2): לכל שחקן — נמצא או הלך, טביעת הקול (מי כבר עשה איתחול,
 * וכפתור איתחול — גם למי שכבר עשה, למשל אחרי שהחליפו מיקרופון), ו-🗑 למחיקה.
 * המחיקה — רק אחרי אישור, והיא מוחקת גם את טביעת הקול.
 *
 * איתחול: לוחצים "איתחול" — ההקלטה מתחילה מיד. השחקן מקריא, ולוחצים
 * "סיימתי — שמור". פס העוצמה מראה כל הזמן שהמיקרופון באמת קולט.
 *
 * הכפתורים כאן לא לוקחים פוקוס: ככה רווח נשאר הכפתור של המיקרופון.
 */
@Composable
fun PlayersPanel(
    players: PlayersUi,
    micLevel: Float,
    onEvent: (PlayersEvent) -> Unit,
    enroll: EnrollActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val noFocus = Modifier.focusProperties { canFocus = false }
    val hostName = players.hostName
    // מי ביקש למחוק — השורה שלו מחכה ל"כן". null = אף אחד.
    var deleting by remember { mutableStateOf<String?>(null) }
    // על מי פתוחים הפרטים — לחיצה על השם. null = על אף אחד.
    var details by remember { mutableStateOf<String?>(null) }

    Surface(
        modifier = modifier.width(440.dp).padding(16.dp),
        color = Color(0xF01A1A24),
        // טקסט בהיר: בלי זה הוא יוצא שחור על הרקע הכהה.
        contentColor = Color(0xFFE8EAF0),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val enrolling = players.enrolling
            if (enrolling != null) {
                // באמצע איתחול אין "סגור": רק לשמור, או לבטל.
                Enrollment(enrolling, hostName, players, micLevel, enroll, noFocus)
                return@Column
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("👥 שחקנים · F2", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose, modifier = noFocus) { Text("✕ סגור") }
            }
            Text(
                "סמנו מי נמצא — מי שהלך או לא הגיע, $hostName לא יפנה אליו. כל שחקן עושה איתחול קול פעם אחת, וככה $hostName יודע מי מדבר.",
                color = Color(0xFFB8BCC8),
            )

            if (players.rows.isEmpty()) Text("אין עדיין שחקנים. מי שמציג את עצמו למארח — יופיע כאן.")
            players.rows.forEach { row ->
                if (deleting == row.name) {
                    ConfirmDelete(row.name, noFocus, onYes = { onEvent(PlayersEvent.DeletePlayer(row.name)); deleting = null }, onNo = { deleting = null })
                } else {
                    PlayerLine(
                        row, onEvent, enroll, noFocus,
                        open = details == row.name,
                        onToggle = { details = if (details == row.name) null else row.name },
                        onDelete = { deleting = row.name },
                    )
                    if (details == row.name) PlayerDetails(row)
                }
            }
        }
    }
}

/** שורה של שחקן: נמצא / הלך, השם (לחיצה — הפרטים), טביעת הקול, ו-🗑. */
@Composable
private fun PlayerLine(
    row: PlayerRow,
    onEvent: (PlayersEvent) -> Unit,
    enroll: EnrollActions,
    noFocus: Modifier,
    open: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Checkbox(
            checked = row.present,
            onCheckedChange = { onEvent(PlayersEvent.SetPresent(row.name, it)) },
            modifier = noFocus,
        )
        Text(
            (if (open) "▾ " else "◂ ") + if (row.present) row.name else "${row.name} (לא כאן)",
            color = if (row.present) Color.Unspecified else Color(0xFF7A7F8C),
            // בלי פוקוס, כמו הכפתורים: ככה רווח נשאר הכפתור של המיקרופון.
            modifier = Modifier.weight(1f).then(noFocus).clickable(onClick = onToggle),
        )
        if (row.enrolled) {
            Text("✓ רשום", color = Color(0xFF7BD88F))
            // הטביעה הישנה מתחלפת רק כשההקלטה החדשה נשמרת. ביטול — נשארת הישנה.
            TextButton(onClick = { enroll.start(row.name) }, modifier = noFocus) { Text("🎙 מחדש") }
        } else {
            Button(onClick = { enroll.start(row.name) }, modifier = noFocus) { Text("🎙 איתחול") }
        }
        TextButton(onClick = onDelete, modifier = noFocus) { Text("🗑") }
    }
}

/**
 * מה שהמארח יודע על השחקן, מתחת לשורה שלו. משימות ויכולות — מאז "ערב חדש", החדשה למעלה.
 * משימות — שקיבל: אם ביצע, לא נשמר.
 */
@Composable
private fun PlayerDetails(row: PlayerRow) {
    val dim = Color(0xFFB8BCC8)
    @Composable
    fun line(text: String) = Text(text, fontSize = 13.sp, color = dim)

    Column(Modifier.padding(start = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (row.address.isNotEmpty()) line("פנייה: ${row.address}")
        line("רקע: ${row.background.ifBlank { "—" }}")
        line("אופי: ${row.character.ifBlank { "—" }}")
        line("נבחר בהגרלה: ${row.picks}")
        line(if (row.abilities.isEmpty()) "יכולות: —" else "יכולות:")
        row.abilities.forEach { line("• $it") }
        line(if (row.tasks.isEmpty()) "משימות שקיבל: —" else "משימות שקיבל (${row.tasks.size}):")
        row.tasks.asReversed().forEach { line("• $it") }
    }
}

/** במקום השורה, עד שעונים: למחוק את השחקן וטביעת הקול שלו? */
@Composable
private fun ConfirmDelete(name: String, noFocus: Modifier, onYes: () -> Unit, onNo: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("למחוק את $name וטביעת הקול שלו?", color = Color(0xFFFFB86B))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onYes, modifier = noFocus) { Text("כן, למחוק") }
            OutlinedButton(onClick = onNo, modifier = noFocus) { Text("לא") }
        }
    }
}

/** איתחול של שחקן אחד: מקליט מהרגע שלחצו "איתחול", עד "שמור". */
@Composable
private fun Enrollment(name: String, hostName: String, voices: PlayersUi, micLevel: Float, enroll: EnrollActions, noFocus: Modifier) {
    // כמה זמן מקליטים — רק של התצוגה.
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(voices.recording) {
        seconds = 0
        if (voices.recording) while (true) {
            delay(1_000)
            seconds++
        }
    }

    Text("איתחול קול — $name", style = MaterialTheme.typography.titleMedium)

    when {
        voices.processing -> Text("שומר את טביעת הקול…", color = Color(0xFF8AF8FF), fontSize = 18.sp)

        voices.recording -> {
            Text("🔴 מקליט — $seconds שניות. $name, הקרא בקול:", color = Color(0xFFFF6B6B), fontSize = 18.sp)
            Text(enrollText(hostName), fontSize = 22.sp, lineHeight = 32.sp)
            LinearProgressIndicator(progress = { micLevel }, modifier = Modifier.fillMaxWidth())
            Text("הפס צריך לזוז כשמדברים. לא זז — המיקרופון הלא נכון.", color = Color(0xFFB8BCC8), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = enroll.save, modifier = noFocus) { Text("✓ סיימתי — שמור") }
                OutlinedButton(onClick = enroll.cancel, modifier = noFocus) { Text("ביטול") }
            }
        }

        // ניסיון שנכשל (או שהמיקרופון לא נפתח): מה קרה, ולנסות שוב.
        else -> {
            Text(enrollText(hostName), fontSize = 22.sp, lineHeight = 32.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = enroll.retry, modifier = noFocus) { Text("🎙 הקלט שוב") }
                OutlinedButton(onClick = enroll.cancel, modifier = noFocus) { Text("ביטול") }
            }
        }
    }
    voices.problem?.let { Text(it, color = Color(0xFFFFB86B)) }
}
