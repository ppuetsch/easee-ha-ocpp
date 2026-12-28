package de.puetsch.easeeocpp.control

import de.puetsch.easeeocpp.config.ControlProperties
import de.puetsch.easeeocpp.domain.model.Ampere
import de.puetsch.easeeocpp.domain.model.ChargerId
import de.puetsch.easeeocpp.domain.model.ChargerSnapshot
import de.puetsch.easeeocpp.domain.model.ChargerStatus
import io.qameta.allure.Epic
import io.qameta.allure.Feature
import io.qameta.allure.Story
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@Epic("Regelung")
@Feature("Verteilungsmodus")
class PriorityModeTrackerTest {

    private val tracker = PriorityModeTracker(ControlProperties())
    private val bothLimitsSet: Map<ChargerId, Ampere> = mapOf(MULTONNEN_ID to 16, EINGANGSSEITE_ID to 16)

    @ParameterizedTest
    @ValueSource(strings = [MULTONNEN_ID, EINGANGSSEITE_ID])
    @Story("Ein Auto lädt nicht")
    fun `either charger idle for 2 min switches to shared`(idleCharger: ChargerId) {
        val oneIdle = oneIdle(idleCharger)
        update(0, oneIdle)

        assertEquals(AllocationMode.PRIORITIZED, update(119, oneIdle))
        assertEquals(AllocationMode.SHARED, update(120, oneIdle))
    }

    @Test
    @Story("Ein Auto lädt nicht")
    fun `a short charge restarts the idle time`() {
        update(0, oneIdle(MULTONNEN_ID))
        update(60, bothCharging())
        update(61, oneIdle(MULTONNEN_ID))

        assertEquals(AllocationMode.PRIORITIZED, update(61 + 119, oneIdle(MULTONNEN_ID)))
        assertEquals(AllocationMode.SHARED, update(61 + 120, oneIdle(MULTONNEN_ID)))
    }

    @Test
    @Story("Ein Auto lädt nicht")
    fun `a charger without a set limit never counts as idle`() {
        val onlyPrioLimit = mapOf(MULTONNEN_ID to 16, EINGANGSSEITE_ID to 0)
        update(0, oneIdle(EINGANGSSEITE_ID), limits = onlyPrioLimit)

        assertEquals(AllocationMode.PRIORITIZED, update(600, oneIdle(EINGANGSSEITE_ID), limits = onlyPrioLimit))
    }

    @Test
    @Story("Ein Auto lädt nicht")
    fun `a full vehicle stays in shared mode without flapping`() {
        update(0, oneIdle(EINGANGSSEITE_ID))

        val modes = (120L..7200L step 5).map { update(it, oneIdle(EINGANGSSEITE_ID)) }

        assertEquals(setOf(AllocationMode.SHARED), modes.toSet())
    }

    @Test
    @Story("Beide laden")
    fun `charging status ends shared mode before the meter reports any power`() {
        update(0, oneIdle(EINGANGSSEITE_ID))
        update(120, oneIdle(EINGANGSSEITE_ID))

        val justStarted = listOf(charging(MULTONNEN_ID), chargerSnapshot(EINGANGSSEITE_ID, status = ChargerStatus.CHARGING, power = 0.0))

        assertEquals(AllocationMode.PRIORITIZED, update(121, justStarted))
    }

    @Test
    @Story("Beide laden")
    fun `power of 100 W ends shared mode even if the status lags behind`() {
        update(0, oneIdle(EINGANGSSEITE_ID))
        update(120, oneIdle(EINGANGSSEITE_ID))

        val drawingPower = listOf(charging(MULTONNEN_ID), idle(EINGANGSSEITE_ID, power = 100.0))

        assertEquals(AllocationMode.PRIORITIZED, update(121, drawingPower))
    }

    @Test
    @Story("Wechsel der Anzahl")
    fun `unplugging one vehicle restarts the idle time from zero`() {
        update(0, oneIdle(MULTONNEN_ID))
        update(60, oneIdle(MULTONNEN_ID), pluggedIn = setOf(MULTONNEN_ID))
        update(90, oneIdle(MULTONNEN_ID))

        assertEquals(AllocationMode.PRIORITIZED, update(90 + 119, oneIdle(MULTONNEN_ID)))
        assertEquals(AllocationMode.SHARED, update(90 + 120, oneIdle(MULTONNEN_ID)))
    }

    @Test
    @Story("Wechsel der Anzahl")
    fun `shared mode is left when only one vehicle is still plugged in`() {
        update(0, oneIdle(MULTONNEN_ID))
        update(120, oneIdle(MULTONNEN_ID))

        assertEquals(AllocationMode.PRIORITIZED, update(130, oneIdle(MULTONNEN_ID), pluggedIn = setOf(EINGANGSSEITE_ID)))
    }

    private fun update(
        second: Long,
        snapshots: List<ChargerSnapshot>,
        pluggedIn: Set<ChargerId> = setOf(MULTONNEN_ID, EINGANGSSEITE_ID),
        limits: Map<ChargerId, Ampere> = bothLimitsSet,
    ): AllocationMode = tracker.update(CONTROL_START.plusSeconds(second), pluggedIn, snapshots, limits)

    private fun bothCharging(): List<ChargerSnapshot> = listOf(charging(MULTONNEN_ID), charging(EINGANGSSEITE_ID))

    private fun oneIdle(idleCharger: ChargerId): List<ChargerSnapshot> =
        listOf(MULTONNEN_ID, EINGANGSSEITE_ID).map { if (it == idleCharger) idle(it) else charging(it) }

    private fun charging(chargerId: ChargerId): ChargerSnapshot = chargerSnapshot(chargerId, power = 3500.0)

    private fun idle(chargerId: ChargerId, power: Double = 0.0): ChargerSnapshot =
        chargerSnapshot(chargerId, status = ChargerStatus.SUSPENDED_EV, power = power)
}
