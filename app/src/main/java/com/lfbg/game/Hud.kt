package com.lfbg.game

import android.content.Context
import android.graphics.*
import android.view.View

class Hud(context: Context) : View(context) {
    var frame: Frame? = null
    var ammo = 30
        set(value) { field = value; invalidate() }
    val health = linkedMapOf<Int, Int>()
    var myColor = 0
    val scores = linkedMapOf<Int, Int>()
    var myHp = 100
    var medkits = 3
    var info = ""
    private var hit = false
    fun damaged() {
        hit = true
        invalidate()
        postDelayed({ hit = false; invalidate() }, 200)
    }
    private var message = "Crosshair player par rakho"
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun hpColor(f: Float) = when {
        f > 0.5f -> 0xFF4CAF50.toInt()
        f > 0.25f -> 0xFFFFC107.toInt()
        else -> 0xFFF44336.toInt()
    }

    fun show(text: String) { message = text; invalidate() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        if (hit) c.drawColor(0x66FF0000)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * d

        frame?.let { f ->
            val s = maxOf(width / f.image.width.toFloat(), height / f.image.height.toFloat())
            val dx = (width - f.image.width * s) / 2
            val dy = (height - f.image.height * s) / 2
            f.people.forEach { p ->
                val l = p.box.left * s + dx
                val t = p.box.top * s + dy
                val r = p.box.right * s + dx
                paint.style = Paint.Style.STROKE
                paint.color = p.color ?: Color.YELLOW
                c.drawRect(l, t, r, p.box.bottom * s + dy, paint)
                c.drawCircle(p.head.x * s + dx, p.head.y * s + dy, p.headR * s, paint)
                p.color?.let { col ->
                    val hp = (health[col] ?: 0) / 100f
                    paint.style = Paint.Style.FILL
                    paint.color = Color.DKGRAY
                    c.drawRect(l, t - 14 * d, r, t - 4 * d, paint)
                    paint.color = hpColor(hp)
                    c.drawRect(l, t - 14 * d, l + (r - l) * hp, t - 4 * d, paint)
                }
            }
        }
        val aim = frame?.let { f ->
            f.people.any { it.box.contains(f.image.width / 2f, f.image.height / 2f) }
        } == true
        paint.style = Paint.Style.STROKE
        paint.color = if (aim) Color.RED else Color.WHITE
        c.drawCircle(cx, cy, 20 * d, paint)
        c.drawLine(cx - 30 * d, cy, cx + 30 * d, cy, paint)
        c.drawLine(cx, cy - 30 * d, cx, cy + 30 * d, paint)

        val frac = myHp / 100f
        paint.style = Paint.Style.FILL
        paint.color = 0x88000000.toInt()
        c.drawRoundRect(16 * d, 24 * d, width - 16 * d, 44 * d, 10 * d, 10 * d, paint)
        paint.color = hpColor(frac)
        c.drawRoundRect(16 * d, 24 * d, 16 * d + (width - 32 * d) * frac, 44 * d, 10 * d, 10 * d, paint)
        paint.color = Color.WHITE
        paint.textSize = 14 * d
        paint.textAlign = Paint.Align.CENTER
        c.drawText("HP $myHp / 100", cx, 40 * d, paint)
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = 18 * d
        paint.setShadowLayer(4f, 0f, 0f, Color.BLACK)
        c.drawText(info, 16 * d, 80 * d, paint)
        c.drawText("AMMO $ammo/30  MED $medkits  (first to $WIN)", 16 * d, 104 * d, paint)
        var y = 132 * d
        health.forEach { (color, hp) ->
            paint.color = color
            c.drawRect(16 * d, y - 14 * d, 32 * d, y + 2 * d, paint)
            paint.color = Color.WHITE
            val you = if (color == myColor) " (YOU)" else ""
            c.drawText(colorName(color) + you + "  $hp HP  " + (scores[color] ?: 0) + " pts", 40 * d, y, paint)
            y += 24 * d
        }
        paint.textAlign = Paint.Align.CENTER
        c.drawText(message, cx, cy + 70 * d, paint)
        paint.textAlign = Paint.Align.LEFT
    }
}
