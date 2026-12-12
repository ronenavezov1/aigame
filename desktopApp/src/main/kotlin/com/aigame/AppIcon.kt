package com.aigame

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// ============================================================
//  האייקון של החלון: הכוסית — צ'ייסר עם פרצוף, על ריבוע כהה מעוגל.
//  אותם מסלולים כמו האייקון של אנדרואיד
//  (androidApp/src/main/res/drawable/ic_launcher_foreground.xml) — שינוי באחד, גם בשני.
// ============================================================

private val Gold = SolidColor(Color(0xFFFFD166))

val AppIcon: ImageVector = ImageVector.Builder("כוסית", 108.dp, 108.dp, viewportWidth = 100f, viewportHeight = 100f)
    .addPath(
        addPathNodes("M22,0 h56 a22,22 0 0 1 22,22 v56 a22,22 0 0 1 -22,22 h-56 a22,22 0 0 1 -22,-22 v-56 a22,22 0 0 1 22,-22 z"),
        fill = SolidColor(Color(0xFF0B0B12)),
    )
    // המשקה: החלק התחתון של הכוס, שקוף למחצה
    .addPath(addPathNodes("M29.1,52 L70.9,52 L67,86 L33,86 Z"), fill = Gold, fillAlpha = 0.25f)
    // הכוס
    .addPath(addPathNodes("M25,16 L75,16 L67,86 L33,86 Z"), stroke = Gold, strokeLineWidth = 4f, strokeLineJoin = StrokeJoin.Round)
    // העיניים
    .addPath(addPathNodes("M37,34.5 a4.5,4.5 0 0 1 9,0 v6 a4.5,4.5 0 0 1 -9,0 z"), fill = Gold)
    .addPath(addPathNodes("M54,34.5 a4.5,4.5 0 0 1 9,0 v6 a4.5,4.5 0 0 1 -9,0 z"), fill = Gold)
    // החיוך
    .addPath(addPathNodes("M40,60 Q50,69 60,60"), stroke = Gold, strokeLineWidth = 3.5f, strokeLineCap = StrokeCap.Round)
    .build()
