package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.Draw
import com.aigame.objects.Group
import com.aigame.objects.Player
import com.aigame.objects.drawPlayers
import com.aigame.objects.members
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DrawTest {

    private val roni = Player("רוני", address = Address.MALE)
    private val oren = Player("אורן", address = Address.MALE)
    private val dana = Player("דנה", address = Address.FEMALE)
    private val noa = Player("נועה", address = Address.FEMALE)
    private val kim = Player("קים") // לא ידוע

    @Test
    fun `the groups - boys, girls, and everyone`() {
        val here = listOf(roni, oren, dana, noa, kim)
        assertEquals(listOf(roni, oren), Group.BOYS.members(here))
        assertEquals(listOf(dana, noa), Group.GIRLS.members(here))
        assertEquals(here, Group.EVERYONE.members(here))
    }

    @Test
    fun `a group is found by its name, as the agent writes it`() {
        assertEquals(Group.BOYS, Group.parse(" כל הבנים "))
        assertEquals(Group.EVERYONE, Group.parse("כולם"))
        assertNull(Group.parse("רוני"))
    }

    @Test
    fun `a group draw takes all of its members, and every group comes up`() {
        val here = listOf(roni, oren, dana, noa, kim)
        val seen = (1..200).map { drawPlayers(here, Random(it), groupPercent = 100) }
        seen.forEach { assertEquals(it.group!!.members(here), it.players) }
        assertEquals(Group.entries.toSet(), seen.map { it.group }.toSet())
    }

    @Test
    fun `a group needs at least two`() {
        val here = listOf(roni, dana, kim)
        repeat(50) { assertEquals(Group.EVERYONE, drawPlayers(here, Random(it), groupPercent = 100).group) }
    }

    @Test
    fun `only boys are here - both groups are the same people`() {
        repeat(20) {
            val draw = drawPlayers(listOf(roni, oren), Random(it), groupPercent = 100)
            assertEquals(listOf(roni, oren), draw.players)
        }
    }

    @Test
    fun `one player here - never a group`() {
        repeat(50) { assertEquals(Draw(listOf(roni)), drawPlayers(listOf(roni), Random(it), groupPercent = 100)) }
    }

    @Test
    fun `no group - the one picked least comes first`() {
        val here = listOf(roni.copy(picks = 2), dana.copy(picks = 0), kim.copy(picks = 1))
        repeat(20) {
            assertEquals(listOf("דנה"), drawPlayers(here, Random(it), groupPercent = 0, pairPercent = 0).players.map { p -> p.name })
        }
    }

    @Test
    fun `about one in ten is a group, and about a quarter a pair`() {
        val random = Random(1)
        val draws = List(10_000) { drawPlayers(listOf(roni, oren, dana, noa), random) }
        val groups = draws.count { it.group != null }
        val pairs = draws.count { it.group == null && it.players.size == 2 }
        assertTrue(groups in 850..1150, "קבוצות: $groups")
        assertTrue(pairs in 2400..3000, "זוגות: $pairs")
    }
}
