package com.matteolobello.launcher.volvo.data

import com.matteolobello.launcher.volvo.fixtureJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolvoParsersTest {

    private val ts = VolvoParsers.parseTimestamp("2026-12-17T08:30:00.000Z")!!

    @Test
    fun vehicles() {
        assertEquals(listOf("TESTVIN0000000001"), VolvoParsers.vehicleVins(fixtureJson("vehicles.json")))
        assertEquals(2, VolvoParsers.vehicleVins(fixtureJson("vehicles_two.json")).size)
        assertTrue(VolvoParsers.vehicleVins(JSONObject("{}")).isEmpty())
    }

    @Test
    fun details() {
        val d = VolvoParsers.details(fixtureJson("details.json"))
        assertEquals(2021, d.modelYear)
        assertEquals("PETROL/ELECTRIC", d.fuelType)
        assertEquals(10.7, d.batteryCapacityKwh!!, 0.001)
        assertEquals("XC40", d.model)
        assertTrue(d.exteriorImageUrl!!.startsWith("https://images.example.test/"))
        assertTrue(d.hasBattery)
        assertTrue(d.hasTank)
    }

    @Test
    fun doors_full() {
        val d = VolvoParsers.doors(fixtureJson("doors.json"))
        assertEquals(true, d.isLocked)
        assertEquals(ts, d.centralLock!!.timestampMillis)
        assertEquals("AJAR", d.openings.items["rearRightDoor"]!!.value)
        assertEquals("OPEN", d.openings.items["tailgate"]!!.value)
        assertEquals(7, d.openings.items.size)
    }

    @Test
    fun doors_missingAndNullFields() {
        val d = VolvoParsers.doors(fixtureJson("doors_partial.json"))
        assertEquals(false, d.isLocked)
        assertNull(d.centralLock!!.timestampMillis)
        // frontLeftDoor null e hood senza value: ignorati.
        assertTrue(d.openings.isEmpty)
    }

    @Test
    fun windows() {
        val w = VolvoParsers.windows(fixtureJson("windows.json"))
        assertEquals("OPEN", w.items["rearLeftWindow"]!!.value)
        assertNull(w.items["sunroof"])
    }

    @Test
    fun fuel_valuesAsStrings() {
        val f = VolvoParsers.fuel(fixtureJson("fuel.json"))
        assertEquals(31.0, f.fuelAmount!!.value, 0.0)
        assertEquals("l", f.fuelAmount!!.unit)
        assertEquals(87.5, f.batteryChargeLevel!!.value, 0.0)
        assertNotNull(f.batteryChargeLevel!!.timestampMillis)
    }

    @Test
    fun odometer() {
        assertEquals(48213.0, VolvoParsers.odometer(fixtureJson("odometer.json"))!!.value, 0.0)
        assertNull(VolvoParsers.odometer(JSONObject("""{"data":{}}""")))
    }

    @Test
    fun statistics_bothVariants() {
        val s = VolvoParsers.statistics(fixtureJson("statistics.json"))
        assertEquals(2.1, s.averageFuelConsumption!!.value, 0.0)
        assertEquals(17.4, s.averageEnergyConsumption!!.value, 0.0)
        assertEquals(520.0, s.distanceToEmptyTank!!.value, 0.0)
        assertEquals(38.0, s.distanceToEmptyBattery!!.value, 0.0)
        assertEquals(312.4, s.tripMeter!!.value, 0.0)

        val v = VolvoParsers.statistics(fixtureJson("statistics_variant.json"))
        assertEquals(6.3, v.averageFuelConsumption!!.value, 0.0)
        assertEquals(410.0, v.distanceToEmptyTank!!.value, 0.0)
        assertEquals(99.9, v.tripMeter!!.value, 0.0)
        assertNull(v.distanceToEmptyBattery)
        assertNull(v.averageEnergyConsumption)
    }

    @Test
    fun engineStatusAndDiagnostics() {
        assertEquals("STOPPED", VolvoParsers.engineStatus(fixtureJson("engine_status.json"))!!.value)
        val engine = VolvoParsers.engineDiagnostics(fixtureJson("engine.json"))
        assertEquals("TOO_LOW", engine.items["engineCoolantLevelWarning"]!!.value)
        assertEquals("NO_WARNING", VolvoParsers.brakes(fixtureJson("brakes.json")).items["brakeFluidLevelWarning"]!!.value)

        val d = VolvoParsers.diagnostics(fixtureJson("diagnostics.json"))
        assertEquals("REGULAR_MAINTENANCE_ALMOST_TIME_FOR_SERVICE", d.serviceWarning!!.value)
        assertEquals(1850.0, d.distanceToService!!.value, 0.0)
        assertEquals("days", d.timeToService!!.unit)
        assertEquals("NO_WARNING", d.washerFluidLevelWarning!!.value)
    }

    @Test
    fun tyresAndWarnings() {
        val t = VolvoParsers.tyres(fixtureJson("tyres.json"))
        assertEquals("LOW_PRESSURE", t.items["frontRight"]!!.value)
        val w = VolvoParsers.warnings(fixtureJson("warnings.json"))
        assertEquals("FAILURE", w.items["lowBeamLeftWarning"]!!.value)
        assertEquals(5, w.items.size)
    }

    @Test
    fun commands_withAndWithoutName() {
        val c = VolvoParsers.commands(fixtureJson("commands.json"))
        assertTrue(c.containsAll(listOf("LOCK", "UNLOCK", "HONK_AND_FLASH", "FLASH", "CLIMATIZATION_START")))
        // Voce senza "command": si ricava dall'href.
        assertTrue(c.contains("LOCK_REDUCED_GUARD"))
    }

    @Test
    fun commandAccessibility() {
        val a = VolvoParsers.commandAccessibility(fixtureJson("command_accessibility.json"))
        assertTrue(a.isUnavailable)
        assertEquals("POWER_SAVING_MODE", a.unavailableReason)
        assertNotNull(a.timestampMillis)
        assertFalse(VolvoParsers.commandAccessibility(JSONObject("{}")).isUnavailable)
    }

    @Test
    fun location_geoJsonLonLatOrder() {
        val l = VolvoParsers.location(fixtureJson("location.json"))!!
        assertEquals(41.9028, l.latitude, 0.0)
        assertEquals(12.4964, l.longitude, 0.0)
        assertEquals(21.5, l.altitude!!, 0.0)
        assertEquals(271.0, l.heading!!, 0.0)
        assertNotNull(l.timestampMillis)
        assertNull(VolvoParsers.location(JSONObject("""{"data":{"geometry":{"coordinates":[]}}}""")))
    }

    @Test
    fun energy() {
        val caps = VolvoParsers.energyCapabilities(fixtureJson("energy_capabilities.json"))
        assertTrue(caps.supports("batteryChargeLevel"))
        assertFalse(caps.supports("chargingStatus"))
        assertFalse(VolvoParsers.energyCapabilities(fixtureJson("energy_capabilities_none.json")).isSupported)

        val s = VolvoParsers.energyState(fixtureJson("energy_state.json"))
        assertEquals(86.0, s.batteryChargeLevel!!.doubleValue!!, 0.0)
        assertEquals("CONNECTED", s.chargerConnectionStatus!!.stringValue)
        assertEquals(70.0, s.estimatedChargingTimeToTarget!!.doubleValue!!, 0.0)
        // Risorsa in ERROR: non usabile, ma con codice.
        assertNull(s.chargingStatus)
        assertEquals("NOT_SUPPORTED", s.resources["chargingStatus"]!!.errorCode)

        assertEquals(false, VolvoParsers.hasPremiumSubscription(fixtureJson("voc_subscription.json")))
    }

    @Test
    fun timestamps_variousFormats() {
        assertEquals(ts, VolvoParsers.parseTimestamp("2026-12-17T08:30:00Z"))
        assertEquals(ts, VolvoParsers.parseTimestamp("2026-12-17T09:30:00+01:00"))
        assertEquals(ts, VolvoParsers.parseTimestamp("2026-12-17T08:30:00"))
        assertNull(VolvoParsers.parseTimestamp("ieri"))
        assertNull(VolvoParsers.parseTimestamp(null))
    }

    @Test
    fun snapshot_roundTripAndVinStripped() {
        val body = VehicleSnapshot.stripVin(fixtureJson("details.json"))
        assertFalse(body.toString().contains("TESTVIN"))
        val snap = VehicleSnapshot()
            .with(Endpoint.DETAILS, SectionEntry(SectionStatus.OK, body, 10L, 10L))
            .with(Endpoint.TYRES, SectionEntry(SectionStatus.FORBIDDEN, null, null, 20L, "no scope"))
        val restored = VehicleSnapshot.fromJson(JSONObject(snap.toJson().toString()))
        assertEquals("XC40", restored.details!!.model)
        assertEquals(SectionStatus.FORBIDDEN, restored.sections[Endpoint.TYRES]!!.status)
        assertEquals("no scope", restored.sections[Endpoint.TYRES]!!.errorMessage)
        assertNull(restored.tyres)
    }
}
