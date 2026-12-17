package com.arshooter.game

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
    private val players = linkedMapOf<String, Player>()
    private val outs = mutableMapOf<String, PrintWriter>()
    private val server = ServerSocket(PORT)

    init { thread { runCatching { while (true) serve(server.accept()) } } }

    private fun serve(socket: Socket) {
        thread {
            var me: String? = null
            runCatching {
                val out = PrintWriter(socket.getOutputStream(), true)
                socket.getInputStream().bufferedReader().forEachLine { line ->
                    val p = line.split(" ")
                    synchronized(lock) {
                        if (p[0] == "JOIN" && me == null) {
                            if (p[1] in outs) out.println("FULL") else {
                                me = p[1]
                                outs[p[1]] = out
                                players.getOrPut(p[1]) { Player() }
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

    private fun handle(name: String, p: List<String>) {
        val me = players.getValue(name)
        val now = System.currentTimeMillis()
        if (me.hp == 0) return
        if (p[0] == "SHOT" && now - me.lastShot >= 350) {
            me.lastShot = now
            val target = players[p[1]]
            if (target == null || p[1] !in outs) {
                outs[name]?.println("ABSENT ${p[1]}")
            } else if (p[1] != name && target.hp > 0) {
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

class Client(ip: String, team: String, onLine: (String) -> Unit) {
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
