package com.aigame

import com.aigame.process.AppProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** מחזור החיים של תהליך: start / stop. */
class AppProcessTest {

    /** תהליך לדוגמה: סופר כמה מספרים שמע. */
    private class Counter(scope: CoroutineScope, private val numbers: SharedFlow<Int>) : AppProcess(scope) {
        var count = 0

        override fun CoroutineScope.onStart() {
            launch(start = CoroutineStart.UNDISPATCHED) { numbers.collect { count++ } }
        }
    }

    /** תהליך עם שתי לולאות: אחת נופלת על המספר הראשון, השנייה סופרת. */
    private class HalfBroken(scope: CoroutineScope, private val numbers: SharedFlow<Int>) : AppProcess(scope) {
        var count = 0

        override fun CoroutineScope.onStart() {
            launch(start = CoroutineStart.UNDISPATCHED) { numbers.collect { error("נפלתי") } }
            launch(start = CoroutineStart.UNDISPATCHED) { numbers.collect { count++ } }
        }
    }

    private val numbers = MutableSharedFlow<Int>(extraBufferCapacity = 1)

    @Test
    fun `start - it already listens when start returns`() = runTest {
        val counter = Counter(backgroundScope, numbers)

        counter.start()
        numbers.tryEmit(1) // מיד — בלי לתת לאף אחד הזדמנות לרוץ קודם
        runCurrent()

        assertEquals(1, counter.count)
    }

    @Test
    fun `stop - stops listening, and the scope lives on`() = runTest {
        val counter = Counter(backgroundScope, numbers)

        counter.start()
        counter.stop()
        numbers.tryEmit(1)
        runCurrent()

        assertEquals(0, counter.count)
        assertTrue(backgroundScope.isActive)
    }

    @Test
    fun `start twice - fails`() = runTest {
        val counter = Counter(backgroundScope, numbers)

        assertFailsWith<IllegalStateException> {
            counter.start()
            counter.start()
        }
    }

    @Test
    fun `one loop crashes - the other loops of the process keep running`() = runTest {
        val process = HalfBroken(backgroundScope, numbers)

        process.start()
        numbers.tryEmit(1) // הלולאה הראשונה נופלת כאן
        runCurrent()
        numbers.tryEmit(2)
        runCurrent()

        assertEquals(2, process.count)
    }
}
