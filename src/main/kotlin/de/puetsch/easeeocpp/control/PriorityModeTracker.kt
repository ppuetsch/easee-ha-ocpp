package de.puetsch.easeeocpp.control

import de.puetsch.easeeocpp.config.ControlProperties
import de.puetsch.easeeocpp.domain.model.Ampere
import de.puetsch.easeeocpp.domain.model.ChargerId
import de.puetsch.easeeocpp.domain.model.ChargerSnapshot
import de.puetsch.easeeocpp.domain.model.ChargerStatus
import java.time.Duration
import java.time.Instant

enum class AllocationMode { PRIORITIZED, SHARED }

private const val CHARGERS_FOR_SHARING = 2

/**
 * Entscheidet bei zwei angesteckten Autos, ob beide Charger sich den Strom teilen müssen (PRIORITIZED) oder ob
 * höchstens ein Auto lädt und beide Charger den Gesamtstrom bekommen (SHARED). Zieht eines der Autos trotz
 * gesetztem Limit lange genug nichts, wird es SHARED. Sobald beide laden, gilt sofort wieder PRIORITIZED,
 * damit die Autos zusammen nicht über die Circuit-Grenze kommen.
 *
 * Die Zeit kommt als Parameter aus dem injizierten Clock des Zyklus. Nicht thread-safe: ein Zyklus pro Zeit.
 */
class PriorityModeTracker(private val properties: ControlProperties) {

    private var mode = AllocationMode.PRIORITIZED
    private val idleSince = mutableMapOf<ChargerId, Instant>()

    fun update(
        now: Instant,
        pluggedIn: Set<ChargerId>,
        snapshots: List<ChargerSnapshot>,
        lastAppliedLimits: Map<ChargerId, Ampere>,
    ): AllocationMode {
        if (pluggedIn.size != CHARGERS_FOR_SHARING) return reset()
        val candidates = snapshots.filter { it.chargerId in pluggedIn }
        trackIdleTimes(now, candidates, lastAppliedLimits)
        mode = when {
            candidates.all { isCharging(it) } -> AllocationMode.PRIORITIZED
            candidates.any { hasBeenIdleLongEnough(it, now) } -> AllocationMode.SHARED
            else -> mode
        }
        return mode
    }

    private fun reset(): AllocationMode {
        mode = AllocationMode.PRIORITIZED
        idleSince.clear()
        return mode
    }

    private fun trackIdleTimes(now: Instant, snapshots: List<ChargerSnapshot>, lastAppliedLimits: Map<ChargerId, Ampere>) {
        snapshots.forEach { snapshot ->
            val limitIsSet = (lastAppliedLimits[snapshot.chargerId] ?: 0) >= properties.minChargeCurrent
            if (limitIsSet && !isCharging(snapshot)) {
                idleSince.putIfAbsent(snapshot.chargerId, now)
            } else {
                idleSince.remove(snapshot.chargerId)
            }
        }
    }

    private fun hasBeenIdleLongEnough(snapshot: ChargerSnapshot, now: Instant): Boolean {
        val since = idleSince[snapshot.chargerId] ?: return false
        return Duration.between(since, now) >= properties.idleAfter
    }

    /** Der Status meldet ein anlaufendes Auto sofort, der Messwert erst bis zu 30 s später. */
    private fun isCharging(snapshot: ChargerSnapshot): Boolean =
        snapshot.status == ChargerStatus.CHARGING || snapshot.power >= properties.idlePowerThreshold
}
