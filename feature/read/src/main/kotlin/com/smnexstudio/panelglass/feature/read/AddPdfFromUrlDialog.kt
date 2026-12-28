package com.smnexstudio.panelglass.feature.read

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smnexstudio.panelglass.core.data.read.PdfDownloadError
import com.smnexstudio.panelglass.core.data.read.PdfDownloadProgress
import com.smnexstudio.panelglass.core.data.read.PdfSource
import com.smnexstudio.panelglass.core.model.WebUrl
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.PrimaryPill
import com.smnexstudio.panelglass.core.ui.StickerDialog
import com.smnexstudio.panelglass.core.ui.TextAction
import com.smnexstudio.panelglass.core.ui.Tokens
import java.util.Locale
import com.smnexstudio.panelglass.core.ui.R as UiR

@Composable
internal fun AddPdfFromUrlDialog(
    state: UrlImportState,
    onUrlChange: (String) -> Unit,
    onTitleChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancelDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val focusRequester = remember { FocusRequester() }
    val isFolder = state.detectedSource == PdfSource.GOOGLE_DRIVE_FOLDER
    val canSubmit = !state.downloading && state.url.isNotBlank()
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Tokens.Ink,
        unfocusedBorderColor = Tokens.Border,
        focusedTextColor = Tokens.Ink,
        unfocusedTextColor = Tokens.Ink,
        cursorColor = Tokens.Ink,
        focusedPlaceholderColor = Tokens.InkFaint,
        unfocusedPlaceholderColor = Tokens.InkFaint,
        focusedLabelColor = Tokens.Ink,
        unfocusedLabelColor = Tokens.InkSoft,
    )

    LaunchedEffect(Unit) {
        if (!state.downloading && state.url.isEmpty()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    StickerDialog(onDismiss = { if (!state.downloading) onDismiss() }) {
        Text(
            stringResource(UiR.string.read_url_dialog_title),
            fontFamily = Jakarta,
            fontWeight = FontWeight.W800,
            fontSize = 18.sp,
            color = Tokens.Ink,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(UiR.string.read_url_dialog_subtitle),
            fontFamily = Jakarta,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = Tokens.InkSoft,
        )
        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = state.url,
            onValueChange = onUrlChange,
            label = { Text(stringResource(UiR.string.read_url_field_label), fontFamily = Jakarta) },
            placeholder = { Text(stringResource(UiR.string.read_url_field_hint), fontFamily = Jakarta) },
            singleLine = true,
            enabled = !state.downloading,
            colors = fieldColors,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (canSubmit) onSubmit() }),
            trailingIcon = {
                if (!state.downloading) {
                    if (state.url.isNotEmpty()) {
                        IconButton(onClick = { onUrlChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(UiR.string.action_clear), tint = Tokens.InkSoft)
                        }
                    } else {
                        IconButton(onClick = {
                            clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let(onUrlChange)
                        }) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = stringResource(UiR.string.read_url_paste), tint = Tokens.Ink)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        )

        state.detectedSource?.let { source ->
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Tokens.YellowTint)
                    .border(1.dp, Tokens.YellowDeep, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    when (source) {
                        PdfSource.DIRECT -> Icons.Outlined.Link
                        PdfSource.GOOGLE_DRIVE_FOLDER -> Icons.Outlined.FolderOpen
                        else -> Icons.Outlined.CloudDownload
                    },
                    contentDescription = null,
                    tint = Tokens.Ink,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(UiR.string.read_url_source_detected, sourceLabel(source)),
                    fontFamily = Jakarta,
                    fontWeight = FontWeight.W600,
                    fontSize = 12.sp,
                    color = Tokens.Ink,
                )
            }
        }

        if (!isFolder) {
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = state.title,
                onValueChange = onTitleChange,
                label = { Text(stringResource(UiR.string.read_url_title_label), fontFamily = Jakarta) },
                placeholder = { Text(stringResource(UiR.string.read_url_title_hint), fontFamily = Jakarta) },
                singleLine = true,
                enabled = !state.downloading,
                colors = fieldColors,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canSubmit) onSubmit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (state.downloading) {
            Spacer(Modifier.height(14.dp))
            val progress = state.progress
            val fraction = if (progress != null && progress.phase == PdfDownloadProgress.Phase.DOWNLOADING && progress.totalBytes > 0L) {
                (progress.bytesRead.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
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
            Spacer(Modifier.height(6.dp))
            Text(
                progressLabel(progress),
                fontFamily = Jakarta,
                fontSize = 12.sp,
                color = Tokens.InkSoft,
            )
        }

        if (!state.downloading && state.error != null) {
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Tokens.Error.copy(alpha = 0.08f))
                    .border(1.dp, Tokens.Error.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    downloadErrorMessage(state.error),
                    fontFamily = Jakarta,
                    fontWeight = FontWeight.W600,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = Tokens.Error,
                )
                if (state.error is PdfDownloadError.QuotaExceeded || state.error is PdfDownloadError.AccessDenied) {
                    val externalUrl = WebUrl.https(state.url)
                    if (externalUrl != null) {
                        Spacer(Modifier.height(6.dp))
                        TextAction(
                            text = stringResource(UiR.string.read_url_open_in_browser),
                            color = Tokens.SkyDeep,
                            onClick = { runCatching { uriHandler.openUri(externalUrl) } },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            if (state.downloading) {
                TextAction(stringResource(UiR.string.action_cancel), Tokens.InkSoft, onCancelDownload)
            } else {
                TextAction(stringResource(UiR.string.action_cancel), Tokens.InkSoft, onDismiss)
                Spacer(Modifier.width(8.dp))
                val actionLabel = when {
                    isFolder -> UiR.string.read_url_open_folder
                    state.error != null -> UiR.string.action_retry
                    else -> UiR.string.action_download
                }
                PrimaryPill(
                    text = stringResource(actionLabel).uppercase(),
                    enabled = canSubmit,
                    letterSpaced = true,
                    onClick = onSubmit,
                )
            }
        }
    }
}

@Composable
private fun sourceLabel(source: PdfSource): String = stringResource(
    when (source) {
        PdfSource.DIRECT -> UiR.string.read_url_source_direct
        PdfSource.GOOGLE_DRIVE -> UiR.string.read_url_source_google_drive
        PdfSource.GOOGLE_DRIVE_FOLDER -> UiR.string.read_url_source_google_drive_folder
        PdfSource.GOOGLE_DOCS -> UiR.string.read_url_source_google_docs
        PdfSource.DROPBOX -> UiR.string.read_url_source_dropbox
        PdfSource.ONEDRIVE -> UiR.string.read_url_source_onedrive
        PdfSource.GITHUB -> UiR.string.read_url_source_github
        PdfSource.GITLAB -> UiR.string.read_url_source_gitlab
    },
)

@Composable
internal fun progressLabel(progress: PdfDownloadProgress?): String = when {
    progress == null || progress.phase == PdfDownloadProgress.Phase.CONNECTING ->
        stringResource(UiR.string.read_url_connecting)
    progress.phase == PdfDownloadProgress.Phase.VALIDATING ->
        stringResource(UiR.string.read_url_validating)
    progress.totalBytes > 0L ->
        stringResource(UiR.string.read_url_downloading_progress, formatBytes(progress.bytesRead), formatBytes(progress.totalBytes))
    progress.bytesRead > 0L ->
        stringResource(UiR.string.read_url_downloading_bytes, formatBytes(progress.bytesRead))
    else ->
        stringResource(UiR.string.read_url_downloading)
}

@Composable
internal fun downloadErrorMessage(error: Exception): String = when (error) {
    PdfDownloadError.InvalidUrl -> stringResource(UiR.string.read_url_error_invalid)
    PdfDownloadError.FolderNotSupported -> stringResource(UiR.string.read_url_error_folder)
    PdfDownloadError.AccessDenied -> stringResource(UiR.string.read_url_error_access_denied)
    PdfDownloadError.NotFound -> stringResource(UiR.string.read_url_error_not_found)
    PdfDownloadError.QuotaExceeded -> stringResource(UiR.string.read_url_error_quota)
    is PdfDownloadError.TooLarge -> stringResource(UiR.string.read_url_error_too_large, (error.maxBytes / (1024L * 1024L)).toInt())
    PdfDownloadError.NotPdf -> stringResource(UiR.string.read_url_error_not_pdf)
    PdfDownloadError.StorageFull -> stringResource(UiR.string.read_url_error_storage_full)
    PdfDownloadError.InsecureRedirect -> stringResource(UiR.string.read_url_error_insecure_redirect)
    is PdfDownloadError.HttpError -> stringResource(UiR.string.read_url_error_http, error.code)
    PdfDownloadError.Network -> stringResource(UiR.string.read_url_error_network)
    PdfImportError.Encrypted -> stringResource(UiR.string.read_error_encrypted_pdf)
    PdfImportError.Empty -> stringResource(UiR.string.studio_error_no_pages)
    PdfImportError.Invalid, PdfImportError.CopyFailed -> stringResource(UiR.string.read_error_invalid_pdf)
    else -> stringResource(UiR.string.read_url_error_network)
}

private fun formatBytes(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}
