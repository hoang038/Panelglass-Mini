package com.smnexstudio.panelglass.core.ocr

import com.smnexstudio.panelglass.core.model.GlyphMask
import com.smnexstudio.panelglass.core.ocr.raster.Raster

/** Fills masked pixels of a picture from what surrounds them. */
interface Inpainter {
    /** Whether it can run now (the model is installed and this phone has the memory). */
    val available: Boolean

    /**
     * Fills the pixels of [crop] that [mask] marks (mask coordinates are [crop]'s: `left`/`top` 0). Returns false
     * when it did not run; [crop] is then unchanged.
     */
    fun inpaint(crop: Raster, mask: GlyphMask): Boolean

    companion object {
        /** No model: every caller falls back to its own fill. */
        val NONE = object : Inpainter {
            override val available = false
            override fun inpaint(crop: Raster, mask: GlyphMask) = false
        }
    }
}
