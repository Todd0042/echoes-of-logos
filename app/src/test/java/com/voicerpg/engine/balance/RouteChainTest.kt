package com.voicerpg.engine.balance

import com.voicerpg.engine.combat.AutoPolicy
import com.voicerpg.engine.content.GameContent
import com.voicerpg.engine.model.PlayerCustomization
import com.voicerpg.engine.story.PartyProgression
import com.voicerpg.engine.story.StoryRouteWalker
import com.voicerpg.engine.testing.TemplateFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Mechanics test (template fixture): the balance simulator plays a route as the game does. The HP a fight leaves is
 * what the next one starts with, unless the story rests the party on the way (healPartyOnEnter).
 */
class RouteChainTest {

    @get:Rule val templateFixture = TemplateFixture()

    private val player = PlayerCustomization(name = "Hero", heroClassId = "battlemage")
    private val route = StoryRouteWalker.RouteSpec("battlemage", player)

    @Test
    fun `a rest heals half or all of what is missing and revives the fallen at half`() {
        val rest = GameContent.nodes.getValue("hall_rest")
        val hero = player.newGameHeroStats()
        val hurt = listOf(hero.copy(currentHp = hero.maxHp - 100), hero.copy(id = "fallen", currentHp = 0))

        val full = PartyProgression.onEnterNode(hurt, rest, emptyMap())
        assertEquals(hero.maxHp, full[0].currentHp)
        assertEquals(hero.maxHp / 2, full[1].currentHp)

        val half = PartyProgression.onEnterNode(hurt, rest.copy(healPartyOnEnter = "half"), emptyMap())
        assertEquals(hero.maxHp - 50, half[0].currentHp)
        assertEquals(hero.maxHp / 2, half[1].currentHp)
    }

    @Test
    fun `damage carries into the next fight unless the story rests the party`() {
        val battles = StoryRouteWalker.battlesOn(route)
        assertTrue("the fixture route has fights", battles.size >= 2)
        val first = battles.first().partyEntering(null)
        assertEquals("a new game's hero", player.newGameHeroStats().maxHp, first.first { it.id == "hero" }.currentHp)

        val hurt = first.map { it.copy(currentHp = it.maxHp / 3) }
        val next = battles[1]
        assertTrue("no rest between the fixture's fights", next.entered.none { it.node.healPartyOnEnter != null })
        assertEquals("damage carries", hurt.first { it.id == "hero" }.currentHp, next.partyEntering(hurt).first { it.id == "hero" }.currentHp)

        // The same fight with the story's rest on the way in.
        val rest = GameContent.nodes.getValue("hall_rest")
        val rested = next.copy(entered = next.entered + StoryRouteWalker.EnteredNode(rest, next.flags, emptyList()))
        val hero = rested.partyEntering(hurt).first { it.id == "hero" }
        assertEquals("a full rest on the way heals", hero.maxHp, hero.currentHp)
    }

    @Test
    fun `a played route walks into each fight with what the last one left`() {
        val fights = BalanceTargets.routeFights().filter { it.route == route.label }
        val played = RouteChain.play(fights, AutoPolicy.SENSIBLE, resonance = 1.5f, seed = 1)
        assertEquals(fights.size, played.size)
        played.zipWithNext().forEach { (before, next) ->
            val left = PartyProgression.afterBattle(BattleSimulator.run(
                RouteChain.scaled(before.setup, 1f, 1f), AutoPolicy.SENSIBLE, 1.5f, 1000 + played.indexOf(before)).party)
            if (before.attempts == 1) assertEquals("${next.fight.encounterId}: walks in with what ${before.fight.encounterId} left",
                next.fight.battle.partyEntering(left), next.setup.partyStats)
        }
    }
}
