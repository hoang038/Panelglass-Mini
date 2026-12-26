package com.smnexstudio.panelglass.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.smnexstudio.panelglass.core.model.GlossaryEntry
import com.smnexstudio.panelglass.core.model.TranslationNotes

@Composable
fun SeriesMemorySheet(
    scope: String,
    terms: List<GlossaryEntry> = emptyList(),
    notes: String = "",
    onSaveTerm: (GlossaryEntry) -> Unit = {},
    onDeleteTerm: (GlossaryEntry) -> Unit = {},
    onNotes: (String) -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    Text("Glossary management is not available in Panelglass Mini.", modifier = Modifier.padding(16.dp))
}
