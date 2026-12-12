package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Shared ArcCube industrial scene renderer.
 *
 * Everything is drawn locally: brushed titanium panels, recessed seams, a central
 * three-dimensional reactor cube and low-profile red energy channels. The moving
 * channels use a periodic phase with eased endpoints so the loop has no hard reset.
 */
internal class ArkCubeReactorRenderer(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var width = 0f
    private var height = 0f
    private var background: Shader? = null
    private var vignette: Shader? = null
    private var metal: Shader? = null
    private var warmMetal: Shader? = null
    private data class RouteData(val path: Path, val measure: PathMeasure)
    private val routes = ArrayList<RouteData>(8)
    private val pulseSegment = Path()
    private val pulsePosition = FloatArray(2)
    private val bolts = floatArrayOf(
        .045f,.075f, .955f,.075f, .045f,.925f, .955f,.925f,
        .18f,.19f, .82f,.19f, .18f,.81f, .82f,.81f
    )
    private val cubeVertices = floatArrayOf(
        -1f,-1f,-1f,  1f,-1f,-1f,  1f,1f,-1f,  -1f,1f,-1f,
        -1f,-1f, 1f,  1f,-1f, 1f,  1f,1f, 1f,  -1f,1f, 1f
    )
    private val cubeProjected = FloatArray(16)
    private val cubeDepth = FloatArray(8)
    private val cubeFaceDepth = FloatArray(6)
    private val cubeFaceVisible = BooleanArray(6)
    private val cubeFaceOrder = IntArray(6)
    private val cubeFaces = arrayOf(
        intArrayOf(0, 1, 5, 4), // top
        intArrayOf(1, 2, 6, 5), // right
        intArrayOf(3, 2, 6, 7), // bottom
        intArrayOf(0, 3, 7, 4), // left
        intArrayOf(4, 5, 6, 7), // front
        intArrayOf(0, 1, 2, 3)  // rear
    )
    private val cubeEdges = intArrayOf(
        0,1, 1,2, 2,3, 3,0, 4,5, 5,6, 6,7, 7,4, 0,4, 1,5, 2,6, 3,7
    )
    private val cubeFacePath = Path()
    private val cubeFrontPath = Path()
    private val plasmaTopPath = Path()
    private val plasmaLeftPath = Path()
    private val plasmaRightPath = Path()
    private val cubeFaceColors = intArrayOf(
        0x963B0714.toInt(), 0xA12B0611.toInt(), 0x7615050B.toInt(),
        0x8C310713.toInt(), 0xB33A0818.toInt(), 0x6614050B.toInt()
    )
    private val plateCoordinates = arrayOf(
        floatArrayOf(0f,0f, .31f,0f, .36f,.055f, .27f,.15f, .20f,.19f, .13f,.125f, 0f,.17f),
        floatArrayOf(1f,0f, .69f,0f, .64f,.055f, .73f,.15f, .80f,.19f, .87f,.125f, 1f,.17f),
        floatArrayOf(0f,1f, .31f,1f, .36f,.945f, .27f,.85f, .20f,.81f, .13f,.875f, 0f,.83f),
        floatArrayOf(1f,1f, .69f,1f, .64f,.945f, .73f,.85f, .80f,.81f, .87f,.875f, 1f,.83f)
    )
    private val platePaths = ArrayList<Path>(4)
    private val clampX = floatArrayOf(-.94f, .94f, -.94f, .94f)
    private val clampY = floatArrayOf(-.72f, -.72f, .72f, .72f)

    fun draw(canvas: Canvas, w: Float, h: Float, charge: Float, ignition: Float, phase: Float) {
        if (w <= 0f || h <= 0f) return
        ensureSize(w, h)
        val cx = w * .5f
        val cy = h * .5f
        val short = min(w, h)
        val q = charge.coerceIn(0f, 1f)
        val lit = ignition.coerceIn(0f, 1f)
        val t = phase - kotlin.math.floor(phase)

        paint.style = Paint.Style.FILL
        paint.shader = background
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        drawMetalArchitecture(canvas, w, h, lit, t)
        drawEnergyChannels(canvas, lit, t, w, h)

        // Centre containment assembly: machined rings, segmented clamps and fasteners.
        val housing = short * .185f
        paint.color = Color.argb(230, 5, 7, 10)
        canvas.drawRoundRect(
            cx - housing * 1.15f, cy - housing * .91f,
            cx + housing * 1.15f, cy + housing * .91f,
            dp(15f), dp(15f), paint
        )
        paint.shader = metal
        val housingRect = RectF(
            cx - housing * 1.10f, cy - housing * .88f,
            cx + housing * 1.10f, cy + housing * .88f
        )
        canvas.drawRoundRect(housingRect, dp(13f), dp(13f), paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2.1f)
        paint.color = 0xFF252B34.toInt()
        canvas.drawRoundRect(housingRect, dp(13f), dp(13f), paint)
        paint.strokeWidth = dp(.75f)
        paint.color = 0xFF89919B.toInt()
        canvas.drawRoundRect(
            cx - housing * 1.02f, cy - housing * .80f,
            cx + housing * 1.02f, cy + housing * .80f,
            dp(10f), dp(10f), paint
        )
        paint.style = Paint.Style.FILL

        drawClamps(canvas, cx, cy, housing)
        drawReactorCube(canvas, cx, cy, short * .136f, q, lit, t)
        drawCornerBolts(canvas, w, h, lit)
        drawVignette(canvas, w, h)
    }

    private fun ensureSize(w: Float, h: Float) {
        if (width == w && height == h && background != null) return
        width = w
        height = h
        background = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xFF080A0E.toInt(), 0xFF171B21.toInt(), 0xFF08090D.toInt(), 0xFF030405.toInt()),
            floatArrayOf(0f, .38f, .74f, 1f), Shader.TileMode.CLAMP
        )
        vignette = RadialGradient(
            w * .5f, h * .5f, maxOf(w, h) * .78f,
            intArrayOf(0x00000000, 0x26000000, 0xE9000000.toInt()),
            floatArrayOf(0f, .58f, 1f), Shader.TileMode.CLAMP
        )
        metal = LinearGradient(
            0f, 0f, w * .8f, h,
            intArrayOf(0xFF343A43.toInt(), 0xFF171C23.toInt(), 0xFF292F38.toInt(), 0xFF0B0E13.toInt()),
            floatArrayOf(0f, .28f, .62f, 1f), Shader.TileMode.CLAMP
        )
        warmMetal = LinearGradient(
            0f, h * .15f, w, h * .88f,
            intArrayOf(0xFF30343B.toInt(), 0xFF12151B.toInt(), 0xFF252A32.toInt()),
            null, Shader.TileMode.CLAMP
        )
        buildRoutes(w, h)
        buildPlatePaths(w, h)
    }

    private fun buildPlatePaths(w: Float, h: Float) {
        platePaths.clear()
        plateCoordinates.forEach { values ->
            val path = Path()
            path.moveTo(values[0] * w, values[1] * h)
            var i = 2
            while (i + 1 < values.size) {
                path.lineTo(values[i] * w, values[i + 1] * h)
                i += 2
            }
            path.close()
            platePaths += path
        }
    }

    private fun buildRoutes(w: Float, h: Float) {
        routes.clear()
        val nodes = arrayOf(
            floatArrayOf(.5f,.5f, .48f,.39f, .38f,.32f, .30f,.34f, .24f,.25f, .16f,.25f, .10f,.14f, .015f,.14f),
            floatArrayOf(.5f,.5f, .61f,.43f, .70f,.37f, .75f,.28f, .84f,.25f, .91f,.17f, .99f,.17f),
            floatArrayOf(.5f,.5f, .47f,.38f, .47f,.27f, .40f,.19f, .40f,.09f, .31f,.025f),
            floatArrayOf(.5f,.5f, .55f,.62f, .64f,.68f, .64f,.78f, .73f,.84f, .73f,.97f),
            floatArrayOf(.5f,.5f, .39f,.57f, .30f,.62f, .23f,.70f, .14f,.72f, .08f,.83f, .01f,.83f),
            floatArrayOf(.5f,.5f, .62f,.56f, .73f,.57f, .82f,.65f, .90f,.66f, .98f,.77f),
            floatArrayOf(.5f,.5f, .45f,.63f, .43f,.74f, .36f,.82f, .36f,.94f, .28f,.99f),
            floatArrayOf(.5f,.5f, .57f,.37f, .68f,.29f, .68f,.18f, .77f,.11f, .77f,.015f)
        )
        nodes.forEach { values ->
            val path = Path()
            path.moveTo(values[0] * w, values[1] * h)
            var i = 2
            while (i + 1 < values.size) {
                // Short straight segments form deliberately irregular, machined channels.
                path.lineTo(values[i] * w, values[i + 1] * h)
                i += 2
            }
            routes += RouteData(path, PathMeasure(path, false))
        }
    }

    private fun drawMetalArchitecture(canvas: Canvas, w: Float, h: Float, lit: Float, phase: Float) {
        // Four cached titanium plate paths are rebuilt only when the display size changes.
        platePaths.forEachIndexed { index, path ->
            paint.shader = if (index % 2 == 0) metal else warmMetal
            canvas.drawPath(path, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2.4f)
            paint.color = 0xE005070A.toInt()
            canvas.drawPath(path, paint)
            paint.strokeWidth = dp(.75f)
            paint.color = 0x805E6874.toInt()
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }

        // Layered perimeter rails create the sense of deep, separate titanium plates.
        paint.shader = metal
        canvas.drawRect(0f, 0f, w, h * .035f, paint)
        canvas.drawRect(0f, h * .965f, w, h, paint)
        canvas.drawRect(0f, 0f, w * .018f, h, paint)
        canvas.drawRect(w * .982f, 0f, w, h, paint)
        paint.shader = null

        line.strokeWidth = dp(.8f)
        line.color = 0x704B535E
        canvas.drawLine(w * .035f, h * .205f, w * .20f, h * .205f, line)
        canvas.drawLine(w * .80f, h * .205f, w * .965f, h * .205f, line)
        canvas.drawLine(w * .035f, h * .795f, w * .20f, h * .795f, line)
        canvas.drawLine(w * .80f, h * .795f, w * .965f, h * .795f, line)
        line.color = 0x553C444E
        for (i in 0..6) {
            val x = w * (.035f + i * .014f)
            canvas.drawLine(x, h * .025f, x + w * .012f, h * .025f, line)
            canvas.drawLine(x, h * .975f, x + w * .012f, h * .975f, line)
        }

        // Vents recessed into the left and right shoulders.
        for (side in 0..1) {
            val x = if (side == 0) w * .055f else w * .945f
            val direction = if (side == 0) 1f else -1f
            paint.color = 0xCC080A0E.toInt()
            canvas.drawRoundRect(
                x - dp(19f), h * .405f, x + dp(19f), h * .595f,
                dp(5f), dp(5f), paint
            )
            line.strokeWidth = dp(1f)
            line.color = 0xFF59616C.toInt()
            for (i in 0..4) {
                val yy = h * (.425f + i * .035f)
                canvas.drawLine(x - dp(12f), yy, x + dp(12f), yy, line)
            }
            line.color = Color.argb((lit * 125).toInt(), 255, 25, 68)
            line.strokeWidth = dp(1.15f)
            canvas.drawLine(x - dp(11f) * direction, h * .605f, x + dp(11f) * direction, h * .605f, line)
        }

        // Small engraved seams and diagonal cuts keep the plates from looking like flat wallpaper.
        line.strokeWidth = dp(.7f)
        line.color = 0x5C87919C
        canvas.drawLine(w * .19f, h * .035f, w * .24f, h * .075f, line)
        canvas.drawLine(w * .81f, h * .035f, w * .76f, h * .075f, line)
        canvas.drawLine(w * .19f, h * .965f, w * .24f, h * .925f, line)
        canvas.drawLine(w * .81f, h * .965f, w * .76f, h * .925f, line)
        line.color = 0x44202730
        line.strokeWidth = dp(3f)
        canvas.drawLine(w * .08f, h * .29f, w * .20f, h * .34f, line)
        canvas.drawLine(w * .92f, h * .29f, w * .80f, h * .34f, line)
        canvas.drawLine(w * .08f, h * .71f, w * .20f, h * .66f, line)
        canvas.drawLine(w * .92f, h * .71f, w * .80f, h * .66f, line)
    }

    private fun drawEnergyChannels(canvas: Canvas, ignition: Float, phase: Float, w: Float, h: Float) {
        routes.forEachIndexed { index, route ->
            val path = route.path
            val measure = route.measure
            val length = measure.length
            if (length <= 1f) return@forEachIndexed

            line.strokeWidth = dp(1.05f)
            line.color = 0xA60B0D12.toInt()
            canvas.drawPath(path, line)
            line.strokeWidth = dp(.55f)
            line.color = 0x70464E58
            canvas.drawPath(path, line)

            if (ignition <= 0f) return@forEachIndexed

            // Thin, continuous energized channel beneath each moving plasma packet.
            line.strokeWidth = dp(1.2f)
            line.color = Color.argb((ignition * 92f).toInt(), 255, 22, 64)
            canvas.drawPath(path, line)
            line.strokeWidth = dp(3.8f)
            line.color = Color.argb((ignition * 34f).toInt(), 255, 10, 50)
            canvas.drawPath(path, line)

            if (ignition < .999f) {
                val travelled = length * ignition
                drawPulseSegment(canvas, measure, length, travelled, dp(2.6f), dp(7f), ignition, 255, 255, 65, 102)
                return@forEachIndexed
            }

            // Two staggered packets per path prevent the line from going visually idle.
            for (packet in 0..1) {
                val position = (phase + index * .113f + packet * .5f) % 1f
                val edgeEase = sin((position * PI).toFloat()).toFloat().coerceIn(0f, 1f)
                val alpha = (edgeEase * 220f).toInt()
                if (alpha < 2) continue
                val head = length * position
                drawPulseSegment(canvas, measure, length, head, dp(2.4f), dp(7.5f), 1f, alpha, 255, 74, 112)
                measure.getPosTan(head, pulsePosition, null)
                paint.style = Paint.Style.FILL
                paint.color = Color.argb((alpha * .18f).toInt(), 255, 24, 69)
                canvas.drawCircle(pulsePosition[0], pulsePosition[1], dp(8f), paint)
                paint.color = Color.argb(alpha, 255, 195, 208)
                canvas.drawCircle(pulsePosition[0], pulsePosition[1], dp(1.25f), paint)
            }
        }
    }

    private fun drawPulseSegment(
        canvas: Canvas,
        measure: PathMeasure,
        length: Float,
        head: Float,
        coreWidth: Float,
        glowWidth: Float,
        strength: Float,
        alpha: Int,
        red: Int,
        green: Int,
        blue: Int
    ) {
        val tail = (head - length * .16f).coerceAtLeast(0f)
        if (head <= tail) return
        pulseSegment.reset()
        measure.getSegment(tail, head, pulseSegment, true)
        line.strokeWidth = glowWidth
        line.color = Color.argb((alpha * .27f * strength).toInt().coerceIn(0, 255), red, 12, 45)
        canvas.drawPath(pulseSegment, line)
        line.strokeWidth = coreWidth
        line.color = Color.argb((alpha * .74f * strength).toInt().coerceIn(0, 255), red, green, blue)
        canvas.drawPath(pulseSegment, line)
        line.strokeWidth = dp(.85f)
        line.color = Color.argb((alpha * strength).toInt().coerceIn(0, 255), 255, 193, 208)
        canvas.drawPath(pulseSegment, line)
    }

    private fun drawClamps(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        paint.shader = null
        for (index in clampX.indices) {
            val cx0 = cx + radius * clampX[index]
            val cy0 = cy + radius * clampY[index]
            paint.color = 0xFF0A0D12.toInt()
            canvas.drawRoundRect(cx0 - dp(7f), cy0 - dp(16f), cx0 + dp(7f), cy0 + dp(16f), dp(3f), dp(3f), paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1f)
            paint.color = 0xFF65707C.toInt()
            canvas.drawRoundRect(cx0 - dp(7f), cy0 - dp(16f), cx0 + dp(7f), cy0 + dp(16f), dp(3f), dp(3f), paint)
            paint.style = Paint.Style.FILL
            paint.color = if (index % 2 == 0) 0xFF9B1734.toInt() else 0xFF5B101F.toInt()
            canvas.drawRect(cx0 - dp(2f), cy0 - dp(9f), cx0 + dp(2f), cy0 + dp(9f), paint)
        }
    }

    private fun drawReactorCube(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        size: Float,
        charge: Float,
        ignition: Float,
        phase: Float
    ) {
        val yaw = 0.28f // Fixed orientation: plasma cube never rotates.
        val pitch = -.48f
        val cyaw = cos(yaw)
        val syaw = sin(yaw)
        val cp = cos(pitch)
        val sp = sin(pitch)

        // Rotate and perspective-project the eight vertices of an actual solid cube.
        for (vertex in 0 until 8) {
            val offset = vertex * 3
            val x = cubeVertices[offset]
            val y = cubeVertices[offset + 1]
            val z = cubeVertices[offset + 2]
            val rx = x * cyaw + z * syaw
            val rz = -x * syaw + z * cyaw
            val ry = y * cp - rz * sp
            val depth = y * sp + rz * cp
            cubeDepth[vertex] = depth
            val perspective = 3.25f / (3.75f - depth * .34f)
            cubeProjected[vertex * 2] = cx + rx * size * 1.04f * perspective
            cubeProjected[vertex * 2 + 1] = cy + ry * size * 1.04f * perspective
        }

        // Sort faces back-to-front so the cube reads as a volume instead of a flat badge.
        for (face in 0 until 6) {
            cubeFaceOrder[face] = face
            val indices = cubeFaces[face]
            cubeFaceDepth[face] = (
                cubeDepth[indices[0]] + cubeDepth[indices[1]] +
                    cubeDepth[indices[2]] + cubeDepth[indices[3]]
                ) * .25f
            cubeFaceVisible[face] = cubeFaceDepth[face] > 0f
        }
        for (i in 1 until 6) {
            val key = cubeFaceOrder[i]
            var j = i - 1
            while (j >= 0 && cubeFaceDepth[cubeFaceOrder[j]] > cubeFaceDepth[key]) {
                cubeFaceOrder[j + 1] = cubeFaceOrder[j]
                j--
            }
            cubeFaceOrder[j + 1] = key
        }

        var frontFace = cubeFaceOrder[5]
        for (orderIndex in 0 until 6) {
            val faceIndex = cubeFaceOrder[orderIndex]
            val vertices = cubeFaces[faceIndex]
            cubeFacePath.reset()
            for (corner in 0 until 4) {
                val vertex = vertices[corner]
                val px = cubeProjected[vertex * 2]
                val py = cubeProjected[vertex * 2 + 1]
                if (corner == 0) cubeFacePath.moveTo(px, py) else cubeFacePath.lineTo(px, py)
            }
            cubeFacePath.close()
            paint.style = Paint.Style.FILL
            paint.color = cubeFaceColors[faceIndex]
            canvas.drawPath(cubeFacePath, paint)
            line.strokeWidth = dp(1.1f + ignition * .55f)
            line.color = Color.argb(
                (105f + ignition * 125f).toInt().coerceIn(0, 230),
                174, 188, 204
            )
            canvas.drawPath(cubeFacePath, line)
            if (orderIndex == 5) {
                frontFace = faceIndex
                cubeFrontPath.set(cubeFacePath)
            }
        }

        // Recessed energy cell is clipped to the front-most physical face: nothing orbits above it.
        val front = cubeFaces[frontFace]
        var coreX = 0f
        var coreY = 0f
        for (corner in 0 until 4) {
            val vertex = front[corner]
            coreX += cubeProjected[vertex * 2] * .25f
            coreY += cubeProjected[vertex * 2 + 1] * .25f
        }
        val clipSave = canvas.save()
        canvas.clipPath(cubeFrontPath)
        val coreRadius = size * .34f
        paint.style = Paint.Style.FILL
        paint.color = 0xFF070A10.toInt()
        canvas.drawCircle(coreX, coreY, coreRadius * 1.16f, paint)
        val chargeAlpha = (charge * 220f).toInt().coerceIn(0, 220)
        paint.color = Color.argb(chargeAlpha, 150, 4, 28)
        canvas.drawCircle(coreX, coreY, coreRadius * .98f, paint)
        paint.color = Color.argb((charge * 200f).toInt(), 255, 28, 68)
        canvas.drawCircle(coreX, coreY, coreRadius * (.54f + .08f * sin(phase * 2f * PI.toFloat())), paint)
        paint.color = Color.argb((charge * 245f).toInt(), 255, 157, 177)
        canvas.drawCircle(coreX, coreY, coreRadius * .17f, paint)
        // Nested 3D plasma prism; its geometry is fixed while its brightness follows charge.
        val cell = coreRadius * .82f
        plasmaTopPath.reset()
        plasmaTopPath.moveTo(coreX, coreY - cell * .78f)
        plasmaTopPath.lineTo(coreX + cell * .82f, coreY - cell * .38f)
        plasmaTopPath.lineTo(coreX, coreY)
        plasmaTopPath.lineTo(coreX - cell * .82f, coreY - cell * .38f)
        plasmaTopPath.close()
        plasmaLeftPath.reset()
        plasmaLeftPath.moveTo(coreX - cell * .82f, coreY - cell * .38f)
        plasmaLeftPath.lineTo(coreX, coreY)
        plasmaLeftPath.lineTo(coreX, coreY + cell * .78f)
        plasmaLeftPath.lineTo(coreX - cell * .82f, coreY + cell * .38f)
        plasmaLeftPath.close()
        plasmaRightPath.reset()
        plasmaRightPath.moveTo(coreX + cell * .82f, coreY - cell * .38f)
        plasmaRightPath.lineTo(coreX, coreY)
        plasmaRightPath.lineTo(coreX, coreY + cell * .78f)
        plasmaRightPath.lineTo(coreX + cell * .82f, coreY + cell * .38f)
        plasmaRightPath.close()
        paint.color = Color.argb(chargeAlpha, 255, 191, 201)
        canvas.drawPath(plasmaTopPath, paint)
        paint.color = Color.argb(chargeAlpha, 255, 46, 79)
        canvas.drawPath(plasmaLeftPath, paint)
        paint.color = Color.argb(chargeAlpha, 184, 0, 35)
        canvas.drawPath(plasmaRightPath, paint)
        line.strokeWidth = dp(.85f)
        line.color = Color.argb(chargeAlpha, 255, 214, 221)
        canvas.drawPath(plasmaTopPath, line)
        canvas.drawPath(plasmaLeftPath, line)
        canvas.drawPath(plasmaRightPath, line)
        line.strokeWidth = dp(1.8f)
        line.color = Color.argb((55f + charge * 185f).toInt(), 255, 50, 85)
        canvas.drawCircle(coreX, coreY, coreRadius * 1.08f, line)
        line.strokeWidth = dp(.8f)
        line.color = Color.argb((45f + charge * 130f).toInt(), 255, 207, 215)
        canvas.drawCircle(coreX, coreY, coreRadius * .77f, line)
        canvas.restoreToCount(clipSave)

        // Edge rails and small machined corner joints reveal the cube's depth and rotation.
        line.strokeWidth = dp(1.7f)
        line.color = Color.argb((105f + ignition * 145f).toInt().coerceIn(0, 250), 255, 54, 91)
        for (edge in 0 until cubeEdges.size step 2) {
            val a = cubeEdges[edge]
            val b = cubeEdges[edge + 1]
            var belongsToVisibleFace = false
            for (faceIndex in 0 until 6) {
                if (!cubeFaceVisible[faceIndex]) continue
                val face = cubeFaces[faceIndex]
                var hasA = false
                var hasB = false
                for (corner in 0 until 4) {
                    if (face[corner] == a) hasA = true
                    if (face[corner] == b) hasB = true
                }
                if (hasA && hasB) {
                    belongsToVisibleFace = true
                    break
                }
            }
            if (!belongsToVisibleFace) continue
            canvas.drawLine(
                cubeProjected[a * 2], cubeProjected[a * 2 + 1],
                cubeProjected[b * 2], cubeProjected[b * 2 + 1], line
            )
        }
        paint.style = Paint.Style.FILL
        for (vertex in 0 until 8) {
            if (cubeDepth[vertex] <= 0f) continue
            val alpha = (92f + ignition * 125f).toInt().coerceIn(0, 220)
            paint.color = Color.argb(alpha, 255, 104, 129)
            canvas.drawCircle(cubeProjected[vertex * 2], cubeProjected[vertex * 2 + 1], dp(1.35f), paint)
        }
    }

    private fun drawCornerBolts(canvas: Canvas, w: Float, h: Float, ignition: Float) {
        for (i in bolts.indices step 2) {
            val x = bolts[i] * w
            val y = bolts[i + 1] * h
            paint.color = 0xFF080B10.toInt()
            canvas.drawCircle(x, y, dp(4.2f), paint)
            paint.color = 0xFF6B737F.toInt()
            canvas.drawCircle(x - dp(.7f), y - dp(.7f), dp(2.8f), paint)
            line.strokeWidth = dp(.7f)
            line.color = 0xFF171B22.toInt()
            canvas.drawLine(x - dp(1.8f), y, x + dp(1.8f), y, line)
            paint.color = Color.argb((ignition * 190f).toInt(), 255, 32, 72)
            canvas.drawCircle(x + dp(8f), y, dp(1f), paint)
        }
    }

    private fun drawVignette(canvas: Canvas, w: Float, h: Float) {
        paint.shader = vignette
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    private fun dp(value: Float): Float = value * density
}
