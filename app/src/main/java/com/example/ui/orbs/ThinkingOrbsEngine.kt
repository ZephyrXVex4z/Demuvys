/*
 * ThinkingOrbsEngine.kt
 *
 * Port a Kotlin del motor geométrico de "thinking-orbs".
 * Basado en https://github.com/Jakubantalik/thinking-orbs (versión 0.3.1)
 * MIT License - Copyright (c) 2026 Jakub Antalik
 * Este archivo es una obra derivada (traducción de TypeScript a Kotlin, sin dependencias de
 * Android). El aviso de licencia MIT completo está en LICENSE-thinking-orbs.txt y debe
 * conservarse junto con este archivo.
 *
 * Matemática pura: dado (modo, tamaño, tiempo, opciones) devuelve una lista final de círculos
 * (y líneas para el modo "connecting") ya ordenados de atrás hacia adelante.
 */
package com.example.ui.orbs

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Modos de dibujo internos. Cada estado visible usa uno. */
enum class OrbMode { ORBITS, GLOBE, RUBIK, WAVE, WEB, BRAID, RIBBON, RING, MORPH }

/**
 * Los nueve estados de la librería original, más un alias [RESPONDING] (usa la animación de
 * tejido, WEAVING) para el estado "Respondiendo" del asistente.
 */
enum class OrbState(val mode: OrbMode, val labelEs: String, val labelEn: String) {
    WORKING(OrbMode.ORBITS, "Trabajando…", "Working…"),
    SEARCHING(OrbMode.GLOBE, "Buscando…", "Searching…"),
    SOLVING(OrbMode.RUBIK, "Resolviendo…", "Solving…"),
    LISTENING(OrbMode.WAVE, "Escuchando…", "Listening…"),
    CONNECTING(OrbMode.WEB, "Conectando…", "Connecting…"),
    WEAVING(OrbMode.BRAID, "Tejiendo…", "Weaving…"),
    COMPOSING(OrbMode.RIBBON, "Componiendo…", "Composing…"),
    BREATHING(OrbMode.RING, "Pensando…", "Thinking…"),
    SHAPING(OrbMode.MORPH, "Dando forma…", "Shaping…");

    companion object {
        /** "Respondiendo": reutiliza la animación de tejido. */
        val RESPONDING: OrbState get() = WEAVING
    }
}

/** Un círculo ya listo para dibujar. `white` es la tinta (0 = la más oscura sobre papel). */
class OrbDot(
    @JvmField val x: Double,
    @JvmField val y: Double,
    @JvmField val z: Double,
    @JvmField var r: Double,
    @JvmField val white: Double,
    @JvmField val a: Double = 1.0
)

/** Una línea (solo el modo CONNECTING la usa). */
class OrbLine(
    @JvmField val x1: Double,
    @JvmField val y1: Double,
    @JvmField val x2: Double,
    @JvmField val y2: Double,
    @JvmField val white: Double,
    @JvmField val a: Double,
    @JvmField val w: Double
)

/** Un instante completo: las líneas se dibujan primero y los puntos en el orden dado. */
class OrbFrame(@JvmField val dots: List<OrbDot>, @JvmField val lines: List<OrbLine>)

typealias OrbOpts = Map<String, Double>

/** Resultado de resolver un (estado, tamaño base): modo, velocidad y opciones ya escaladas. */
class ResolvedOrb(val mode: OrbMode, val speed: Double, val opts: OrbOpts)

// ---------------------------------------------------------------------------------------
// Primitivas compartidas
// ---------------------------------------------------------------------------------------

private fun OrbOpts.d(key: String, def: Double): Double = this[key] ?: def
private fun OrbOpts.i(key: String, def: Int): Int = (this[key] ?: def.toDouble()).toInt()

/** Equivalente a Math.round de JavaScript (la mitad redondea hacia arriba). */
private fun jsRound(x: Double): Double = floor(x + 0.5)

private fun lerp(a: Double, b: Double, f: Double): Double = a + (b - a) * f

private fun frac(x: Double): Double = x - floor(x)

/** Hash determinista en [0, 1). */
private fun hashD(a: Double, b: Double): Double {
    val h = sin(a * 12.9898 + b * 78.233) * 43758.5453
    return h - floor(h)
}

/** Ruido de valor 2D, suave y determinista. */
private fun vnoise(x: Double, y: Double): Double {
    val xi = floor(x)
    val yi = floor(y)
    var fx = x - xi
    var fy = y - yi
    fx = fx * fx * (3 - 2 * fx)
    fy = fy * fy * (3 - 2 * fy)
    val a = hashD(xi, yi)
    val b = hashD(xi + 1, yi)
    val c = hashD(xi, yi + 1)
    val d = hashD(xi + 1, yi + 1)
    return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
}

/** Direcciones estables sobre una esfera unitaria (retícula de Fibonacci). Escribe en [out]. */
private fun fibDir(i: Int, n: Int, out: DoubleArray) {
    val golden = PI * (3 - sqrt(5.0))
    val y = 1 - (2 * (i + 0.5)) / n
    val rad = sqrt(1 - y * y)
    val a = i * golden
    out[0] = rad * cos(a)
    out[1] = y
    out[2] = rad * sin(a)
}

/** Distancia angular con signo más corta, en (-π, π]. */
private fun angleDelta(a: Double, b: Double): Double = atan2(sin(a - b), cos(a - b))

private fun radiusScale(size: Double, pow: Double): Double = (size / 300.0).pow(pow)

/** Giro + inclinación + proyección ortográfica. */
private class Proj(
    yaw: Double,
    tilt: Double,
    private val cx: Double,
    private val cy: Double,
    private val scale: Double
) {
    private val st = sin(tilt)
    private val ct = cos(tilt)
    private val sy = sin(yaw)
    private val cyw = cos(yaw)

    /** Escribe [x, y, profundidad] en [out]. */
    fun project(x: Double, y: Double, z: Double, out: DoubleArray) {
        val x1 = x * cyw + z * sy
        val z1 = -x * sy + z * cyw
        val y1 = y * ct - z1 * st
        val z2 = y * st + z1 * ct
        out[0] = cx + x1 * scale
        out[1] = cy - y1 * scale
        out[2] = z2
    }
}

/** Descarta marcas invisibles, aplica el radio mínimo y ordena de atrás hacia adelante. */
private fun finalizeFrame(dots: List<OrbDot>, lines: List<OrbLine>, rMin: Double): OrbFrame {
    val visible = ArrayList<OrbDot>(dots.size)
    for (d in dots) {
        if (d.a < 0.02) continue
        d.r = max(rMin, d.r)
        visible.add(d)
    }
    visible.sortWith { p, q ->
        val diff = p.z - q.z
        if (diff < 0) -1 else if (diff > 0) 1 else 0
    }
    val visLines = ArrayList<OrbLine>(lines.size)
    for (l in lines) if (l.a >= 0.02) visLines.add(l)
    return OrbFrame(visible, visLines)
}

// ---------------------------------------------------------------------------------------
// ORBITS (working)
// ---------------------------------------------------------------------------------------

private fun frameOrbits(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val cx = size / 2
    val cy = size / 2
    val bigR = (size / 2) * 0.82
    val pt = Proj(t * 0.12, 0.3, cx, cy, 1.0)
    val rs = radiusScale(size, o.d("rsPow", 0.6))

    val dots = ArrayList<OrbDot>()
    val orbitN = o.i("orbitN", 12)
    val ghostN = o.i("ghostN", 40)
    val particles = o.i("particles", 3)
    val out = DoubleArray(3)

    for (orb in 0 until orbitN) {
        val h1 = hashD(orb.toDouble(), 1.7)
        val h2 = hashD(orb.toDouble(), 5.2)
        val h3 = hashD(orb.toDouble(), 8.9)
        val ro = bigR * (0.45 + 0.52 * h1)
        val th = h1 * 2 * PI
        val phi = acos(2 * h2 - 1)
        val nx = sin(phi) * cos(th)
        val ny = cos(phi)
        val nz = sin(phi) * sin(th)
        var ux = -ny
        var uy = nx
        val uz = 0.0
        val ul = max(1e-6, sqrt(ux * ux + uy * uy))
        ux /= ul
        uy /= ul
        val vx = ny * uz - nz * uy
        val vy = nz * ux - nx * uz
        val vz = nx * uy - ny * ux
        val speed = (0.25 + 0.55 * h3) * (if (h3 > 0.5) 1.0 else -1.0)

        for (k in 0 until ghostN) {
            val a = (k.toDouble() / ghostN) * 2 * PI
            pt.project(
                (ux * cos(a) + vx * sin(a)) * ro,
                (uy * cos(a) + vy * sin(a)) * ro,
                (uz * cos(a) + vz * sin(a)) * ro,
                out
            )
            val z = out[2]
            val depth = (z / ro + 1) / 2
            dots.add(
                OrbDot(out[0], out[1], z, o.d("ghostR", 0.9) * rs, 0.72, o.d("ghostA", 0.5) * (0.4 + 0.6 * depth))
            )
        }
        for (m in 0 until particles) {
            val a = t * speed + (m.toDouble() / particles) * 2 * PI + h2 * 6
            pt.project(
                (ux * cos(a) + vx * sin(a)) * ro,
                (uy * cos(a) + vy * sin(a)) * ro,
                (uz * cos(a) + vz * sin(a)) * ro,
                out
            )
            val z = out[2]
            val depth = (z / ro + 1) / 2
            dots.add(
                OrbDot(
                    out[0], out[1], z,
                    (o.d("partR", 1.2) + o.d("partRDepth", 1.6) * depth) * rs,
                    0.3 - 0.22 * depth
                )
            )
        }
    }
    return finalizeFrame(dots, emptyList(), o.d("rMin", 0.3))
}

// ---------------------------------------------------------------------------------------
// BRAID (weaving)
// ---------------------------------------------------------------------------------------

private fun frameBraid(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val cx = size / 2
    val cy = size / 2
    val bigR = (size / 2) * 0.76
    val pt = Proj(t * 0.4, 0.3, cx, cy, 1.0)
    val rs = radiusScale(size, o.d("rsPow", 0.6))

    val dots = ArrayList<OrbDot>()
    val out = DoubleArray(3)
    val dir = DoubleArray(3)
    val ghostN = o.i("ghostN", 150)
    for (i in 0 until ghostN) {
        fibDir(i, ghostN, dir)
        pt.project(dir[0] * bigR, dir[1] * bigR, dir[2] * bigR, out)
        val z = out[2]
        val depth = (z / bigR + 1) / 2
        dots.add(OrbDot(out[0], out[1], z, 0.8 * rs, 0.78, 0.1 + 0.22 * depth))
    }

    val strandN = o.i("strandN", 52)
    val turns = o.d("turns", 3.0)
    for (s in 0 until 3) {
        val phase = (s / 3.0) * 2 * PI
        for (i in 0 until strandN) {
            val u = (frac(i.toDouble() / strandN + t * 0.045) * 2 - 1) * 0.96
            val surf = sqrt(max(0.0, 1 - u * u))
            val endFade = min(1.0, (1 - abs(u)) / 0.1)
            val a = u * PI * turns + phase
            val weave = 1 + 0.075 * sin(u * PI * turns * 2 + phase * 2 + t * 0.8)
            val rr = surf * bigR * weave
            pt.project(cos(a) * rr, u * bigR * weave, sin(a) * rr, out)
            val zr = out[2]
            val depth = (zr / bigR + 1) / 2
            dots.add(
                OrbDot(
                    out[0], out[1], zr,
                    (o.d("rBase", 1.2) + o.d("rDepth", 1.8) * depth) * rs,
                    0.55 - 0.45 * depth,
                    endFade * (0.45 + 0.55 * depth)
                )
            )
        }
    }
    return finalizeFrame(dots, emptyList(), o.d("rMin", 0.3))
}

// ---------------------------------------------------------------------------------------
// RIBBON / RING (composing, breathing)
// ---------------------------------------------------------------------------------------

private fun frameRibbon(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val cx = size / 2
    val cy = size / 2
    val bigR = (size / 2) * 0.78
    val spin = o.d("spin", 1.0)
    val camTilt = 0.3
    val pt = Proj(t * 0.1 * spin, camTilt, cx, cy, 1.0)
    val rs = radiusScale(size, o.d("rsPow", 0.6))
    val faceOn = o.d("faceOn", 0.0) != 0.0

    val dots = ArrayList<OrbDot>()
    val out = DoubleArray(3)
    val dir = DoubleArray(3)
    val ghostN = o.i("ghostN", 150)
    for (i in 0 until ghostN) {
        fibDir(i, ghostN, dir)
        pt.project(dir[0] * bigR, dir[1] * bigR, dir[2] * bigR, out)
        val z = out[2]
        val depth = (z / bigR + 1) / 2
        dots.add(OrbDot(out[0], out[1], z, 0.8 * rs, 0.78, 0.1 + 0.22 * depth))
    }

    val ya = t * 0.24 * spin
    val ta = if (faceOn) -camTilt else 0.55 + 0.3 * sin(t * 0.18) * spin
    val ux = cos(ya)
    val uy = 0.0
    val uz = sin(ya)
    val vx = -uz * sin(ta)
    val vy = cos(ta)
    val vz = ux * sin(ta)
    val nx = uy * vz - uz * vy
    val ny = uz * vx - ux * vz
    val nz = ux * vy - uy * vx

    val wobAmp = 0.23 * o.d("wobMul", 1.0)
    val baseR = if (faceOn) bigR / (1 + 0.85 * wobAmp) else bigR

    val baseLanes = o.i("lanes", 5)
    val segs = o.i("segs", 88)
    val lanes = max(1, jsRound(baseLanes * o.d("bandMul", 1.0)).toInt())
    for (w in 0 until lanes) {
        val laneOff = (w - (lanes - 1) / 2.0) * 0.075
        val edge = abs(w - (lanes - 1) / 2.0) / max(1.0, (lanes - 1) / 2.0)
        for (k in 0 until segs) {
            val a = (k.toDouble() / segs) * 2 * PI
            val wob = (0.16 * sin(a * 3 - t * 1.7 + w * 0.22) + 0.07 * sin(a * 5 + t * 1.1)) * o.d("wobMul", 1.0)
            val radial = if (faceOn) 1 + wob else 1.0
            val off = if (faceOn) laneOff else laneOff + wob
            val x = ux * cos(a) + vx * sin(a) + nx * off
            val y = uy * cos(a) + vy * sin(a) + ny * off
            val z = uz * cos(a) + vz * sin(a) + nz * off
            val l = sqrt(x * x + y * y + z * z)
            val rr = baseR * radial
            pt.project((x / l) * rr, (y / l) * rr, (z / l) * rr, out)
            val zr = out[2]
            val depth = (zr / bigR + 1) / 2
            dots.add(
                OrbDot(
                    out[0], out[1], zr,
                    (o.d("rBase", 1.1) + o.d("rDepth", 1.7) * depth) * (1 - 0.25 * edge) * rs,
                    0.52 - 0.44 * depth + 0.18 * edge,
                    0.4 + 0.6 * depth
                )
            )
        }
    }
    return finalizeFrame(dots, emptyList(), o.d("rMin", 0.3))
}

// ---------------------------------------------------------------------------------------
// WEB (connecting)
// ---------------------------------------------------------------------------------------

private fun frameWeb(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val cx = size / 2
    val cy = size / 2
    val bigR = (size / 2) * 0.8 * o.d("spread", 1.0)
    val pt = Proj(t * 0.12, 0.32, cx, cy, bigR)
    val rs = radiusScale(size, o.d("rsPow", 0.6))

    val nodeN = o.i("nodeN", 30)
    val thr = o.d("thr", 0.72)
    val nodeR = o.d("nodeR", 1.4)
    val nodeRDepth = o.d("nodeRDepth", 1.8)

    val nodes = Array(nodeN) { DoubleArray(3) }
    val dir = DoubleArray(3)
    for (i in 0 until nodeN) {
        fibDir(i, nodeN, dir)
        val x = dir[0] + 0.3 * (vnoise(i * 0.31 + 9, t * 0.24) - 0.5) * 2
        val y = dir[1] + 0.3 * (vnoise(i * 0.53 + 27, t * 0.21) - 0.5) * 2
        val z = dir[2] + 0.3 * (vnoise(i * 0.77 + 55, t * 0.27) - 0.5) * 2
        val l = sqrt(x * x + y * y + z * z)
        nodes[i][0] = x / l
        nodes[i][1] = y / l
        nodes[i][2] = z / l
    }

    val lines = ArrayList<OrbLine>()
    val dots = ArrayList<OrbDot>()
    val p1 = DoubleArray(3)
    val p2 = DoubleArray(3)

    for (i in 0 until nodeN) {
        for (j in i + 1 until nodeN) {
            val dx = nodes[i][0] - nodes[j][0]
            val dy = nodes[i][1] - nodes[j][1]
            val dz = nodes[i][2] - nodes[j][2]
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            if (dist >= thr) continue
            pt.project(nodes[i][0], nodes[i][1], nodes[i][2], p1)
            pt.project(nodes[j][0], nodes[j][1], nodes[j][2], p2)
            val depth = ((p1[2] + p2[2]) / 2 + 1) / 2
            lines.add(
                OrbLine(
                    p1[0], p1[1], p2[0], p2[1],
                    0.42,
                    (1 - dist / thr) * (0.3 + 0.55 * depth),
                    max(0.6, o.d("lineW", 0.8) * rs)
                )
            )
        }
    }

    for (i in 0 until nodeN) {
        pt.project(nodes[i][0], nodes[i][1], nodes[i][2], p1)
        val z = p1[2]
        val depth = (z + 1) / 2
        val pulse = 1 + 0.25 * sin(t * 1.4 + i * 2.7)
        dots.add(OrbDot(p1[0], p1[1], z, (nodeR + nodeRDepth * depth) * pulse * rs, 0.55 - 0.45 * depth))
    }

    val signals = o.i("signals", 5)
    for (s in 0 until signals) {
        val seg = floor(t * 0.55 + s * 7.31)
        val a = floor(hashD(seg, s * 3.1 + 1.7) * nodeN).toInt()
        val b = floor(hashD(seg, s * 5.7 + 4.2) * nodeN).toInt()
        if (a == b) continue
        val f = frac(t * 0.55 + s * 7.31)
        val x = lerp(nodes[a][0], nodes[b][0], f)
        val y = lerp(nodes[a][1], nodes[b][1], f)
        val z = lerp(nodes[a][2], nodes[b][2], f)
        val l = max(1e-6, sqrt(x * x + y * y + z * z))
        pt.project(x / l, y / l, z / l, p1)
        val zr = p1[2]
        val depth = (zr + 1) / 2
        dots.add(OrbDot(p1[0], p1[1], zr, (nodeR * 1.5 + nodeRDepth * depth) * rs, 0.05, 0.5 + 0.5 * depth))
    }
    return finalizeFrame(dots, lines, o.d("rMin", 0.3))
}

// ---------------------------------------------------------------------------------------
// Esferas de retícula: GLOBE (searching), RUBIK (solving), WAVE (listening)
// ---------------------------------------------------------------------------------------

private class Move(val axis: Int, val lo: Double, val hi: Double, val ang: Double)

private class SolveState(val amount: DoubleArray, val active: Int)

private fun solveCycle(time: Double, count: Int, slotDur: Double, rest: Double): SolveState {
    val cyc = 2 * count * slotDur + rest
    val tc = time % cyc
    val amount = DoubleArray(count)
    var active = -1
    if (tc < 2 * count * slotDur) {
        val slot = floor(tc / slotDur).toInt()
        val p = (tc - slot * slotDur) / slotDur
        val cl = min(1.0, p / 0.7)
        val ep = 1 - (1 - cl).pow(3)
        if (slot < count) {
            for (i in 0 until slot) amount[i] = 1.0
            amount[slot] = ep
            active = slot
        } else {
            val u = 2 * count - 1 - slot
            for (i in 0 until u) amount[i] = 1.0
            amount[u] = 1 - ep
            active = u
        }
    }
    return SolveState(amount, active)
}

/** Aplica los giros a [p] (x, y, z) y dice si el punto está en la banda activa. */
private fun applyMoves(p: DoubleArray, moves: List<Move>, sc: SolveState): Boolean {
    var x = p[0]
    var y = p[1]
    var z = p[2]
    var inActive = false
    for (i in moves.indices) {
        if (sc.amount[i] <= 0) continue
        val mv = moves[i]
        val coord = when (mv.axis) {
            0 -> x
            1 -> y
            else -> z
        }
        if (coord < mv.lo || coord >= mv.hi) continue
        if (i == sc.active) inActive = true
        val a = mv.ang * sc.amount[i]
        val ca = cos(a)
        val sa = sin(a)
        when (mv.axis) {
            0 -> {
                val y2 = y * ca - z * sa
                z = y * sa + z * ca
                y = y2
            }
            1 -> {
                val x2 = x * ca + z * sa
                z = -x * sa + z * ca
                x = x2
            }
            else -> {
                val x2 = x * ca - y * sa
                y = x * sa + y * ca
                x = x2
            }
        }
    }
    p[0] = x
    p[1] = y
    p[2] = z
    return inActive
}

private val movesCache = HashMap<Int, List<Move>>()

private fun makeMoves(count: Int): List<Move> = synchronized(movesCache) {
    movesCache.getOrPut(count) {
        val moves = ArrayList<Move>(count)
        for (i in 0 until count) {
            val axis = min(2, floor(hashD(i.toDouble(), 2.3) * 3).toInt())
            val lo = -1.0 + 0.5 * min(3, floor(hashD(i.toDouble(), 5.9) * 4).toInt())
            val dir = if (hashD(i.toDouble(), 7.7) < 0.5) 1 else -1
            moves.add(Move(axis, lo, lo + 0.5, (dir * PI) / 2))
        }
        moves
    }
}

private fun frameGlobe(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val spin = 0.5
    val cx = size / 2
    val cy = size / 2
    val radius = (size / 2) * 0.82
    val tilt = 0.4 + 0.06 * sin(t * 0.35)
    val pt = Proj(t * spin, tilt, cx, cy, radius)
    val scan = t * (spin + (1.7 - spin) * o.d("scanMul", 1.0))
    val rs = radiusScale(size, o.d("rsPow", 0.6))
    val dimBase = o.d("dimBase", 1.0)

    val dots = ArrayList<OrbDot>()
    val out = DoubleArray(3)
    val latRings = o.i("latRings", 17)
    val lonDensity = o.i("lonDensity", 44)
    for (li in 0..latRings) {
        val lat = -PI / 2 + (li.toDouble() / latRings) * PI
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val lonCount = max(1, jsRound(abs(cosLat) * lonDensity).toInt())
        for (lj in 0 until lonCount) {
            val lon = (lj.toDouble() / lonCount) * 2 * PI
            pt.project(cosLat * cos(lon), sinLat, cosLat * sin(lon), out)
            val z = out[2]
            val depth = (z + 1) / 2
            val d = angleDelta(lon + t * spin, scan)
            val boost = exp(-(d * d) / 0.18) * max(0.0, z)
            dots.add(
                OrbDot(
                    out[0], out[1], z,
                    (o.d("rBase", 0.6) + o.d("rDepth", 1.7) * depth + o.d("rBoost", 1.0) * boost) * rs,
                    o.d("inkFar", 0.62) - o.d("inkSpan", 0.54) * depth,
                    dimBase + (1 - dimBase) * min(1.0, boost)
                )
            )
        }
    }
    return finalizeFrame(dots, emptyList(), o.d("rMin", 0.3))
}

private fun frameRubik(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val cx = size / 2
    val cy = size / 2
    val bigR = (size / 2) * 0.82
    val pt = Proj(t * 0.55, 0.35 + 0.1 * sin(t * 0.9), cx, cy, bigR)
    val rs = radiusScale(size, o.d("rsPow", 0.6))
    val moveCount = o.i("moveCount", 14)
    val moves = makeMoves(moveCount)
    val sc = solveCycle(t, moveCount, 0.42, 1.2)

    val dots = ArrayList<OrbDot>()
    val p = DoubleArray(3)
    val out = DoubleArray(3)
    val latRings = o.i("latRings", 15)
    val lonDensity = o.i("lonDensity", 40)
    for (li in 0..latRings) {
        val lat = -PI / 2 + (li.toDouble() / latRings) * PI
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val lonCount = max(1, jsRound(abs(cosLat) * lonDensity).toInt())
        for (lj in 0 until lonCount) {
            val lon = (lj.toDouble() / lonCount) * 2 * PI
            p[0] = cosLat * cos(lon)
            p[1] = sinLat
            p[2] = cosLat * sin(lon)
            val inActive = applyMoves(p, moves, sc)
            pt.project(p[0], p[1], p[2], out)
            val zr = out[2]
            val depth = (zr + 1) / 2
            dots.add(
                OrbDot(
                    out[0], out[1], zr,
                    (o.d("rBase", 0.6) + o.d("rDepth", 1.7) * depth + (if (inActive) o.d("rActive", 0.3) else 0.0)) * rs,
                    o.d("inkFar", 0.62) - o.d("inkSpan", 0.54) * depth - (if (inActive) 0.14 else 0.0)
                )
            )
        }
    }
    return finalizeFrame(dots, emptyList(), o.d("rMin", 0.3))
}

private fun frameWave(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val cx = size / 2
    val cy = size / 2
    val bigR = (size / 2) * 0.874
    val pt = Proj(t * 0.18, 0.38, cx, cy, 1.0)
    val rs = radiusScale(size, o.d("rsPow", 0.6))

    val dots = ArrayList<OrbDot>()
    val out = DoubleArray(3)
    val rings = o.i("rings", 15)
    val lonDensity = o.i("lonDensity", 40)
    for (ri in 0..rings) {
        val lat = -PI / 2 + (ri.toDouble() / rings) * PI
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val w = 0.62 * sin(t * 2.1 - ri * 0.52) + 0.38 * sin(t * 1.27 + ri * 0.83)
        val rr = bigR * (0.88 + 0.105 * w)
        val lonCount = max(1, jsRound(abs(cosLat) * lonDensity).toInt())
        for (lj in 0 until lonCount) {
            val lon = (lj.toDouble() / lonCount) * 2 * PI
            pt.project(cosLat * cos(lon) * rr, sinLat * rr, cosLat * sin(lon) * rr, out)
            val z = out[2]
            val depth = (z / bigR + 1) / 2
            val crest = max(0.0, w)
            dots.add(
                OrbDot(
                    out[0], out[1], z,
                    (o.d("rBase", 0.6) + o.d("rDepth", 1.7) * depth) * (1 + 0.4 * crest) * rs,
                    0.66 - 0.56 * depth - 0.1 * crest
                )
            )
        }
    }
    return finalizeFrame(dots, emptyList(), o.d("rMin", 0.3))
}

// ---------------------------------------------------------------------------------------
// MORPH (shaping): contorno de puntos círculo -> triángulo -> cuadrado
// ---------------------------------------------------------------------------------------

private fun interface OrbPath {
    /** Escribe en [out] la posición (x, y) a la fracción [f] del contorno. */
    fun at(f: Double, out: DoubleArray)
}

private fun smoothE(x: Double): Double = x * x * (3 - 2 * x)

private fun polyPath(verts: Array<DoubleArray>): OrbPath {
    val v = verts.size
    val lens = DoubleArray(v)
    var total = 0.0
    for (i in 0 until v) {
        val a = verts[i]
        val b = verts[(i + 1) % v]
        val l = hypot(b[0] - a[0], b[1] - a[1])
        lens[i] = l
        total += l
    }
    return OrbPath { f, out ->
        var target = f * total
        var i = 0
        while (target > lens[i] && i < v - 1) {
            target -= lens[i]
            i++
        }
        val a = verts[i]
        val b = verts[(i + 1) % v]
        val ff = if (lens[i] != 0.0) min(1.0, target / lens[i]) else 0.0
        out[0] = a[0] + (b[0] - a[0]) * ff
        out[1] = a[1] + (b[1] - a[1]) * ff
    }
}

private val CIRCLE = OrbPath { f, out ->
    val a = -PI / 2 + f * 2 * PI
    out[0] = cos(a) * 0.24
    out[1] = sin(a) * 0.24
}

private val TRIANGLE = polyPath(
    arrayOf(doubleArrayOf(0.0, -0.26), doubleArrayOf(0.24, 0.16), doubleArrayOf(-0.24, 0.16))
)

private val SQUARE = polyPath(
    arrayOf(
        doubleArrayOf(0.0, -0.2),
        doubleArrayOf(0.2, -0.2),
        doubleArrayOf(0.2, 0.2),
        doubleArrayOf(-0.2, 0.2),
        doubleArrayOf(-0.2, -0.2)
    )
)

private val CYCLE = arrayOf(CIRCLE, TRIANGLE, SQUARE)

private fun morphN(d: Double): Int = max(6, jsRound(34 * d).toInt())

private const val HOLD = 1.4
private const val MORPH = 0.9
private const val SEG = HOLD + MORPH

private fun frameMorph(size: Double, t: Double, o: OrbOpts): OrbFrame {
    val kCount = CYCLE.size
    val tc = t % (SEG * kCount)
    val k = floor(tc / SEG).toInt()
    val local = tc - k * SEG
    val m = if (local > HOLD) smoothE((local - HOLD) / MORPH) else 0.0
    val sprd = o.d("spread", 1.0)

    val pA = CYCLE[k]
    val pB = CYCLE[(k + 1) % kCount]
    val mPts = 160
    val px = DoubleArray(mPts)
    val py = DoubleArray(mPts)
    val a = DoubleArray(2)
    val b = DoubleArray(2)
    for (i in 0 until mPts) {
        val f = i.toDouble() / mPts
        pA.at(f, a)
        pB.at(f, b)
        px[i] = (a[0] + (b[0] - a[0]) * m) * sprd
        py[i] = (a[1] + (b[1] - a[1]) * m) * sprd
    }
    val lens = DoubleArray(mPts)
    var total = 0.0
    for (i in 0 until mPts) {
        val j = (i + 1) % mPts
        val l = hypot(px[j] - px[i], py[j] - py[i])
        lens[i] = l
        total += l
    }

    val n = morphN(o.d("iconD", 1.0))
    val re = o.d("rDot", 0.021) * 1.35 * sprd
    val pulse = 1 + 0.02 * sin(local * 3.1)

    val dots = ArrayList<OrbDot>(n)
    val c2 = size / 2
    var seg = 0
    var acc = 0.0
    for (k2 in 0 until n) {
        val target = (k2.toDouble() / n) * total
        while (acc + lens[seg] < target && seg < mPts - 1) {
            acc += lens[seg]
            seg++
        }
        val j = (seg + 1) % mPts
        val f = if (lens[seg] != 0.0) min(1.0, (target - acc) / lens[seg]) else 0.0
        val x = (px[seg] + (px[j] - px[seg]) * f) * pulse
        val y = (py[seg] + (py[j] - py[seg]) * f) * pulse
        dots.add(OrbDot(c2 + x * size, c2 + y * size, 0.0, max(0.35, re * size), 0.1))
    }
    return finalizeFrame(dots, emptyList(), o.d("rMin", 0.3))
}

// ---------------------------------------------------------------------------------------
// Perfiles base y presets (los ajustes finos de la librería original)
// ---------------------------------------------------------------------------------------

private val COUNT_PAIRS = listOf(
    "latRings" to "lonDensity",
    "rings" to "lonDensity",
    "lanes" to "segs"
)
private val COUNT_KEYS = listOf("orbitN", "ghostN", "nodeN", "strandN", "signals")
private val ICON_DENSITY_KEYS = listOf("iconD")
private val RADIUS_KEYS = listOf(
    "rBase", "rDepth", "rActive", "rDot", "ghostR", "partR", "partRDepth", "nodeR", "nodeRDepth"
)

private fun scaleCounts(opts: OrbOpts, scale: Double): OrbOpts {
    val out = HashMap(opts)
    val done = HashSet<String>()
    val rt = sqrt(scale)
    for ((a, b) in COUNT_PAIRS) {
        val va = out[a]
        val vb = out[b]
        if (va != null && vb != null && a !in done && b !in done) {
            out[a] = max(2.0, jsRound(va * rt))
            out[b] = max(2.0, jsRound(vb * rt))
            done.add(a)
            done.add(b)
        }
    }
    for (k in COUNT_KEYS) {
        val v = out[k]
        // 0 significa que el modo renunció a esa capa: no se "resucita" como un punto suelto
        if (v != null && v != 0.0 && k !in done) out[k] = max(1.0, jsRound(v * scale))
    }
    for (k in ICON_DENSITY_KEYS) {
        val v = out[k]
        if (v != null) out[k] = max(0.02, v * scale)
    }
    return out
}

private fun scaleRadii(opts: OrbOpts, scale: Double): OrbOpts {
    val out = HashMap(opts)
    for (k in RADIUS_KEYS) {
        val v = out[k]
        if (v != null) out[k] = v * scale
    }
    out["rSizeMul"] = (out["rSizeMul"] ?: 1.0) * scale
    return out
}

private fun profile(vararg pairs: Pair<String, Double>): OrbOpts = mapOf(*pairs)

private val BASE_PROFILES: Map<OrbMode, OrbOpts> = mapOf(
    OrbMode.GLOBE to profile(
        "latRings" to 17.0, "lonDensity" to 44.0, "rBase" to 0.6, "rDepth" to 1.7, "rBoost" to 1.0,
        "inkFar" to 0.62, "inkSpan" to 0.54, "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.ORBITS to profile(
        "orbitN" to 12.0, "ghostN" to 40.0, "ghostR" to 0.9, "ghostA" to 0.5, "particles" to 3.0,
        "partR" to 1.2, "partRDepth" to 1.6, "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.RUBIK to profile(
        "latRings" to 15.0, "lonDensity" to 40.0, "moveCount" to 14.0, "rBase" to 0.6, "rDepth" to 1.7,
        "rActive" to 0.3, "inkFar" to 0.62, "inkSpan" to 0.54, "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.WAVE to profile(
        "rings" to 15.0, "lonDensity" to 40.0, "rBase" to 0.6, "rDepth" to 1.7, "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.WEB to profile(
        "nodeN" to 30.0, "thr" to 0.72, "signals" to 5.0, "nodeR" to 1.4, "nodeRDepth" to 1.8,
        "lineW" to 0.8, "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.BRAID to profile(
        "strandN" to 52.0, "turns" to 3.0, "ghostN" to 150.0, "rBase" to 1.2, "rDepth" to 1.8,
        "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.RIBBON to profile(
        "lanes" to 5.0, "segs" to 88.0, "ghostN" to 150.0, "rBase" to 1.1, "rDepth" to 1.7,
        "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.RING to profile(
        "lanes" to 5.0, "segs" to 88.0, "ghostN" to 0.0, "faceOn" to 1.0, "rBase" to 1.1, "rDepth" to 1.7,
        "rsPow" to 0.6, "rMin" to 0.3
    ),
    OrbMode.MORPH to profile("rDot" to 0.021, "iconD" to 1.0, "rMin" to 0.25)
)

private class Preset(val speed: Double, val count: Double, val size: Double, val extra: OrbOpts? = null)

private val PRESETS: Map<OrbMode, Map<Int, Preset>> = mapOf(
    OrbMode.ORBITS to mapOf(
        64 to Preset(1.885, 1.0, 1.0),
        20 to Preset(3.9, 0.238, 2.4)
    ),
    OrbMode.GLOBE to mapOf(
        64 to Preset(2.015, 0.42, 1.15, profile("scanMul" to 4.08, "dimBase" to 0.45)),
        20 to Preset(2.665, 0.105, 1.75, profile("scanMul" to 4.335, "dimBase" to 0.45))
    ),
    OrbMode.RUBIK to mapOf(
        64 to Preset(1.82, 0.35, 1.05),
        20 to Preset(1.95, 0.088, 1.9)
    ),
    OrbMode.WAVE to mapOf(
        64 to Preset(4.388, 0.341, 1.0),
        20 to Preset(3.998, 0.105, 1.6)
    ),
    OrbMode.WEB to mapOf(
        64 to Preset(3.315, 1.35, 0.95),
        20 to Preset(6.63, 0.25, 1.52)
    ),
    OrbMode.BRAID to mapOf(
        64 to Preset(1.625, 0.5, 1.0),
        20 to Preset(2.75, 0.1125, 1.36)
    ),
    OrbMode.RIBBON to mapOf(
        64 to Preset(2.34, 0.25, 0.85, profile("spin" to 0.0, "bandMul" to 3.9, "wobMul" to 1.0)),
        20 to Preset(3.12, 0.051, 1.073, profile("spin" to 0.0, "bandMul" to 4.94, "wobMul" to 1.0))
    ),
    OrbMode.RING to mapOf(
        64 to Preset(3.24, 0.25, 0.956, profile("spin" to 0.0, "bandMul" to 3.627, "wobMul" to 0.368)),
        20 to Preset(3.78, 0.028, 1.622, profile("spin" to 0.0, "bandMul" to 3.968, "wobMul" to 0.565))
    ),
    OrbMode.MORPH to mapOf(
        64 to Preset(2.405, 0.702, 0.395, profile("spread" to 1.45)),
        20 to Preset(2.08, 0.53, 1.011, profile("spread" to 1.45))
    )
)

// ---------------------------------------------------------------------------------------
// API pública
// ---------------------------------------------------------------------------------------

object ThinkingOrbsEngine {
    /** Tamaños base afinados por la librería: 64 (avatar de chat) y 20 (en línea con texto). */
    const val PRESET_LARGE = 64
    const val PRESET_SMALL = 20

    /** Cuadro estático representativo que se usa con "reducir movimiento". */
    const val STATIC_TIME = 0.6

    private val resolvedCache = HashMap<String, ResolvedOrb>()

    /** Elige el preset (64 o 20) más adecuado para un tamaño en dp. */
    fun presetFor(sizeDp: Float): Int = if (sizeDp <= 36f) PRESET_SMALL else PRESET_LARGE

    /** Resuelve (estado, preset base) a su modo, velocidad y opciones ya escaladas. */
    fun resolve(state: OrbState, presetSize: Int): ResolvedOrb = synchronized(resolvedCache) {
        val key = "${state.name}-$presetSize"
        resolvedCache.getOrPut(key) {
            val mode = state.mode
            val preset = PRESETS.getValue(mode).getValue(presetSize)
            var opts: OrbOpts = HashMap(BASE_PROFILES.getValue(mode))
            if (preset.count != 1.0) opts = scaleCounts(opts, preset.count)
            if (preset.size != 1.0) opts = scaleRadii(opts, preset.size)
            val extra = preset.extra
            if (extra != null) opts = HashMap(opts).also { it.putAll(extra) }
            ResolvedOrb(mode, preset.speed, opts)
        }
    }

    /**
     * Geometría de un instante. [size] está en unidades de dibujo (dp), [t] ya incluye la
     * velocidad (segundos * velocidad del preset * velocidad del usuario).
     */
    fun frame(mode: OrbMode, size: Double, t: Double, opts: OrbOpts): OrbFrame = when (mode) {
        OrbMode.ORBITS -> frameOrbits(size, t, opts)
        OrbMode.GLOBE -> frameGlobe(size, t, opts)
        OrbMode.RUBIK -> frameRubik(size, t, opts)
        OrbMode.WAVE -> frameWave(size, t, opts)
        OrbMode.WEB -> frameWeb(size, t, opts)
        OrbMode.BRAID -> frameBraid(size, t, opts)
        OrbMode.RIBBON -> frameRibbon(size, t, opts)
        OrbMode.RING -> frameRibbon(size, t, opts)
        OrbMode.MORPH -> frameMorph(size, t, opts)
    }
}
