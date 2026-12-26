package com.smnexstudio.panelglass.feature.settings

import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.smnexstudio.panelglass.core.engine.mt.PackState
import com.smnexstudio.panelglass.core.model.FontRole
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.ReadEraseMode
import com.smnexstudio.panelglass.core.model.ReadScrollMode
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.render.StudioFonts
import com.smnexstudio.panelglass.core.ui.ActionRow
import com.smnexstudio.panelglass.core.ui.CardDivider
import com.smnexstudio.panelglass.core.ui.ChoiceSheet
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.LocalAppTheme
import com.smnexstudio.panelglass.core.ui.R as UiR
import com.smnexstudio.panelglass.core.ui.SearchField
import com.smnexstudio.panelglass.core.ui.SectionLabel
import com.smnexstudio.panelglass.core.ui.ToggleCardRow
import com.smnexstudio.panelglass.core.ui.TokenCard
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.ValueRow
import com.smnexstudio.panelglass.core.ui.themeBackground

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    remember(context) { StudioFonts.init(context); true }

    val settings by viewModel.settings.collectAsState()
    val packState by viewModel.packState.collectAsState()

    var currentPage by remember { mutableStateOf(SettingsPage.HUB) }
    var sourcePicker by remember { mutableStateOf(false) }
    var targetPicker by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier.fillMaxSize().themeBackground(LocalAppTheme.current),
    ) {
        when (currentPage) {
            SettingsPage.HUB -> SettingsHub(
                settings = settings,
                packState = packState,
                onPageSelected = { currentPage = it },
            )

            SettingsPage.LANGUAGES -> SettingsPageFrame(
                title = stringResource(UiR.string.set_page_languages),
                onBack = { currentPage = SettingsPage.HUB },
            ) {
                LanguagesPage(
                    settings = settings,
                    viewModel = viewModel,
                    onSourcePicker = { sourcePicker = it },
                    onTargetPicker = { targetPicker = it },
                )
            }

            SettingsPage.FONT -> SettingsPageFrame(
                title = "Font",
                onBack = { currentPage = SettingsPage.HUB },
            ) {
                FontPage(
                    settings = settings,
                    viewModel = viewModel,
                )
            }

            SettingsPage.MODELS -> SettingsPageFrame(
                title = stringResource(UiR.string.set_page_models),
                onBack = { currentPage = SettingsPage.HUB },
            ) {
                ModelsPage(
                    packState = packState,
                    viewModel = viewModel,
                )
            }

            SettingsPage.READER -> SettingsPageFrame(
                title = stringResource(UiR.string.set_page_reader),
                onBack = { currentPage = SettingsPage.HUB },
            ) {
                ReaderPage(
                    settings = settings,
                    viewModel = viewModel,
                )
            }

            else -> SettingsHub(
                settings = settings,
                packState = packState,
                onPageSelected = { currentPage = it },
            )
        }

        if (currentPage == SettingsPage.LANGUAGES && sourcePicker) {
            ChoiceSheet(
                title = stringResource(UiR.string.lang_source),
                options = Lang.entries.filter { it != Lang.EN },
                selected = settings.defaultSourceLang,
                render = { it.displayName },
                onPick = { viewModel.setSrc(it); sourcePicker = false },
                onDismiss = { sourcePicker = false },
            )
        }
        if (currentPage == SettingsPage.LANGUAGES && targetPicker) {
            ChoiceSheet(
                title = stringResource(UiR.string.lang_target),
                options = Lang.entries,
                selected = settings.defaultTargetLang,
                render = { it.displayName },
                onPick = { viewModel.setTgt(it); targetPicker = false },
                onDismiss = { targetPicker = false },
            )
        }
    }
}

private fun fontSummary(settings: Settings): String {
    val name = settings.readerFontId?.let { StudioFonts.find(it)?.name } ?: "Auto"
    val style = buildList {
        if (settings.readerFontBold) add("Bold")
        if (settings.readerFontItalic) add("Italic")
    }.joinToString(" ")
    return if (style.isNotEmpty()) "$name · $style" else name
}

@Composable
private fun SettingsHub(
    settings: Settings,
    packState: PackState,
    onPageSelected: (SettingsPage) -> Unit,
) {
    var search by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(UiR.string.settings_title),
            style = MaterialTheme.typography.headlineMedium,
            fontFamily = Jakarta,
            color = Tokens.Ink,
        )

        SearchField(
            value = search,
            onValueChange = { search = it },
            placeholder = stringResource(UiR.string.set_search_hint),
            onGo = {},
        )

        val readerTitle = stringResource(UiR.string.set_page_reader)
        val langTitle = stringResource(UiR.string.set_page_languages_short)
        val fontTitle = "Font"
        val modelsTitle = stringResource(UiR.string.set_page_models)

        val q = search.trim()
        val showReader = q.isEmpty() || readerTitle.contains(q, ignoreCase = true)
        val showLanguages = q.isEmpty() || langTitle.contains(q, ignoreCase = true)
        val showFont = q.isEmpty() || fontTitle.contains(q, ignoreCase = true)
        val showModels = q.isEmpty() || modelsTitle.contains(q, ignoreCase = true)

        if (showReader || showLanguages || showFont) {
            SectionLabel(stringResource(UiR.string.set_group_reading), inset = 4.dp)
            TokenCard {
                var needsDivider = false
                if (showReader) {
                    HubRow(
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        key = "reader",
                        title = readerTitle,
                        subtitle = stringResource(UiR.string.set_page_reader_sub),
                        selected = false,
                        onClick = { onPageSelected(SettingsPage.READER) },
                    )
                    needsDivider = true
                }
                if (showLanguages) {
                    if (needsDivider) CardDivider()
                    HubRow(
                        icon = Icons.Filled.Language,
                        key = "languages",
                        title = langTitle,
                        subtitle = "${settings.defaultSourceLang.displayName} → ${settings.defaultTargetLang.displayName}",
                        selected = false,
                        onClick = { onPageSelected(SettingsPage.LANGUAGES) },
                    )
                    needsDivider = true
                }
                if (showFont) {
                    if (needsDivider) CardDivider()
                    HubRow(
                        icon = Icons.Filled.FontDownload,
                        key = "font",
                        title = fontTitle,
                        subtitle = fontSummary(settings),
                        selected = false,
                        onClick = { onPageSelected(SettingsPage.FONT) },
                    )
                }
            }
        }

        if (showModels) {
            SectionLabel(stringResource(UiR.string.set_group_app), inset = 4.dp)
            TokenCard {
                HubRow(
                    icon = Icons.Filled.Download,
                    key = "models",
                    title = modelsTitle,
                    subtitle = stringResource(UiR.string.set_page_models_sub),
                    badge = if (packState.pending.isNotEmpty() || packState.current != null) {
                        stringResource(UiR.string.set_badge_downloading)
                    } else {
                        null
                    },
                    selected = false,
                    onClick = { onPageSelected(SettingsPage.MODELS) },
                )
            }
        }
    }
}

@Composable
private fun FontPage(
    settings: Settings,
    viewModel: SettingsViewModel,
) {
    val tgt = settings.defaultTargetLang
    val sampleText = remember(tgt) { StudioFonts.sample(tgt) }
    val allFonts = remember {
        val preferredOrder = listOf(
            "cat:comic_neue",
            "cat:shantell_sans",
            "cat:shantell_sans_extrabold",
            "cat:coming_soon",
            "cat:kalam",
            "cat:bangers",
            "cat:luckiest_guy",
            "cat:baloo_2_extrabold",
            "cat:itim",
            "cat:gaegu",
            "cat:rubik_mono_one",
            "cat:dela_gothic_one",
            "cat:black_han_sans",
            "cat:zcool_kuaile",
            "cat:smiley_sans",
            "cat:jf_open_huninn",
            "cat:zen_antique",
            "cat:kanit_black",
            "cat:reem_kufi_fun",
            "cat:lalezar",
            "cat:plus_jakarta_sans",
            "sys:sans",
            "sys:serif",
        )
        val byId = StudioFonts.entries.associateBy { it.id }
        val ordered = preferredOrder.mapNotNull { byId[it] }
        val remaining = StudioFonts.entries.filter { it.id !in preferredOrder }
        ordered + remaining
    }

    val previewTypeface = remember(settings.readerFontId, tgt, settings.readerFontBold, settings.readerFontItalic) {
        StudioFonts.typeface(
            id = settings.readerFontId,
            tgt = tgt,
            bold = settings.readerFontBold,
            italic = settings.readerFontItalic,
        )
    }
    val inkColor = Tokens.Ink.toArgb()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionLabel("Preview", inset = 4.dp)
        Spacer(Modifier.height(6.dp))
        TokenCard {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextView(ctx).apply {
                            gravity = Gravity.CENTER
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                        }
                    },
                    update = { tv ->
                        tv.text = sampleText
                        tv.typeface = previewTypeface
                        tv.setTextColor(inkColor)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        SectionLabel("Style", inset = 4.dp)
        Spacer(Modifier.height(6.dp))
        TokenCard {
            ToggleCardRow(
                label = "Bold",
                checked = settings.readerFontBold,
                secondary = "Make translated comic text bolder",
                onChange = { viewModel.setReaderFontBold(it) },
            )
            CardDivider()
            ToggleCardRow(
                label = "Italic",
                checked = settings.readerFontItalic,
                secondary = "Slant translated comic text",
                onChange = { viewModel.setReaderFontItalic(it) },
            )
        }

        Spacer(Modifier.height(20.dp))

        SectionLabel("Comic fonts", inset = 4.dp)
        Spacer(Modifier.height(6.dp))
        TokenCard {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                val autoName = StudioFonts.find(StudioFonts.defaultFor(tgt))?.name ?: "Sans"
                FontOptionRow(
                    title = "Auto",
                    subtitle = "Default for ${tgt.displayName} ($autoName)",
                    selected = settings.readerFontId == null,
                    onClick = { viewModel.setReaderFont(null) },
                )
                allFonts.forEach { font ->
                    CardDivider()
                    val roleLabel = when (font.role) {
                        FontRole.DIALOGUE -> "Dialogue"
                        FontRole.SFX -> "SFX / Impact"
                        FontRole.CAPTION -> "Caption"
                    }
                    val tags = font.tags.take(2).joinToString(" · ")
                    val supportsTgt = StudioFonts.fits(font, tgt)
                    val subtitle = buildList {
                        add(roleLabel)
                        if (tags.isNotEmpty()) add(tags)
                        if (!supportsTgt) add("Other script")
                    }.joinToString(" · ")
                    FontOptionRow(
                        title = font.name,
                        subtitle = subtitle,
                        selected = settings.readerFontId == font.id,
                        onClick = { viewModel.setReaderFont(font.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FontOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = Tokens.SkyDeep,
                unselectedColor = Tokens.InkFaint,
            ),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.W700 else FontWeight.W500,
                color = Tokens.Ink,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Tokens.InkSoft,
            )
        }
    }
}

@Composable
private fun LanguagesPage(
    settings: Settings,
    viewModel: SettingsViewModel,
    onSourcePicker: (Boolean) -> Unit,
    onTargetPicker: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TokenCard {
            ValueRow(
                label = stringResource(UiR.string.lang_source),
                value = settings.defaultSourceLang.displayName,
                onClick = { onSourcePicker(true) },
                leading = {
                    Icon(
                        Icons.Filled.Language,
                        contentDescription = null,
                        tint = Tokens.InkFaint,
                        modifier = Modifier.size(22.dp),
                    )
                },
            )
            CardDivider()
            ValueRow(
                label = stringResource(UiR.string.lang_target),
                value = settings.defaultTargetLang.displayName,
                onClick = { onTargetPicker(true) },
                leading = {
                    Icon(
                        Icons.Filled.Language,
                        contentDescription = null,
                        tint = Tokens.InkFaint,
                        modifier = Modifier.size(22.dp),
                    )
                },
            )
        }

        Spacer(Modifier.height(10.dp))

        if (viewModel.canSwap(settings)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { viewModel.swapLanguages() }) {
                    Icon(
                        Icons.Filled.SwapVert,
                        contentDescription = null,
                        tint = Tokens.SkyDeep,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(UiR.string.set_swap),
                        fontFamily = Jakarta,
                        fontWeight = FontWeight.W700,
                        style = MaterialTheme.typography.labelLarge,
                        color = Tokens.SkyDeep,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelsPage(
    packState: PackState,
    viewModel: SettingsViewModel,
) {
    val langs = remember { Lang.entries.filter { it != Lang.EN } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = stringResource(UiR.string.settings_language_packs),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = Jakarta,
            fontWeight = FontWeight.W700,
            color = Tokens.Ink,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(UiR.string.settings_packs_installed, packState.downloaded.size),
            style = MaterialTheme.typography.bodySmall,
            color = Tokens.InkFaint,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(UiR.string.pack_auto),
            style = MaterialTheme.typography.bodySmall,
            color = Tokens.InkSoft,
        )
        Spacer(Modifier.height(16.dp))

        // Plain Column inside TokenCard because SettingsPageFrame already provides verticalScroll.
        // Using LazyColumn here would crash with infinite height constraints.
        TokenCard {
            langs.forEachIndexed { index, lang ->
                val tag = lang.code.lowercase()
                val installed = tag in packState.downloaded
                val downloading = tag in packState.pending || packState.current == tag
                val failed = packState.failed == tag

                ActionRow(
                    title = lang.displayName,
                    subtitle = when {
                        installed -> stringResource(UiR.string.pack_ready)
                        downloading -> stringResource(UiR.string.pack_downloading)
                        failed -> stringResource(UiR.string.pack_failed)
                        else -> stringResource(UiR.string.pack_missing)
                    },
                    action = when {
                        downloading -> null
                        installed -> stringResource(UiR.string.action_delete)
                        else -> stringResource(UiR.string.action_download)
                    },
                    actionColor = if (installed) Tokens.Error else Tokens.SkyDeep,
                    onAction = {
                        if (installed) {
                            viewModel.deletePack(tag)
                        } else {
                            viewModel.downloadPack(tag)
                        }
                    },
                    below = if (downloading) {
                        {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp, end = 8.dp),
                                color = Tokens.SkyDeep,
                                trackColor = Tokens.Border,
                            )
                        }
                    } else {
                        null
                    },
                )
                if (index < langs.lastIndex) {
                    CardDivider()
                }
            }
        }
    }
}

@Composable
private fun ReaderPage(
    settings: Settings,
    viewModel: SettingsViewModel,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionLabel(stringResource(UiR.string.read_scroll_direction), inset = 4.dp)
        Spacer(Modifier.height(6.dp))
        TokenCard {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                val scrollModes = listOf(
                    ReadScrollMode.VERTICAL_CONTINUOUS,
                    ReadScrollMode.HORIZONTAL_LTR,
                    ReadScrollMode.HORIZONTAL_RTL,
                )
                scrollModes.forEachIndexed { index, mode ->
                    val label = when (mode) {
                        ReadScrollMode.VERTICAL_CONTINUOUS -> stringResource(UiR.string.read_scroll_vertical)
                        ReadScrollMode.HORIZONTAL_LTR -> stringResource(UiR.string.read_scroll_horizontal_ltr)
                        ReadScrollMode.HORIZONTAL_RTL -> stringResource(UiR.string.read_scroll_horizontal_rtl)
                    }
                    RadioOptionRow(
                        label = label,
                        selected = settings.readScrollMode == mode,
                        onClick = { viewModel.setReadScrollMode(mode) },
                    )
                    if (index < scrollModes.lastIndex) {
                        CardDivider()
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        SectionLabel(stringResource(UiR.string.read_erase_mode), inset = 4.dp)
        Spacer(Modifier.height(6.dp))
        TokenCard {
            SegmentedChoice(
                options = ReadEraseMode.entries,
                selected = settings.readEraseMode,
                label = { mode ->
                    when (mode) {
                        ReadEraseMode.ERASE -> stringResource(UiR.string.read_erase_mode_erase)
                        ReadEraseMode.BLUR -> stringResource(UiR.string.read_erase_mode_blur)
                    }
                },
                onPick = { viewModel.setReadEraseMode(it) },
                modifier = Modifier.padding(8.dp),
            )
        }

        Spacer(Modifier.height(20.dp))

        SectionLabel(stringResource(UiR.string.settings_clear_cache), inset = 4.dp)
        Spacer(Modifier.height(6.dp))
        TokenCard {
            ActionRow(
                title = stringResource(UiR.string.settings_clear_cache),
                subtitle = "Removed when you reopen pages",
                action = stringResource(UiR.string.action_clear),
                actionColor = Tokens.Error,
                onAction = { viewModel.clearPageCache() },
            )
        }
    }
}

@Composable
private fun RadioOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = Tokens.SkyDeep,
                unselectedColor = Tokens.InkFaint,
            ),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.W600 else FontWeight.W400,
            color = Tokens.Ink,
        )
    }
}
