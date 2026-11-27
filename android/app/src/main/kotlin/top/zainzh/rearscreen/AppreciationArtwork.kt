package top.zainzh.rearscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import java.io.IOException

internal enum class AppreciationMethod(
    @StringRes val nameRes: Int,
    @DrawableRes val code: Int,
    val accent: Int,
    val glow: Int,
    val mid: Int,
    val edge: Int,
) {
    Alipay(R.string.appreciation_alipay, R.drawable.appreciation_alipay_qr,
        0xFF124E9A.toInt(), 0xFF245191.toInt(), 0xFF101C30.toInt(), 0xFF05070A.toInt()),
    WeChat(R.string.appreciation_wechat, R.drawable.appreciation_wechat_qr,
        0xFF096548.toInt(), 0xFF23745A.toInt(), 0xFF0B251E.toInt(), 0xFF050807.toInt()),
}

/** The approved 17 Pro Max black half-shell. Downloaded through the screenshot cache. */
internal object AppreciationArtwork {
    const val WIDTH = 1214
    const val HEIGHT = 1270
    const val ALBUM = "Pictures/Yingqiao"
    private const val FILE_PREFIX = "Yingqiao"
    private const val CROP_TOP = 800
    private const val FADE_START = 1030
    private val glass = RectF(125f, 126f, 1101f, 722f)
    // Safe area to the right of both lenses, in the cropped artwork's coordinates.
    val pane = RectF(420f, 144f, 1067f, 702f)
    const val QR_FRACTION = .81f

    fun load(context: Context): Bitmap =
        RearShellRepository.loadForDevice(context, "popsicle", "half", "BK").use { asset ->
            val source = asset.bitmap
            val geometry = asset.geometry
            if (source.width != WIDTH || source.height < CROP_TOP + HEIGHT ||
                geometry.left != glass.left || geometry.top != CROP_TOP + glass.top ||
                geometry.width != glass.width() || geometry.height != glass.height()
            ) {
                throw IOException("Unexpected appreciation shell geometry")
            }
            val pixels = IntArray(WIDTH * HEIGHT)
            source.getPixels(pixels, 0, WIDTH, 0, CROP_TOP, WIDTH, HEIGHT)

            // Remove only the black exterior matte; preserve the transparent screen aperture
            // and all the original hardware pixels between the silhouette's edges.
            for (y in 0 until HEIGHT) {
                val start = y * WIDTH
                val end = start + WIDTH
                var left = start
                var right = end
                while (left < end && !isArtwork(pixels[left])) left++
                while (right > left && !isArtwork(pixels[right - 1])) right--
                pixels.fill(0, start, left)
                pixels.fill(0, right, end)
                if (y > FADE_START) {
                    for (index in left until right) {
                        val pixel = pixels[index]
                        val alpha = Color.alpha(pixel) * (HEIGHT - y) / (HEIGHT - FADE_START)
                        pixels[index] = (pixel and 0xFFFFFF) or (alpha shl 24)
                    }
                }
            }
            Bitmap.createBitmap(pixels, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        }

    private fun isArtwork(pixel: Int): Boolean =
        Color.alpha(pixel) != 0 && maxOf(Color.red(pixel), Color.green(pixel), Color.blue(pixel)) > 8

    fun glassPaint(method: AppreciationMethod): Paint {
        val shader = RadialGradient(.69f, -.15f, 1.25f,
            intArrayOf(method.glow, method.mid, method.edge), floatArrayOf(0f, .52f, .95f), Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply {
            setScale(glass.width(), glass.height())
            postTranslate(glass.left, glass.top)
        })
        return Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
    }

    fun drawGlass(canvas: Canvas, paint: Paint) {
        val radius = glass.height() * .12f
        canvas.drawRoundRect(glass, radius, radius, paint)
    }

    fun save(context: Context, method: AppreciationMethod, frame: Bitmap?) {
        val code = BitmapFactory.decodeResource(context.resources, method.code)
            ?: throw IOException("Cannot decode appreciation QR")
        try {
            val label = context.getString(method.nameRes)
            val name = "$FILE_PREFIX-$label-${System.currentTimeMillis()}.png"
            if (frame == null) {
                RearScreenshotPipeline.publishPng(context, code, name, ALBUM)
            } else {
                val picture = renderImage(frame, code, method, "$label · ${context.getString(R.string.app_name)}")
                try {
                    RearScreenshotPipeline.publishPng(context, picture, name, ALBUM)
                } finally {
                    picture.recycle()
                }
            }
        } finally {
            code.recycle()
        }
    }

    private fun renderImage(frame: Bitmap, code: Bitmap, method: AppreciationMethod, title: String): Bitmap {
        val picture = Bitmap.createBitmap(WIDTH + 96, HEIGHT + 106, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(picture)
            canvas.drawColor(0xFFF3F3F5.toInt())
            canvas.save()
            canvas.translate(48f, 24f)
            drawGlass(canvas, glassPaint(method))
            val side = pane.width() * QR_FRACTION
            val qr = RectF(pane.centerX() - side / 2, pane.centerY() - side / 2,
                pane.centerX() + side / 2, pane.centerY() + side / 2)
            val radius = side * .07f
            val roundedWindow = Path().apply { addRoundRect(qr, radius, radius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(roundedWindow)
            canvas.drawBitmap(code, null, qr, Paint())
            canvas.restore()
            canvas.drawBitmap(frame, null, RectF(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat()), null)
            canvas.restore()
            val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF343743.toInt()
                textSize = 32f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(title, picture.width / 2f,
                picture.height - 62f - (caption.ascent() + caption.descent()) / 2, caption)
            return picture
        } catch (error: Throwable) {
            picture.recycle()
            throw error
        }
    }
}
