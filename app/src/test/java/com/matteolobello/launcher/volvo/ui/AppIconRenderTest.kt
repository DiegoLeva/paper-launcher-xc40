package com.matteolobello.launcher.volvo.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.core.content.ContextCompat
import org.robolectric.RuntimeEnvironment
import com.matteolobello.launcher.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Disegna l'icona dell'app con le maschere più comuni (cerchio, squircle, quadrato arrotondato)
 * in `app/build/volvo-icon/`, per controllarla senza telefono.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class AppIconRenderTest {

    private val outDir = File("build/volvo-icon").apply { mkdirs() }

    @Test
    fun renderIcon() {
        val context = RuntimeEnvironment.getApplication()
        val size = 432
        val layer = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(layer).apply {
            drawColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
            val fg = ContextCompat.getDrawable(context, R.drawable.ic_launcher_fg)!!
            fg.setBounds(0, 0, size, size)
            fg.draw(this)
        }
        // L'icona visibile è il centro di 72 su 108.
        val inset = size / 6
        val visible = Bitmap.createBitmap(layer, inset, inset, size - 2 * inset, size - 2 * inset)
        val v = visible.width.toFloat()
        val masks = mapOf(
            "cerchio" to Path().apply { addCircle(v / 2, v / 2, v / 2, Path.Direction.CW) },
            "quadrato" to Path().apply { addRoundRect(0f, 0f, v, v, v * 0.22f, v * 0.22f, Path.Direction.CW) },
            "squircle" to Path().apply { addRoundRect(0f, 0f, v, v, v * 0.4f, v * 0.4f, Path.Direction.CW) },
        )
        val sheet = Bitmap.createBitmap((v * 3 + 80).toInt(), (v + 40).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(0x3A, 0x38, 0x34))
        masks.values.forEachIndexed { i, path ->
            val masked = Bitmap.createBitmap(visible.width, visible.height, Bitmap.Config.ARGB_8888)
            Canvas(masked).apply {
                drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
                drawBitmap(visible, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
            }
            canvas.drawBitmap(masked, 20f + i * (v + 20f), 20f, null)
        }
        sheet.compress(Bitmap.CompressFormat.PNG, 100, File(outDir, "icona_maschere.png").outputStream())
        // Misura reale nel drawer (circa 60 dp a 450 dpi = 169 px) e più piccola (48 px).
        listOf(169, 48).forEach { px ->
            Bitmap.createScaledBitmap(visible, px, px, true)
                .compress(Bitmap.CompressFormat.PNG, 100, File(outDir, "icona_${px}px.png").outputStream())
        }
    }
}
