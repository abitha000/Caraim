package com.caraim.app

import android.graphics.RectF
import android.media.Image
import kotlin.math.*

data class CoinCandidate(val x: Float, val y: Float, val radius: Float, val hue: Float, val confidence: Float)
data class AimPrediction(val striker: CoinCandidate, val target: CoinCandidate, val contactX: Float, val contactY: Float, val pocketX: Float, val pocketY: Float, val bankX: Float, val bankY: Float)

/**
 * Lightweight first-pass screen vision. It finds compact, approximately circular,
 * saturated blobs (for example the red queen and coloured UI/game pieces).
 * Monochrome coin classification and board calibration are follow-up work.
 */
class FrameAnalyzer {
    fun analyze(image: Image): List<CoinCandidate> {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val base = buffer.position()
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val step = max(2, image.width / 480)
        val gw = (image.width + step - 1) / step
        val gh = (image.height + step - 1) / step
        val mask = BooleanArray(gw * gh)
        val hues = FloatArray(gw * gh)

        for (gy in 0 until gh) {
            val y = min(image.height - 1, gy * step)
            for (gx in 0 until gw) {
                val x = min(image.width - 1, gx * step)
                val offset = base + y * rowStride + x * pixelStride
                if (offset + 2 >= buffer.limit()) continue
                val r = buffer.get(offset).toInt() and 255
                val g = buffer.get(offset + 1).toInt() and 255
                val b = buffer.get(offset + 2).toInt() and 255
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val saturation = if (maxC == 0) 0f else (maxC - minC).toFloat() / maxC
                val value = maxC / 255f
                val idx = gy * gw + gx
                if (saturation > 0.34f && value in 0.18f..0.98f) {
                    mask[idx] = true
                    val hsv = FloatArray(3)
                    android.graphics.Color.RGBToHSV(r, g, b, hsv)
                    hues[idx] = hsv[0]
                }
            }
        }

        val visited = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        val found = ArrayList<CoinCandidate>()
        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var minX = gw
            var maxX = 0
            var minY = gh
            var maxY = 0
            var sumX = 0f
            var sumY = 0f
            var hueSum = 0f
            while (head < tail) {
                val idx = queue[head++]
                val x = idx % gw
                val y = idx / gw
                minX = min(minX, x); maxX = max(maxX, x)
                minY = min(minY, y); maxY = max(maxY, y)
                sumX += x; sumY += y; hueSum += hues[idx]
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx; val ny = y + dy
                    if (nx !in 0 until gw || ny !in 0 until gh) continue
                    val ni = ny * gw + nx
                    if (mask[ni] && !visited[ni]) {
                        visited[ni] = true
                        queue[tail++] = ni
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            val boxArea = bw * bh
            val aspect = bw.toFloat() / max(1, bh)
            val fill = tail.toFloat() / max(1, boxArea)
            if (tail < 8 || tail > 520 || aspect !in 0.62f..1.42f || fill < 0.34f) continue
            val radius = (bw + bh) * step / 4f
            found.add(CoinCandidate(
                (sumX / tail) * step, (sumY / tail) * step, radius,
                hueSum / tail, (fill * min(1f, tail / 35f)).coerceIn(0f, 1f)
            ))
        }
        return found.sortedByDescending { it.confidence }.take(40)
    }

    fun predict(candidates: List<CoinCandidate>, width: Int, height: Int): AimPrediction? {
        if (candidates.size < 2) return null
        val striker = candidates.filter { it.y > height * 0.58f }.maxByOrNull { it.y } ?: return null
        val target = candidates.filter { it !== striker && it.y < striker.y - striker.radius * 2 }
            .minByOrNull { hypot(it.x - striker.x, it.y - striker.y) } ?: return null
        val dx = target.x - striker.x
        val dy = target.y - striker.y
        val distance = hypot(dx, dy).coerceAtLeast(1f)
        val ux = dx / distance
        val uy = dy / distance
        val contactX = target.x - ux * target.radius * 2f
        val contactY = target.y - uy * target.radius * 2f
        val margin = min(width, height) * 0.075f
        val left = margin
        val right = width - margin
        val top = margin
        val bottom = height - margin
        val corners = listOf(left to top, right to top, left to bottom, right to bottom)
        val pocket = corners.minByOrNull { hypot(it.first - target.x, it.second - target.y) }!!
        // First-bank estimate: mirror the nearest pocket across the nearest board rail.
        val bankX = if (target.x < width / 2f) left else right
        val bankY = (target.y + pocket.second) / 2f
        return AimPrediction(striker, target, contactX, contactY, pocket.first, pocket.second, bankX, bankY)
    }
}
