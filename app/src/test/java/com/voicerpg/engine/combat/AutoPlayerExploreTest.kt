package com.voicerpg.engine.combat

import com.voicerpg.engine.model.Enemy
import com.voicerpg.engine.model.PartyMember
import com.voicerpg.engine.model.Spell
import com.voicerpg.engine.model.SpellSchool
import org.junit.Assert.assertEquals
import org.junit.Test

/** Mechanics test: with no weakness known, a sensible player tries schools it hasn't used on the enemy yet. */
class AutoPlayerExploreTest {

    private val volt = Spell("volt", "Volt", SpellSchool.ELECTROMANCY, basePower = 70, mpCost = 0, description = "", exampleChant = "Volt")
    private val flame = Spell("flame", "Flame", SpellSchool.PYROMANCY, basePower = 68, mpCost = 0, description = "", exampleChant = "Flame")
    private val weak = Spell("weak", "Weak", SpellSchool.SHADOW, basePower = 30, mpCost = 0, description = "", exampleChant = "Weak")
    private val foe = Enemy(id = "e", name = "Foe", subtitle = "", currentHp = 900, maxHp = 900, baseAttack = 20)
    private val hero = PartyMember(id = "hero", name = "Hero", loreClass = "", currentHp = 300, maxHp = 300, currentMp = 0, maxMp = 0, spells = listOf(volt, flame, weak))

    private fun pick(tried: Set<String>, known: Set<String> = emptySet()) =
        AutoPlayer.choose(AutoPolicy.SENSIBLE, hero, listOf(hero), listOf(foe), { known }, usesMana = false, tried = { tried })!!.spell.id

    @Test
    fun `it tries a new school, then settles on the best`() {
        assertEquals("volt", pick(tried = emptySet()))
        assertEquals("flame", pick(tried = setOf("ELECTROMANCY")))
        // A much weaker spell isn't worth a try; with both strong schools tried, the strongest.
        assertEquals("volt", pick(tried = setOf("ELECTROMANCY", "PYROMANCY")))
        // A known weakness wins outright.
        assertEquals("flame", pick(tried = setOf("ELECTROMANCY", "PYROMANCY"), known = setOf("PYROMANCY")))
    }
}
