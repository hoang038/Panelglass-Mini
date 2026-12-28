package com.smnexstudio.panelglass.feature.read

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smnexstudio.panelglass.core.data.read.DriveEntryKind
import com.smnexstudio.panelglass.core.data.read.DriveFolderEntry
import com.smnexstudio.panelglass.core.data.read.PdfDownloadError
import com.smnexstudio.panelglass.core.data.read.PdfDownloadProgress
import com.smnexstudio.panelglass.core.ui.CheckDisc
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.PrimaryPill
import com.smnexstudio.panelglass.core.ui.TextAction
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.R as UiR

@Composable
internal fun DriveFolderDialog(
    state: DriveFolderUiState,
    onBack: () -> Unit,
    onOpenSubfolder: (DriveFolderEntry) -> Unit,
    onToggleSelect: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onDownloadSelected: () -> Unit,
    onRetryFailed: () -> Unit,
    onCancelBatch: () -> Unit,
    onRetryLoad: () -> Unit,
    onOpenSaved: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val listing = state.listing
    val pdfEntries = listing?.entries?.filter { it.kind == DriveEntryKind.PDF }.orEmpty()
    val allSelected = pdfEntries.isNotEmpty() && pdfEntries.all { it.id in state.selectedIds }
    val selectedPdfCount = pdfEntries.count { it.id in state.selectedIds }
    val failedIds = state.itemStates.filterValues { it is DriveItemDownloadState.Failed }.keys
    val savedCount = state.itemStates.values.count { it is DriveItemDownloadState.Saved }
    val doneCount = savedCount + failedIds.size
    val batchTotal = state.batchTotal
    val openExternal: (String) -> Unit = { url -> runCatching { uriHandler.openUri(url) } }
    val shape = RoundedCornerShape(24.dp)

    Dialog(
        onDismissRequest = { if (!state.batchRunning) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .clip(shape)
                .background(Tokens.Card)
                .border(2.5.dp, Tokens.Ink, shape)
                .padding(18.dp),
        ) {
            // Header
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (state.stack.size > 1 && !state.batchRunning) {
                    IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(UiR.string.cd_back),
                            tint = Tokens.Ink,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        listing?.title ?: stringResource(UiR.string.read_folder_title_fallback),
                        fontFamily = Jakarta,
                        fontWeight = FontWeight.W800,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Tokens.Ink,
                    )
                    if (listing != null && !state.loading) {
                        Text(
                            pluralStringResource(UiR.plurals.read_folder_pdf_count, listing.pdfCount, listing.pdfCount),
                            fontFamily = Jakarta,
                            fontSize = 12.sp,
                            color = Tokens.InkSoft,
                        )
                    }
                }
                if (!state.batchRunning) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(UiR.string.action_close),
                            tint = Tokens.InkSoft,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            when {
                state.loading -> {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(Modifier.size(28.dp), color = Tokens.Ink, strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(UiR.string.read_url_loading_folder),
                            fontFamily = Jakarta,
                            fontSize = 13.sp,
                            color = Tokens.InkSoft,
                        )
                    }
                }

                state.loadError != null -> {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Tokens.Error.copy(alpha = 0.08f))
                            .border(1.dp, Tokens.Error.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                    ) {
                        Text(
                            downloadErrorMessage(state.loadError),
                            fontFamily = Jakarta,
                            fontWeight = FontWeight.W600,
                            fontSize = 13.sp,
                            color = Tokens.Error,
                        )
                        if (state.loadError is PdfDownloadError.AccessDenied || state.loadError is PdfDownloadError.QuotaExceeded) {
                            Spacer(Modifier.height(8.dp))
                            val folderUrl = state.currentFolderUrl
                            if (folderUrl != null) {
                                TextAction(
                                    text = stringResource(UiR.string.read_url_open_in_browser),
                                    color = Tokens.SkyDeep,
                                    onClick = { openExternal(folderUrl) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextAction(stringResource(UiR.string.action_cancel), Tokens.InkSoft, onDismiss)
                        Spacer(Modifier.width(8.dp))
                        PrimaryPill(
                            text = stringResource(UiR.string.action_retry).uppercase(),
                            letterSpaced = true,
                            onClick = onRetryLoad,
                        )
                    }
                }

                listing != null -> {
                    if (pdfEntries.isNotEmpty() && !state.batchRunning) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(UiR.string.read_folder_selected_count, selectedPdfCount, pdfEntries.size),
                                fontFamily = Jakarta,
                                fontWeight = FontWeight.W600,
                                fontSize = 12.5.sp,
                                color = Tokens.InkSoft,
                                modifier = Modifier.weight(1f),
                            )
                            TextAction(
                                text = stringResource(
                                    if (allSelected) UiR.string.read_folder_clear_selection else UiR.string.read_folder_select_all,
                                ),
                                color = Tokens.SkyDeep,
                                onClick = onToggleSelectAll,
                            )
                        }
                    }

                    if (state.batchRunning && batchTotal > 0) {
                        Text(
                            stringResource(UiR.string.read_folder_batch_progress, doneCount, batchTotal),
                            fontFamily = Jakarta,
                            fontWeight = FontWeight.W600,
                            fontSize = 12.5.sp,
                            color = Tokens.Ink,
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (doneCount.toFloat() / batchTotal.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                            color = Tokens.Ink,
                            trackColor = Tokens.Border,
                        )
                        Spacer(Modifier.height(8.dp))
                    } else if (!state.batchRunning && batchTotal > 0 && doneCount > 0) {
                        Text(
                            stringResource(UiR.string.read_folder_summary, savedCount, failedIds.size),
                            fontFamily = Jakarta,
                            fontWeight = FontWeight.W600,
                            fontSize = 12.5.sp,
                            color = if (failedIds.isNotEmpty()) Tokens.Error else Tokens.Ink,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }

                    if (listing.entries.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                            Text(
                                stringResource(UiR.string.read_folder_empty),
                                fontFamily = Jakarta,
                                fontSize = 13.sp,
                                color = Tokens.InkSoft,
                            )
                        }
                    } else {
                        LazyColumn(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, Tokens.Border, RoundedCornerShape(14.dp)),
                        ) {
                            items(listing.entries, key = { it.id }) { entry ->
                                val itemState = state.itemStates[entry.id]
                                DriveEntryRow(
                                    entry = entry,
                                    selected = entry.id in state.selectedIds,
                                    itemState = itemState,
                                    batchRunning = state.batchRunning,
                                    onClick = {
                                        when {
                                            entry.kind == DriveEntryKind.FOLDER && !state.batchRunning -> onOpenSubfolder(entry)
                                            itemState is DriveItemDownloadState.Saved -> onOpenSaved(itemState.docId)
                                            entry.kind == DriveEntryKind.PDF && !state.batchRunning -> onToggleSelect(entry.id)
                                        }
                                    },
                                    onOpenInBrowser = { openExternal(entry.url) },
                                )
                                HorizontalDivider(thickness = 1.dp, color = Tokens.Border)
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                    ) {
                        if (state.batchRunning) {
                            TextAction(stringResource(UiR.string.action_cancel), Tokens.InkSoft, onCancelBatch)
                        } else {
                            if (failedIds.isNotEmpty()) {
                                TextAction(
                                    text = stringResource(UiR.string.read_folder_retry_failed, failedIds.size),
                                    color = Tokens.SkyDeep,
                                    onClick = onRetryFailed,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            TextAction(stringResource(UiR.string.action_close), Tokens.InkSoft, onDismiss)
                            Spacer(Modifier.width(8.dp))
                            PrimaryPill(
                                text = stringResource(UiR.string.read_folder_download_selected, selectedPdfCount).uppercase(),
                                enabled = selectedPdfCount > 0,
                                letterSpaced = true,
                                onClick = onDownloadSelected,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveEntryRow(
    entry: DriveFolderEntry,
    selected: Boolean,
    itemState: DriveItemDownloadState?,
    batchRunning: Boolean,
    onClick: () -> Unit,
    onOpenInBrowser: () -> Unit,
) {
    val clickable = (entry.kind == DriveEntryKind.FOLDER && !batchRunning) ||
        itemState is DriveItemDownloadState.Saved ||
        (entry.kind == DriveEntryKind.PDF && !batchRunning)
    val dim = entry.kind == DriveEntryKind.OTHER

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = clickable, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .alpha(if (dim) 0.55f else 1f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (entry.kind) {
                DriveEntryKind.FOLDER -> Icon(Icons.Outlined.Folder, contentDescription = null, tint = Tokens.YellowDeep, modifier = Modifier.size(22.dp))
                DriveEntryKind.PDF -> when (itemState) {
                    is DriveItemDownloadState.Saved -> Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = Tokens.SkyDeep, modifier = Modifier.size(22.dp))
                    is DriveItemDownloadState.Failed -> Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = Tokens.Error, modifier = Modifier.size(22.dp))
                    is DriveItemDownloadState.Downloading -> CircularProgressIndicator(Modifier.size(20.dp), color = Tokens.Ink, strokeWidth = 2.dp)
                    else -> CheckDisc(selected = selected)
                }
                DriveEntryKind.OTHER -> Icon(Icons.Outlined.Description, contentDescription = null, tint = Tokens.InkFaint, modifier = Modifier.size(20.dp))
            }

            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    entry.name.removeSuffix(".pdf").removeSuffix(".PDF"),
                    fontFamily = Jakarta,
                    fontWeight = if (entry.kind == DriveEntryKind.OTHER) FontWeight.W500 else FontWeight.W600,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = Tokens.Ink,
                )
                val subtitle = when {
                    entry.kind == DriveEntryKind.OTHER -> stringResource(UiR.string.read_folder_status_skipped_other)
                    itemState is DriveItemDownloadState.Queued -> stringResource(UiR.string.read_folder_status_queued)
                    itemState is DriveItemDownloadState.Saved -> stringResource(UiR.string.read_folder_status_saved)
                    itemState is DriveItemDownloadState.Downloading -> progressLabel(itemState.progress)
                    itemState is DriveItemDownloadState.Failed -> {
                        if (itemState.error is PdfDownloadError.QuotaExceeded) {
                            stringResource(UiR.string.read_folder_quota_hint)
                        } else {
                            downloadErrorMessage(itemState.error)
                        }
                    }
                    else -> entry.lastModified
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        fontFamily = Jakarta,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = if (itemState is DriveItemDownloadState.Failed) Tokens.Error else Tokens.InkSoft,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (entry.kind == DriveEntryKind.FOLDER) {
                Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Tokens.InkFaint)
            } else if (itemState is DriveItemDownloadState.Failed &&
                (itemState.error is PdfDownloadError.QuotaExceeded || itemState.error is PdfDownloadError.AccessDenied)
            ) {
                IconButton(onClick = onOpenInBrowser, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = stringResource(UiR.string.read_url_open_in_browser),
                        tint = Tokens.SkyDeep,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (itemState is DriveItemDownloadState.Downloading) {
            Spacer(Modifier.height(6.dp))
            val p = itemState.progress
            if (p != null && p.phase == PdfDownloadProgress.Phase.DOWNLOADING && p.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { (p.bytesRead.toFloat() / p.totalBytes.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                    color = Tokens.Ink,
                    trackColor = Tokens.Border,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                    color = Tokens.Ink,
                    trackColor = Tokens.Border,
                )
            }
        }
    }
}
