package dev.ferro.commander

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ferro.commander.core.AppearanceMode
import dev.ferro.commander.core.ThemePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@StringRes
fun AppearanceMode.labelRes(): Int = when (this) {
    AppearanceMode.System -> R.string.appearance_system
    AppearanceMode.Light -> R.string.appearance_light
    AppearanceMode.Dark -> R.string.appearance_dark
    AppearanceMode.OledBlack -> R.string.appearance_oled_black
}

@StringRes
fun ThemePreset.labelRes(): Int = when (this) {
    ThemePreset.FerroGreen -> R.string.palette_ferro_green
    ThemePreset.OceanBlue -> R.string.palette_ocean_blue
    ThemePreset.GraphiteGray -> R.string.palette_graphite_gray
    ThemePreset.Violet -> R.string.palette_violet
    ThemePreset.AmberOrange -> R.string.palette_amber_orange
    ThemePreset.Dynamic -> R.string.palette_dynamic
}

@StringRes
fun AppLanguage.labelRes(): Int = when (this) {
    AppLanguage.System -> R.string.language_system
    AppLanguage.English -> R.string.language_english
    AppLanguage.TraditionalChinese -> R.string.language_zh_hant
    AppLanguage.SimplifiedChinese -> R.string.language_zh_hans
}

private fun AppearanceMode.icon(): ImageVector = when (this) {
    AppearanceMode.System -> Icons.Rounded.BrightnessAuto
    AppearanceMode.Light -> Icons.Rounded.LightMode
    AppearanceMode.Dark -> Icons.Rounded.DarkMode
    AppearanceMode.OledBlack -> Icons.Rounded.Contrast
}

@Composable
fun SettingsScreen(
    vm: CommanderModel,
    dialogs: Dialogs,
    messages: SnackbarHostState,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val close = { vm.settingsOpen = false }
    BackHandler(onBack = close)

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var cacheRefreshKey by remember { mutableIntStateOf(0) }

    val currentLanguage = remember(context) { AppLocaleManager.current(context) }
    val cacheUsage by produceState<Long?>(null, cacheRefreshKey, vm.work) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.exportCache.used() }.getOrNull()
        }
    }

    val chrome = ferroColors.chrome
    Scaffold(
        modifier = Modifier.testTag("settingsScreen"),
        containerColor = colors.surface,
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            Surface(color = chrome.topBarContainer, contentColor = chrome.onTopBar) {
                Column(Modifier.statusBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_close_settings),
                            tint = chrome.onTopBar, action = close)
                        Text(
                            stringResource(R.string.menu_settings),
                            Modifier.weight(1f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Section 1: Appearance & Theme (extensible container for future custom colors / JSON import-export)
            SettingsSection(stringResource(R.string.settings_section_appearance)) {
                ThemePreviewCard()
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(R.string.settings_appearance_mode),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                AppearanceModeGrid(
                    selected = vm.theme.appearance,
                    onSelect = vm::setAppearanceMode,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.settings_color_theme),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                PaletteGrid(
                    selectedId = vm.theme.paletteId,
                    isDark = ferroColors.isDark,
                    onSelect = vm::setThemePalette,
                )
            }

            // Section 2: Language
            SettingsSection(stringResource(R.string.settings_section_language)) {
                SettingsItemRow(
                    icon = Icons.Rounded.Translate,
                    title = stringResource(R.string.settings_app_language),
                    subtitle = stringResource(currentLanguage.labelRes()),
                    modifier = Modifier.testTag("settingsLanguage"),
                    onClick = { showLanguageDialog = true },
                )
            }

            // Section 3: Browsing & Display
            SettingsSection(stringResource(R.string.settings_section_browsing)) {
                val hidden = vm.pane.options.hidden
                SettingsSwitchRow(
                    icon = Icons.Rounded.Visibility,
                    title = stringResource(R.string.settings_show_hidden_title),
                    subtitle = stringResource(R.string.settings_show_hidden_hint),
                    checked = hidden,
                    modifier = Modifier.testTag("settingsHiddenFiles"),
                    onCheckedChange = { vm.update(vm.pane.options.copy(hidden = it)) },
                )
                HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(horizontal = 14.dp))
                SettingsItemRow(
                    icon = Icons.Rounded.TextFields,
                    title = stringResource(R.string.menu_name_lines),
                    subtitle = pluralStringResource(R.plurals.name_lines_summary, vm.nameLines, vm.nameLines),
                    modifier = Modifier.testTag("settingsNameLines"),
                    onClick = { dialogs.show(Menu.NameLines) },
                )
            }

            // Section 4: Transfers & Cache
            SettingsSection(stringResource(R.string.settings_section_transfers)) {
                SettingsItemRow(
                    icon = Icons.Rounded.CloudDownload,
                    title = stringResource(R.string.menu_download_warning),
                    subtitle = if (vm.warningMb == 0) stringResource(R.string.download_warning_always)
                    else stringResource(R.string.download_warning_over_mb, vm.warningMb),
                    modifier = Modifier.testTag("settingsDownloadWarning"),
                    onClick = { dialogs.show(Menu.DownloadWarning) },
                )
                HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(horizontal = 14.dp))
                val usageText = cacheUsage?.let { bytes(it) } ?: stringResource(R.string.share_cache_calculating)
                SettingsItemRow(
                    icon = Icons.Rounded.CleaningServices,
                    title = stringResource(R.string.settings_share_cache_title),
                    subtitle = stringResource(R.string.settings_share_cache_summary, usageText),
                    modifier = Modifier.testTag("settingsClearCache"),
                    onClick = { showClearCacheConfirm = true },
                )
            }

            // Section 5: Storage & Permissions
            SettingsSection(stringResource(R.string.settings_section_storage)) {
                SettingsItemRow(
                    icon = Icons.Rounded.AdminPanelSettings,
                    title = stringResource(R.string.action_manage_file_access),
                    subtitle = stringResource(
                        if (vm.hasAccess) R.string.settings_access_granted else R.string.settings_access_not_granted
                    ),
                    modifier = Modifier.testTag("settingsFileAccess"),
                    onClick = { context.requestAccess() },
                )
            }

            // Section 6: About
            val versionName = remember(context) {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
                    .getOrNull() ?: ""
            }
            val sourceUrl = stringResource(R.string.settings_about_source_url)
            SettingsSection(stringResource(R.string.settings_section_about)) {
                SettingsInfoRow(
                    icon = Icons.Rounded.Info,
                    title = stringResource(R.string.app_name),
                    subtitle = stringResource(R.string.settings_about_version, versionName),
                    modifier = Modifier.testTag("settingsAboutVersion"),
                )
                HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(horizontal = 14.dp))
                SettingsInfoRow(
                    icon = Icons.Rounded.Gavel,
                    title = stringResource(R.string.settings_about_license_title),
                    subtitle = stringResource(R.string.settings_about_license_summary),
                    modifier = Modifier.testTag("settingsAboutLicense"),
                )
                HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(horizontal = 14.dp))
                SettingsItemRow(
                    icon = Icons.Rounded.Code,
                    title = stringResource(R.string.settings_about_source_title),
                    subtitle = sourceUrl,
                    modifier = Modifier.testTag("settingsAboutSource"),
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl)))
                        }
                    },
                )
            }
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.settings_app_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AppLanguage.entries.forEach { option ->
                        val selected = option == currentLanguage
                        Row(
                            Modifier.fillMaxWidth()
                                .testTag("lang_${option.id}")
                                .clickable {
                                    showLanguageDialog = false
                                    if (activity != null) AppLocaleManager.apply(activity, option)
                                }
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(
                                stringResource(option.labelRes()),
                                Modifier.padding(start = 12.dp),
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({ showLanguageDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            title = { Text(stringResource(R.string.clear_cache_title)) },
            text = { Text(stringResource(R.string.clear_cache_message)) },
            confirmButton = {
                TextButton({
                    showClearCacheConfirm = false
                    vm.clearExports()
                    cacheRefreshKey++
                }) { Text(stringResource(R.string.action_clear)) }
            },
            dismissButton = {
                TextButton({ showClearCacheConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 12.dp), content = content)
        }
    }
}

@Composable
private fun SettingsInfoRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SettingsItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .heightIn(min = 56.dp)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ThemePreviewCard() {
    val chrome = ferroColors.chrome
    val files = ferroColors.files
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("themePreviewCard"),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            // Mini top strip + pane tabs
            Column(Modifier.background(chrome.topBarContainer).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.settings_theme_preview_label),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = chrome.activePaneContainer,
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(20.dp).clip(RoundedCornerShape(5.dp))
                                    .background(chrome.onActivePaneContainer.copy(alpha = 0.16f)),
                                Alignment.Center,
                            ) {
                                Text("A", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = chrome.onActivePaneContainer)
                            }
                            Text(
                                stringResource(R.string.settings_preview_pane_a),
                                Modifier.padding(start = 6.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.onActivePaneContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Surface(
                        Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = chrome.inactivePaneContainer,
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(20.dp).clip(RoundedCornerShape(5.dp))
                                    .background(chrome.onInactivePaneContainer.copy(alpha = 0.14f)),
                                Alignment.Center,
                            ) {
                                Text("B", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = chrome.onInactivePaneContainer)
                            }
                            Text(
                                stringResource(R.string.settings_preview_pane_b),
                                Modifier.padding(start = 6.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = chrome.onInactivePaneContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            // Sample folder row
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FolderArt(26.dp)
                Text(
                    stringResource(R.string.settings_preview_folder),
                    Modifier.weight(1f).padding(start = 10.dp),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Sample selected file row
            Row(
                Modifier.fillMaxWidth()
                    .background(chrome.selectedItemContainer)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(chrome.selectedBadgeContainer),
                    Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = chrome.onSelectedBadge)
                }
                Text(
                    stringResource(R.string.settings_preview_selected_file),
                    Modifier.weight(1f).padding(start = 10.dp),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(bytes(2_516_582L), fontSize = 11.sp, color = colors.onPrimaryContainer.copy(alpha = 0.8f))
            }
            // Sample regular file row with extension icon color
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val docColor = files.colorFor("txt")
                Box(
                    Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(docColor.copy(alpha = 0.14f)),
                    Alignment.Center,
                ) {
                    Icon(fileIconVector("txt"), null, Modifier.size(16.dp), tint = docColor)
                }
                Text(
                    stringResource(R.string.settings_preview_file),
                    Modifier.weight(1f).padding(start = 10.dp),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(bytes(14_336L), fontSize = 11.sp, color = colors.onSurfaceVariant)
            }
            HorizontalDivider(color = colors.outlineVariant)
            // Mini bottom bar preview
            Row(
                Modifier.fillMaxWidth().background(chrome.bottomBarContainer).padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Dns, null, Modifier.size(18.dp), tint = chrome.onBottomBar)
                Icon(Icons.Rounded.StarOutline, null, Modifier.size(18.dp), tint = chrome.onBottomBar)
                Icon(Icons.Rounded.History, null, Modifier.size(18.dp), tint = chrome.onBottomBar)
                Box(
                    Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(colors.primary),
                    Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(16.dp), tint = colors.onPrimary)
                }
            }
        }
    }
}

@Composable
private fun AppearanceModeGrid(
    selected: AppearanceMode,
    onSelect: (AppearanceMode) -> Unit,
) {
    val rows = AppearanceMode.entries.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { mode ->
                    val active = mode == selected
                    Surface(
                        onClick = { onSelect(mode) },
                        modifier = Modifier.weight(1f)
                            .testTag("appearance_${mode.id}")
                            .semantics { this.selected = active },
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) colors.primaryContainer else colors.surface,
                        border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) colors.primary else colors.outlineVariant),
                    ) {
                        Row(
                            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                mode.icon(),
                                null,
                                Modifier.size(18.dp),
                                tint = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            )
                            Text(
                                stringResource(mode.labelRes()),
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) colors.onPrimaryContainer else colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteGrid(
    selectedId: String,
    isDark: Boolean,
    onSelect: (ThemePreset) -> Unit,
) {
    val context = LocalContext.current
    val dynamicSupported = isDynamicColorSupported()
    val dynamicColor = remember(context, isDark, dynamicSupported) {
        if (dynamicSupported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val scheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            scheme.primary to scheme.primaryContainer
        } else {
            BuiltinPalettes.ferroGreenLight.primary to BuiltinPalettes.ferroGreenLight.primaryContainer
        }
    }

    val orderedPresets = listOf(
        ThemePreset.FerroGreen,
        ThemePreset.OceanBlue,
        ThemePreset.GraphiteGray,
        ThemePreset.Violet,
        ThemePreset.AmberOrange,
        ThemePreset.Dynamic,
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        orderedPresets.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { preset ->
                    val enabled = preset != ThemePreset.Dynamic || dynamicSupported
                    val active = selectedId == preset.id
                    val (swatchPrimary, swatchContainer) = if (preset == ThemePreset.Dynamic) {
                        dynamicColor
                    } else {
                        val scheme = BuiltinPalettes.scheme(preset, isDark)
                        scheme.primary to scheme.primaryContainer
                    }
                    Surface(
                        onClick = { if (enabled) onSelect(preset) },
                        enabled = enabled,
                        modifier = Modifier.weight(1f)
                            .fillMaxHeight()
                            .testTag("palette_${preset.id}")
                            .semantics { this.selected = active },
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) colors.primaryContainer else colors.surface,
                        border = BorderStroke(
                            if (active) 1.5.dp else 1.dp,
                            if (active) colors.primary else colors.outlineVariant,
                        ),
                    ) {
                        Row(
                            Modifier.heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier.size(30.dp)
                                    .clip(CircleShape)
                                    .background(swatchContainer)
                                    .border(2.dp, swatchPrimary, CircleShape),
                                Alignment.Center,
                            ) {
                                Box(Modifier.size(16.dp).clip(CircleShape).background(swatchPrimary), Alignment.Center) {
                                    if (active) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            null,
                                            Modifier.size(12.dp),
                                            tint = if (preset == ThemePreset.Dynamic) colors.onPrimary
                                            else BuiltinPalettes.scheme(preset, isDark).onPrimary,
                                        )
                                    }
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(preset.labelRes()),
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (!enabled) colors.onSurfaceVariant.copy(alpha = 0.6f)
                                    else if (active) colors.onPrimaryContainer else colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (preset == ThemePreset.Dynamic) {
                                    Text(
                                        stringResource(
                                            if (dynamicSupported) R.string.palette_dynamic_hint
                                            else R.string.palette_dynamic_unavailable
                                        ),
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
