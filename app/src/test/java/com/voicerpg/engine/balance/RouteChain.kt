package com.voicerpg.engine.balance

import com.voicerpg.engine.combat.AutoPolicy
import com.voicerpg.engine.model.SavedCharacterStats
import com.voicerpg.engine.story.PartyProgression
import kotlin.math.roundToInt

/**
 * Plays a route's story fights in order as one player, the way the game does: the HP and MP a fight leaves are
 * what the next one starts with, after the story's rests and recruits on the way (PartyProgression, as
 * StoryViewModel does); the bestiary carries over; a lost fight is retried from the same state (restartBattle),
 * except in Pure Story Mode and in a game whose players press on after a defeat (balance.json `onDefeat: pressOn`),
 * where the story moves on with the beaten party.
 */
object RouteChain {

    /** One fight as the player met it: the setup they walked in with, their first attempt, and how many it took. */
    data class Played(
        val fight: BalanceTargets.RouteFight,
        val setup: BattleSimulator.FightSetup,
        val first: BattleSimulator.FightResult,
        val attempts: Int,
        val wonInTheEnd: Boolean
    )

    /** Enemy HP and attack scales per encounter (the tuner's trial values); 1 = as the content has it. */
    fun interface Scales { fun of(encounterId: String): Pair<Float, Float> }
    val UNSCALED = Scales { 1f to 1f }

    /** Retries a player takes at a lost fight before the simulation moves on anyway. */
    const val MAX_ATTEMPTS = 3

    fun scaled(setup: BattleSimulator.FightSetup, hp: Float, attack: Float): BattleSimulator.FightSetup =
        if (hp == 1f && attack == 1f) setup else setup.copy(encounter = setup.encounter.copy(enemies = setup.encounter.enemies.map { e ->
            val maxHp = (e.maxHp * hp).roundToInt().coerceAtLeast(1)
            e.copy(maxHp = maxHp, currentHp = maxHp, baseAttack = (e.baseAttack * attack).roundToInt().coerceAtLeast(1))
        }))

    /** The state a player carries between fights. */
    class Carry {
        var party: List<SavedCharacterStats>? = null
        var bestiary: Map<String, Set<String>> = emptyMap()

        /** [fight] as this player walks into it (unscaled enemies). */
        fun setupFor(fight: BalanceTargets.RouteFight): BattleSimulator.FightSetup =
            fight.setup.copy(partyStats = fight.battle.partyEntering(party), bestiary = bestiary)

        /** Plays [fight] (retrying a loss unless [policy] is Pure Story Mode) and carries what it leaves. */
        fun play(fight: BalanceTargets.RouteFight, policy: AutoPolicy, resonance: Float, seed: Int, scales: Scales): Played {
            val (hp, attack) = scales.of(fight.encounterId)
            val setup = setupFor(fight)
            var trial = scaled(setup, hp, attack)
            val first = BattleSimulator.run(trial, policy, resonance, seed)
            var last = first
            var attempts = 1
            val pressOn = policy == AutoPolicy.FASTEST || com.voicerpg.engine.content.GameContent.balance.pressOnAfterDefeat
            while (!last.won && !pressOn && attempts < MAX_ATTEMPTS) {
                // A retry starts from the same party; what the lost attempt taught the bestiary stays.
                trial = trial.copy(bestiary = last.bestiary)
                last = BattleSimulator.run(trial, policy, resonance, seed + 7919 * attempts)
                attempts++
            }
            party = PartyProgression.afterBattle(last.party)
            bestiary = last.bestiary
            return Played(fight, setup, first, attempts, last.won)
        }
    }

    /** Plays every fight of one route ([fights], in route order) as one player. */
    fun play(fights: List<BalanceTargets.RouteFight>, policy: AutoPolicy, resonance: Float, seed: Int, scales: Scales = UNSCALED): List<Played> {
        val carry = Carry()
        return fights.mapIndexed { i, f -> carry.play(f, policy, resonance, seed * 1000 + i, scales) }
    }
}
