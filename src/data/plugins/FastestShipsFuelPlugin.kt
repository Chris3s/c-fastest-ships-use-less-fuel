package data.plugins

import com.fs.starfarer.api.BaseModPlugin
import com.fs.starfarer.api.EveryFrameScript
import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CampaignFleetAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI

@Suppress("unused")
class FastestShipsFuelPlugin : BaseModPlugin() {

    override fun onGameLoad(newGame: Boolean) {
        Global.getSector().addTransientScript(EveryFrameFuelModifier())
    }

    class EveryFrameFuelModifier : EveryFrameScript {

        companion object {
            private const val MODIFIER_ID = "Ships slowing down because of fleet speed cap"
            private const val UPDATE_INTERVAL_SECONDS = 0.2f // Check 5 times per second
        }

        private var timer = 0f

        override fun isDone(): Boolean = false

        override fun runWhilePaused(): Boolean = true

        override fun advance(amount: Float) {
            // 'amount' is the real-time seconds passed during this specific frame rendering
            timer += amount

            // Only run the loop if 0.2 seconds have passed since the last calculation
            if (timer >= UPDATE_INTERVAL_SECONDS) {
                timer = 0f // Reset the calculation window clock

                val playerFleet: CampaignFleetAPI = Global.getSector().playerFleet ?: return

                val members: List<FleetMemberAPI> = playerFleet.fleetData.membersListCopy
                val activeMembers = members.filter { !it.isMothballed }

                // Always clear mothballed ships explicitly rather than relying on a future
                // tick to catch them once un-mothballed.
                for (member in members) {
                    if (member.isMothballed) {
                        member.stats.fuelUseMod.unmodifyMult(MODIFIER_ID)
                    }
                }

                if (activeMembers.isEmpty()) return

                // 1. Compute the fleet's own slowest-ship bottleneck directly from member burn
                // levels, rather than trusting fleetData.minBurnLevel, which reflects the
                // fleet's actual travel speed (cargo/fuel overload, escorts, etc.) and can
                // diverge from "the slowest ship's max burn" that the mod is meant to track.
                val slowestShipBurn = activeMembers.minOf { it.stats.maxBurnLevel.modifiedValue }
                if (slowestShipBurn <= 0f) return

                for (member in activeMembers) {
                    // 2. Explicit Java method call guarantees the absolute final post-hullmod, post-skill travel burn
                    val shipMaxBurn = member.stats.maxBurnLevel.modifiedValue

                    // 3. Process the fuel reduction if this specific engine has excess capability
                    if (shipMaxBurn > slowestShipBurn) {
                        val burnDifference = shipMaxBurn - slowestShipBurn

                        // Calculation matching your rule: (10 - 7) / 10 = 0.30 (30% reduction)
                        val fuelReductionPercent = burnDifference / shipMaxBurn

                        // Caps the reduction at 80% maximum so ships never run completely fuel-free
                        val actualReduction = fuelReductionPercent.coerceAtMost(0.80f)

                        val fuelMultiplier = 1.0f - actualReduction

                        // 4. Explicit Java method targets the modifier engine, forcing it straight onto tooltip cards
                        member.stats.fuelUseMod.modifyMult(MODIFIER_ID, fuelMultiplier)
                    } else {
                        // Instantly clears modifications if the ship matches or acts as the bottleneck
                        member.stats.fuelUseMod.unmodifyMult(MODIFIER_ID)
                    }
                }
            }
        }
    }
}