package com.pdns.switcher.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryTest {
    @Test
    fun microampsAreConvertedToMilliamps() {
        assertEquals(1500, Battery.normaliseCurrentMa(1_500_000, ChargeStatus.Charging))
        assertEquals(-420, Battery.normaliseCurrentMa(-420_000, ChargeStatus.Discharging))
    }

    @Test
    fun milliampsAreKept() {
        assertEquals(850, Battery.normaliseCurrentMa(850, ChargeStatus.Charging))
        assertEquals(-300, Battery.normaliseCurrentMa(-300, ChargeStatus.Discharging))
    }

    @Test
    fun signFollowsChargingStatus() {
        assertEquals(1200, Battery.normaliseCurrentMa(-1_200_000, ChargeStatus.Charging))
        assertEquals(-500, Battery.normaliseCurrentMa(500_000, ChargeStatus.Discharging))
        assertEquals(-40, Battery.normaliseCurrentMa(-40, ChargeStatus.Full))
    }

    @Test
    fun missingCurrentIsNull() {
        assertNull(Battery.normaliseCurrentMa(Int.MIN_VALUE, ChargeStatus.Charging))
        assertNull(Battery.normaliseCurrentMa(0, ChargeStatus.Discharging))
    }

    @Test
    fun chargeCounterIsConvertedToMah() {
        assertEquals(3200, Battery.normaliseChargeMah(3_200_000))
        assertEquals(3200, Battery.normaliseChargeMah(3200))
        assertNull(Battery.normaliseChargeMah(Int.MIN_VALUE))
        assertNull(Battery.normaliseChargeMah(0))
    }

    @Test
    fun fullCapacityAndHealthAreEstimated() {
        assertEquals(4000, Battery.estimateFullMah(2000, 50))
        assertNull(Battery.estimateFullMah(100, 2))
        assertNull(Battery.estimateFullMah(null, 50))
        assertEquals(80, Battery.healthPercent(4000, 5000))
        assertNull(Battery.healthPercent(4000, null))
    }

    @Test
    fun voltageAcceptsMillivoltsOrVolts() {
        assertEquals(4.2, Battery.normaliseVoltage(4200)!!, 0.001)
        assertEquals(4.0, Battery.normaliseVoltage(4)!!, 0.001)
        assertNull(Battery.normaliseVoltage(-1))
    }
}
