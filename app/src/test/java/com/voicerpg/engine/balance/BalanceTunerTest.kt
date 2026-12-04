package com.voicerpg.engine.balance

import com.google.gson.GsonBuilder
import com.voicerpg.engine.combat.AutoPolicy
import com.voicerpg.engine.content.GameContent
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The balance tuner (on demand: `VB_BALANCE_TUNE=1 VB_TEST_FILTER="*BalanceTunerTest*" scripts/test_content_packs.sh
 * <game>`). For every story fight it searches how much to scale the enemies' HP and attack so the sensible player
 * at the game's balance point wins in the middle of the fight's target rounds with a safety margin in the middle
 * of its band (BalanceTargets), measured across every route that has the fight. Fights are tuned in story order, each
 * with the party as the sensible player walks in after the fights before it (RouteChain: carried damage, rests). Writes
 * `app/build/reports/balance-tuning.json` (`{ encounterId: { hpScale, attackScale, ... } }`) for
 * scripts/apply_balance_tuning.py to write into the game's encounters.json.
 */
class BalanceTunerTest {

    data class Tuning(val kind: String, val hpScale: Float, val attackScale: Float, val rounds: Int, val margin: Float, val winRate: Float)

    private data class Eval(val rounds: Int, val margin: Float, val winRate: Float, val support: Float = 0f, val fellBeforeActing: Boolean = false)

    /** VB_BALANCE_ONLY=<encounter id>: tune only that fight and print every run. */
    private val only: String? = System.getenv("VB_BALANCE_ONLY")?.ifBlank { null }
    private val debug get() = only != null

    /** One trial: a route's player (one of three seeds) walking into the fight with what they carry. */
    private data class Trial(val label: String, val setup: BattleSimulator.FightSetup, val seed: Int)

    private fun evaluate(trials: List<Trial>, hp: Float, attack: Float, at: Float): Eval {
        val labelled = trials.map { t -> t.label to BattleSimulator.run(RouteChain.scaled(t.setup, hp, attack), AutoPolicy.SENSIBLE, at, t.seed) }
        val runs = labelled.map { it.second }
        if (debug) labelled.forEach { (label, r) ->
            println(String.format(Locale.US, "    [%s] hp x%.2f atk x%.2f: %s %s rounds %d, in with %d/%d HP, took %d (margin %.2f), %d falls, %d/%d support, spells %s",
                label, hp, attack, if (r.finished) "finished" else "UNFINISHED", if (r.won) "won" else "lost", r.rounds, r.partyStartHp, r.partyMaxHp, r.damageTaken,
                r.safetyMargin, r.falls, r.supportActions, r.partyActions, r.spellsUsed))
        }
        val wins = runs.filter { it.won }
        val rounds = (wins.ifEmpty { runs }).map { it.rounds }.sorted().let { it[it.size / 2] }
        val margin = runs.map { it.safetyMargin }.sorted().let { it[it.size / 2] }
        return Eval(rounds, margin, wins.size.toFloat() / runs.size, runs.map { it.supportShare }.average().toFloat(),
            runs.any { it.fellBeforeActing.isNotEmpty() })
    }

    /** A route played by the sensible player (three seeds) up to the next fight, carrying what the game carries. */
    private class Walker(val fights: List<BalanceTargets.RouteFight>, val at: Float) {
        var next = 0
        val carries = List(3) { RouteChain.Carry() }
        fun advanceTo(encounterId: String, scales: RouteChain.Scales): Boolean {
            while (next < fights.size && fights[next].encounterId != encounterId) {
                carries.forEachIndexed { s, c -> c.play(fights[next], AutoPolicy.SENSIBLE, at, (s + 1) * 1000 + next, scales) }
                next++
            }
            return next < fights.size
        }
    }

    @Test
    fun `tune every story fight to its targets`() {
        assumeTrue("set VB_BALANCE_TUNE=1 to run the tuner", System.getenv("VB_BALANCE_TUNE") == "1")
        val at = GameContent.balance.balanceResonance
        val all = BalanceTargets.routeFights()
        val walkers = all.groupBy { it.route }.mapValues { (_, f) -> Walker(f, at) }
        val scales = mutableMapOf<String, Pair<Float, Float>>()
        val scaleOf = RouteChain.Scales { scales[it] ?: (1f to 1f) }
        // Fights in story order (earliest place on any route): each is tuned with the party as it walks in after the
        // fights before it, already tuned, the way the game plays them.
        val order = all.groupBy { it.encounterId }.entries.sortedBy { (_, fs) -> fs.minOf { it.battle.progress } }
        val out = linkedMapOf<String, Tuning>()
        for ((id, fights) in order) {
            val routes = fights.map { it.route }.distinct().take(4)
            val trials = routes.flatMap { r ->
                val w = walkers.getValue(r)
                if (!w.advanceTo(id, scaleOf)) emptyList()
                else w.carries.mapIndexed { s, c -> Trial(r, c.setupFor(w.fights[w.next]), (s + 1) * 1000 + w.next) }
            }
            if (trials.isEmpty() || (only != null && id != only)) continue
            // The hardest kind any route gives the fight decides its targets.
            val kind = fights.maxByOrNull { it.kind.ordinal }!!.kind
            var hp = 1f
            var attack = 1f
            var e = evaluate(trials, hp, attack, at)
            repeat(4) {
                // Damped steps (a partial move toward the target) so noisy fights settle instead of swinging past it.
                hp = (hp * Math.pow((kind.targetRounds / e.rounds.coerceAtLeast(1)).coerceIn(0.5f, 2f).toDouble(), 0.6).toFloat()).coerceIn(0.3f, 6f)
                e = evaluate(trials, hp, attack, at)
                attack = (attack * Math.pow((e.margin / kind.targetMargin).coerceIn(0.5f, 2f).toDouble(), 0.6).toFloat()).coerceIn(0.3f, 6f)
                e = evaluate(trials, hp, attack, at)
                // The sensible player must still win: ease off the attack until they do.
                var guard = 0
                // ... without spending more than about a third of its turns healing (no heal loops), and no hero may
                // fall before the player has had a turn for them.
                while ((e.winRate < 0.67f || e.support > 0.3f || e.fellBeforeActing) && attack > 0.3f && guard++ < 6) {
                    attack *= 0.85f
                    e = evaluate(trials, hp, attack, at)
                }
            }
            if (e.fellBeforeActing) println("  ! $id: a hero can still fall before acting (attack floor reached); fix speed or opening gauges by hand")
            scales[id] = hp to attack
            out[id] = Tuning(kind.label, hp, attack, e.rounds, e.margin, e.winRate)
            println(String.format(Locale.US, "%-40s %-9s hp x%.2f attack x%.2f -> %d rounds, margin %.2f, win %d%%",
                id.take(40), kind.label, hp, attack, e.rounds, e.margin, (e.winRate * 100).toInt()))
        }
        val dir = listOf(File("build/reports"), File("app/build/reports")).firstOrNull { it.parentFile?.isDirectory == true } ?: File("build/reports")
        dir.mkdirs()
        File(dir, "balance-tuning.json").writeText(GsonBuilder().setPrettyPrinting().create().toJson(out))
    }
}
