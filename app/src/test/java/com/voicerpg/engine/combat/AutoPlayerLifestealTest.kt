package com.voicerpg.engine.combat

import com.voicerpg.engine.model.Enemy
import com.voicerpg.engine.model.PartyMember
import com.voicerpg.engine.model.Spell
import com.voicerpg.engine.model.SpellSchool
import org.junit.Assert.assertEquals
import org.junit.Test

/** Mechanics test: a sensible player takes a lifesteal attack when its healing makes up for the lower damage. */
class AutoPlayerLifestealTest {

    private val strike = Spell("strike", "Strike", SpellSchool.PHYSICAL, basePower = 70, mpCost = 0, description = "", exampleChant = "Strike")
    private val siphon = Spell("siphon", "Siphon", SpellSchool.SHADOW, basePower = 60, mpCost = 0, description = "", exampleChant = "Siphon", lifesteal = true)
    private val foe = Enemy(id = "e", name = "Foe", subtitle = "", currentHp = 900, maxHp = 900, baseAttack = 20)

    private fun pick(hp: Int): String {
        val hero = PartyMember(id = "hero", name = "Hero", loreClass = "", currentHp = hp, maxHp = 300, currentMp = 0, maxMp = 0, spells = listOf(strike, siphon))
        return AutoPlayer.choose(AutoPolicy.SENSIBLE, hero, listOf(hero), listOf(foe), { emptySet() }, usesMana = false)!!.spell.id
    }

    @Test
    fun `hurt it siphons, unhurt it strikes`() {
        assertEquals("siphon", pick(hp = 150))
        assertEquals("strike", pick(hp = 300))
    }
}
