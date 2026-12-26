package com.smnexstudio.panelglass.core.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** How pages are arranged and turned in the Read tab. */
@Serializable
enum class ReadScrollMode {
    VERTICAL_CONTINUOUS,
    HORIZONTAL_LTR,
    HORIZONTAL_RTL,
}

/** How source text pixels are covered before drawing translated text over them. */
@Serializable
enum class ReadEraseMode {
    /** Smart erase (flood-fill in balloons, halo/inpaint on free text, opaque panel fallback). */
    ERASE,
    /** Box blur over the source text region with a soft tint matching the sampled background. */
    BLUR,
}

/**
 * A local PDF imported into the Read tab. The file itself lives under `filesDir/read/<uuid>/document.pdf`
 * so reading never depends on a revocable SAF permission.
 */
@Serializable
@Entity(tableName = "pdf_documents")
data class PdfDocument(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val fileRelPath: String,
    val coverRelPath: String? = null,
    val pageCount: Int,
    val lastPage: Int = 0,
    /** Null follows [Settings.readScrollMode]. */
    val scrollMode: ReadScrollMode? = null,
    /** Null follows [Settings.defaultSourceLang]. */
    val srcLang: Lang? = null,
    /** Null follows [Settings.defaultTargetLang]. */
    val tgtLang: Lang? = null,
    val createdAt: Long = 0,
    val lastOpenedAt: Long = 0,
) {
    /** Directory of this document's files, relative to the Read root. */
    val dir: String get() = fileRelPath.substringBeforeLast('/')
}
