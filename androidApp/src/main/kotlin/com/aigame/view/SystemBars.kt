package com.aigame.view

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * כמה מקום המסך משאיר לפסים של המערכת — שורת המצב עם הסוללה, החור של המצלמה, פס הניווט,
 * המקלדת. הכפתורים, ההודעות והפאנלים לא נכנסים לשם; הפרצוף כן — הוא על כל המסך.
 *
 * האפליקציה נותנת את הערך: באנדרואיד הפסים מוסתרים וחוזרים בהחלקה מעל התוכן, ואז הגובה
 * שלהם לא מדווח — לכן שם זה הגובה שהיה להם אילו היו גלויים. במחשב — כלום.
 */
val LocalSystemBars = staticCompositionLocalOf { WindowInsets(0, 0, 0, 0) }
