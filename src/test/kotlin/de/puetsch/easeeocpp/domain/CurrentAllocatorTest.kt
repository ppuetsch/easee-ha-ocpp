package de.puetsch.easeeocpp.domain

import de.puetsch.easeeocpp.config.ControlProperties
import de.puetsch.easeeocpp.domain.model.AllocationResult
import de.puetsch.easeeocpp.domain.model.Ampere
import de.puetsch.easeeocpp.domain.model.ChargerId
import io.qameta.allure.Epic
import io.qameta.allure.Feature
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val CIRCUIT_LIMIT: Ampere = 32

@Epic("Regelung")
@Feature("Stromverteilung auf zwei Charger")
class CurrentAllocatorTest {

    private val priorityCharger: ChargerId = "EHDFQLBX"
    private val otherCharger: ChargerId = "EH2NSSVK"
    private val chargerIds = listOf(priorityCharger, otherCharger)
    private val bothPluggedIn = setOf(priorityCharger, otherCharger)

    @ParameterizedTest(name = "{0} A gesamt: Prio {1} A, andere {2} A")
    @CsvSource("0,0,0", "5,0,0", "6,6,0", "16,16,0", "20,16,0", "21,16,0", "22,16,6", "27,16,11", "32,16,16", "40,16,16")
    fun `both charging fills the priority charger to 16 A before the other one`(total: Ampere, priority: Ampere, other: Ampere) {
        assertLimits(allocate(total), priority, other)
    }

    @Test
    fun `both charging never exceed the circuit limit together`() {
        (0..2 * CIRCUIT_LIMIT).forEach { total ->
            val result = allocate(total)

            assertTrue(result.totalCurrent <= CIRCUIT_LIMIT, "Gesamtstrom $total ergibt ${result.totalCurrent} A")
        }
    }

    @Test
    fun `remaining current beyond circuit maximum is shortened on the other charger`() {
        val result = allocate(total = 32, properties = ControlProperties(circuitMaxCurrentPerPhase = 30))

        assertLimits(result, priority = 16, other = 14)
    }

    @ParameterizedTest(name = "{0} A gesamt: beide Boxen {1} A")
    @CsvSource("5,0", "6,6", "10,10", "20,20", "32,32", "40,32")
    fun `shared mode gives both chargers the whole current`(total: Ampere, each: Ampere) {
        assertLimits(allocate(total, sharedMode = true), priority = each, other = each)
    }

    @ParameterizedTest(name = "{0} A gesamt: {1} A")
    @CsvSource("5,0", "20,20", "32,32", "40,32")
    fun `single plugged in charger gets the whole current regardless of priority`(total: Ampere, expected: Ampere) {
        assertLimits(allocate(total, pluggedIn = setOf(priorityCharger)), priority = expected, other = 0)
        assertLimits(allocate(total, pluggedIn = setOf(otherCharger)), priority = 0, other = expected)
    }

    @Test
    fun `no plugged in charger yields zero for both`() {
        assertLimits(allocate(total = 20, pluggedIn = emptySet()), priority = 0, other = 0)
    }

    @Test
    fun `rebalance option lowers priority charger so the other gets its minimum current`() {
        val result = allocate(total = 20, properties = ControlProperties(allowRebalanceForMinCurrent = true))

        assertLimits(result, priority = 14, other = 6)
    }

    @Test
    fun `rebalance option does nothing when total is below twice the minimum current`() {
        val result = allocate(total = 10, properties = ControlProperties(allowRebalanceForMinCurrent = true))

        assertLimits(result, priority = 10, other = 0)
    }

    @Test
    fun `every charger id appears in the limits in the given order`() {
        assertEquals(chargerIds, allocate(total = 8).limits.map { it.chargerId })
    }

    private fun allocate(
        total: Ampere,
        pluggedIn: Set<ChargerId> = bothPluggedIn,
        sharedMode: Boolean = false,
        properties: ControlProperties = ControlProperties(),
    ): AllocationResult = CurrentAllocator(properties).allocate(
        totalCurrent = total,
        priorityCharger = priorityCharger,
        chargerIds = chargerIds,
        pluggedIn = pluggedIn,
        sharedMode = sharedMode,
    )

    private fun assertLimits(result: AllocationResult, priority: Ampere, other: Ampere) {
        val byCharger = result.limits.associate { it.chargerId to it.current }
        assertEquals(priority, byCharger[priorityCharger])
        assertEquals(other, byCharger[otherCharger])
        assertEquals(priority + other, result.totalCurrent)
    }
}
