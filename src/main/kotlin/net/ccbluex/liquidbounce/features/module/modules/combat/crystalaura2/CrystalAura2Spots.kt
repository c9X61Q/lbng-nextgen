/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2

import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.ccbluex.liquidbounce.utils.entity.getDamageFromExplosion
import net.ccbluex.liquidbounce.utils.block.getSortedSphere
import net.ccbluex.liquidbounce.utils.block.isUnobstructed
import net.ccbluex.liquidbounce.utils.block.stateOrEmpty
import net.ccbluex.liquidbounce.utils.math.topCenter
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.level.ServerExplosion
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/**
 * The candidate layer: which spots a crystal may go on, which crystals may be hit, and what either would cost.
 *
 * Every rule here was read from this Minecraft version's own bytecode rather than assumed - the placement rule in
 * particular has changed across versions, and a wrong one produces a module that quietly tries to place where the game
 * will refuse.
 *
 * The damage numbers are the game's own calculation at the target's *current* position. They are not predictions of
 * where it will be: the spec is explicit that an estimate must not be presented as a confirmed value, and a number that
 * is silently a guess is worse than no number.
 */
@Suppress("TooManyFunctions")
internal object CrystalAura2Spots : MinecraftShortcuts {

    /** Where a crystal would go, and what it would cost. */
    internal class Placement(
        /** The base block the crystal is placed on. */
        val base: BlockPos,
        /** Where the explosion would be, at the top centre of [base]. */
        val explosion: Vec3,
        val selfDamage: Float,
        val targetDamage: Float,
        /** Normalised explosion damage, the metric the action is chosen by. */
        val efficiency: Float,
    )

    /** A crystal already in the world, and what detonating it would cost. */
    internal class Detonation(
        val crystal: EndCrystal,
        val selfDamage: Float,
        val targetDamage: Float,
        val efficiency: Float,
    )

    /**
     * Base blocks a crystal could be placed on, nearest to the target first.
     *
     * The three conditions are `EndCrystalItem.useOn`'s own: the base must be obsidian or bedrock, the block above must
     * be empty, and the two blocks above must hold no entity - which is the same box the game checks, so a spot this
     * list offers is a spot the game accepts.
     */
    fun placementBases(target: LivingEntity, radius: Float): List<BlockPos> {
        return searchPositions(target, radius).asSequence()
            .filter { base ->
                val block = base.stateOrEmpty.block
                (block == Blocks.OBSIDIAN || block == Blocks.BEDROCK) && crystalSpaceClear(base)
            }
            .take(MAX_SCORED_BASES)
            .toList()
    }

    fun basePlacements(target: LivingEntity, radius: Float): List<Placement> {
        // The reference searches two levels only: the player's own level and the one above it, with the obsidian going
        // underneath. Letting the sphere put a base above the target's head buries the blast in the base itself, and
        // each refused crystal then adds another base until the target is walled in.
        val highestBaseY = player.blockPosition().y
        return searchPositions(target, radius).asSequence()
            .filter { base ->
                base.y <= highestBaseY &&
                    base.stateOrEmpty.canBeReplaced() && world.isEmptyBlock(base.above()) &&
                    base.isUnobstructed() && crystalSpaceClear(base)
            }
            .take(MAX_BASE_CANDIDATES)
            .mapNotNull { scoreBasePlacement(it, target) }
            .sortedByDescending { it.efficiency }
            .toList()
    }

    /**
     * Positions worth looking at, measured from the player rather than from the target.
     *
     * A crystal has to be placed and hit from the player's own reach, so a base next to the enemy is useless when the
     * enemy is farther away than an arm's length. Searching around the player, and trying the side facing the target
     * first, is what keeps the module acting in a fight that happens at range - searching around the target instead
     * finds nothing to click and looks like the module is simply broken.
     */
    private fun searchPositions(target: LivingEntity, radius: Float): List<BlockPos> {
        val centre = player.blockPosition()
        val around = centre.getSortedSphere(radius)
        val toTargetX = target.x - player.x
        val toTargetZ = target.z - player.z
        val toward = ArrayList<BlockPos>(around.size)
        val rest = ArrayList<BlockPos>(around.size)
        for (pos in around) {
            val dx = pos.x + 0.5 - player.x
            val dz = pos.z + 0.5 - player.z
            if (dx * toTargetX + dz * toTargetZ >= 0.0) toward += pos else rest += pos
        }
        toward += rest
        return toward
    }

    private fun crystalSpaceClear(base: BlockPos): Boolean {
        if (!world.isEmptyBlock(base.above())) return false
        val above = base.above()
        val box = AABB(
            base.x.toDouble(), above.y.toDouble(), base.z.toDouble(),
            base.x + 1.0, above.y + 2.0, base.z + 1.0,
        )
        return world.getEntities(null, box).isEmpty()
    }

    /** Crystals near [centre] that could be hit. */
    fun crystalsAround(centre: Vec3, radius: Double): List<EndCrystal> {
        val box = AABB(
            centre.x - radius, centre.y - radius, centre.z - radius,
            centre.x + radius, centre.y + radius, centre.z + radius,
        )
        return world.getEntitiesOfClass(EndCrystal::class.java, box) { !it.isRemoved }
    }

    /**
     * Scores placing a crystal on [base], or returns `null` when the spot breaks a safety rule.
     *
     * A spot is refused when it would hurt the player more than `maxSelfDamage`, leave them below `minHealth`, or the
     * blast where the target stands is weaker than `minEfficiency` - the same three refusals the settings name.
     */
    fun scorePlacement(base: BlockPos, target: LivingEntity): Placement? = scorePlacement(base, target, null)

    private fun scoreBasePlacement(base: BlockPos, target: LivingEntity): Placement? =
        scorePlacement(base, target, base)

    private fun scorePlacement(base: BlockPos, target: LivingEntity, include: BlockPos?): Placement? {
        val explosion = base.topCenter
        val self = player.getDamageFromExplosion(
            explosion,
            maxBlastResistance = TERRAIN_BLAST_RESISTANCE,
            include = include,
        )
        if (!safe(self)) return null
        val efficiency = efficiencyOf(target, explosion)
        if (!worth(efficiency)) return null
        val dealt = target.getDamageFromExplosion(
            explosion,
            maxBlastResistance = TERRAIN_BLAST_RESISTANCE,
            include = include,
        )
        return Placement(base, explosion, self, dealt, efficiency)
    }

    /** Scores detonating [crystal], or returns `null` when it breaks a safety rule. */
    fun scoreDetonation(crystal: EndCrystal): Detonation? {
        val target = ModuleCrystalAura2.targetTracker.target ?: return null
        val explosion = crystal.position()
        val self = player.getDamageFromExplosion(explosion, maxBlastResistance = TERRAIN_BLAST_RESISTANCE)
        if (!safe(self)) return null
        val efficiency = efficiencyOf(target, explosion)
        if (!worth(efficiency)) return null
        val dealt = target.getDamageFromExplosion(explosion, maxBlastResistance = TERRAIN_BLAST_RESISTANCE)
        return Detonation(crystal, self, dealt, efficiency)
    }

    /**
     * The reference implementation's efficiency: the *unmitigated* explosion damage, normalised by the largest hit a
     * crystal can deal.
     *
     * Armour is deliberately not applied here. An armoured enemy still stands in the same blast, and scoring by
     * post-armour HP makes a fight against geared players look worthless even when the crystal lands on their feet -
     * which is exactly the situation where the aura is supposed to act. Self-damage is judged separately, in real HP,
     * by [safe].
     */
    private fun efficiencyOf(target: LivingEntity, explosion: Vec3): Float {
        val normalized = sqrt(target.distanceToSqr(explosion)) / CRYSTAL_DIAMETER
        if (normalized > 1.0) return -1f
        val density = ServerExplosion.getSeenPercent(explosion, target)
        val impact = (1.0 - normalized) * density
        val damage = (impact * impact + impact) / 2.0 * DAMAGE_SCALE * CRYSTAL_DIAMETER + 1.0
        return (damage / MAX_RAW_DAMAGE).toFloat()
    }

    private fun worth(efficiency: Float): Boolean =
        efficiency > 0f && efficiency * 100f >= ModuleCrystalAura2.Advanced.minEfficiency.get()

    /**
     * Whether taking [selfDamage] is acceptable.
     *
     * Two separate refusals: an explosion above the configured limit at all, and one that would leave the player under
     * their minimum health. The second is what catches the case where a "small" explosion is still lethal.
     */
    private fun safe(selfDamage: Float): Boolean {
        if (selfDamage > ModuleCrystalAura2.Advanced.maxSelfDamage.get()) return false
        val healthAfter = player.health + player.absorptionAmount - selfDamage
        return healthAfter >= ModuleCrystalAura2.Advanced.minHealth.get()
    }

    /**
     * Blocks resist explosions up to this much before they stop the blast entirely.
     *
     * Passing it to the damage calculation makes terrain count: a crystal buried behind stone does less damage, which
     * is what the game does and what the module has to agree with.
     */
    private const val TERRAIN_BLAST_RESISTANCE = 9f

    /** Crystal blast radius, the modern damage scale, and the raw damage a point-blank crystal approaches. */
    private const val CRYSTAL_DIAMETER = 12.0
    private const val DAMAGE_SCALE = 8.0
    private const val MAX_RAW_DAMAGE = DAMAGE_SCALE * CRYSTAL_DIAMETER + 1.0

    private const val MAX_SCORED_BASES = 64
    private const val MAX_BASE_CANDIDATES = 32

}
