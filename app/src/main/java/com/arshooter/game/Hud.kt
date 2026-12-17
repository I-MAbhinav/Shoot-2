package com.arshooter.game

import android.content.Context
import android.graphics.*
import android.view.View

class Hud(context: Context) : View(context) {
    var frame: Frame? = null
    var ammo = 30
        set(value) { field = value; invalidate() }
    val health = linkedMapOf<String, Int>()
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
            paint.color = Color.YELLOW
            f.people.forEach {
                c.drawRect(it.left * s + dx, it.top * s + dy,
                    it.right * s + dx, it.bottom * s + dy, paint)
            }
        }

        paint.color = Color.RED
        c.drawCircle(cx, cy, 20 * d, paint)
        c.drawLine(cx - 30 * d, cy, cx + 30 * d, cy, paint)
        c.drawLine(cx, cy - 30 * d, cx, cy + 30 * d, paint)

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textSize = 18 * d
        paint.setShadowLayer(4f, 0f, 0f, Color.BLACK)
        c.drawText(info, 16 * d, 56 * d, paint)
        c.drawText("HP $myHp  AMMO $ammo/30  MED $medkits", 16 * d, 80 * d, paint)
        var y = 108 * d
        health.forEach { (team, hp) ->
            c.drawText("$team  " + if (hp == 0) "OUT" else "$hp HP", 16 * d, y, paint)
            y += 24 * d
        }
        paint.textAlign = Paint.Align.CENTER
        c.drawText(message, cx, cy + 70 * d, paint)
        paint.textAlign = Paint.Align.LEFT
    }
}
