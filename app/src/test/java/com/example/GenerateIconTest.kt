package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
class GenerateIconTest {

    @Test
    fun generateAppIcons() {
        val baseDir = File("src/main/res")
        val size = 512

        val logo = renderLogo(size, isRound = false)
        val logoRound = renderLogo(size, isRound = true)

        val drawableDir = File(baseDir, "drawable")
        drawableDir.mkdirs()
        File(drawableDir, "ic_launcher_foreground.xml").delete()
        saveBitmap(logo, File(drawableDir, "app_logo.png"))
        saveBitmap(logo, File(drawableDir, "ic_launcher_foreground.png"))

        val densities = mapOf(
            "mipmap-mdpi" to 48,
            "mipmap-hdpi" to 72,
            "mipmap-xhdpi" to 96,
            "mipmap-xxhdpi" to 144,
            "mipmap-xxxhdpi" to 192
        )

        for ((folder, dim) in densities) {
            val dir = File(baseDir, folder)
            dir.mkdirs()

            File(dir, "ic_launcher.webp").delete()
            File(dir, "ic_launcher_round.webp").delete()

            val scaledSquare = Bitmap.createScaledBitmap(logo, dim, dim, true)
            val scaledRound = Bitmap.createScaledBitmap(logoRound, dim, dim, true)

            saveBitmap(scaledSquare, File(dir, "ic_launcher.png"))
            saveBitmap(scaledRound, File(dir, "ic_launcher_round.png"))
        }

        println("Successfully generated app logo and icons!")
    }

    private fun saveBitmap(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun renderLogo(size: Int, isRound: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = size.toFloat()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, s, s,
                Color.parseColor("#A6E3FF"), Color.parseColor("#FFF8D0"),
                Shader.TileMode.CLAMP
            )
        }

        if (isRound) {
            canvas.drawCircle(s / 2f, s / 2f, s / 2f, bgPaint)
        } else {
            val rect = RectF(0f, 0f, s, s)
            canvas.drawRoundRect(rect, s * 0.22f, s * 0.22f, bgPaint)
        }

        val bodyColor = Color.parseColor("#38B6FF")
        val whiteColor = Color.WHITE
        val pinkColor = Color.parseColor("#FF8CB4")
        val eyeColor = Color.parseColor("#402010")
        val mouthColor = Color.parseColor("#C82020")
        val yellowColor = Color.parseColor("#FFCC00")

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val clipPath = Path().apply {
            if (isRound) {
                addCircle(s / 2f, s / 2f, s / 2f, Path.Direction.CW)
            } else {
                addRoundRect(RectF(0f, 0f, s, s), s * 0.22f, s * 0.22f, Path.Direction.CW)
            }
        }
        canvas.clipPath(clipPath)

        // 1. Yellow Energy Sparkles
        paint.color = yellowColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.025f
        paint.strokeCap = Paint.Cap.ROUND
        val sparkles = Path().apply {
            moveTo(s * 0.12f, s * 0.28f); lineTo(s * 0.07f, s * 0.25f)
            moveTo(s * 0.15f, s * 0.22f); lineTo(s * 0.11f, s * 0.16f)
            moveTo(s * 0.21f, s * 0.18f); lineTo(s * 0.19f, s * 0.11f)
        }
        canvas.drawPath(sparkles, paint)

        paint.style = Paint.Style.FILL

        // 2. Horns / Ears
        paint.color = bodyColor
        canvas.drawOval(RectF(s * 0.22f, s * 0.10f, s * 0.38f, s * 0.38f), paint)
        canvas.drawOval(RectF(s * 0.36f, s * 0.14f, s * 0.46f, s * 0.34f), paint)
        canvas.drawOval(RectF(s * 0.54f, s * 0.14f, s * 0.64f, s * 0.34f), paint)
        canvas.drawOval(RectF(s * 0.62f, s * 0.10f, s * 0.78f, s * 0.38f), paint)

        // 3. Waving Left Arm / Paw
        canvas.drawOval(RectF(s * 0.08f, s * 0.38f, s * 0.36f, s * 0.58f), paint)
        paint.color = pinkColor
        canvas.drawOval(RectF(s * 0.12f, s * 0.44f, s * 0.21f, s * 0.52f), paint)
        canvas.drawCircle(s * 0.13f, s * 0.42f, s * 0.02f, paint)
        canvas.drawCircle(s * 0.18f, s * 0.40f, s * 0.02f, paint)
        canvas.drawCircle(s * 0.23f, s * 0.41f, s * 0.02f, paint)
        canvas.drawCircle(s * 0.27f, s * 0.44f, s * 0.02f, paint)

        // 4. Body & Head Base
        paint.color = bodyColor
        canvas.drawOval(RectF(s * 0.24f, s * 0.20f, s * 0.76f, s * 0.66f), paint)
        canvas.drawOval(RectF(s * 0.30f, s * 0.50f, s * 0.70f, s * 0.92f), paint)
        canvas.drawOval(RectF(s * 0.64f, s * 0.46f, s * 0.84f, s * 0.68f), paint)
        canvas.drawOval(RectF(s * 0.32f, s * 0.80f, s * 0.48f, s * 0.95f), paint)
        canvas.drawOval(RectF(s * 0.52f, s * 0.80f, s * 0.68f, s * 0.95f), paint)

        // 5. Forehead Diamond Sparkles
        paint.color = whiteColor
        val drawDiamond = { cx: Float, cy: Float, w: Float, h: Float ->
            val p = Path().apply {
                moveTo(cx, cy - h / 2f)
                lineTo(cx + w / 2f, cy)
                lineTo(cx, cy + h / 2f)
                lineTo(cx - w / 2f, cy)
                close()
            }
            canvas.drawPath(p, paint)
        }
        drawDiamond(s * 0.50f, s * 0.22f, s * 0.04f, s * 0.06f)
        drawDiamond(s * 0.50f, s * 0.28f, s * 0.04f, s * 0.06f)
        drawDiamond(s * 0.50f, s * 0.34f, s * 0.04f, s * 0.06f)

        // 6. Belly White Circle & Q Logo
        val bellyX = s * 0.37f
        val bellyY = s * 0.60f
        val bellySize = s * 0.26f
        canvas.drawOval(RectF(bellyX, bellyY, bellyX + bellySize, bellyY + bellySize), paint)

        paint.color = bodyColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.032f
        paint.strokeCap = Paint.Cap.ROUND
        val qRadius = bellySize * 0.28f
        val qCx = bellyX + bellySize / 2f
        val qCy = bellyY + bellySize / 2f - s * 0.008f
        canvas.drawCircle(qCx, qCy, qRadius, paint)

        paint.style = Paint.Style.FILL
        val qTail = Path().apply {
            moveTo(qCx + qRadius * 0.3f, qCy + qRadius * 0.3f)
            lineTo(qCx + qRadius * 1.0f, qCy + qRadius * 1.0f)
            lineTo(qCx + qRadius * 0.8f, qCy + qRadius * 0.4f)
            close()
        }
        canvas.drawPath(qTail, paint)

        // 7. Face Features
        val eyeLX = s * 0.31f
        val eyeLY = s * 0.38f
        val eyeR = s * 0.16f
        paint.color = whiteColor
        canvas.drawOval(RectF(eyeLX, eyeLY, eyeLX + eyeR, eyeLY + eyeR), paint)
        paint.color = eyeColor
        canvas.drawOval(RectF(eyeLX + eyeR * 0.22f, eyeLY + eyeR * 0.18f, eyeLX + eyeR * 0.87f, eyeLY + eyeR * 0.93f), paint)
        paint.color = whiteColor
        canvas.drawCircle(eyeLX + eyeR * 0.42f, eyeLY + eyeR * 0.37f, eyeR * 0.12f, paint)
        canvas.drawCircle(eyeLX + eyeR * 0.62f, eyeLY + eyeR * 0.62f, eyeR * 0.07f, paint)

        paint.color = eyeColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.022f
        val winkArc = Path().apply {
            moveTo(s * 0.55f, s * 0.47f)
            quadTo(s * 0.63f, s * 0.40f, s * 0.71f, s * 0.47f)
        }
        canvas.drawPath(winkArc, paint)

        paint.style = Paint.Style.FILL
        paint.color = pinkColor
        canvas.drawOval(RectF(s * 0.27f, s * 0.50f, s * 0.35f, s * 0.56f), paint)
        canvas.drawOval(RectF(s * 0.66f, s * 0.58f, s * 0.74f, s * 0.64f), paint)

        val mouthPath = Path().apply {
            moveTo(s * 0.40f, s * 0.52f)
            quadTo(s * 0.52f, s * 0.68f, s * 0.63f, s * 0.56f)
            quadTo(s * 0.52f, s * 0.52f, s * 0.40f, s * 0.52f)
            close()
        }
        paint.color = mouthColor
        canvas.drawPath(mouthPath, paint)

        val tonguePath = Path().apply {
            moveTo(s * 0.44f, s * 0.58f)
            quadTo(s * 0.52f, s * 0.65f, s * 0.60f, s * 0.59f)
            quadTo(s * 0.52f, s * 0.54f, s * 0.44f, s * 0.58f)
            close()
        }
        paint.color = pinkColor
        canvas.drawPath(tonguePath, paint)

        paint.color = whiteColor
        val tooth1 = Path().apply {
            moveTo(s * 0.45f, s * 0.52f)
            lineTo(s * 0.47f, s * 0.56f)
            lineTo(s * 0.49f, s * 0.52f)
            close()
        }
        val tooth2 = Path().apply {
            moveTo(s * 0.54f, s * 0.53f)
            lineTo(s * 0.56f, s * 0.57f)
            lineTo(s * 0.58f, s * 0.53f)
            close()
        }
        canvas.drawPath(tooth1, paint)
        canvas.drawPath(tooth2, paint)

        return bitmap
    }
}
