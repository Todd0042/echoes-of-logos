package com.voicerpg.engine.balance

import com.voicerpg.engine.model.PartyMember
import com.voicerpg.engine.story.PartyProgression
import com.voicerpg.engine.testing.TemplateFixture
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Mechanics test (template fixture + balance.json `restAfterFight: half`): a game whose fights are each a day's
 * shift rests the party after every fight, won or lost, in the game and the simulator alike (PartyProgression).
 */
class RestAfterFightTest {

    @get:Rule val templateFixture = TemplateFixture { dir ->
        File(dir, "combat").mkdirs()
        File(dir, "combat/balance.json").writeText("""{ "restAfterFight": "half", "onDefeat": "pressOn" }""")
    }

    @Test
    fun `after a fight the party recovers half of what it lost and the fallen come back at half`() {
        val hurt = PartyMember(id = "a", name = "A", loreClass = "", currentHp = 100, maxHp = 300, currentMp = 0, maxMp = 0, spells = emptyList())
        val fallen = hurt.copy(id = "b", currentHp = 0)
        val kept = PartyProgression.afterBattle(listOf(hurt, fallen))
        assertEquals(200, kept[0].currentHp)
        assertEquals(150, kept[1].currentHp)
    }
}
