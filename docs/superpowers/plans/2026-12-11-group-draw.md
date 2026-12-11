# הגרלה של קבוצות — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** בהתעוררות, ב-10% מהפעמים ההגרלה בוחרת קבוצה: "כל הבנים", "כל הבנות" או "כולם". המארח וממציא המשימות
יודעים שזו קבוצה.

**Architecture:** פונקציה טהורה חדשה, `drawPlayers`, ב-`objects/Draw.kt`. `HostProcess` קורא לה, וסופר את כל מי
שיצא. `HostInput.WakeUp` מקבל גם את הקבוצה, והמארח רואה אותה. `invent_task` מקבל ב-`players` גם שם של קבוצה.

**Tech Stack:** Kotlin 2.4.21, kotlin.random, kotlinx-coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-11-group-draw-design.md`

## Global Constraints

- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:cleanTest :desktopApp:cleanTest test`.
  נקודת המוצא: 128 עוברות.
- **השיעורים:** קבוצה 10% (`GROUP_PERCENT = 10`). זוג 30% ממה שנשאר (`PAIR_PERCENT = 30`, עובר מ-`HostProcess`).
- **שמות הקבוצות, בדיוק ככה:** `"כל הבנים"`, `"כל הבנות"`, `"כולם"`, כמו ב-`task-examples.json`.
- **קבוצה אפשרית:** רק אם יש בה לפחות 2. "לא ידוע" נכנס רק ל"כולם".
- **`shared` בלי קוד פלטפורמה.** אין שינוי במסך.
- **שואלים את המשתמש לפני:** commit, איחוד ל-`main`, והתקנה על הטאבלט.

## Review Focus

1. **כל הנוכחים בנים.** "כל הבנים" ו"כולם" הם אותה קבוצה, ושתיהן אפשריות. זה בסדר: יוצא אחד מהשמות. הבדיקה:
   משימה 1, `only boys are here - both groups are the same people`.
2. **בן אחד, בת אחת ואחד בלי פנייה.** רק "כולם" אפשרית. הבדיקה: משימה 1, `a group needs at least two`.
3. **נוכח שחקן אחד.** אין קבוצה, ואין זוג. הבדיקה: משימה 1, `one player here - never a group`.
4. **המארח שולח ל-`invent_task` שם קבוצה שאין בה אף אחד,** למשל "כל הבנות" כשאין בנות. הכלי מחזיר שאין שחקנים כאלה,
   כמו היום עם שם לא מוכר. הבדיקה: משימה 2.
5. **הספירה אחרי קבוצה:** כל החברים נספרים, ולכן ההגרלה הבאה של שחקן אחד בוחרת מישהו מחוץ לקבוצה. הבדיקה: משימה 1,
   `a group wake-up counts every member`.

---

### Task 1: ההגרלה

**Files:**
- Create: `shared/src/main/kotlin/com/aigame/objects/Draw.kt`
- Modify: `shared/src/main/kotlin/com/aigame/process/HostProcess.kt` (`pickPlayers`, `PAIR_PERCENT`, השורה "קמתי מעצמי")
- Modify: `shared/src/main/kotlin/com/aigame/brain/HostTurn.kt` (`HostInput.WakeUp`)
- Modify: `shared/src/test/kotlin/com/aigame/TestParty.kt` (פרמטר `random: Random = Random(7)`)
- Test: `shared/src/test/kotlin/com/aigame/DrawTest.kt` (חדש), `HostProcessTest.kt`

**Interfaces:**
- Produces:
  - `enum class Group(val hebrew: String) { BOYS("כל הבנים"), GIRLS("כל הבנות"), EVERYONE("כולם") }`
  - `fun Group.members(present: List<Player>): List<Player>`
  - `Group.Companion.parse(text: String): Group?`: לפי `hebrew`, אחרי trim. אחרת `null`.
  - `data class Draw(val players: List<Player>, val group: Group? = null)`
  - `fun drawPlayers(present: List<Player>, random: Random, groupPercent: Int = GROUP_PERCENT, pairPercent: Int = PAIR_PERCENT): Draw`
  - `HostInput.WakeUp(val chosen: List<Player>, val group: Group? = null)`

- [ ] **Step 1: הבדיקות להגרלה, ב-`DrawTest.kt`**

```kotlin
private val roni = Player("רוני", address = Address.MALE)
private val oren = Player("אורן", address = Address.MALE)
private val dana = Player("דנה", address = Address.FEMALE)
private val noa = Player("נועה", address = Address.FEMALE)
private val kim = Player("קים") // לא ידוע

@Test fun `the groups - boys, girls, and everyone`() {
    val here = listOf(roni, oren, dana, noa, kim)
    assertEquals(listOf(roni, oren), Group.BOYS.members(here))
    assertEquals(listOf(dana, noa), Group.GIRLS.members(here))
    assertEquals(here, Group.EVERYONE.members(here))
}

@Test fun `a group draw takes all of its members, and every group comes up`() {
    val here = listOf(roni, oren, dana, noa, kim)
    val seen = (1..200).map { drawPlayers(here, Random(it), groupPercent = 100) }
    seen.forEach { assertEquals(it.group!!.members(here), it.players) }
    assertEquals(Group.entries.toSet(), seen.map { it.group }.toSet())
}

@Test fun `a group needs at least two`() {
    val here = listOf(roni, dana, kim)
    repeat(50) { assertEquals(Group.EVERYONE, drawPlayers(here, Random(it), groupPercent = 100).group) }
}

@Test fun `only boys are here - both groups are the same people`() {
    val draw = drawPlayers(listOf(roni, oren), Random(3), groupPercent = 100)
    assertEquals(listOf(roni, oren), draw.players)
}

@Test fun `one player here - never a group`() {
    repeat(50) { assertEquals(Draw(listOf(roni)), drawPlayers(listOf(roni), Random(it), groupPercent = 100)) }
}

@Test fun `no group - the one picked least comes first`() {
    val here = listOf(roni.copy(picks = 2), dana.copy(picks = 0), kim.copy(picks = 1))
    assertEquals(listOf("דנה"), drawPlayers(here, Random(1), groupPercent = 0, pairPercent = 0).players.map { it.name })
}

@Test fun `about one in ten is a group, and about a quarter a pair`() {
    val random = Random(1)
    val draws = List(10_000) { drawPlayers(listOf(roni, oren, dana, noa), random) }
    val groups = draws.count { it.group != null }
    val pairs = draws.count { it.group == null && it.players.size == 2 }
    assertTrue(groups in 850..1150, "קבוצות: $groups")
    assertTrue(pairs in 2400..3000, "זוגות: $pairs")
}
```

- [ ] **Step 2: להריץ ולראות שנכשל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:test --tests '*DrawTest*'`
Expected: שגיאת קומפילציה, `Unresolved reference 'Group'` / `'drawPlayers'`.

- [ ] **Step 3: `objects/Draw.kt`**

`Group`, `members`, `parse`, `Draw`, `drawPlayers`, `GROUP_PERCENT = 10`, `PAIR_PERCENT = 30`. הסדר בהגרלה לפי
העיצוב:
1. האפשריות: `Group.entries.filter { it.members(present).size >= 2 }`.
2. אם הן לא ריקות ו-`random.nextInt(100) < groupPercent`, בוחרים אחת עם `random(random)`.
3. אחרת, כמו `pickPlayers` היום: `shuffled(random).sortedBy { it.picks }.take(count)`.

- [ ] **Step 4: להריץ ולראות שעובר**

Run: אותה פקודה. Expected: 7 עוברות.

- [ ] **Step 5: בדיקה ל-`HostProcess`, ב-`HostProcessTest.kt`**

`TestParty` מקבל `random: Random = Random(7)` ומעביר אותו ל-`HostProcess`. `party(llm, random)` בבדיקה מעביר אותו
הלאה. `Random` שמחזיר תמיד 0 מגריל תמיד קבוצה, ובוחר את הראשונה שאפשרית:

```kotlin
private object AlwaysZero : Random() { override fun nextBits(bitCount: Int) = 0 }

@Test fun `a group wake-up counts every member`() = runTest {
    val party = party(ScriptedLlm { LlmResponse(textReply = "כל הבנים — צ'ייסר!") }, AlwaysZero)
    party.appStateManager.updateHostMemory {
        it.copy(players = listOf(Player("רוני", address = Address.MALE), Player("אורן", address = Address.MALE),
            Player("דנה", address = Address.FEMALE)).associateBy { p -> p.name })
    }
    party.host.wakeNow()
    advanceUntilIdle()

    assertEquals(mapOf("רוני" to 1, "אורן" to 1, "דנה" to 0), party.memory.players.mapValues { it.value.picks })
    assertTrue(party.memory.conversation.first().text.contains("כל הבנים"), party.memory.conversation.first().text)
}
```

- [ ] **Step 6: להריץ ולראות שנכשל**

Run: `... :shared:test --tests '*HostProcessTest*'`
Expected: הבדיקה החדשה נכשלת, כי הספירה יוצאת `{רוני=1, אורן=0, דנה=0}` או קרוב לזה. שאר הבדיקות עוברות.

- [ ] **Step 7: `HostProcess` משתמש ב-`drawPlayers`**

`pickPlayers(): Draw`: קורא ל-`drawPlayers(present, random)`, ואז ל-`memory.markPicked` עם כל השמות. אחר כך:
- **השורה בשיחה:** `"קמתי מעצמי. ההגרלה בחרה: ${group.hebrew} (${names})"` אם יש קבוצה, ואחרת כמו היום.
- **הקלט לסוכן:** `HostInput.WakeUp(draw.players, draw.group)`.
- **הקבוע `PAIR_PERCENT`** יוצא מ-`HostProcess`.

- [ ] **Step 8: להריץ את כל הבדיקות**

Run: פקודת הבדיקות מה-Global Constraints. Expected: 136 עוברות (128 + 7 + 1). בדיקה קיימת עם `Random(7)` שנכשלת
כי עכשיו יוצאת בה קבוצה — נרשמת כהחלטה ביומן, ומתקנים את הבדיקה, לא את הקוד.

- [ ] **Step 9: Commit** (אחרי אישור המשתמש)

```bash
git add shared/src/main/kotlin/com/aigame/objects/Draw.kt shared/src/main/kotlin/com/aigame/process/HostProcess.kt shared/src/main/kotlin/com/aigame/brain/HostTurn.kt shared/src/test/kotlin/com/aigame/
git commit -m "The draw picks a group one time in ten: all the boys, all the girls, or everyone"
```

---

### Task 2: מה המארח וממציא המשימות רואים

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/orchestrator/HostOrchestrator.kt` (`prompt`, הענף `HostInput.WakeUp`)
- Modify: `shared/src/main/kotlin/com/aigame/orchestrator/TaskInventorAgent.kt` (`InventTaskTool`, `TaskInventorAgent.run`, `input`)
- Test: `shared/src/test/kotlin/com/aigame/HostOrchestratorTest.kt`

**Interfaces:**
- Consumes: `Group`, `Group.members`, `Group.parse`, `HostInput.WakeUp(chosen, group)` ממשימה 1.
- Produces: `TaskInventorAgent.run(players: List<Player>, group: Group? = null): String`.

- [ ] **Step 1: הבדיקות**

```kotlin
@Test fun `a group wake-up tells him it is a group`() = runTest {
    // ScriptedLlm שעונה "צ'ייסר"; רוני ואורן בנים ונוכחים.
    HostOrchestrator(FakeContext(Llms(claude = llm), memory)).run(HostInput.WakeUp(listOf(roni, oren), Group.BOYS))
    assertTrue("ההגרלה בחרה: כל הבנים — רוני (פנייה: זכר), אורן (פנייה: זכר)" in input, input)
    assertTrue("משימה אחת לכל הקבוצה" in input, input)
}

@Test fun `he can ask the inventor for a group - by its name`() = runTest {
    // כמו `for a task he asks the inventor`, אבל invent_task עם players = "כל הבנים".
    // נוכחים: רוני ואורן (זכר), דנה (נקבה).
    assertTrue(inventorInput.startsWith("משימה לכל הבנים (2 שחקנים):"), inventorInput)
    assertTrue("- רוני" in inventorInput && "- אורן" in inventorInput && "- דנה" !in inventorInput, inventorInput)
}

@Test fun `a group with nobody in it - he is told there is no such player`() = runTest {
    // invent_task עם "כל הבנות" כשאין בנות. התשובה של הכלי (מה שה-LLM רואה בתור הבא) מתחילה ב-"אין שחקנים כאלה".
}
```

- [ ] **Step 2: להריץ ולראות שנכשל**

Run: `... :shared:test --tests '*HostOrchestratorTest*'`
Expected: 3 נכשלות. השאר עוברות.

- [ ] **Step 3: המימוש**

- **`prompt`, כשיש קבוצה:** `"... ההגרלה בחרה: ${group.hebrew} — ${שמות עם פנייה}. משימה אחת לכל הקבוצה, יחד. כשאתה מבקש רעיון מ-invent_task, שלח את שם הקבוצה."`
  בלי קבוצה, הטקסט כמו היום.
- **`InventTaskTool.execute`:** אם `Group.parse(players)` לא `null`, החברים הם `group.members(context.memory.present)`.
  אם אין אף אחד, אותה תשובה כמו היום ("אין שחקנים כאלה..."). אחרת `inventor.run(members, group)`.
  התיאור של `players`: `"למי: שמות של שחקנים רשומים, מופרדים בפסיק — או קבוצה אחת: כל הבנים, כל הבנות, כולם."`
- **`input`:** עם קבוצה, `"משימה ל${group.hebrew} (${players.size} שחקנים):"`. בלי קבוצה, כמו היום.

- [ ] **Step 4: להריץ את כל הבדיקות**

Run: פקודת הבדיקות. Expected: 139 עוברות. ואחר כך `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :androidApp:assembleDebug`,
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: בדיקת מוטציה**

מחזירים זמנית את `input` לטקסט הישן ("משימה ל-N שחקנים"). Expected: `he can ask the inventor for a group` נכשלת.
מחזירים את הקוד.

- [ ] **Step 6: README ו-Commit** (אחרי אישור המשתמש)

ב-README, ברשימה של מה שנבדק, השורה "ההגרלה הוגנת." הופכת ל-"ההגרלה הוגנת, ופעם בעשר יוצאת קבוצה: כל הבנים, כל הבנות או כולם."

```bash
git add shared/src/main/kotlin/com/aigame/orchestrator/ shared/src/test/kotlin/com/aigame/HostOrchestratorTest.kt README.md docs/superpowers/
git commit -m "The host and the task inventor know when the draw is a group"
```
