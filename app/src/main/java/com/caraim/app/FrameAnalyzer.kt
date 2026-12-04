package com.caraim.app

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import android.media.Image
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Core
import org.opencv.core.Scalar
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.*

enum class CoinKind { WHITE, BLACK, QUEEN, UNKNOWN }
data class CoinCandidate(val x: Float, val y: Float, val radius: Float, val hue: Float, val confidence: Float, val kind: CoinKind = CoinKind.UNKNOWN, val isStriker: Boolean = false)
data class ShotPath(val points: List<PointF>, val target: CoinCandidate, val kind: String, val score: Float)
data class VisionResult(val board: RectF?, val coins: List<CoinCandidate>, val shots: List<ShotPath>, val status: String, val frameWidth: Int, val frameHeight: Int)

class FrameAnalyzer {
    companion object { fun initializeOpenCv(): Boolean = try { OpenCVLoader.initLocal() } catch (_: Throwable) { false } }

    fun analyze(image: Image): VisionResult {
        val width = image.width
        val height = image.height
        val scale = max(1, max(width / 960, height / 1600))
        val sw = max(1, width / scale)
        val sh = max(1, height / scale)
        val pixels = IntArray(sw * sh)
        val plane = image.planes[0]
        val buffer = plane.buffer
        val base = buffer.position()
        for (y in 0 until sh) for (x in 0 until sw) {
            val off = base + min(height - 1, y * scale) * plane.rowStride + min(width - 1, x * scale) * plane.pixelStride
            if (off + 2 < buffer.limit()) {
                val r = buffer.get(off).toInt() and 255
                val g = buffer.get(off + 1).toInt() and 255
                val b = buffer.get(off + 2).toInt() and 255
                val a = if (plane.pixelStride >= 4) buffer.get(off + 3).toInt() and 255 else 255
                pixels[y * sw + x] = android.graphics.Color.argb(a, r, g, b)
            }
        }
        val bitmap = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, sw, 0, 0, sw, sh)
        val rgba = Mat()
        val gray = Mat()
        val blurred = Mat()
        val hsv = Mat()
        val edge = Mat()
        val hierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, blurred, Size(9.0, 9.0), 2.0)
            Imgproc.cvtColor(rgba, hsv, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
            Imgproc.Canny(gray, edge, 55.0, 150.0)
            Imgproc.findContours(edge, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)

            val side = min(sw * 0.976f, sh * 0.976f)
            val fallbackTop = (sh * 0.516f - side * 0.5f).coerceIn(0f, sh - side)
            val calibratedBoard = RectF((sw - side) * 0.5f, fallbackTop, (sw + side) * 0.5f, fallbackTop + side)
            val boardRect = if (sw.toFloat() / sh < 0.8f) calibratedBoard else findBoard(contours, sw, sh)
            val roi = boardRect ?: RectF(sw * 0.06f, sh * 0.18f, sw * 0.94f, sh * 0.91f)
            val roiX = roi.left.toInt().coerceIn(0, sw - 1)
            val roiY = roi.top.toInt().coerceIn(0, sh - 1)
            val roiW = roi.width().toInt().coerceAtLeast(1).coerceAtMost(sw - roiX)
            val roiH = roi.height().toInt().coerceAtLeast(1).coerceAtMost(sh - roiY)
            val grayRoi = gray.submat(org.opencv.core.Rect(roiX, roiY, roiW, roiH))
            val circles = Mat()
            val radiusGuess = min(roiW, roiH) / 38.0
            Imgproc.HoughCircles(grayRoi, circles, Imgproc.HOUGH_GRADIENT, 1.15, max(8.0, radiusGuess * 1.65), 100.0, 23.0, max(5, (radiusGuess * 0.55).toInt()), max(9, (radiusGuess * 1.55).toInt()))
            val detected = ArrayList<CoinCandidate>()
            for (i in 0 until circles.cols()) {
                val c = circles.get(0, i) ?: continue
                if (c.size < 3) continue
                val cx = c[0].toFloat() + roiX
                val cy = c[1].toFloat() + roiY
                val radius = c[2].toFloat()
                if (cx < roiX + radius || cx > roiX + roiW - radius || cy < roiY + radius || cy > roiY + roiH - radius) continue
                val sample = hsv.get(min(sh - 1, cy.toInt()), min(sw - 1, cx.toInt())) ?: doubleArrayOf(0.0, 0.0, 0.0)
                val hue = sample.getOrElse(0) { 0.0 }.toFloat()
                val sat = sample.getOrElse(1) { 0.0 }.toFloat()
                val value = sample.getOrElse(2) { 0.0 }.toFloat()
                // Sample a small patch around the candidate centre. Orange circular
                // board decorations can otherwise look like carrom men to HoughCircles.
                val sx0 = (cx - radius * 0.45f).toInt().coerceIn(0, sw - 1)
                val sy0 = (cy - radius * 0.45f).toInt().coerceIn(0, sh - 1)
                val sx1 = (cx + radius * 0.45f).toInt().coerceIn(sx0 + 1, sw)
                val sy1 = (cy + radius * 0.45f).toInt().coerceIn(sy0 + 1, sh)
                val patch = hsv.submat(org.opencv.core.Rect(sx0, sy0, sx1 - sx0, sy1 - sy0))
                val orangeMask = Mat()
                Core.inRange(patch, Scalar(5.0, 85.0, 75.0), Scalar(34.0, 255.0, 255.0), orangeMask)
                val orangeRatio = Core.countNonZero(orangeMask).toFloat() / (patch.rows() * patch.cols()).coerceAtLeast(1)
                patch.release()
                orangeMask.release()
                if (orangeRatio > 0.16f || (sat > 95f && hue in 7f..34f)) continue
                val nx = (cx - roiX) / roiW.toFloat()
                val ny = (cy - roiY) / roiH.toFloat()
                if (radius > min(roiW, roiH) * 0.039f) continue
                // Keep the playable field and the two central striker baselines,
                // excluding the outer decorative marker lanes.
                val inPlayField = nx in 0.20f..0.80f && ny in 0.20f..0.80f
                val onBaseline = nx in 0.36f..0.64f && (ny in 0.075f..0.20f || ny in 0.80f..0.925f)
                if (!inPlayField && !onBaseline) continue
                val kind = when {
                    sat > 95f && (hue < 12f || hue > 168f) -> CoinKind.QUEEN
                    value < 82f -> CoinKind.BLACK
                    value > 155f && sat < 105f -> CoinKind.WHITE
                    else -> CoinKind.UNKNOWN
                }
                val duplicate = detected.any { hypot(it.x - cx * scale, it.y - cy * scale) < (it.radius + radius * scale) * 0.8f }
                if (!duplicate) detected.add(CoinCandidate(cx * scale, cy * scale, radius * scale, hue, if (kind == CoinKind.UNKNOWN) 0.55f else 0.82f, kind))
            }
            grayRoi.release()
            circles.release()
            val boardScreen = boardRect?.let { RectF(it.left * scale, it.top * scale, it.right * scale, it.bottom * scale) }
            val approximate = RectF(roi.left * scale, roi.top * scale, roi.right * scale, roi.bottom * scale)
            val striker = findStriker(detected, boardScreen ?: approximate)
            val marked = detected.map { if (it == striker) it.copy(isStriker = true) else it }
            val board = boardScreen ?: approximate
            val shots = if (striker != null) planShots(marked, striker, board) else emptyList()
            val status = when {
                boardScreen == null -> "Board not confidently located · approximate screen region"
                striker == null -> "Board found · looking for striker on either baseline"
                marked.count { !it.isStriker } == 0 -> "Striker found · waiting for coins"
                else -> "Board and ${marked.size} coin candidates · estimated paths"
            }
            return VisionResult(boardScreen, marked, shots, status, width, height)
        } finally {
            contours.forEach { it.release() }
            rgba.release(); gray.release(); blurred.release(); hsv.release(); edge.release(); hierarchy.release(); bitmap.recycle()
        }
    }

    private fun findBoard(contours: List<MatOfPoint>, width: Int, height: Int): RectF? {
        var best: RectF? = null
        var bestArea = 0.0
        for (contour in contours) {
            val rect = Imgproc.boundingRect(contour)
            val area = rect.width.toDouble() * rect.height
            val ratio = rect.width.toFloat() / max(1, rect.height)
            if (area < width.toDouble() * height * 0.16 || ratio !in 0.62f..1.48f) continue
            if (rect.x <= width * 0.015 || rect.y <= height * 0.015 || rect.x + rect.width >= width * 0.985 || rect.y + rect.height >= height * 0.985) continue
            if (area > bestArea) { bestArea = area; best = RectF(rect.x.toFloat(), rect.y.toFloat(), (rect.x + rect.width).toFloat(), (rect.y + rect.height).toFloat()) }
        }
        return best
    }

    private fun findStriker(coins: List<CoinCandidate>, board: RectF): CoinCandidate? {
        // Carrom Pool can place the active player's baseline at either screen end.
        // Select the strongest candidate on either central baseline, not always bottom.
        val candidates = coins.filter {
            val nx = (it.x - board.left) / board.width()
            val ny = (it.y - board.top) / board.height()
            nx in 0.36f..0.64f && (ny in 0.075f..0.23f || ny in 0.77f..0.925f)
        }
        return candidates.maxByOrNull {
            val ny = (it.y - board.top) / board.height()
            val baselineDistance = min(abs(ny - 0.14f), abs(ny - 0.86f))
            it.confidence * 100f + it.radius * 1.5f - baselineDistance * 45f
        }
    }

    private fun planShots(all: List<CoinCandidate>, striker: CoinCandidate, board: RectF): List<ShotPath> {
        val objects = all.filter { !it.isStriker }
        if (objects.isEmpty()) return emptyList()
        val ix = board.width() * 0.06f
        val iy = board.height() * 0.06f
        val pockets = listOf(PointF(board.left + ix, board.top + iy), PointF(board.right - ix, board.top + iy), PointF(board.left + ix, board.bottom - iy), PointF(board.right - ix, board.bottom - iy))
        val results = ArrayList<ShotPath>()
        for (target in objects) for (pocket in pockets) {
            buildDirect(striker, target, pocket, objects, board)?.let { results.add(it) }
            results.addAll(buildBanks(striker, target, pocket, objects, board))
        }
        return results.sortedByDescending { it.score }.take(3)
    }

    private fun buildDirect(striker: CoinCandidate, target: CoinCandidate, pocket: PointF, objects: List<CoinCandidate>, board: RectF): ShotPath? {
        val dir = unit(pocket.x - target.x, pocket.y - target.y) ?: return null
        val ghost = PointF(target.x - dir.first * (target.radius + striker.radius), target.y - dir.second * (target.radius + striker.radius))
        if (!inside(ghost, board) || blocked(striker.x, striker.y, ghost.x, ghost.y, striker.radius * 1.55f, objects, target)) return null
        if (blocked(target.x, target.y, pocket.x, pocket.y, target.radius * 1.3f, objects, target)) return null
        val approach = hypot(ghost.x - striker.x, ghost.y - striker.y)
        val run = hypot(pocket.x - target.x, pocket.y - target.y)
        val angle = abs(angleBetween(ghost.x - striker.x, ghost.y - striker.y, target.x - ghost.x, target.y - ghost.y))
        return ShotPath(listOf(PointF(striker.x, striker.y), ghost, PointF(target.x, target.y), pocket), target, "DIRECT", 1000f / (1f + approach + run * 0.65f) - angle * 0.7f)
    }

    private fun buildBanks(striker: CoinCandidate, target: CoinCandidate, pocket: PointF, objects: List<CoinCandidate>, board: RectF): List<ShotPath> {
        val out = ArrayList<ShotPath>()
        val mirrors = listOf(PointF(2f * board.left - pocket.x, pocket.y), PointF(2f * board.right - pocket.x, pocket.y), PointF(pocket.x, 2f * board.top - pocket.y), PointF(pocket.x, 2f * board.bottom - pocket.y))
        for (i in mirrors.indices) {
            val m = mirrors[i]
            val bounce: PointF = if (i < 2) {
                val rail = if (i == 0) board.left + target.radius else board.right - target.radius
                val t = (rail - target.x) / (m.x - target.x)
                if (t !in 0f..1f) continue
                PointF(rail, target.y + (m.y - target.y) * t)
            } else {
                val rail = if (i == 2) board.top + target.radius else board.bottom - target.radius
                val t = (rail - target.y) / (m.y - target.y)
                if (t !in 0f..1f) continue
                PointF(target.x + (m.x - target.x) * t, rail)
            }
            if (!inside(bounce, board)) continue
            val dir = unit(bounce.x - target.x, bounce.y - target.y) ?: continue
            val ghost = PointF(target.x - dir.first * (target.radius + striker.radius), target.y - dir.second * (target.radius + striker.radius))
            if (!inside(ghost, board) || blocked(striker.x, striker.y, ghost.x, ghost.y, striker.radius * 1.55f, objects, target)) continue
            if (blocked(target.x, target.y, bounce.x, bounce.y, target.radius * 1.3f, objects, target)) continue
            val distance = hypot(ghost.x - striker.x, ghost.y - striker.y) + hypot(bounce.x - target.x, bounce.y - target.y) * 0.8f
            out.add(ShotPath(listOf(PointF(striker.x, striker.y), ghost, PointF(target.x, target.y), bounce, pocket), target, "BANK", 620f / (1f + distance)))
        }
        return out
    }

    private fun blocked(ax: Float, ay: Float, bx: Float, by: Float, clearance: Float, objects: List<CoinCandidate>, target: CoinCandidate) =
        objects.filter { it != target }.any { distanceToSegment(it.x, it.y, ax, ay, bx, by) < it.radius + clearance }

    private fun distanceToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val t = (((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
    private fun unit(x: Float, y: Float): Pair<Float, Float>? { val d = hypot(x, y); return if (d < 0.001f) null else x / d to y / d }
    private fun inside(p: PointF, r: RectF) = p.x >= r.left && p.x <= r.right && p.y >= r.top && p.y <= r.bottom
    private fun angleBetween(ax: Float, ay: Float, bx: Float, by: Float): Float {
        var d = abs(atan2(ay, ax) - atan2(by, bx))
        if (d > Math.PI.toFloat()) d = (2f * Math.PI.toFloat() - d)
        return d.toFloat()
    }
}
