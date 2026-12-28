package de.puetsch.easeeocpp.domain

import de.puetsch.easeeocpp.control.MULTONNEN_ID
import de.puetsch.easeeocpp.control.chargerSnapshot
import de.puetsch.easeeocpp.domain.model.ChargerStatus
import io.qameta.allure.Epic
import io.qameta.allure.Feature
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@Epic("Regelung")
@Feature("Angestecktes Auto")
class ChargerSnapshotTest {

    @Test
    fun `disconnected charger never counts as plugged in`() {
        assertFalse(chargerSnapshot(MULTONNEN_ID, connected = false).hasVehiclePluggedIn())
    }

    @ParameterizedTest
    @EnumSource(value = ChargerStatus::class, names = ["AVAILABLE", "UNAVAILABLE", "FAULTED"])
    fun `charger without vehicle is not plugged in`(status: ChargerStatus) {
        assertFalse(chargerSnapshot(MULTONNEN_ID, status = status).hasVehiclePluggedIn())
    }

    @ParameterizedTest
    @EnumSource(value = ChargerStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["AVAILABLE", "UNAVAILABLE", "FAULTED"])
    fun `charger with vehicle is plugged in even when the vehicle is full`(status: ChargerStatus) {
        assertTrue(chargerSnapshot(MULTONNEN_ID, status = status).hasVehiclePluggedIn())
    }
}
