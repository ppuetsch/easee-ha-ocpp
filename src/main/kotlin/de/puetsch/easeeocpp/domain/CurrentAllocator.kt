package de.puetsch.easeeocpp.domain

import de.puetsch.easeeocpp.config.ControlProperties
import de.puetsch.easeeocpp.domain.model.AllocationResult
import de.puetsch.easeeocpp.domain.model.Ampere
import de.puetsch.easeeocpp.domain.model.ChargerId
import de.puetsch.easeeocpp.domain.model.ChargerLimit

private const val CHARGERS_NEEDING_MINIMUM_FOR_REBALANCE = 2

/**
 * Verteilt den Gesamtstrom auf zwei Charger.
 * - Ein Auto angesteckt: sein Charger bekommt den Gesamtstrom bis zur Circuit-Grenze.
 * - Zwei Autos angesteckt, höchstens eines lädt (sharedMode): beide Charger bekommen den Gesamtstrom als Limit.
 *   So kann das ladende Auto alles nutzen, und das andere jederzeit wieder anfangen.
 * - Zwei Autos angesteckt, beide laden: erst der Prio-Charger bis zu seiner Obergrenze, der Rest geht an den
 *   anderen. Zusammen bleiben sie unter der Circuit-Grenze.
 * Ausgelegt auf genau zwei Charger (der "andere" ist der erste nicht-prioritäre Charger).
 */
class CurrentAllocator(private val properties: ControlProperties) {

    fun allocate(
        totalCurrent: Ampere,
        priorityCharger: ChargerId,
        chargerIds: List<ChargerId>,
        pluggedIn: Set<ChargerId>,
        sharedMode: Boolean,
    ): AllocationResult {
        val otherCharger = chargerIds.firstOrNull { it != priorityCharger }
        val split = split(
            total = distributableCurrent(totalCurrent),
            priorityPluggedIn = priorityCharger in pluggedIn,
            otherPluggedIn = otherCharger != null && otherCharger in pluggedIn,
            sharedMode = sharedMode,
        )
        val limits = chargerIds.map { chargerId ->
            ChargerLimit(chargerId, currentFor(chargerId, priorityCharger, otherCharger, split))
        }
        return AllocationResult(limits = limits, totalCurrent = limits.sumOf { it.current })
    }

    private fun distributableCurrent(totalCurrent: Ampere): Ampere =
        belowMinimumToZero(totalCurrent.coerceIn(0, properties.circuitMaxCurrentPerPhase))

    private fun currentFor(
        chargerId: ChargerId,
        priorityCharger: ChargerId,
        otherCharger: ChargerId?,
        split: CurrentSplit,
    ): Ampere = when (chargerId) {
        priorityCharger -> split.priority
        otherCharger -> split.other
        else -> 0
    }

    private fun split(
        total: Ampere,
        priorityPluggedIn: Boolean,
        otherPluggedIn: Boolean,
        sharedMode: Boolean,
    ): CurrentSplit = when {
        priorityPluggedIn && otherPluggedIn && !sharedMode -> prioritizedSplit(total)
        else -> CurrentSplit(
            priority = if (priorityPluggedIn) total else 0,
            other = if (otherPluggedIn) total else 0,
        )
    }

    private fun prioritizedSplit(total: Ampere): CurrentSplit {
        val priority = minOf(total, properties.maxCurrentWhenBothCharging)
        val rest = total - priority
        if (shouldRebalanceForMinCurrent(total, rest)) {
            return CurrentSplit(priority = total - properties.minChargeCurrent, other = properties.minChargeCurrent)
        }
        return CurrentSplit(
            priority = priority,
            other = belowMinimumToZero(minOf(rest, properties.maxCurrentWhenBothCharging)),
        )
    }

    /**
     * Ohne Option bleibt ein Rest unter dem Mindeststrom ungenutzt. Mit Option wird der Prio-Charger gesenkt,
     * damit der andere Charger seinen Mindeststrom bekommt, sofern der Gesamtstrom dafür reicht.
     */
    private fun shouldRebalanceForMinCurrent(total: Ampere, rest: Ampere): Boolean =
        properties.allowRebalanceForMinCurrent &&
            rest < properties.minChargeCurrent &&
            total >= CHARGERS_NEEDING_MINIMUM_FOR_REBALANCE * properties.minChargeCurrent

    private fun belowMinimumToZero(amount: Ampere): Ampere =
        if (amount < properties.minChargeCurrent) 0 else amount

    private data class CurrentSplit(val priority: Ampere, val other: Ampere)
}
