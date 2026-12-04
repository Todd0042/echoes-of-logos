package com.voicerpg.engine.balance

import com.voicerpg.engine.combat.AutoPolicy
import com.voicerpg.engine.content.GameContent
import com.voicerpg.engine.balance.BalanceTargets.Kind
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Contract test (the game's own content): its story fights get harder as the story goes on, effort matters both
 * ways, nothing loops, every spell earns its place and Pure Story Mode always wins (plan E10).
 *
 * Every route (each campaign track, department or hero class) is played start to finish by each player below, the
 * way the game plays it (RouteChain): a fight starts with the HP the last one left, after the story's rests and
 * recruits on the way; the bestiary carries; a loss is retried from the same state. Safety margin is judged on the
 * HP the party walks in with.
 *  - a SENSIBLE player at the game's balance point (`balanceResonance`, x1.5 by default), three seeds: the targets;
 *  - the same player at x1.1 (lazy) and x1.8 (bold), and a SPAM player at the balance point: effort matters;
 *  - Pure Story Mode (FASTEST at x1.8): it must win every fight.
 *
 * Writes `app/build/reports/balance.txt` every run; fails only for a game whose `combat/balance.json` has
 * `"enforce": 1`.
 */
class BalanceContractTest {

    data class Row(
        val route: String, val encounterId: String, val kind: Kind,
        /** The party's HP walking in, as a share of its maximum (the sensible player, damage carried). */
        val hpIn: Float,
        val rounds: Int, val margin: Float, val winRate: Float, val support: Float,
        val lazyWon: Boolean, val lazyMargin: Float, val boldWon: Boolean, val boldMargin: Float,
        val spamRounds: Int, val spamWon: Boolean, val storyModeWon: Boolean, val stuck: Boolean,
        val problems: List<String>
    )

    private fun fmt(f: Float) = String.format(Locale.US, "%.2f", f)

    @Test
    fun `story fights meet the balance targets`() {
        val balance = GameContent.balance
        val at = balance.balanceResonance
        val rows = mutableListOf<Row>()
        val usedByRoute = mutableMapOf<String, MutableSet<String>>()
        val kitByRoute = mutableMapOf<String, MutableSet<String>>()

        // Each player plays the whole route as the game does (RouteChain): damage, rests and the bestiary carry.
        for ((route, fights) in BalanceTargets.routeFights().groupBy { it.route }) {
            val sensibleRuns = (1..3).map { RouteChain.play(fights, AutoPolicy.SENSIBLE, at, seed = it) }
            val lazyRun = RouteChain.play(fights, AutoPolicy.SENSIBLE, 1.1f, seed = 7)
            val boldRun = RouteChain.play(fights, AutoPolicy.SENSIBLE, 1.8f, seed = 7)
            val spamRun = RouteChain.play(fights, AutoPolicy.SPAM, at, seed = 7)
            val storyRun = RouteChain.play(fights, AutoPolicy.FASTEST, 1.8f, seed = 7)
            fights.forEachIndexed { i, fight ->
                val setup = sensibleRuns[0][i].setup
                val kind = fight.kind
                val b = fight
                val sensible = sensibleRuns.map { it[i].first }
                val lazy = lazyRun[i].first
                val bold = boldRun[i].first
                val spam = spamRun[i].first
                val story = storyRun[i].first
                val hpIn = sensible.map { it.partyStartHp.toFloat() / it.partyMaxHp.coerceAtLeast(1) }.sorted()[1]

                val wins = sensible.filter { it.won }
                val rounds = (wins.ifEmpty { sensible }).map { it.rounds }.sorted()[(wins.ifEmpty { sensible }).size / 2]
                val margin = sensible.map { it.safetyMargin }.sorted()[1]
                val support = sensible.map { it.supportShare }.average().toFloat()
                val stuck = (sensible + lazy + bold + spam + story).any { !it.finished }
                sensible.forEach { r -> usedByRoute.getOrPut(route) { mutableSetOf() } += r.spellsUsed }
                // The spells of the fighters in this fight (its own party list, else the story's party).
                val fighters = setup.encounter.initialParty?.map { it.id } ?: setup.partyStats.map { it.id }
                fighters.forEach { id ->
                    kitByRoute.getOrPut(route) { mutableSetOf() } +=
                        GameContent.knownSpells(id, setup.player.heroClassId, setup.flags).filter { it.basePower > 0 && !it.isHeal && !it.isGuard }.map { it.id }
                }

                val problems = mutableListOf<String>()
                if (stuck) problems += "a fight never finished (a loop)"
                if (wins.size < 2) problems += "the sensible player at x${fmt(at)} won ${wins.size}/3"
                if (support > 0.34f) problems += "${(support * 100).toInt()}% of turns spent healing or restoring (max 34%)"
                if (!story.won) problems += "Pure Story Mode lost"
                // Win rate alone misses a fight that can kill a hero before the player gets a turn (plan-6edac69d).
                val earlyFalls = (sensible + lazy + bold + spam + story).flatMap { it.fellBeforeActing }.distinct()
                if (earlyFalls.isNotEmpty()) problems += "${earlyFalls.joinToString()} can fall before acting"
                val late = kind == Kind.LATE || kind == Kind.BOSS_LATE || kind == Kind.FINALE
                if ((kind == Kind.BOSS_LATE || kind == Kind.FINALE) && lazy.won && lazy.safetyMargin >= 1.0f) problems += "a lazy x1.1 player wins it comfortably"
                if (kind == Kind.EARLY && !(bold.won && bold.safetyMargin >= 2.0f)) problems += "a bold x1.8 player doesn't win it easily"
                // Only where spell choice mattered: the sensible player used two or more different attacks.
                val attacksUsed = sensible.flatMap { it.spellsUsed }.distinct().mapNotNull { GameContent.spellById(it) }.count { it.basePower > 0 && !it.isHeal && !it.isGuard }
                if (late && attacksUsed >= 2 && spam.won && spam.rounds < rounds * 1.2f) problems += "spamming the strongest spell is nearly as good (${spam.rounds} vs $rounds rounds)"

                rows += Row(route, b.encounterId, kind, hpIn, rounds, margin, wins.size / 3f, support,
                    lazy.won, lazy.safetyMargin, bold.won, bold.safetyMargin, spam.rounds, spam.won, story.won, stuck, problems)
            }
        }

        // Rounds and safety margin are judged on each fight's median across its routes (classes play differently;
        // the typical player is the target), reported on the fight's first row.
        rows.groupBy { it.encounterId }.forEach { (_, rs) ->
            val kind = rs.maxByOrNull { it.kind.ordinal }!!.kind
            val r = rs.map { it.rounds }.sorted()[rs.size / 2]
            val m = rs.map { it.margin }.sorted()[rs.size / 2]
            val first = rows.indexOf(rs.first())
            val extra = mutableListOf<String>()
            if (r !in kind.rounds) extra += "$r rounds across its routes (target ${kind.rounds.first}-${kind.rounds.last})"
            if (m !in kind.margin) extra += "safety margin ${fmt(m)} across its routes (target ${fmt(kind.margin.start)}-${fmt(kind.margin.endInclusive)})"
            if (extra.isNotEmpty()) rows[first] = rows[first].copy(problems = rows[first].problems + extra)
        }

        val unused = kitByRoute.flatMap { (route, kit) -> (kit - usedByRoute[route].orEmpty()).map { "$route: $it" } }
        val failing = rows.filter { it.problems.isNotEmpty() }
        val text = buildString {
            appendLine("Balance contract: ${rows.size} fights on ${kitByRoute.size.coerceAtLeast(rows.map { it.route }.distinct().size)} routes, " +
                "balanced at x${fmt(at)} (difficulty ${balance.difficulty}); ${failing.size} fight(s) off target, ${unused.size} spell(s) never the best choice" +
                if (balance.enforce) " [enforced]" else " [report only]")
            appendLine()
            appendLine(String.format(Locale.US, "%-22s %-40s %-9s %5s %6s %6s %5s %5s %-11s %-11s %-9s %s",
                "route", "fight", "kind", "hp in", "rounds", "margin", "win", "supp", "lazy x1.1", "bold x1.8", "spam", "story"))
            rows.forEach { r ->
                appendLine(String.format(Locale.US, "%-22s %-40s %-9s %4d%% %6d %6s %4d%% %4d%% %-11s %-11s %-9s %s",
                    r.route.take(22), r.encounterId.take(40), r.kind.label, (r.hpIn * 100).toInt(), r.rounds, fmt(r.margin), (r.winRate * 100).toInt(), (r.support * 100).toInt(),
                    (if (r.lazyWon) "won " else "lost ") + fmt(r.lazyMargin), (if (r.boldWon) "won " else "lost ") + fmt(r.boldMargin),
                    (if (r.spamWon) "won " else "lost ") + r.spamRounds, if (r.storyModeWon) "won" else "LOST"))
                r.problems.forEach { appendLine("    - $it") }
            }
            if (unused.isNotEmpty()) {
                appendLine()
                appendLine("Attack spells the sensible player never picked on their route:")
                unused.forEach { appendLine("  $it") }
            }
        }
        runCatching {
            val dir = listOf(File("build/reports"), File("app/build/reports")).firstOrNull { it.parentFile?.isDirectory == true } ?: File("build/reports")
            dir.mkdirs()
            File(dir, "balance.txt").writeText(text)
        }
        println(text)
        if (balance.enforce) {
            assertTrue("Balance contract (combat/balance.json enforce: 1):\n$text", failing.isEmpty() && unused.isEmpty())
        }
    }
}
