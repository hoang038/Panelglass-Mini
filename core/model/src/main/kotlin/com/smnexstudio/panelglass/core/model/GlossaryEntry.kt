package com.smnexstudio.panelglass.core.model

/** A glossary term for a series. Mini keeps a minimal stub (no persistent glossary). */
data class GlossaryEntry(
    val seriesKey: String,
    val source: String,
    val target: String,
)
