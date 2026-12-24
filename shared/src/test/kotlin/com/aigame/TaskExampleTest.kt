package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.Group
import com.aigame.objects.Player
import com.aigame.objects.TaskExample
import kotlin.test.Test
import kotlin.test.assertEquals

/** למי מתאימה כל משימה מהדוגמאות: מי שיצא בהגרלה, ומי עוד בחדר. */
class TaskExampleTest {

    private val roni = Player("רוני", address = Address.MALE)
    private val oren = Player("אורן", address = Address.MALE)
    private val dana = Player("דנה", address = Address.FEMALE)
    private val someone = Player("מישהו")
    private val all = listOf("1", "2", "3", "בן", "בת", "בן ובת", "בת ובן", "כל הבנים", "כל הבנות", "כולם")

    private fun fitting(players: List<Player>, group: Group? = null, present: List<Player> = listOf(roni, oren, dana)) =
        all.filter { TaskExample("x", it).fits(players, group, present) }

    @Test
    fun `one player - what speaks to him, with whoever is in the room`() {
        assertEquals(listOf("1", "2", "3", "בן", "בן ובת"), fitting(listOf(roni)))
        assertEquals(listOf("1", "2", "3", "בת", "בת ובן"), fitting(listOf(dana)))
        assertEquals(listOf("1", "2", "3"), fitting(listOf(someone), present = listOf(roni, dana, someone)))
        // רק בנים בחדר — אין "בן ובת", ואין שלושה.
        assertEquals(listOf("1", "2", "בן"), fitting(listOf(roni), present = listOf(roni, oren)))
        assertEquals(listOf("1", "בן"), fitting(listOf(roni), present = listOf(roni)))
    }

    @Test
    fun `a pair - for two, and a boy and a girl when that is what came out`() {
        assertEquals(listOf("2", "בן ובת", "בת ובן"), fitting(listOf(dana, roni)))
        assertEquals(listOf("2"), fitting(listOf(roni, oren)))
    }

    @Test
    fun `a group - only its own tasks`() {
        assertEquals(listOf("כל הבנים"), fitting(listOf(roni, oren), Group.BOYS))
        assertEquals(listOf("כל הבנות"), fitting(listOf(dana), Group.GIRLS))
        assertEquals(listOf("כולם"), fitting(listOf(roni, oren, dana), Group.EVERYONE))
    }
}
