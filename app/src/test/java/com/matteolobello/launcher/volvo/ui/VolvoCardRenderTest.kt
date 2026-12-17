package com.matteolobello.launcher.volvo.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.matteolobello.launcher.R
import com.matteolobello.launcher.volvo.data.Endpoint
import com.matteolobello.launcher.volvo.data.RefreshOutcome
import com.matteolobello.launcher.volvo.data.SectionEntry
import com.matteolobello.launcher.volvo.data.SectionStatus
import com.matteolobello.launcher.volvo.data.VehicleSnapshot
import com.matteolobello.launcher.volvo.fixtureJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneOffset

/**
 * Disegna il riquadro nei vari stati e salva i PNG in `app/build/volvo-card/` per controllarli
 * a occhio. Controlla anche le regole sull'altezza disponibile (immagine e dettagli).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class VolvoCardRenderTest {

    private val now = Instant.parse("2026-12-17T08:33:00Z").toEpochMilli()
    private val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme)
    private val outDir = File("build/volvo-card").apply { mkdirs() }

    private val fixtures = listOf(
        Endpoint.DETAILS to "details.json",
        Endpoint.DOORS to "doors.json",
        Endpoint.WINDOWS to "windows.json",
        Endpoint.FUEL to "fuel.json",
        Endpoint.STATISTICS to "statistics.json",
        Endpoint.ODOMETER to "odometer.json",
        Endpoint.ENGINE_STATUS to "engine_status.json",
        Endpoint.COMMAND_ACCESSIBILITY to "command_accessibility.json",
        Endpoint.LOCATION to "location.json",
        Endpoint.TYRES to "tyres.json",
        Endpoint.WARNINGS to "warnings.json",
        Endpoint.DIAGNOSTICS to "diagnostics.json",
        Endpoint.ENGINE to "engine.json",
        Endpoint.BRAKES to "brakes.json",
        Endpoint.COMMANDS to "commands.json",
        Endpoint.ENERGY_CAPABILITIES to "energy_capabilities.json",
        Endpoint.ENERGY_STATE to "energy_state.json",
    )

    private fun snapshot(fetchedAt: Long = now - 3 * 60_000L) = fixtures.fold(VehicleSnapshot()) { s, (e, f) ->
        s.with(e, SectionEntry(SectionStatus.OK, fixtureJson(f), fetchedAt, fetchedAt))
    }

    private fun input(
        snapshot: VehicleSnapshot = snapshot(),
        auth: AuthKind = AuthKind.LOGGED_IN,
        configComplete: Boolean = true,
        outcome: RefreshOutcome? = RefreshOutcome.Updated,
        climate: Long? = null,
    ) = CardInput(configComplete, auth, snapshot, false, outcome, now, climate, zone = ZoneOffset.UTC)

    /** Sagoma finta al posto della foto Volvo (nessuna immagine reale nei test). */
    private fun fakeCar(): Bitmap {
        val b = Bitmap.createBitmap(600, 240, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(176, 180, 186) }
        c.drawRoundRect(RectF(60f, 110f, 540f, 190f), 30f, 30f, p)
        c.drawRoundRect(RectF(150f, 50f, 430f, 130f), 40f, 40f, p)
        p.color = Color.rgb(60, 60, 60)
        c.drawCircle(160f, 190f, 34f, p)
        c.drawCircle(440f, 190f, 34f, p)
        return b
    }

    /** Disegna il riquadro come nella home: margini 8/12dp, altezza disponibile [heightDp]. */
    private fun render(
        name: String,
        ui: CardUi,
        heightDp: Int = 660,
        withImage: Boolean = true,
        before: (VolvoCardView) -> Unit = {},
    ): VolvoCardView {
        val density = context.resources.displayMetrics.density
        val card = VolvoCardView(context).apply {
            setCardBackgroundColor(context.getColor(R.color.colorPrimary))
            radius = 2 * density
            cardElevation = 2 * density
        }
        card.render(ui)
        if (withImage) card.setBitmap(fakeCar())
        before(card)

        val root = FrameLayout(context).apply { setBackgroundColor(Color.rgb(38, 50, 56)) }
        root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val side = (8 * density).toInt()
            val vertical = (12 * density).toInt()
            setMargins(side, vertical, side, vertical)
        })
        val w = (411 * density).toInt()
        val h = ((heightDp + 24) * density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return card
    }

    private fun VolvoCardView.visible(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    @Test
    fun content_tallScreen() {
        val card = render("01_contenuto", CardStateMapper.map(input()))
        assertEquals(true, card.visible(R.id.volvo_image_container))
        assertEquals(true, card.visible(R.id.volvo_details))
        // Blocca, Sblocca, Clima, Luci + «Altro»
        assertEquals(5, card.findViewById<LinearLayout>(R.id.volvo_commands).childCount)
        assertEquals(6, card.findViewById<LinearLayout>(R.id.volvo_status_row).childCount)
    }

    @Test
    fun content_under520dp_hidesImage() {
        val card = render("02_sotto_520dp", CardStateMapper.map(input()), heightDp = 500)
        assertEquals(false, card.visible(R.id.volvo_image_container))
        assertEquals(true, card.visible(R.id.volvo_header_lock))
        assertEquals(true, card.visible(R.id.volvo_details))
    }

    @Test
    fun content_under420dp_hidesDetails() {
        val card = render("03_sotto_420dp", CardStateMapper.map(input()), heightDp = 410)
        assertEquals(false, card.visible(R.id.volvo_image_container))
        assertEquals(false, card.visible(R.id.volvo_details))
        // Niente scroll: il riquadro sta nell'altezza disponibile, pulsanti compresi.
        assertTrue(card.height <= (410 * context.resources.displayMetrics.density).toInt())
        assertEquals(true, card.visible(R.id.volvo_commands))
    }

    @Test
    fun content_veryShort_keepsButtons() {
        val card = render("10_molto_basso", CardStateMapper.map(input()), heightDp = 300)
        assertTrue(card.height <= (300 * context.resources.displayMetrics.density).toInt())
        assertEquals(true, card.visible(R.id.volvo_commands))
    }

    @Test
    fun otherStates() {
        render("04_non_configurato", CardStateMapper.map(input(VehicleSnapshot(), AuthKind.NOT_CONFIGURED, configComplete = false)))
        render("05_caricamento", CardStateMapper.map(input(VehicleSnapshot(), outcome = null)))
        render("06_sessione_scaduta", CardStateMapper.map(input(auth = AuthKind.SESSION_EXPIRED)))
        render(
            "07_errore_dati_vecchi",
            CardStateMapper.map(input(snapshot(fetchedAt = now - 3 * 60 * 60_000L), outcome = RefreshOutcome.Failed("Rete non disponibile"))),
        )
        render("08_clima_avviato", CardStateMapper.map(input(climate = now - 5 * 60_000L)))
    }

    @Test
    fun commandStates() {
        render("11_comandi_invio_ed_esito", CardStateMapper.map(input())) { card ->
            val row = card.findViewById<LinearLayout>(R.id.volvo_commands)
            (row.getChildAt(0) as HoldCommandButton).showResult("Fatto", context.getColor(R.color.volvo_ok))
            (row.getChildAt(1) as HoldCommandButton).showSending()
            (row.getChildAt(3) as HoldCommandButton).showResult("L'auto non ha risposto", context.getColor(R.color.volvo_error))
        }
    }

    @Test
    fun electricCharging() {
        val details = JSONObject().put("data", JSONObject().put("fuelType", "ELECTRIC")
            .put("descriptions", JSONObject().put("model", "EX40")))
        val energy = JSONObject()
            .put("batteryChargeLevel", JSONObject().put("status", "OK").put("value", 54).put("updatedAt", "2026-12-17T08:30:00Z"))
            .put("electricRange", JSONObject().put("status", "OK").put("value", 231))
            .put("chargingStatus", JSONObject().put("status", "OK").put("value", "CHARGING"))
            .put("estimatedChargingTimeToTargetBatteryChargeLevel", JSONObject().put("status", "OK").put("value", 70))
        val snap = snapshot()
            .with(Endpoint.DETAILS, SectionEntry(SectionStatus.OK, details, now, now))
            .with(Endpoint.ENERGY_STATE, SectionEntry(SectionStatus.OK, energy, now, now))
        val card = render("09_elettrica_in_carica", CardStateMapper.map(input(snap)))
        assertEquals(false, card.visible(R.id.volvo_fuel_col))
    }
}
