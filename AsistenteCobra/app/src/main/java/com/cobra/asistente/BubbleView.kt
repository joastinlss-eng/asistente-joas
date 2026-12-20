package com.cobra.asistente

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/** Avatar flotante: la cobra dentro de un círculo, con un anillo que muestra el estado. */
class BubbleView(ctx: Context) : View(ctx) {
    private var phase = Phase.REPOSO
    private var rec = false
    private var t = 0f
    private val green = 0xFF1F8A4C.toInt()
    private val red = 0xFFD64545.toInt()
    private val bmp: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.cobra)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    fun setPhase(p: Phase) { phase = p; update() }
    fun setRecording(b: Boolean) { rec = b; update() }

    private fun update() {
        val need = phase != Phase.REPOSO || rec
        if (need && !anim.isRunning) anim.start() else if (!need && anim.isRunning) anim.cancel()
        invalidate()
    }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val cx = w / 2f
        val d = resources.displayMetrics.density
        val r = cx - 6 * d

        fill.color = Color.WHITE
        c.drawCircle(cx, cx, r, fill)
        bmp?.let {
            val h = 2 * r * 0.88f
            val ww = h * it.width / it.height
            val clip = Path().apply { addCircle(cx, cx, r - 2 * d, Path.Direction.CW) }
            c.save()
            c.clipPath(clip)
            c.drawBitmap(it, null, RectF(cx - ww / 2, cx - h / 2, cx + ww / 2, cx + h / 2), null)
            c.restore()
        }

        val s = sin(t * 2 * PI).toFloat()
        ring.color = if (phase == Phase.ALERTA) red else green
        when (phase) {
            Phase.REPOSO -> { ring.strokeWidth = 3 * d; c.drawCircle(cx, cx, r, ring) }
            Phase.ESCUCHANDO, Phase.ALERTA -> {
                ring.strokeWidth = (4 + 2 * s) * d
                c.drawCircle(cx, cx, r + s * d, ring)
            }
            Phase.PENSANDO, Phase.EJECUTANDO -> {
                ring.strokeWidth = 3 * d
                ring.alpha = 70
                c.drawCircle(cx, cx, r, ring)
                ring.alpha = 255
                ring.strokeWidth = 4 * d
                c.drawArc(RectF(cx - r, cx - r, cx + r, cx + r), t * 360f, 110f, false, ring)
            }
            Phase.HABLANDO -> {
                ring.strokeWidth = 3 * d
                c.drawCircle(cx, cx, r, ring)
                for (k in 0..1) {
                    val p = (t + k * 0.5f) % 1f
                    ring.alpha = (180 * (1 - p)).toInt()
                    ring.strokeWidth = 2 * d
                    c.drawCircle(cx, cx, r + p * (cx - r), ring)
                }
            }
        }
        if (rec && t < 0.5f) {
            fill.color = red
            c.drawCircle(w - 8 * d, 8 * d, 5 * d, fill)
        }
    }
}
