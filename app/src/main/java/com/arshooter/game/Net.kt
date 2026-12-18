package com.arshooter.game

import android.graphics.Color
import kotlin.math.*
import java.io.PrintWriter
import java.net.*
import java.util.concurrent.Executors
import kotlin.concurrent.thread

const val PORT = 5050

// Host phone: sabki health yahi rakhta hai
class Host {
    private class Player(var hp: Int = 100, var medkits: Int = 3,
                         var lastShot: Long = 0, var lastHeal: Long = 0)
    private val lock = Any()
    private val players = linkedMapOf<Int, Player>()
    private val outs = mutableMapOf<Int, PrintWriter>()
    private val server = ServerSocket(PORT)

    init { thread { runCatching { while (true) serve(server.accept()) } } }

    private fun serve(socket: Socket) {
        thread {
            var me: Int? = null
            runCatching {
                val out = PrintWriter(socket.getOutputStream(), true)
                socket.getInputStream().bufferedReader().forEachLine { line ->
                    val p = line.split(" ")
                    synchronized(lock) {
                        if (p[0] == "JOIN" && me == null) {
                            val color = p[1].toInt()
                            val key = players.keys.firstOrNull { colorDistance(it, color) < MATCH } ?: color
                            if (key in outs) out.println("SIMILAR") else {
                                me = key
                                outs[key] = out
                                players.getOrPut(key) { Player() }
                                out.println("YOU $key")
                            }
                        } else me?.let { handle(it, p) }
                        val state = players.entries.joinToString(" ") {
                            "${it.key}:${it.value.hp}:${it.value.medkits}"
                        }
                        outs.values.forEach { it.println("STATE $state") }
                    }
                }
            }
            synchronized(lock) { me?.let { outs.remove(it) } }
            socket.close()
        }
    }

    private fun handle(name: Int, p: List<String>) {
        val me = players.getValue(name)
        val now = System.currentTimeMillis()
        if (me.hp == 0) return
        if (p[0] == "SHOT" && now - me.lastShot >= 350) {
            me.lastShot = now
            val id = p[1].toInt()
            val target = players[id]
            if (target == null || id !in outs) {
                outs[name]?.println("ABSENT ${p[1]}")
            } else if (id != name && target.hp > 0) {
                val damage = if (p[2] == "H") 40 else 20
                target.hp = maxOf(0, target.hp - damage)
                outs[name]?.println("HIT ${p[1]} $damage")
            }
        }
        if (p[0] == "HEAL" && me.medkits > 0 && me.hp < 100 && now - me.lastHeal >= 3500) {
            me.medkits--
            me.lastHeal = now
            me.hp = minOf(100, me.hp + 30)
        }
    }

    fun close() = server.close()
}

class Client(ip: String, team: Int, onLine: (String) -> Unit) {
    private val sender = Executors.newSingleThreadExecutor()
    private val socket = Socket()
    private var out: PrintWriter? = null

    init {
        thread {
            runCatching {
                socket.connect(InetSocketAddress(ip, PORT), 5000)
                out = PrintWriter(socket.getOutputStream(), true)
                send("JOIN $team")
                socket.getInputStream().bufferedReader().forEachLine { onLine(it) }
            }
            if (!socket.isClosed) onLine("LOST")
        }
    }

    fun send(line: String) { runCatching { sender.execute { out?.println(line) } } }

    fun close() {
        socket.close()
        sender.shutdown()
    }
}

fun localIps(): String = NetworkInterface.getNetworkInterfaces().toList()
    .flatMap { it.inetAddresses.toList() }
    .filter { it is Inet4Address && it.isSiteLocalAddress }
    .mapNotNull { it.hostAddress }
    .sortedByDescending { it.startsWith("192.168") }
    .joinToString(" / ")

const val MATCH = 0.4f

fun colorDistance(a: Int, b: Int): Float {
    fun point(c: Int): FloatArray {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        val angle = Math.toRadians(hsv[0].toDouble())
        val chroma = hsv[1] * hsv[2]
        return floatArrayOf(chroma * cos(angle).toFloat(), chroma * sin(angle).toFloat(), hsv[2] / 2)
    }
    val p = point(a)
    val q = point(b)
    return sqrt((p[0] - q[0]).pow(2) + (p[1] - q[1]).pow(2) + (p[2] - q[2]).pow(2))
}

fun colorName(c: Int): String {
    val hsv = FloatArray(3)
    Color.colorToHSV(c, hsv)
    if (hsv[2] < 0.2f) return "BLACK"
    if (hsv[1] < 0.2f) return if (hsv[2] > 0.7f) "WHITE" else "GREY"
    return when (hsv[0].toInt()) {
        in 15..40 -> "ORANGE"
        in 41..70 -> "YELLOW"
        in 71..165 -> "GREEN"
        in 166..195 -> "CYAN"
        in 196..255 -> "BLUE"
        in 256..290 -> "PURPLE"
        in 291..340 -> "PINK"
        else -> "RED"
    }
}
