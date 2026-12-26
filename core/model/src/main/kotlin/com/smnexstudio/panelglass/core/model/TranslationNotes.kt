package com.smnexstudio.panelglass.core.model

/** Notes shown to the AI engines per series (characters, honorifics, tone). Mini keeps a single shared string. */
object TranslationNotes {
    val DEFAULT: String = ""
    const val MAX_CHARS: Int = 500

    fun compose(entries: List<GlossaryEntry>, glossaryNotes: String, settingsNotes: String): String =
        settingsNotes
}
