package com.voicerpg.engine.balance

import com.voicerpg.engine.content.GameContent
import com.voicerpg.engine.model.PlayerCustomization
import com.voicerpg.engine.story.StoryRouteWalker
import com.voicerpg.engine.testing.TemplateFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Mechanics test (template fixture): the balance simulator fights with the hero a new game really gives the player
 * (plan-6edac69d: Commander America started a new game with the class's HP while every fight was tuned for the
 * character file's HP, and was killed in two hits).
 */
class SimulatedHeroParityTest {

    @get:Rule val templateFixture = TemplateFixture()

    @Test
    fun `the simulated hero is the hero a new game starts with`() {
        // The fixture's battlemage has more HP and less speed than hero.json, so the old source would fail here.
        val battlemage = GameContent.classById("battlemage")
        val heroFile = GameContent.heroCharacter?.combat
        assertNotEquals("fixture: battlemage and hero.json must differ", heroFile?.maxHp, battlemage.startingHp)

        val player = PlayerCustomization(name = "Hero", heroClassId = "battlemage")
        val newGame = player.newGameHeroStats()
        assertEquals(battlemage.startingHp, newGame.maxHp)
        assertEquals(battlemage.startingSpeed, newGame.speed)

        val route = StoryRouteWalker.RouteSpec("battlemage", player)
        val battles = StoryRouteWalker.battlesOn(route)
        assertTrue("the fixture story has fights", battles.isNotEmpty())
        battles.forEach { b ->
            val hero = b.partyStats.first { it.id == "hero" }
            assertEquals("${b.encounterId}: max HP", newGame.maxHp, hero.maxHp)
            assertEquals("${b.encounterId}: MP", newGame.maxMp, hero.maxMp)
            assertEquals("${b.encounterId}: speed", newGame.speed, hero.speed)
        }
    }

    @Test
    fun `every route's simulated hero matches its new game`() {
        StoryRouteWalker.routes().forEach { route ->
            StoryRouteWalker.battlesOn(route).forEach { b ->
                val expected = b.player.newGameHeroStats()
                val hero = b.partyStats.first()
                assertEquals("${route.label}/${b.encounterId}", expected.copy(name = hero.name), hero)
            }
        }
    }
}
