package com.aigame.view

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aigame.devices.Speaker
import com.aigame.viewmodel.FaceMode
import com.aigame.viewmodel.EveningEvent
import com.aigame.viewmodel.EveningUi
import com.aigame.viewmodel.EveningViewModel
import com.aigame.viewmodel.PartyEvent
import com.aigame.viewmodel.PartyUi
import com.aigame.viewmodel.PartyViewModel
import com.aigame.viewmodel.PlayersEvent
import com.aigame.viewmodel.PlayersUi
import com.aigame.viewmodel.PlayersViewModel

// ============================================================
//  המסך — כל מה שבצד של המשתמש: מסך, מיקרופון, רמקול.
//  מאזין ל-PartyUi ומעדכן תמונה (הפרצוף), טקסט (הכתובית) וקול
//  (SpeechPlayer). כל פעולה של המשתמש יוצאת כאירוע ל-ViewModel שלה:
//  הפרצוף — PartyViewModel, הערב — EveningViewModel, השחקנים — PlayersViewModel.
//
//  הכפתור: רווח, PageUp או PageDown (מה שקליקר של מצגות שולח),
//  או לחיצה ארוכה בעכבר על הפרצוף. מחזיקים — המיקרופון מקליט.
//  עוזבים — ההקלטה יוצאת ב-TalkReleased.
//
//    🌙 / F1  ערב: הקלדה במקום דיבור, יומן, "העֵר אותו", השעון המעורר, ערב חדש
//    👥 / F2  שחקנים: נמצא / הלך, טביעות קול — איתחול לכל שחקן, ומחיקה
//    (הכפתורים — בשביל המגע: בטאבלט אין F1 ו-F2.)
//
//  כשהוא חושב או מדבר הכפתור נעול: אסור להפריע לו.
//    F11   מסך מלא
//
//  מה שחי כאן ב-remember הוא רק מצב של התצוגה עצמה: האם הפאנל
//  פתוח, ועוצמות הקול של המיקרופון והרמקול.
// ============================================================

private val TALK_KEYS = setOf(Key.Spacebar, Key.PageUp, Key.PageDown)

@Composable
fun PartyScreen(
    party: PartyViewModel,
    evening: EveningViewModel,
    players: PlayersViewModel,
    speaker: Speaker,
    onToggleFullscreen: () -> Unit,
) {
    val state by party.state.collectAsState()
    val eveningState by evening.state.collectAsState()
    val playersState by players.state.collectAsState()
    PartyScreen(state, eveningState, playersState, speaker, party::onEvent, evening::onEvent, players::onEvent, onToggleFullscreen)
}

@Composable
fun PartyScreen(
    state: PartyUi,
    evening: EveningUi,
    players: PlayersUi,
    speaker: Speaker,
    onEvent: (PartyEvent) -> Unit,
    onEveningEvent: (EveningEvent) -> Unit,
    onPlayersEvent: (PlayersEvent) -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    var eveningOpen by remember { mutableStateOf(false) }
    var playersOpen by remember { mutableStateOf(false) }
    var mouthOpen by remember { mutableFloatStateOf(0f) }
    val focus = remember { FocusRequester() }
    // נקרא בזמן הלחיצה, לא בזמן הציור — גם מתוך pointerInput שנבנה פעם אחת.
    val canTalk by rememberUpdatedState(state.canTalk)

    // האם הלחיצה הנוכחית על הכפתור היא שהתחילה הקלטה — רק אותה עוזבים.
    var talking by remember { mutableStateOf(false) }

    // המיקרופון עצמו — ב-MicrophoneRepository. המסך רק אומר מתי להתחיל ומתי לעצור.
    val startMic = { onEvent(PartyEvent.TalkPressed) }
    /** keep = false: ההקלטה נזרקת (ביטול). */
    val stopMic = { keep: Boolean -> onEvent(if (keep) PartyEvent.TalkReleased else PartyEvent.TalkCancelled) }

    // הכפתור (רווח, קליקר, או הפרצוף). press נקרא שוב ושוב כשמקש מוחזק.
    // כשהוא חושב, מדבר, או באמצע איתחול — לא מקליטים בכלל: אסור להפריע.
    val press = {
        if (canTalk && !talking) {
            talking = true
            startMic()
        }
    }
    val release = {
        if (talking) {
            talking = false
            stopMic(true)
        }
    }

    // האיתחול מקליט מהכפתורים של הפאנל: "איתחול" מתחיל, "שמור" עוצר ושולח.
    val enroll = EnrollActions(
        start = { name ->
            onPlayersEvent(PlayersEvent.EnrollVoice(name))
            startMic()
        },
        save = { stopMic(true) },
        retry = { startMic() },
        cancel = {
            stopMic(false)
            onPlayersEvent(PlayersEvent.CancelEnrollment)
        },
    )

    // הפוקוס חוזר לשורש כשהפאנל נסגר, אחרת הכפתור לא מגיע.
    LaunchedEffect(eveningOpen) { if (!eveningOpen) focus.requestFocus() }

    SpeechPlayer(
        utterance = state.speech,
        speaker = speaker,
        onLevel = { mouthOpen = it },
        onFinished = { onEvent(PartyEvent.SpeechFinished) },
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            Modifier
                .fillMaxSize()
                .background(FaceBackground)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.F1 -> { eveningOpen = !eveningOpen; true }
                        Key.F2 -> { playersOpen = !playersOpen; true }
                        Key.F11 -> { onToggleFullscreen(); true }
                        else -> false
                    }
                }
                .focusRequester(focus)
                .focusable()
                .onKeyEvent { e -> talkKey(e, eveningOpen, press, release) },
        ) {
            FaceView(
                face = state.face,
                micLevel = state.micLevel,
                mouthOpen = mouthOpen,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            press()
                            tryAwaitRelease()
                            release()
                        })
                    },
            )

            // כל מה שמעל הפרצוף — לא מתחת לפסים של המערכת (שורת המצב, המצלמה, פס הניווט).
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(LocalSystemBars.current)) {
                // טלפון לאורך: מסך צר — כתובית קטנה יותר, אחרת משפט ארוך מכסה את כל הפרצוף.
                val narrow = maxWidth < 600.dp
                state.notice?.let {
                    Text(
                        it,
                        color = Color(0xFFFFB86B),
                        fontSize = 16.sp,
                        modifier = Modifier.align(Alignment.TopCenter).padding(16.dp),
                    )
                }

                // הכתובית — ובזמן שהוא חושב, "חושב…", כדי שיהיה ברור שהוא לא נתקע.
                val caption = state.subtitle ?: "חושב…".takeIf { state.face.mode == FaceMode.THINKING }
                caption?.let {
                    Text(
                        it,
                        color = if (state.subtitle != null) Color.White else Color(0xFF8AF8FF),
                        fontSize = if (narrow) 22.sp else 30.sp,
                        lineHeight = if (narrow) 28.sp else 38.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = if (narrow) 24.dp else 48.dp, vertical = 40.dp),
                    )
                }

                if (eveningOpen) {
                    EveningPanel(evening, onEveningEvent, Modifier.align(Alignment.TopStart))
                }

                // באמצע איתחול הפאנל נשאר פתוח — שם הטקסט להקראה.
                if (playersOpen || players.enrolling != null) {
                    PlayersPanel(
                        players = players,
                        micLevel = state.micLevel,
                        onEvent = onPlayersEvent,
                        enroll = enroll,
                        onClose = { playersOpen = false },
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                } else {
                    // לא לוקחים פוקוס: ככה רווח נשאר הכפתור של המיקרופון.
                    Row(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                        TextButton(
                            onClick = { eveningOpen = !eveningOpen },
                            modifier = Modifier.focusProperties { canFocus = false },
                        ) { Text("🌙 ערב", fontSize = 18.sp, color = Color(0xFFB8BCC8)) }
                        TextButton(
                            onClick = { playersOpen = true },
                            modifier = Modifier.focusProperties { canFocus = false },
                        ) { Text("👥 שחקנים", fontSize = 18.sp, color = Color(0xFFB8BCC8)) }
                    }
                }
            }
        }
    }
}

/** הקש של הכפתור. כשמסך הערב פתוח רווח שייך להקלדה, ורק הקליקר עובד. */
private fun talkKey(e: KeyEvent, eveningOpen: Boolean, press: () -> Unit, release: () -> Unit): Boolean {
    if (e.key !in TALK_KEYS) return false
    if (eveningOpen && e.key == Key.Spacebar) return false
    when (e.type) {
        KeyEventType.KeyDown -> press()
        KeyEventType.KeyUp -> release()
        else -> return false
    }
    return true
}
