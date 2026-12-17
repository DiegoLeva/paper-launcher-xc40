package com.matteolobello.launcher.volvo.data

/** Un valore Volvo `{ value, unit, timestamp }`. Il timestamp serve a dire quanto è vecchio il dato. */
data class Measured<T>(
    val value: T,
    val unit: String? = null,
    val timestampMillis: Long? = null,
)

/** Gruppo di stati per nome di campo API (porte, finestrini, gomme, luci…), in ordine di arrivo. */
data class StatusGroup(val items: Map<String, Measured<String>>) {
    val isEmpty: Boolean get() = items.isEmpty()
    val latestTimestampMillis: Long? get() = items.values.mapNotNull { it.timestampMillis }.maxOrNull()
}

data class VehicleDetails(
    val modelYear: Int?,
    val gearbox: String?,
    val fuelType: String?,
    val externalColour: String?,
    val batteryCapacityKwh: Double?,
    val exteriorImageUrl: String?,
    val internalImageUrl: String?,
    val model: String?,
    val upholstery: String?,
    val steering: String?,
) {
    /** Ha una batteria di trazione (elettrica o ibrida plug-in). */
    val hasBattery: Boolean
        get() = fuelType?.contains("ELECTRIC") == true || (batteryCapacityKwh ?: 0.0) > 0.0

    /** Ha un serbatoio (benzina o diesel, anche ibrida). */
    val hasTank: Boolean
        get() = fuelType == null || fuelType.contains("PETROL") || fuelType.contains("DIESEL")
}

data class Doors(
    val centralLock: Measured<String>?,
    /** frontLeftDoor, frontRightDoor, rearLeftDoor, rearRightDoor, hood, tailgate, tankLid */
    val openings: StatusGroup,
) {
    val isLocked: Boolean? get() = when (centralLock?.value) {
        "LOCKED" -> true
        "UNLOCKED" -> false
        else -> null
    }
}

data class Fuel(
    val fuelAmount: Measured<Double>?,
    val batteryChargeLevel: Measured<Double>?,
)

data class Statistics(val values: Map<String, Measured<Double>>) {
    private fun first(vararg names: String): Measured<Double>? = names.firstNotNullOfOrNull { values[it] }

    val averageFuelConsumption get() = first("averageFuelConsumption", "averageFuelConsumptionAutomatic")
    val averageEnergyConsumption
        get() = first("averageEnergyConsumption", "averageEnergyConsumptionAutomatic", "averageEnergyConsumptionSinceCharge")
    val distanceToEmptyTank get() = first("distanceToEmptyTank", "distanceToEmpty")
    val distanceToEmptyBattery get() = first("distanceToEmptyBattery")
    val averageSpeed get() = first("averageSpeed", "averageSpeedAutomatic")
    val tripMeter get() = first("tripMeterManual", "tripMeter1", "tripMeterAutomatic", "tripMeter2")
}

data class Diagnostics(
    val serviceWarning: Measured<String>?,
    val serviceTrigger: Measured<String>?,
    val engineHoursToService: Measured<Double>?,
    val distanceToService: Measured<Double>?,
    val timeToService: Measured<Double>?,
    val washerFluidLevelWarning: Measured<String>?,
)

data class CommandAccessibility(
    val availabilityStatus: String?,
    val unavailableReason: String?,
    val timestampMillis: Long?,
) {
    val isUnavailable: Boolean get() = availabilityStatus == "UNAVAILABLE"
}

data class VehicleLocation(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double?,
    val heading: Double?,
    val timestampMillis: Long?,
)

data class EnergyCapabilities(
    val isSupported: Boolean,
    val supported: Map<String, Boolean>,
) {
    fun supports(resource: String): Boolean = isSupported && supported[resource] == true
}

/** Una risorsa di Energy API: `status` OK con `value` (e `unit`), oppure ERROR con `code` e `message`. */
data class EnergyResource(
    val ok: Boolean,
    val value: Any?,
    val unit: String?,
    val timestampMillis: Long?,
    val errorCode: String?,
    val errorMessage: String?,
) {
    val doubleValue: Double? get() = (value as? Number)?.toDouble() ?: (value as? String)?.toDoubleOrNull()
    val stringValue: String? get() = value?.toString()
}

data class EnergyState(val resources: Map<String, EnergyResource>) {
    private fun ok(name: String) = resources[name]?.takeIf { it.ok }

    val batteryChargeLevel get() = ok("batteryChargeLevel")
    val electricRange get() = ok("electricRange")
    val chargerConnectionStatus get() = ok("chargerConnectionStatus")
    val chargingStatus get() = ok("chargingStatus")
    val chargingType get() = ok("chargingType")
    val estimatedChargingTimeToTarget get() = ok("estimatedChargingTimeToTargetBatteryChargeLevel")
    val targetBatteryChargeLevel get() = ok("targetBatteryChargeLevel")
    val chargingPower get() = ok("chargingPower")
}
