package com.voicerpg.engine.story

import com.voicerpg.engine.content.GameContent
import com.voicerpg.engine.content.HeroClassDef
import com.voicerpg.engine.model.DialogueNode
import com.voicerpg.engine.model.PartyMember
import com.voicerpg.engine.model.SavedCharacterStats

/**
 * What the story does to the party between fights: a class assigned on a node, a rest, a companion joining, and
 * the party a fight leaves behind. The game (StoryViewModel) and the balance simulator (StoryRouteWalker) both use
 * these, so fights are balanced for the HP the player really walks in with.
 */
object PartyProgression {

    /** A story node assigns the hero a class: the hero takes the class's starting stats. */
    fun assignClass(stats: List<SavedCharacterStats>, heroClass: HeroClassDef): List<SavedCharacterStats> =
        stats.map { stat ->
            if (stat.id == "hero") stat.copy(
                loreClass = heroClass.title,
                currentHp = heroClass.startingHp,
                maxHp = heroClass.startingHp,
                currentMp = heroClass.startingMp,
                maxMp = heroClass.startingMp,
                speed = heroClass.startingSpeed
            ) else stat
        }

    /**
     * Entering [node] with [flags] (the node's own flag already set): its rest (`healPartyOnEnter`), then every
     * companion whose `joinWhenFlag` is set and who isn't in the party joins at full strength.
     */
    fun onEnterNode(stats: List<SavedCharacterStats>, node: DialogueNode, flags: Map<String, Boolean>): List<SavedCharacterStats> {
        var updated = rest(stats, node.healPartyOnEnter)
        for (character in GameContent.characters.values) {
            val joinFlag = character.joinWhenFlag
            if (joinFlag != null && flags[joinFlag] == true && character.combat != null && updated.none { it.id == character.id }) {
                character.toSavedStats()?.let { updated = updated + it }
            }
        }
        return updated
    }

    /** A rest: `"full"` restores everyone, `"half"` half of what's missing; either revives the fallen at half. */
    fun rest(stats: List<SavedCharacterStats>, kind: String?): List<SavedCharacterStats> {
        var updated = stats
        when (kind?.lowercase()) {
            "full" -> updated = updated.map { member ->
                if (member.currentHp <= 0) member.copy(currentHp = member.maxHp / 2, currentMp = member.maxMp / 2)
                else member.copy(currentHp = member.maxHp, currentMp = member.maxMp)
            }
            // Ordinary rest: recover HALF of missing HP/MP (attrition keeps healing and caution meaningful); a
            // fallen comrade is revived at half vitals.
            "half" -> updated = updated.map { member ->
                val missingHp = (member.maxHp - member.currentHp).coerceAtLeast(0)
                val missingMp = (member.maxMp - member.currentMp).coerceAtLeast(0)
                member.copy(
                    currentHp = if (member.currentHp <= 0) member.maxHp / 2 else (member.currentHp + missingHp / 2).coerceAtMost(member.maxHp),
                    currentMp = if (member.currentMp <= 0) member.maxMp / 2 else (member.currentMp + missingMp / 2).coerceAtMost(member.maxMp)
                )
            }
        }
        return updated
    }

    /**
     * The party the story keeps after a fight, won or lost: everyone who fought, as they ended it, then the game's rest
     * after every fight if it has one (balance.json `restAfterFight`, e.g. a game where each fight is a work shift).
     */
    fun afterBattle(party: List<PartyMember>): List<SavedCharacterStats> = rest(party.map { member ->
        SavedCharacterStats(
            id = member.id,
            name = member.name,
            loreClass = member.loreClass,
            currentHp = member.currentHp,
            maxHp = member.maxHp,
            currentMp = member.currentMp,
            maxMp = member.maxMp,
            speed = member.speed
        )
    }, GameContent.balance.restAfterFight)
}
