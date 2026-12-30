package com.rex.rexy.ui.player

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.rex.rexy.R
import com.rex.rexy.data.local.artworkSampleSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

internal const val LYRIC_CARD_WIDTH = 1080

internal enum class LyricCardRatio(val title: String, val label: String, val height: Int) {
    Square("Square", "1:1", 1080),
    Portrait("Portrait", "4:5", 1350),
    Story("Story", "9:16", 1920);

    val aspectRatio get() = LYRIC_CARD_WIDTH.toFloat() / height
}

internal enum class LyricCardBackground { Adaptive, Artwork, Minimal, Custom }

internal data class LyricImageCrop(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    fun fit(imageWidth: Int, imageHeight: Int, frameWidth: Float, frameHeight: Float): RectF {
        val scale = zoom * max(frameWidth / imageWidth, frameHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        val left = (frameWidth - width) * (1f - x) / 2f
        val top = (frameHeight - height) * (1f - y) / 2f
        return RectF(left, top, left + width, top + height)
    }
}

internal data class LyricShareImage(val original: Bitmap, val blurred: Bitmap) {
    companion object {
        fun prepare(bitmap: Bitmap): LyricShareImage {
            val scale = 128f / max(bitmap.width, bitmap.height)
            val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(bitmap, width, height, true)
            val pixels = IntArray(width * height)
            small.getPixels(pixels, 0, width, 0, 0, width, height)
            val horizontal = IntArray(pixels.size)
            blurPass(pixels, horizontal, length = width, lines = height, stride = 1, lineStride = width)
            blurPass(horizontal, pixels, length = height, lines = width, stride = width, lineStride = 1)
            if (small !== bitmap) small.recycle()
            return LyricShareImage(bitmap, Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888))
        }
    }
}

private fun blurPass(
    source: IntArray,
    destination: IntArray,
    length: Int,
    lines: Int,
    stride: Int,
    lineStride: Int
) {
    val radius = 5
    val count = radius * 2 + 1
    for (line in 0 until lines) {
        val origin = line * lineStride
        for (position in 0 until length) {
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (sample in position - radius..position + radius) {
                val pixel = source[origin + sample.coerceIn(0, length - 1) * stride]
                a += pixel ushr 24
                r += (pixel ushr 16) and 255
                g += (pixel ushr 8) and 255
                b += pixel and 255
            }
            destination[origin + position * stride] =
                ((a / count) shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
        }
    }
}

internal suspend fun readLyricShareImage(context: Context, uri: Uri): LyricShareImage = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = (1920f / max(info.size.width, info.size.height)).coerceAtMost(1f)
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1)
            )
        }
    } else {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        val sample = artworkSampleSize(max(options.outWidth, options.outHeight), 960)
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException("Image unavailable")
        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (_: IOException) {
            null
        }
        val transform = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    setRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    setRotate(-90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            }
        }
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true).also {
            if (it !== decoded) decoded.recycle()
        }
    }
    LyricShareImage.prepare(bitmap)
}

internal data class LyricCardPalette(val top: Int, val bottom: Int, val foreground: Int)

internal data class LyricShareCard(
    val ratio: LyricCardRatio,
    val text: LyricCardText,
    val cover: Bitmap?,
    val background: Bitmap?,
    val crop: LyricImageCrop,
    val dim: Float,
    val palette: LyricCardPalette
) {
    fun draw(canvas: Canvas) {
        val width = LYRIC_CARD_WIDTH.toFloat()
        val height = ratio.height.toFloat()
        val frame = RectF(0f, 0f, width, height)
        val radius = 52f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = LinearGradient(0f, 0f, width, height, palette.top, palette.bottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(frame, radius, radius, paint)
        background?.let {
            drawCroppedBitmap(canvas, it, frame, radius, crop, paint)
            paint.shader = null
            paint.color = android.graphics.Color.BLACK
            paint.alpha = (dim * 255f).roundToInt()
            canvas.drawRoundRect(frame, radius, radius, paint)
            paint.alpha = 255
        }

        val coverFrame = RectF(76f, 76f, 196f, 196f)
        if (cover != null) {
            drawCroppedBitmap(canvas, cover, coverFrame, 22f, LyricImageCrop(), paint)
        } else {
            paint.shader = null
            paint.color = palette.foreground
            paint.alpha = 45
            canvas.drawRoundRect(coverFrame, 22f, 22f, paint)
            paint.alpha = 255
            canvas.drawBitmap(text.artworkFallback, null, RectF(102f, 102f, 170f, 170f), paint)
        }

        drawLayout(canvas, text.title, 221f, 86f)
        drawLayout(canvas, text.artist, 221f, 140f)
        val bodyTop = 242f
        val bodyBottom = height - 144f
        drawLayout(canvas, text.lyrics, 76f, bodyTop + (bodyBottom - bodyTop - text.lyrics.height) / 2f)
        paint.shader = null
        paint.alpha = 224
        canvas.drawBitmap(text.mark, null, RectF(width - 173f, height - 153f, width - 49f, height - 29f), paint)
    }

    private fun drawCroppedBitmap(
        canvas: Canvas, bitmap: Bitmap, frame: RectF, radius: Float, crop: LyricImageCrop, paint: Paint
    ) {
        val fitted = crop.fit(bitmap.width, bitmap.height, frame.width(), frame.height())
        val matrix = Matrix().apply {
            setScale(fitted.width() / bitmap.width, fitted.height() / bitmap.height)
            postTranslate(frame.left + fitted.left, frame.top + fitted.top)
        }
        paint.alpha = 255
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(matrix)
        }
        canvas.drawRoundRect(frame, radius, radius, paint)
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, left: Float, top: Float) {
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
    }
}

internal class LyricCardText(
    val title: StaticLayout,
    val artist: StaticLayout,
    val lyrics: StaticLayout,
    val mark: Bitmap,
    val artworkFallback: Bitmap
) {
    companion object {
        fun prepare(
            context: Context, title: String, artist: String, excerpt: String, ratio: LyricCardRatio, foreground: Int
        ): LyricCardText {
            val bold = ResourcesCompat.getFont(context, R.font.inter_bold) ?: Typeface.DEFAULT_BOLD
            val medium = ResourcesCompat.getFont(context, R.font.inter_medium) ?: Typeface.DEFAULT
            val bodyHeight = ratio.height - 386
            require(excerpt.length <= 16_000) { "This excerpt is too long to fit." }
            val maxSize = if (ratio == LyricCardRatio.Square) 82 else 92
            var lower = 1
            var upper = maxSize
            var fitted: StaticLayout? = null
            while (lower <= upper) {
                val size = (lower + upper) / 2
                val layout = textLayout(excerpt, bold, foreground, size, LYRIC_CARD_WIDTH - 152)
                if (layout.height <= bodyHeight) {
                    fitted = layout
                    lower = size + 1
                } else {
                    upper = size - 1
                }
            }
            val mark = if (foreground == android.graphics.Color.WHITE) R.drawable.rexy_mark_white else R.drawable.rexy_mark_black
            return LyricCardText(
                title = textLayout(title, bold, foreground, 44, LYRIC_CARD_WIDTH - 297, singleLine = true),
                artist = textLayout(artist, medium, foreground, 32, LYRIC_CARD_WIDTH - 297, singleLine = true),
                lyrics = requireNotNull(fitted) { "This excerpt is too long to fit." },
                mark = drawableBitmap(context, mark, 124),
                artworkFallback = drawableBitmap(context, R.drawable.baseline_library_music_24, 68, foreground)
            )
        }
    }
}

private val lyricBreakStrategy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    LineBreaker.BREAK_STRATEGY_HIGH_QUALITY
} else {
    Layout.BREAK_STRATEGY_HIGH_QUALITY
}

private fun textLayout(
    text: String, typeface: Typeface, foreground: Int, size: Int, width: Int, singleLine: Boolean = false
): StaticLayout {
    val content = if (singleLine) text.replace(Regex("[\\r\\n]+"), " ") else text
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        color = foreground
        textSize = size.toFloat()
    }
    return StaticLayout.Builder.obtain(content, 0, content.length, paint, width)
        .setIncludePad(true)
        .setFallbackLineSpacingCompat()
        .setBreakStrategy(lyricBreakStrategy)
        .apply {
            if (singleLine) setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END)
            else setLineSpacing(4f, 1.06f)
        }.build()
}

private fun StaticLayout.Builder.setFallbackLineSpacingCompat(): StaticLayout.Builder =
    if (Build.VERSION.SDK_INT >= 28) setUseLineSpacingFromFallbacks(true) else this

@Suppress("UseCompatLoadingForDrawables")
private fun drawableBitmap(context: Context, res: Int, size: Int, tint: Int? = null): Bitmap =
    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        val drawable = requireNotNull(context.getDrawable(res)).mutate()
        if (tint != null) drawable.setTint(tint)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
    }

internal suspend fun lyricShareIntent(context: Context, card: LyricShareCard): Intent = withContext(Dispatchers.IO) {
    val directory = File(context.cacheDir, "lyric-shares")
    check(directory.isDirectory || directory.mkdirs()) { "Sharing cache unavailable" }
    val expiry = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
    directory.listFiles()?.filter { it.lastModified() < expiry }?.forEach { it.delete() }
    val file = File.createTempFile("Rexy-lyrics-", ".png", directory)
    try {
        val bitmap = Bitmap.createBitmap(LYRIC_CARD_WIDTH, card.ratio.height, Bitmap.Config.ARGB_8888)
        try {
            card.draw(Canvas(bitmap))
            check(file.outputStream().buffered().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) })
        } finally {
            bitmap.recycle()
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.lyrics-share", file)
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "Lyric card", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } catch (failure: Exception) {
        file.delete()
        throw failure
    }
}
