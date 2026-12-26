package com.smnexstudio.panelglass.core.render

import com.smnexstudio.panelglass.core.model.IntRect
import com.smnexstudio.panelglass.core.ocr.raster.Raster
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Covers a source text region without leaving muddy gray smudges from blurred original glyphs:
 * - On flat containers ([isContainer] = true, speech bubbles / caption boxes), fills smoothly
 *   with the clean background colour (feathered at the outer edge) so white bubbles stay crisp.
 * - On open artwork ([isContainer] = false), ignores ink-like pixels when blurring so dark text
 *   does not smear into a gray cloud, then softly blends toward [bgColor] with feathered edges.
 */
object BlurEraser {
    /**
     * Returns a copy of [crop] with [box] (in crop-local coordinates) cleaned/blurred.
     * [radius] is clamped to a safe range so tiny or odd-sized regions never fail.
     */
    fun blur(
        crop: Raster,
        box: IntRect,
        bgColor: Int,
        radius: Int = 8,
        tintAlpha: Float = 0.42f,
        isContainer: Boolean = false,
    ): Raster {
        val out = crop.copy()
        val r = box.clamp(crop.width, crop.height)
        if (r.width < 2 || r.height < 2) return out
        val rad = radius.coerceIn(1, min(18, max(1, min(r.width, r.height) / 2)))
        val w = r.width
        val h = r.height
        val tr = (bgColor shr 16) and 0xFF
        val tg = (bgColor shr 8) and 0xFF
        val tb = bgColor and 0xFF
        val bgLum = Raster.lum(bgColor)
        val feather = min(max(2, rad / 2), max(1, min(w, h) / 4))

        if (isContainer) {
            // Flat bubble / caption box: never blur dark glyphs into gray fog.
            // Use the clean background colour sampled by RegionClassifier (median), feathering only the very edge.
            val cleanColor = bgColor or 0xFF000000.toInt()
            for (y in 0 until h) {
                val dy = min(y, h - 1 - y)
                for (x in 0 until w) {
                    val dx = min(x, w - 1 - x)
                    val edgeDist = min(dx, dy)
                    val alpha = if (edgeDist >= feather) 1f else (edgeDist + 1f) / (feather + 1f)
                    if (alpha >= 0.999f) {
                        out.set(r.left + x, r.top + y, cleanColor)
                    } else {
                        val orig = crop[r.left + x, r.top + y]
                        val or = (orig shr 16) and 0xFF
                        val og = (orig shr 8) and 0xFF
                        val ob = orig and 0xFF
                        val br = (or * (1f - alpha) + tr * alpha).toInt().coerceIn(0, 255)
                        val bg = (og * (1f - alpha) + tg * alpha).toInt().coerceIn(0, 255)
                        val bb = (ob * (1f - alpha) + tb * alpha).toInt().coerceIn(0, 255)
                        out.set(r.left + x, r.top + y, (0xFF shl 24) or (br shl 16) or (bg shl 8) or bb)
                    }
                }
            }
            return out
        }

        // Open artwork: exclude strong ink-like pixels from the blur pass so dark text doesn't smear gray.
        val temp = IntArray(w * h)
        val tempValid = BooleanArray(w * h)
        val alphaTint = tintAlpha.coerceIn(0f, 1f)
        val keep = 1f - alphaTint
        val inkCut = 48

        // Horizontal pass (background-weighted)
        for (y in 0 until h) {
            val rowOff = (r.top + y) * crop.width + r.left
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0; var n = 0
                val x0 = max(0, x - rad)
                val x1 = min(w - 1, x + rad)
                for (ix in x0..x1) {
                    val p = crop.argb[rowOff + ix]
                    if (abs(Raster.lum(p) - bgLum) > inkCut) continue
                    sr += (p shr 16) and 0xFF
                    sg += (p shr 8) and 0xFF
                    sb += p and 0xFF
                    n++
                }
                if (n > 0) {
                    temp[y * w + x] = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                    tempValid[y * w + x] = true
                } else {
                    temp[y * w + x] = bgColor or 0xFF000000.toInt()
                    tempValid[y * w + x] = false
                }
            }
        }

        // Vertical pass + tint blend + feathered edge back to original artwork
        for (y in 0 until h) {
            val y0 = max(0, y - rad)
            val y1 = min(h - 1, y + rad)
            val dy = min(y, h - 1 - y)
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0; var n = 0
                for (iy in y0..y1) {
                    val idx = iy * w + x
                    if (!tempValid[idx]) continue
                    val p = temp[idx]
                    sr += (p shr 16) and 0xFF
                    sg += (p shr 8) and 0xFF
                    sb += p and 0xFF
                    n++
                }
                val baseR = if (n > 0) sr / n else tr
                val baseG = if (n > 0) sg / n else tg
                val baseB = if (n > 0) sb / n else tb
                val targetR = (baseR * keep + tr * alphaTint).toInt().coerceIn(0, 255)
                val targetG = (baseG * keep + tg * alphaTint).toInt().coerceIn(0, 255)
                val targetB = (baseB * keep + tb * alphaTint).toInt().coerceIn(0, 255)

                val dx = min(x, w - 1 - x)
                val edgeDist = min(dx, dy)
                val edgeAlpha = if (edgeDist >= feather) 1f else (edgeDist + 1f) / (feather + 1f)
                val orig = crop[r.left + x, r.top + y]
                val or = (orig shr 16) and 0xFF
                val og = (orig shr 8) and 0xFF
                val ob = orig and 0xFF
                val br = (or * (1f - edgeAlpha) + targetR * edgeAlpha).toInt().coerceIn(0, 255)
                val bg = (og * (1f - edgeAlpha) + targetG * edgeAlpha).toInt().coerceIn(0, 255)
                val bb = (ob * (1f - edgeAlpha) + targetB * edgeAlpha).toInt().coerceIn(0, 255)
                out.set(r.left + x, r.top + y, (0xFF shl 24) or (br shl 16) or (bg shl 8) or bb)
            }
        }
        return out
    }
}
