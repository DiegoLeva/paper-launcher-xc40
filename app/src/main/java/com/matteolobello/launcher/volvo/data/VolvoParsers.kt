package com.matteolobello.launcher.volvo.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Parser delle risposte Volvo. Ogni campo può mancare: in quel caso si restituisce null
 * (o un gruppo vuoto) senza eccezioni. Le risposte hanno di solito la forma `{ "data": { … } }`.
 */
object VolvoParsers {

    fun vehicleVins(root: JSONObject): List<String> {
        val array = root.optJSONArray("data") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.optString("vin")?.takeIf { it.isNotBlank() }
        }
    }

    fun details(root: JSONObject): VehicleDetails {
        val d = root.data()
        val images = d.optJSONObject("images")
        val descriptions = d.optJSONObject("descriptions")
        return VehicleDetails(
            modelYear = d.plainNumber("modelYear")?.toInt(),
            gearbox = d.plainString("gearbox"),
            fuelType = d.plainString("fuelType"),
            externalColour = d.plainString("externalColour"),
            batteryCapacityKwh = d.plainNumber("batteryCapacityKWH"),
            exteriorImageUrl = images?.plainString("exteriorImageUrl"),
            internalImageUrl = images?.plainString("internalImageUrl"),
            model = descriptions?.plainString("model"),
            upholstery = descriptions?.plainString("upholstery"),
            steering = descriptions?.plainString("steering"),
        )
    }

    fun doors(root: JSONObject): Doors {
        val d = root.data()
        return Doors(
            centralLock = d.measuredString("centralLock"),
            openings = d.group(DOOR_FIELDS),
        )
    }

    fun windows(root: JSONObject): StatusGroup = root.data().group(WINDOW_FIELDS)

    fun fuel(root: JSONObject): Fuel {
        val d = root.data()
        return Fuel(
            fuelAmount = d.measuredDouble("fuelAmount"),
            batteryChargeLevel = d.measuredDouble("batteryChargeLevel"),
        )
    }

    fun odometer(root: JSONObject): Measured<Double>? = root.data().measuredDouble("odometer")

    fun statistics(root: JSONObject): Statistics {
        val d = root.data()
        val values = LinkedHashMap<String, Measured<Double>>()
        d.keys().forEach { key -> d.measuredDouble(key)?.let { values[key] = it } }
        return Statistics(values)
    }

    fun engineStatus(root: JSONObject): Measured<String>? = root.data().measuredString("engineStatus")

    /** /engine: oilLevelWarning, engineCoolantLevelWarning. */
    fun engineDiagnostics(root: JSONObject): StatusGroup = root.data().allStrings()

    /** /brakes: brakeFluidLevelWarning. */
    fun brakes(root: JSONObject): StatusGroup = root.data().allStrings()

    fun diagnostics(root: JSONObject): Diagnostics {
        val d = root.data()
        return Diagnostics(
            serviceWarning = d.measuredString("serviceWarning"),
            serviceTrigger = d.measuredString("serviceTrigger"),
            engineHoursToService = d.measuredDouble("engineHoursToService"),
            distanceToService = d.measuredDouble("distanceToService"),
            timeToService = d.measuredDouble("timeToService"),
            washerFluidLevelWarning = d.measuredString("washerFluidLevelWarning"),
        )
    }

    fun tyres(root: JSONObject): StatusGroup = root.data().group(TYRE_FIELDS)

    /** /warnings: tutte le voci (UNSPECIFIED, NO_WARNING, FAILURE). Sulle Classic alcune mancano. */
    fun warnings(root: JSONObject): StatusGroup = root.data().allStrings()

    /** Nomi dei comandi disponibili, per esempio LOCK, UNLOCK, CLIMATIZATION_START. */
    fun commands(root: JSONObject): List<String> {
        val array = root.optJSONArray("data") ?: root.optJSONObject("data")?.optJSONArray("commands")
            ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val item = array.opt(i)
            when (item) {
                is JSONObject -> item.optString("command").takeIf { it.isNotBlank() }
                    ?: item.optString("href").substringAfterLast('/').takeIf { it.isNotBlank() }
                        ?.uppercase()?.replace('-', '_')
                is String -> item
                else -> null
            }
        }.distinct()
    }

    fun commandAccessibility(root: JSONObject): CommandAccessibility {
        val status = root.data().optJSONObject("availabilityStatus")
            ?: return CommandAccessibility(null, null, null)
        return CommandAccessibility(
            availabilityStatus = status.plainString("value"),
            unavailableReason = status.plainString("unavailableReason"),
            timestampMillis = parseTimestamp(status.plainString("timestamp")),
        )
    }

    /** GeoJSON: coordinates = [lon, lat, alt]; heading e timestamp in properties. */
    fun location(root: JSONObject): VehicleLocation? {
        val d = root.data()
        val coordinates = d.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
        val lon = coordinates.number(0) ?: return null
        val lat = coordinates.number(1) ?: return null
        val properties = d.optJSONObject("properties")
        return VehicleLocation(
            latitude = lat,
            longitude = lon,
            altitude = coordinates.number(2),
            heading = properties?.measuredDouble("heading")?.value,
            timestampMillis = parseTimestamp(properties?.plainString("timestamp"))
                ?: properties?.measuredDouble("heading")?.timestampMillis,
        )
    }

    fun energyCapabilities(root: JSONObject): EnergyCapabilities {
        val d = root.data()
        val supported = LinkedHashMap<String, Boolean>()
        d.keys().forEach { key ->
            d.optJSONObject(key)?.let { if (it.has("isSupported")) supported[key] = it.optBoolean("isSupported") }
        }
        val overall = if (d.has("isSupported")) d.optBoolean("isSupported") else supported.values.any { it }
        return EnergyCapabilities(isSupported = overall, supported = supported)
    }

    fun energyState(root: JSONObject): EnergyState {
        val d = root.data()
        val resources = LinkedHashMap<String, EnergyResource>()
        d.keys().forEach { key ->
            val r = d.optJSONObject(key) ?: return@forEach
            val status = r.optString("status")
            val ok = status.equals("OK", ignoreCase = true) || (status.isEmpty() && r.has("value"))
            resources[key] = EnergyResource(
                ok = ok,
                value = if (r.has("value") && !r.isNull("value")) r.opt("value") else null,
                unit = r.plainString("unit"),
                timestampMillis = parseTimestamp(r.plainString("updatedAt") ?: r.plainString("timestamp")),
                errorCode = r.plainString("code"),
                errorMessage = r.plainString("message"),
            )
        }
        return EnergyState(resources)
    }

    fun hasPremiumSubscription(root: JSONObject): Boolean? {
        val d = root.data()
        val sub = d.optJSONObject("vocSubscription") ?: d
        return if (sub.has("hasPremiumSubscription")) sub.optBoolean("hasPremiumSubscription") else null
    }

    /** Timestamp ISO-8601 (con Z, con offset o senza zona, considerata UTC). */
    fun parseTimestamp(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(value).toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli() }
            .getOrNull()
    }

    private val DOOR_FIELDS = listOf(
        "frontLeftDoor", "frontRightDoor", "rearLeftDoor", "rearRightDoor", "hood", "tailgate", "tankLid",
    )
    private val WINDOW_FIELDS = listOf(
        "frontLeftWindow", "frontRightWindow", "rearLeftWindow", "rearRightWindow", "sunroof",
    )
    private val TYRE_FIELDS = listOf("frontLeft", "frontRight", "rearLeft", "rearRight")

    // --- helper JSON ---

    private fun JSONObject.data(): JSONObject = optJSONObject("data") ?: this

    private fun JSONObject.group(fields: List<String>): StatusGroup {
        val items = LinkedHashMap<String, Measured<String>>()
        fields.forEach { f -> measuredString(f)?.let { items[f] = it } }
        return StatusGroup(items)
    }

    private fun JSONObject.allStrings(): StatusGroup {
        val items = LinkedHashMap<String, Measured<String>>()
        keys().forEach { key -> measuredString(key)?.let { items[key] = it } }
        return StatusGroup(items)
    }

    /** Campo `{ value, unit, timestamp }` oppure valore semplice. */
    private fun JSONObject.measuredString(name: String): Measured<String>? {
        if (!has(name) || isNull(name)) return null
        return when (val raw = opt(name)) {
            is JSONObject -> {
                if (!raw.has("value") || raw.isNull("value")) return null
                val v: Any = raw.get("value")
                if (v is JSONObject || v is JSONArray) return null
                Measured(v.toString(), raw.plainString("unit"), parseTimestamp(raw.plainString("timestamp")))
            }
            is String -> Measured(raw)
            is Boolean, is Number -> Measured(raw.toString())
            else -> null
        }
    }

    private fun JSONObject.measuredDouble(name: String): Measured<Double>? {
        if (!has(name) || isNull(name)) return null
        return when (val raw = opt(name)) {
            is JSONObject -> {
                val v = raw.number("value") ?: return null
                Measured(v, raw.plainString("unit"), parseTimestamp(raw.plainString("timestamp")))
            }
            is Number -> Measured(raw.toDouble())
            is String -> raw.toDoubleOrNull()?.let { Measured(it) }
            else -> null
        }
    }

    private fun JSONObject.plainString(name: String): String? {
        if (!has(name) || isNull(name)) return null
        return when (val raw = opt(name)) {
            is JSONObject -> raw.plainString("value")
            is JSONArray, null -> null
            else -> raw.toString().takeIf { it.isNotBlank() }
        }
    }

    private fun JSONObject.plainNumber(name: String): Double? {
        if (!has(name) || isNull(name)) return null
        return when (val raw = opt(name)) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            is JSONObject -> raw.number("value")
            else -> null
        }
    }

    private fun JSONObject.number(name: String): Double? = when (val v = opt(name)) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }

    private fun JSONArray.number(index: Int): Double? = when (val v = opt(index)) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }
}
