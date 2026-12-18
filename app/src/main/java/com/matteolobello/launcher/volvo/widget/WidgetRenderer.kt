package com.matteolobello.launcher.volvo.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.matteolobello.launcher.volvo.ui.CardMode
import com.matteolobello.launcher.volvo.ui.Level
import com.matteolobello.launcher.volvo.ui.NoticeAction
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Zone toccabili, in pixel della bitmap. */
data class WidgetHits(
    val header: RectF? = null,
    val location: RectF? = null,
    val commands: List<RectF> = emptyList(),
    /** Messaggio (non configurato, disconnesso…): tutto il widget porta all'azione. */
    val whole: Boolean = false,
)

class WidgetRender(val bitmap: Bitmap, val hits: WidgetHits, val scale: Float)

/**
 * Disegna il widget su una bitmap nei tre stili delle proposte. Le misure sono quelle della
 * tela (in dp, larghezza di riferimento 384): se manca altezza spariscono prima i dettagli,
 * poi la barra della batteria, gli stati in ordine, la posizione; solo alla fine si rimpicciolisce.
 */
class WidgetRenderer(private val fonts: WidgetFonts.Faces) {

    fun render(
        content: WidgetContent,
        appearance: WidgetAppearance,
        widthPx: Int,
        heightPx: Int,
        density: Float,
    ): WidgetRender {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(appearance.palette.background)

        var scale = (w / density / BASE_WIDTH_DP).coerceIn(MIN_SCALE, MAX_SCALE)
        while (true) {
            val hits = HitCollector()
            val ink = Ink(canvas, density * scale, appearance.palette, fonts)
            val plan = build(appearance.style, ink, content, w.toFloat(), h.toFloat(), hits)
            val placed = arrange(plan)
            val last = scale <= MIN_SCALE * 1.001f
            if (placed != null || last) {
                plan.before()
                val final = placed ?: forced(plan)
                canvas.save()
                canvas.clipRect(0f, 0f, w.toFloat(), h.toFloat())
                final.forEach { it.block.draw(it.top, it.height) }
                canvas.restore()
                return WidgetRender(bitmap, hits.build(), scale)
            }
            scale = max(MIN_SCALE, scale * 0.9f)
        }
    }

    private fun build(style: WidgetStyle, ink: Ink, c: WidgetContent, w: Float, h: Float, hits: HitCollector): Plan =
        when (style) {
            WidgetStyle.MANIFESTO -> manifesto(ink, c, w, h, hits)
            WidgetStyle.TESSERE -> tessere(ink, c, w, h, hits)
            WidgetStyle.STRUMENTI -> strumenti(ink, c, w, h, hits)
        }

    // --- impaginazione ---

    private class Block(
        val height: Float,
        val gapBefore: Float,
        /** 0 = sempre; più alto = sparisce prima. */
        val rank: Int = 0,
        /** Quota dello spazio in più (stile 2); se tutti 0 lo spazio va negli intervalli. */
        val grow: Float = 0f,
        val draw: (top: Float, height: Float) -> Unit,
    )

    private class Plan(
        val top: Float,
        val bottom: Float,
        val blocks: List<Block>,
        val before: () -> Unit = {},
    )

    private class Placed(val block: Block, val top: Float, val height: Float)

    private fun used(list: List<Block>): Float =
        list.sumOf { it.height.toDouble() }.toFloat() + list.drop(1).sumOf { it.gapBefore.toDouble() }.toFloat()

    private fun arrange(plan: Plan): List<Placed>? {
        val avail = plan.bottom - plan.top
        val visible = plan.blocks.toMutableList()
        while (visible.isNotEmpty() && used(visible) > avail + 0.5f) {
            val worst = visible.maxOf { it.rank }
            if (worst == 0) return null
            visible.remove(visible.last { it.rank == worst })
        }
        if (visible.isEmpty()) return emptyList()
        val extra = max(0f, avail - used(visible))
        val growTotal = visible.sumOf { it.grow.toDouble() }.toFloat()
        val out = ArrayList<Placed>(visible.size)
        if (growTotal > 0f) {
            var y = plan.top
            visible.forEachIndexed { i, b ->
                if (i > 0) y += b.gapBefore
                val hb = b.height + extra * b.grow / growTotal
                out += Placed(b, y, hb)
                y += hb
            }
        } else {
            val gaps = visible.drop(1).sumOf { it.gapBefore.toDouble() }.toFloat()
            val k = if (gaps > 0f) min(extra / gaps, MAX_GAP_STRETCH) else 0f
            val leftover = extra - gaps * k
            var y = plan.top + leftover / 2f
            visible.forEachIndexed { i, b ->
                if (i > 0) y += b.gapBefore * (1f + k)
                out += Placed(b, y, b.height)
                y += b.height
            }
        }
        return out
    }

    /** Neanche al minimo ci sta tutto: solo i blocchi indispensabili, dall'alto. */
    private fun forced(plan: Plan): List<Placed> {
        var y = plan.top
        return plan.blocks.filter { it.rank == 0 }.mapIndexed { i, b ->
            if (i > 0) y += b.gapBefore
            Placed(b, y, b.height).also { y += b.height }
        }
    }

    private class HitCollector {
        var header: RectF? = null
        var location: RectF? = null
        val commands = ArrayList<RectF>()
        var whole = false
        fun build() = WidgetHits(header, location, commands.toList(), whole)
    }

    // --- stile 1: Manifesto ---

    // Niente cornice esterna: il riquadro di Paper Launcher ha già il suo bordo.
    private fun manifesto(ink: Ink, c: WidgetContent, w: Float, h: Float, hits: HitCollector): Plan {
        val s = 0f
        val pad = ink.dp(10f)
        val left = s + pad
        val right = w - s - pad
        val cw = right - left
        val blocks = ArrayList<Block>()

        blocks += headerManifesto(ink, c, left, right, w, pad, hits)

        val notice = c.notice
        if (notice != null) {
            blocks += messageBlock(ink, c, notice, left, cw, ink.dp(18f), hits)
        } else {
            alertBlock(ink, c, left, cw, ink.dp(10f), center = false)?.let { blocks += it }
            energyColumns(ink, c, left, cw, ink.dp(14f), bigSize = 92f, labelGap = 4f)?.let { blocks += it }
            c.battery?.percent?.let { pct -> blocks += batteryBarManifesto(ink, c, pct, left, cw) }
            if (c.statuses.isNotEmpty()) blocks += statusGridManifesto(ink, c, left, cw)
            c.location?.let { loc -> blocks += locationManifesto(ink, loc, left, right, w, hits) }
            c.details?.let { details ->
                blocks += Block(ink.box(11f), ink.dp(10f), rank = 7) { top, _ ->
                    val p = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.14f)
                    ink.text(ink.ellipsize(details, p, cw), p, left, top, ink.box(11f))
                }
            }
            if (c.commands.isNotEmpty()) blocks += commandGridManifesto(ink, c, left, cw, hits)
        }
        return Plan(s + pad, h - s - pad, blocks)
    }

    private fun headerManifesto(
        ink: Ink, c: WidgetContent, left: Float, right: Float, w: Float, pad: Float, hits: HitCollector,
    ): Block {
        val volvo = ink.paint(fonts.bold, 30f, ink.palette.text, 0.34f)
        val volvoBox = ink.dp(30f)
        val lockP = ink.paint(fonts.medium, 12f, ink.palette.text, 0.22f)
        val lockRow = max(ink.box(12f), ink.dp(15f))
        val updP = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.16f)
        val updRow = max(ink.box(11f), ink.dp(13f))
        val leftH = volvoBox + ink.dp(9f) + ink.dp(3f)
        val rightH = (if (c.lockText != null) lockRow + ink.dp(7f) else 0f) + updRow
        val height = max(leftH, rightH)
        return Block(height, 0f) { top, _ ->
            ink.text("VOLVO", volvo, left, top, volvoBox)
            ink.fill(left, top + volvoBox + ink.dp(9f), ink.dp(26f), ink.dp(3f), ink.palette.accent)
            val room = right - left - volvo.measureText("VOLVO") - ink.dp(16f)
            var y = top
            c.lockText?.let { lock ->
                val label = ink.ellipsize(lock, lockP, room - ink.dp(22f))
                ink.text(label, lockP, right, y, lockRow, Paint.Align.RIGHT)
                val tw = lockP.measureText(label)
                val icon = if (c.locked == false) WidgetIcon.UNLOCK else WidgetIcon.LOCK
                ink.icon(icon, right - tw - ink.dp(7f) - ink.dp(7.5f), y + lockRow / 2f, 15f, ink.palette.ink, 2f)
                y += lockRow + ink.dp(7f)
            }
            updatedLine(ink, c, updP, right, y, updRow, room)
            hits.header = RectF(0f, 0f, w, top + height + pad / 2f)
        }
    }

    /** «XC40 · AGG. 08:30» con l'icona di aggiornamento, allineata a destra. */
    private fun updatedLine(ink: Ink, c: WidgetContent, p: TextPaint, right: Float, top: Float, row: Float, room: Float) {
        val iconSize = 13f
        ink.icon(WidgetIcon.REFRESH, right - ink.dp(iconSize / 2f), top + row / 2f, iconSize, p.color, 2f)
        val paint = if (c.updatedStale) TextPaint(p).apply { color = ink.palette.accent } else p
        val space = room - ink.dp(iconSize + 6f)
        // Se manca spazio si toglie il modello, non l'ora dell'aggiornamento.
        val full = listOfNotNull(c.model, c.updatedText).joinToString(" · ")
        val text = if (paint.measureText(full) > space && c.updatedText != null) c.updatedText else full
        if (text.isEmpty()) return
        val label = ink.ellipsize(text, paint, space)
        ink.text(label, paint, right - ink.dp(iconSize + 6f), top, row, Paint.Align.RIGHT)
    }

    private fun batteryBarManifesto(ink: Ink, c: WidgetContent, pct: Int, left: Float, cw: Float): Block {
        val b = c.battery!!
        val hasRow = b.status != null || b.time != null
        val barH = ink.dp(12f)
        val height = barH + if (hasRow) ink.dp(7f) + ink.box(11f) else 0f
        return Block(height, ink.dp(14f), rank = 6) { top, _ ->
            ink.segments(left, top, cw, barH, 20, pct)
            if (hasRow) {
                val p = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.2f)
                val y = top + barH + ink.dp(7f)
                val time = b.time?.let { ink.ellipsize(it, p, cw * 0.5f) }
                val timeW = time?.let { p.measureText(it) + ink.dp(10f) } ?: 0f
                time?.let { ink.text(it, p, left + cw, y, ink.box(11f), Paint.Align.RIGHT) }
                b.status?.let { ink.text(ink.ellipsize(it, p, cw - timeW), p, left, y, ink.box(11f)) }
            }
        }
    }

    private fun statusGridManifesto(ink: Ink, c: WidgetContent, left: Float, cw: Float): Block {
        val rows = ceil(c.statuses.size / 3f).toInt()
        val rowH = ink.dp(44f)
        val rowGap = ink.dp(14f)
        val divider = ink.dp(1.5f)
        val height = divider + ink.dp(14f) + rows * rowH + (rows - 1) * rowGap
        return Block(height, ink.dp(14f), rank = 3) { top, _ ->
            ink.fill(left, top, cw, divider, ink.palette.border)
            val colGap = ink.dp(10f)
            val colW = (cw - 2 * colGap) / 3f
            val labelP = ink.paint(fonts.regular, 10f, ink.palette.muted, 0.16f)
            val valueP = ink.paint(fonts.regular, 13f, ink.palette.text, 0.08f)
            val labelBox = ink.box(10f, 1.25f)
            val valueBox = ink.box(13f, 1.25f)
            val textH = labelBox + ink.dp(1f) + valueBox
            c.statuses.forEachIndexed { i, st ->
                val x = left + (i % 3) * (colW + colGap)
                val y = top + divider + ink.dp(14f) + (i / 3) * (rowH + rowGap)
                ink.icon(st.icon, x + ink.dp(11f), y + rowH / 2f, 22f, ink.levelColor(st.level))
                val tx = x + ink.dp(31f)
                val tw = colW - ink.dp(31f)
                val ty = y + (rowH - textH) / 2f
                ink.text(ink.ellipsize(st.label, labelP, tw), labelP, tx, ty, labelBox)
                ink.text(ink.ellipsize(st.value, valueP, tw), valueP, tx, ty + labelBox + ink.dp(1f), valueBox)
            }
        }
    }

    private fun locationManifesto(
        ink: Ink, loc: WidgetLocation, left: Float, right: Float, w: Float, hits: HitCollector,
    ): Block {
        val divider = ink.dp(1.5f)
        val rowH = max(ink.dp(20f), ink.box(14f, 1.25f) + ink.dp(2f) + ink.box(11f, 1.25f))
        val height = divider + ink.dp(14f) + rowH
        return Block(height, ink.dp(14f), rank = 4) { top, _ ->
            ink.fill(left, top, right - left, divider, ink.palette.border)
            val rowTop = top + divider + ink.dp(14f)
            locationRow(ink, loc, left, right, rowTop, rowH, withSubtitle = true)
            hits.location = RectF(0f, rowTop - ink.dp(7f), w, rowTop + rowH + ink.dp(7f))
        }
    }

    private fun commandGridManifesto(ink: Ink, c: WidgetContent, left: Float, cw: Float, hits: HitCollector): Block {
        val s = ink.dp(1.5f)
        val cellH = ink.dp(14f) + ink.dp(26f) + ink.dp(8f) + ink.box(11f) + ink.dp(12f)
        val height = cellH + 2 * s
        return Block(height, ink.dp(14f)) { top, _ ->
            val n = c.commands.size
            ink.frame(RectF(left, top, left + cw, top + height))
            val cellW = (cw - (n + 1) * s) / n
            val labelP = ink.paint(fonts.regular, 11f, ink.palette.text, 0.18f)
            c.commands.forEachIndexed { i, cmd ->
                val x0 = left + s + i * (cellW + s)
                if (i > 0) ink.fill(x0 - s, top, s, height, ink.palette.border)
                commandFace(ink, cmd, c.commandsEnabled, x0, cellW, top + s + ink.dp(14f), 26f, ink.dp(8f), labelP, 11f)
                hits.commands += RectF(x0, top, x0 + cellW, top + height)
            }
        }
    }

    // --- stile 2: Tessere ---

    private fun tessere(ink: Ink, c: WidgetContent, w: Float, h: Float, hits: HitCollector): Plan {
        val g = ink.dp(5f)
        val blocks = ArrayList<Block>()
        blocks += headerTessere(ink, c, w, hits)

        val notice = c.notice
        if (notice != null) {
            val padH = ink.dp(18f)
            val inner = messageHeight(ink, notice, w - 2 * padH)
            blocks += Block(inner + 2 * ink.dp(18f), g, grow = 1f) { top, height ->
                ink.frame(RectF(0f, top, w, top + height))
                drawMessage(ink, c, notice, padH, w - 2 * padH, top + (height - inner) / 2f, hits)
            }
            return Plan(0f, h, blocks)
        }

        c.alert?.let { alert ->
            val padV = ink.dp(10f)
            blocks += Block(2 * padV + ink.box(11f), g, rank = 1) { top, height ->
                ink.frame(RectF(0f, top, w, top + height))
                val p = ink.paint(fonts.regular, 11f, if (c.alertIsWarning) ink.palette.accent else ink.palette.muted, 0.14f)
                ink.text(ink.ellipsize(alert, p, w - 2 * ink.dp(16f)), p, ink.dp(16f), top + (height - ink.box(11f)) / 2f, ink.box(11f))
            }
        }

        val cols = listOfNotNull(c.battery, c.fuel)
        if (cols.isNotEmpty()) {
            val padV = ink.dp(14f)
            val padH = ink.dp(16f)
            val labelBox = ink.box(11f)
            val bigBox = ink.dp(68f * 0.85f)
            val capBox = ink.box(11f)
            val inner = labelBox + ink.dp(8f) + bigBox + ink.dp(8f) + ink.dp(10f) + ink.dp(8f) + capBox
            blocks += Block(inner + 2 * padV, g, grow = 0.45f) { top, height ->
                val tileW = (w - g * (cols.size - 1)) / cols.size
                val labelP = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.26f)
                val capP = ink.paint(fonts.regular, 11f, ink.palette.text, 0.14f)
                cols.forEachIndexed { i, e ->
                    val x = i * (tileW + g)
                    ink.frame(RectF(x, top, x + tileW, top + height))
                    val cx = x + padH
                    val cw = tileW - 2 * padH
                    var y = top + (height - inner) / 2f
                    ink.text(ink.ellipsize(e.label, labelP, cw), labelP, cx, y, labelBox)
                    y += labelBox + ink.dp(8f)
                    val isFuel = e === c.fuel
                    ink.bigNumber(e.value, e.unit, cx, y, 68f, 0.85f, if (isFuel) ink.palette.accent else ink.palette.text, cw)
                    y += bigBox + ink.dp(8f)
                    if (!isFuel && e.percent != null) {
                        ink.segments(cx, y, cw, ink.dp(10f), 10, e.percent)
                    } else if (isFuel) {
                        ink.fill(cx, y + ink.dp(3f), ink.dp(26f), ink.dp(3f), ink.palette.accent)
                    }
                    y += ink.dp(10f) + ink.dp(8f)
                    e.caption?.let { ink.text(ink.ellipsize(it, capP, cw), capP, cx, y, capBox) }
                }
            }
        }

        if (c.statuses.isNotEmpty()) {
            val padV = ink.dp(14f)
            val itemH = ink.dp(24f) + ink.dp(5f) + ink.box(10f, 1.25f) + ink.dp(5f) + ink.box(13f, 1.25f)
            val rows = ceil(c.statuses.size / 3f).toInt()
            val rowGap = ink.dp(14f)
            val inner = rows * itemH + (rows - 1) * rowGap
            blocks += Block(inner + 2 * padV, g, rank = 3, grow = 0.4f) { top, height ->
                ink.frame(RectF(0f, top, w, top + height))
                val padH = ink.dp(10f)
                val colW = (w - 2 * padH) / 3f
                val labelP = ink.paint(fonts.regular, 10f, ink.palette.muted, 0.18f)
                val valueP = ink.paint(fonts.regular, 13f, ink.palette.text, 0.1f)
                val y0 = top + (height - inner) / 2f
                c.statuses.forEachIndexed { i, st ->
                    val cx = padH + (i % 3) * colW + colW / 2f
                    var y = y0 + (i / 3) * (itemH + rowGap)
                    ink.icon(st.icon, cx, y + ink.dp(12f), 24f, ink.levelColor(st.level))
                    y += ink.dp(24f) + ink.dp(5f)
                    ink.text(ink.ellipsize(st.label, labelP, colW - ink.dp(4f)), labelP, cx, y, ink.box(10f, 1.25f), Paint.Align.CENTER)
                    y += ink.box(10f, 1.25f) + ink.dp(5f)
                    ink.text(ink.ellipsize(st.value, valueP, colW - ink.dp(4f)), valueP, cx, y, ink.box(13f, 1.25f), Paint.Align.CENTER)
                }
            }
        }

        c.location?.let { loc ->
            val padV = ink.dp(12f)
            val padH = ink.dp(16f)
            val rowH = max(ink.dp(20f), ink.box(14f, 1.25f) + ink.dp(2f) + ink.box(11f, 1.25f))
            blocks += Block(rowH + 2 * padV, g, rank = 4) { top, height ->
                ink.frame(RectF(0f, top, w, top + height))
                val subtitle = listOfNotNull(loc.subtitle, c.odometer).joinToString(" · ").ifEmpty { null }
                locationRow(ink, loc.copy(subtitle = subtitle), padH, w - padH, top + (height - rowH) / 2f, rowH, withSubtitle = true)
                hits.location = RectF(0f, top, w, top + height)
            }
        }

        if (c.commands.isNotEmpty()) {
            val tileH = ink.dp(14f) + ink.dp(28f) + ink.dp(9f) + ink.box(10f) + ink.dp(11f)
            blocks += Block(tileH, g) { top, height ->
                val n = c.commands.size
                val tileW = (w - g * (n - 1)) / n
                val labelP = ink.paint(fonts.regular, 10f, ink.palette.text, 0.18f)
                c.commands.forEachIndexed { i, cmd ->
                    val x = i * (tileW + g)
                    ink.frame(RectF(x, top, x + tileW, top + height))
                    val faceTop = top + (height - (tileH - ink.dp(25f))) / 2f
                    commandFace(ink, cmd, c.commandsEnabled, x, tileW, faceTop, 28f, ink.dp(9f), labelP, 10f)
                    hits.commands += RectF(x, top, x + tileW, top + height)
                }
            }
        }
        return Plan(0f, h, blocks)
    }

    private fun headerTessere(ink: Ink, c: WidgetContent, w: Float, hits: HitCollector): Block {
        val padV = ink.dp(16f)
        val padH = ink.dp(18f)
        val volvo = ink.paint(fonts.display, 52f, ink.palette.text, 0.14f)
        val volvoBox = ink.dp(52f * 0.85f)
        val lockP = ink.paint(fonts.medium, 13f, ink.palette.text, 0.22f)
        val lockRow = max(ink.box(13f), ink.dp(16f))
        val updP = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.16f)
        val updRow = max(ink.box(11f), ink.dp(13f))
        val leftH = volvoBox + ink.dp(8f) + ink.dp(3f)
        val rightH = (if (c.lockText != null) lockRow + ink.dp(8f) else 0f) + updRow
        val inner = max(leftH, rightH)
        return Block(inner + 2 * padV, 0f, grow = 0.15f) { top, height ->
            ink.frame(RectF(0f, top, w, top + height))
            val left = padH
            val right = w - padH
            val y0 = top + (height - inner) / 2f
            val ly = y0 + (inner - leftH) / 2f
            ink.capText("VOLVO", volvo, left, ly, volvoBox)
            ink.fill(left, ly + volvoBox + ink.dp(8f), ink.dp(26f), ink.dp(3f), ink.palette.accent)
            val room = right - left - volvo.measureText("VOLVO") - ink.dp(16f)
            var y = y0 + (inner - rightH) / 2f
            c.lockText?.let { lock ->
                val label = ink.ellipsize(lock, lockP, room - ink.dp(23f))
                ink.text(label, lockP, right, y, lockRow, Paint.Align.RIGHT)
                val tw = lockP.measureText(label)
                val icon = if (c.locked == false) WidgetIcon.UNLOCK else WidgetIcon.LOCK
                ink.icon(icon, right - tw - ink.dp(7f) - ink.dp(8f), y + lockRow / 2f, 16f, ink.palette.ink, 2f)
                y += lockRow + ink.dp(8f)
            }
            updatedLine(ink, c, updP, right, y, updRow, room)
            hits.header = RectF(0f, top, w, top + height)
        }
    }

    // --- stile 3: Quadro strumenti ---

    private fun strumenti(ink: Ink, c: WidgetContent, w: Float, h: Float, hits: HitCollector): Plan {
        val s = 0f
        val padTop = ink.dp(12f)
        val padH = ink.dp(10f)
        val padBottom = ink.dp(10f)
        val left = s + padH
        val right = w - s - padH
        val cw = right - left
        val blocks = ArrayList<Block>()

        // Intestazione centrata.
        val volvo = ink.paint(fonts.medium, 30f, ink.palette.text, 0.52f)
        val infoP = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.2f)
        val infoRow = max(ink.box(11f), ink.dp(13f))
        val headerH = ink.dp(30f) + ink.dp(10f) + ink.dp(3f) + ink.dp(10f) + infoRow
        blocks += Block(headerH, 0f) { top, _ ->
            val cx = (left + right) / 2f
            ink.text("VOLVO", volvo, cx, top, ink.dp(30f), Paint.Align.CENTER)
            ink.fill(cx - ink.dp(13f), top + ink.dp(40f), ink.dp(26f), ink.dp(3f), ink.palette.accent)
            val info = listOfNotNull(c.model, c.lockText, c.updatedText).joinToString(" · ")
            val iconW = if (c.lockText != null) ink.dp(13f + 8f) else 0f
            val label = ink.ellipsize(info, infoP, cw - iconW)
            val total = iconW + infoP.measureText(label)
            val x0 = cx - total / 2f
            val y = top + ink.dp(53f)
            if (c.lockText != null) {
                val icon = if (c.locked == false) WidgetIcon.UNLOCK else WidgetIcon.LOCK
                ink.icon(icon, x0 + ink.dp(6.5f), y + infoRow / 2f, 13f, ink.palette.ink, 2f)
            }
            val paint = if (c.updatedStale) TextPaint(infoP).apply { color = ink.palette.accent } else infoP
            ink.text(label, paint, x0 + iconW, y, infoRow)
            hits.header = RectF(0f, 0f, w, top + headerH + ink.dp(8f))
        }

        val notice = c.notice
        if (notice != null) {
            blocks += messageBlock(ink, c, notice, left, cw, ink.dp(20f), hits)
            return Plan(s + padTop, h - s - padBottom, blocks)
        }

        alertBlock(ink, c, left, cw, ink.dp(12f), center = true)?.let { blocks += it }

        // Righe: etichetta, puntini, valore.
        val rows = ArrayList<Block>()
        c.battery?.let { b ->
            rows += row(ink, "BATTERIA", b.value + b.unit, big = true, warn = false, left, right, rank = 0)
            b.rangeShort?.let { rows += row(ink, "AUTONOMIA ELETTRICA", it, big = true, warn = false, left, right, rank = 0) }
        }
        c.fuel?.let { f ->
            val value = listOfNotNull("${f.value} ${f.unit}".trim(), f.rangeShort).joinToString(" · ")
            rows += row(ink, "CARBURANTE", value, big = true, warn = false, left, right, rank = 0)
        }
        c.battery?.status?.let { rows += row(ink, "RICARICA", it, big = false, warn = false, left, right, rank = 7) }
        c.statuses.forEach { st ->
            val warn = st.level == Level.WARN || st.level == Level.ERROR
            rows += row(ink, st.label, st.value, big = false, warn = warn, left, right, rank = if (warn) 2 else 5)
        }
        c.odometer?.let { rows += row(ink, "CONTACHILOMETRI", it, big = false, warn = false, left, right, rank = 8) }
        rows.forEachIndexed { i, r -> blocks += if (i == 0) Block(r.height, ink.dp(16f), r.rank, draw = r.draw) else r }

        c.battery?.percent?.let { pct ->
            blocks += Block(ink.dp(6f), ink.dp(16f), rank = 6) { top, _ -> ink.segments(left, top, cw, ink.dp(6f), 20, pct) }
        }

        c.location?.let { loc ->
            val rowH = ink.dp(36f)
            blocks += Block(rowH, ink.dp(16f), rank = 4) { top, _ ->
                locationRow(ink, loc, left, right, top, rowH, withSubtitle = false)
                hits.location = RectF(0f, top - ink.dp(4f), w, top + rowH + ink.dp(4f))
            }
        }

        if (c.commands.isNotEmpty()) {
            val line = ink.dp(1.5f)
            val cellH = ink.dp(4f) + ink.dp(26f) + ink.dp(8f) + ink.box(10f) + ink.dp(4f)
            val height = line + ink.dp(14f) + cellH
            blocks += Block(height, ink.dp(16f)) { top, _ ->
                ink.fill(left, top, cw, line, ink.palette.border)
                val n = c.commands.size
                val cellW = cw / n
                val labelP = ink.paint(fonts.regular, 10f, ink.palette.text, 0.2f)
                c.commands.forEachIndexed { i, cmd ->
                    val x = left + i * cellW
                    commandFace(ink, cmd, c.commandsEnabled, x, cellW, top + line + ink.dp(14f) + ink.dp(4f), 26f, ink.dp(8f), labelP, 10f)
                    hits.commands += RectF(x, top + line, x + cellW, top + height + ink.dp(6f))
                }
            }
        }
        return Plan(s + padTop, h - s - padBottom, blocks)
    }

    private fun row(
        ink: Ink, label: String, value: String, big: Boolean, warn: Boolean,
        left: Float, right: Float, rank: Int,
    ): Block {
        val box = if (big) ink.dp(30f) else ink.box(14f)
        return Block(ink.dp(12f) + box, 0f, rank) { top, _ ->
            val labelP = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.22f)
            val valueP = if (big) ink.paint(fonts.display, 30f, ink.palette.text, 0.04f)
            else ink.paint(fonts.regular, 14f, ink.palette.text, 0.1f)
            val boxTop = top + ink.dp(6f)
            val baseline = if (big) boxTop + (box + ink.capHeight(valueP)) / 2f else ink.baseline(valueP, boxTop, box)
            val labelText = ink.ellipsize(label, labelP, (right - left) * 0.55f)
            labelP.textAlign = Paint.Align.LEFT
            ink.canvas.drawText(labelText, left, baseline, labelP)
            val labelEnd = left + labelP.measureText(labelText)
            val valueText = ink.ellipsize(value, valueP, right - labelEnd - ink.dp(if (warn) 40f else 24f))
            valueP.textAlign = Paint.Align.RIGHT
            ink.canvas.drawText(valueText, right, baseline, valueP)
            var end = right - valueP.measureText(valueText) - ink.dp(8f)
            if (warn) {
                val sq = ink.dp(7f)
                ink.fill(end - sq, baseline - ink.dp(3f) - sq / 2f - ink.dp(2f), sq, sq, ink.palette.accent)
                end -= sq + ink.dp(8f)
            }
            ink.dots(labelEnd + ink.dp(8f), end, baseline - ink.dp(3f))
        }
    }

    // --- parti comuni ---

    private fun alertBlock(ink: Ink, c: WidgetContent, left: Float, cw: Float, gap: Float, center: Boolean): Block? {
        val alert = c.alert ?: return null
        return Block(ink.box(11f), gap, rank = 1) { top, _ ->
            val p = ink.paint(fonts.regular, 11f, if (c.alertIsWarning) ink.palette.accent else ink.palette.muted, 0.14f)
            val text = ink.ellipsize(alert, p, cw)
            if (center) ink.text(text, p, left + cw / 2f, top, ink.box(11f), Paint.Align.CENTER)
            else ink.text(text, p, left, top, ink.box(11f))
        }
    }

    /** Batteria e carburante affiancati (stile 1). */
    private fun energyColumns(ink: Ink, c: WidgetContent, left: Float, cw: Float, gap: Float, bigSize: Float, labelGap: Float): Block? {
        val cols = listOfNotNull(c.battery, c.fuel)
        if (cols.isEmpty()) return null
        val labelBox = ink.box(11f)
        val bigBox = ink.dp(bigSize * 0.86f)
        val capBox = ink.box(12f)
        val hasCaption = cols.any { it.caption != null }
        val height = labelBox + ink.dp(labelGap) + bigBox + if (hasCaption) ink.dp(labelGap) + capBox else 0f
        return Block(height, gap) { top, _ ->
            val colGap = ink.dp(16f)
            val colW = (cw - colGap * (cols.size - 1)) / cols.size
            val labelP = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.26f)
            val capP = ink.paint(fonts.regular, 12f, ink.palette.text, 0.14f)
            cols.forEachIndexed { i, e ->
                val x = left + i * (colW + colGap)
                ink.text(ink.ellipsize(e.label, labelP, colW), labelP, x, top, labelBox)
                val color = if (e === c.fuel) ink.palette.accent else ink.palette.text
                ink.bigNumber(e.value, e.unit, x, top + labelBox + ink.dp(labelGap), bigSize, 0.86f, color, colW)
                e.caption?.let {
                    ink.text(ink.ellipsize(it, capP, colW), capP, x, top + labelBox + ink.dp(labelGap) * 2 + bigBox, capBox)
                }
            }
        }
    }

    /** Spillo, indirizzo (con l'orario) e «PORTAMI LÌ» sottolineato a destra. */
    private fun locationRow(ink: Ink, loc: WidgetLocation, left: Float, right: Float, top: Float, rowH: Float, withSubtitle: Boolean) {
        val cy = top + rowH / 2f
        ink.icon(WidgetIcon.PIN, left + ink.dp(10f), cy, 20f, ink.palette.ink)
        val linkW = ink.link("PORTAMI LÌ", right, cy)
        val tx = left + ink.dp(30f)
        val tw = right - linkW - ink.dp(12f) - tx
        val titleP = ink.paint(fonts.regular, 14f, ink.palette.text, 0.08f)
        val subP = ink.paint(fonts.regular, 11f, ink.palette.muted, 0.16f)
        val titleBox = ink.box(14f, 1.25f)
        val subBox = ink.box(11f, 1.25f)
        val subtitle = if (withSubtitle) loc.subtitle else null
        if (subtitle != null) {
            val y = cy - (titleBox + ink.dp(2f) + subBox) / 2f
            ink.text(ink.ellipsize(loc.title, titleP, tw), titleP, tx, y, titleBox)
            ink.text(ink.ellipsize(subtitle, subP, tw), subP, tx, y + titleBox + ink.dp(2f), subBox)
        } else {
            ink.text(ink.ellipsize(loc.title, titleP, tw), titleP, tx, cy - titleBox / 2f, titleBox)
        }
    }

    /** Icona bianca e etichetta di un comando, centrate nella cella. */
    private fun commandFace(
        ink: Ink, cmd: WidgetCommand, enabled: Boolean, x: Float, cellW: Float, iconTop: Float,
        iconSize: Float, gap: Float, labelP: TextPaint, labelSize: Float,
    ) {
        val alpha = if (enabled || cmd.command == null) 255 else 97
        val cx = x + cellW / 2f
        ink.icon(cmd.icon, cx, iconTop + ink.dp(iconSize / 2f), iconSize, ink.palette.ink, alpha = alpha)
        val p = TextPaint(labelP).apply { this.alpha = alpha }
        ink.text(ink.ellipsize(cmd.label, p, cellW - ink.dp(4f)), p, cx, iconTop + ink.dp(iconSize) + gap, ink.box(labelSize), Paint.Align.CENTER)
    }

    private fun messageHeight(ink: Ink, notice: WidgetNotice, width: Float): Float {
        val layout = ink.paragraph(notice.text, ink.paint(fonts.medium, 18f, ink.palette.text, 0.06f), width)
        var h = layout.height.toFloat()
        if (notice.actionLabel != null) h += ink.dp(16f) + ink.box(12f) + ink.dp(6f)
        if (notice.action == NoticeAction.NONE) h += ink.dp(16f) + ink.dp(8f)
        return h
    }

    /** Il messaggio prende lo spazio sotto l'intestazione e ci sta al centro. */
    private fun messageBlock(ink: Ink, c: WidgetContent, notice: WidgetNotice, left: Float, cw: Float, gap: Float, hits: HitCollector): Block {
        val inner = messageHeight(ink, notice, cw)
        return Block(inner, gap, grow = 1f) { top, height -> drawMessage(ink, c, notice, left, cw, top + (height - inner) / 2f, hits) }
    }

    private fun drawMessage(ink: Ink, c: WidgetContent, notice: WidgetNotice, left: Float, cw: Float, top: Float, hits: HitCollector) {
        val color = if (notice.level == Level.WARN || notice.level == Level.ERROR) ink.palette.accent else ink.palette.text
        val layout = ink.paragraph(notice.text, ink.paint(fonts.medium, 18f, color, 0.06f), cw)
        ink.canvas.save()
        ink.canvas.translate(left, top)
        layout.draw(ink.canvas)
        ink.canvas.restore()
        var y = top + layout.height
        notice.actionLabel?.let { action ->
            y += ink.dp(16f)
            val p = ink.paint(fonts.medium, 12f, ink.palette.text, 0.2f)
            ink.text(action, p, left, y, ink.box(12f))
            ink.fill(left, y + ink.box(12f) + ink.dp(3f), p.measureText(action), ink.dp(2f), ink.palette.accent)
        }
        if (c.mode == CardMode.SKELETON || notice.action == NoticeAction.NONE) {
            ink.segments(left, y + ink.dp(16f), cw, ink.dp(8f), 20, 0)
        }
        hits.whole = notice.action != NoticeAction.NONE
    }

    companion object {
        /** Larghezza interna delle proposte (416 meno i margini). */
        const val BASE_WIDTH_DP = 384f
        const val MIN_SCALE = 0.55f
        const val MAX_SCALE = 1.25f
        /** Gli intervalli crescono al massimo di 1,5 volte; il resto va sopra e sotto. */
        private const val MAX_GAP_STRETCH = 1.5f
    }
}

/** Pennelli e misure in dp già moltiplicate per densità e scala. */
internal class Ink(
    val canvas: Canvas,
    private val u: Float,
    val palette: WidgetPalette,
    private val fonts: WidgetFonts.Faces,
) {
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun dp(value: Float): Float = value * u

    fun box(size: Float, lineHeight: Float = 1.3f): Float = dp(size * lineHeight)

    fun paint(face: Typeface, size: Float, color: Int, spacing: Float = 0f): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face
            textSize = dp(size)
            this.color = color
            letterSpacing = spacing
        }

    fun baseline(p: Paint, top: Float, box: Float): Float {
        val fm = p.fontMetrics
        return top + box / 2f - (fm.ascent + fm.descent) / 2f
    }

    fun text(text: String, p: Paint, x: Float, top: Float, box: Float, align: Paint.Align = Paint.Align.LEFT) {
        p.textAlign = align
        canvas.drawText(text, x, baseline(p, top, box), p)
    }

    /** Testo tutto maiuscolo centrato sull'altezza delle maiuscole (Bebas, numeri). */
    fun capText(text: String, p: Paint, x: Float, top: Float, box: Float) {
        p.textAlign = Paint.Align.LEFT
        canvas.drawText(text, x, top + (box + capHeight(p)) / 2f, p)
    }

    fun capHeight(p: Paint): Float {
        val r = Rect()
        p.getTextBounds("8", 0, 1, r)
        return -r.top.toFloat()
    }

    fun ellipsize(text: String, p: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f) return ""
        if (p.measureText(text) <= maxWidth) return text
        val dots = p.measureText("…")
        var end = text.length
        while (end > 0 && p.measureText(text, 0, end) + dots > maxWidth) end--
        return if (end == 0) "" else text.substring(0, end).trimEnd() + "…"
    }

    fun paragraph(text: String, p: TextPaint, width: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width.roundToInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.1f)
            .setIncludePad(false)
            .setMaxLines(4)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

    /** Numero grande in Bebas e unità più piccola sulla stessa riga di base. */
    fun bigNumber(value: String, unit: String, x: Float, top: Float, size: Float, boxRatio: Float, color: Int, maxWidth: Float) {
        val box = dp(size * boxRatio)
        var s = size
        lateinit var main: TextPaint
        lateinit var small: TextPaint
        var space: Float
        while (true) {
            main = paint(fonts.display, s, color)
            small = paint(fonts.display, s * 0.41f, color)
            space = if (unit.isNotEmpty() && unit.first().isLetter()) dp(s * 0.08f) else 0f
            val total = main.measureText(value) + space + small.measureText(unit)
            if (total <= maxWidth || s <= size * 0.6f) break
            s *= 0.94f
        }
        val baseline = top + (box + capHeight(main)) / 2f
        main.textAlign = Paint.Align.LEFT
        small.textAlign = Paint.Align.LEFT
        canvas.drawText(value, x, baseline, main)
        if (unit.isNotEmpty()) canvas.drawText(unit, x + main.measureText(value) + space, baseline, small)
    }

    /** Barra a blocchetti come quella del Wi-Fi nella home. */
    fun segments(x: Float, top: Float, width: Float, height: Float, count: Int, percent: Int) {
        val gap = dp(3f)
        val bw = (width - gap * (count - 1)) / count
        val filled = (percent.coerceIn(0, 100) * count / 100f).roundToInt()
        for (i in 0 until count) {
            fill(x + i * (bw + gap), top, bw, height, if (i < filled) palette.strong else palette.empty)
        }
    }

    fun fill(x: Float, y: Float, w: Float, h: Float, color: Int) {
        shape.style = Paint.Style.FILL
        shape.color = color
        canvas.drawRect(x, y, x + w, y + h, shape)
    }

    /** Cornice da 1,5dp tutta dentro il rettangolo. */
    fun frame(rect: RectF) {
        val sw = dp(1.5f)
        shape.style = Paint.Style.STROKE
        shape.strokeWidth = sw
        shape.color = palette.border
        canvas.drawRect(rect.left + sw / 2f, rect.top + sw / 2f, rect.right - sw / 2f, rect.bottom - sw / 2f, shape)
    }

    /** Puntini tra etichetta e valore (stile 3). */
    fun dots(from: Float, to: Float, y: Float) {
        if (to - from < dp(6f)) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.5f)
            strokeCap = Paint.Cap.ROUND
            color = palette.leader
            pathEffect = DashPathEffect(floatArrayOf(0.01f, dp(3.5f)), 0f)
        }
        canvas.drawLine(from, y, to, y, p)
    }

    /** Testo sottolineato in accento, allineato a destra; restituisce la larghezza. */
    fun link(label: String, right: Float, centerY: Float): Float {
        val p = paint(fonts.medium, 12f, palette.text, 0.2f)
        val box = box(12f)
        val width = p.measureText(label)
        text(label, p, right, centerY - box / 2f, box, Paint.Align.RIGHT)
        fill(right - width, centerY + box / 2f + dp(3f), width, dp(2f), palette.accent)
        return width
    }

    fun levelColor(level: Level): Int = when (level) {
        Level.OK -> palette.ink
        Level.WARN, Level.ERROR -> palette.accent
        Level.UNKNOWN -> palette.muted
    }

    /** Icona a tratto (griglia 24): [strokeUnits] nella stessa unità della griglia. */
    fun icon(icon: WidgetIcon, cx: Float, cy: Float, sizeDp: Float, color: Int, strokeUnits: Float = 1.8f, alpha: Int = 255) {
        val size = dp(sizeDp)
        val k = size / 24f
        stroke.color = color
        stroke.alpha = alpha
        stroke.strokeWidth = strokeUnits
        canvas.save()
        canvas.translate(cx - size / 2f, cy - size / 2f)
        canvas.scale(k, k)
        canvas.drawPath(WidgetIcons.path(icon), stroke)
        canvas.restore()
    }
}
