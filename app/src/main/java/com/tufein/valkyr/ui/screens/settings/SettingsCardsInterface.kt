package com.tufein.valkyr.ui.screens.settings

import androidx.compose.ui.Modifier
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tufein.valkyr.R
import com.tufein.valkyr.ui.components.ActionPill
import com.tufein.valkyr.ui.components.ActionTone
import com.tufein.valkyr.ui.secondscreen.SecondScreenLauncher
import com.tufein.valkyr.ui.screens.sources.components.ConfirmDialog
import com.tufein.valkyr.util.ToastUtil
import com.tufein.valkyr.ui.components.NavChevron
import com.tufein.valkyr.ui.navigation.NavRoutes
import com.tufein.valkyr.ui.screens.home.labelRes
import com.tufein.valkyr.ui.screens.search.SEARCH_ALL_ROUTE
import com.tufein.valkyr.ui.screens.settings.covers.CoverSourcesRow
import com.tufein.valkyr.util.ManualSource
import com.tufein.valkyr.util.SettingKeys
import com.tufein.valkyr.util.SettingsLayout
import com.tufein.valkyr.util.LibraryBrowse

/** The rows of the Tools card (see [SettingsLayout.groups] for their order). */
internal fun SettingsEnv.toolsCardRows(): List<SettingsRow> = listOf(
    SettingsRow(key = SettingKeys.TOOLS) {
        SettingRow(
            icon = R.drawable.ic_build,
            title = stringResource(R.string.settings_tools),
            hint = stringResource(R.string.settings_tools_hint),
            onClick = { navController.navigate(NavRoutes.Tools.route) },
        ) { NavChevron() }
    },
    SettingsRow(key = SettingKeys.SEARCH_ALL) {
        SettingRow(
            icon = R.drawable.ic_search,
            title = stringResource(R.string.find8_settings_row),
            hint = stringResource(R.string.find8_hint),
            onClick = { navController.navigate(SEARCH_ALL_ROUTE) { launchSingleTop = true } },
        ) { NavChevron() }
    }
)

/** The rows of the Look card (see [SettingsLayout.groups] for their order). */
internal fun SettingsEnv.lookCardRows(): List<SettingsRow> = listOf(
    SettingsRow(key = SettingKeys.THEME) {
        SettingRow(
            icon = R.drawable.ic_dark_mode,
            title = stringResource(R.string.settings_theme),
            about = stringResource(R.string.v106_about_theme),
            hint = stringResource(R.string.settings_theme_hint),
            onClick = { cycleTheme(1) },
            onAdjust = { cycleTheme(it) }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SettingsStepper(themeLabel, onDecrement = { cycleTheme(-1) }, onIncrement = { cycleTheme(1) })
                ActionPill(stringResource(R.string.themeprev62_open), { dialogs.showThemePreviews = true }, icon = R.drawable.ic_visibility)
            }
        }
    },
    SettingsRow(key = SettingKeys.LANGUAGE) {
        SettingRow(
            icon = R.drawable.ic_language,
            title = stringResource(R.string.settings_language),
            about = stringResource(R.string.v106_about_language),
            hint = stringResource(R.string.settings_language_hint),
            onClick = { cycleLanguage(1) },
            onAdjust = { cycleLanguage(it) }
        ) {
            SettingsStepper(stringResource(appLanguage.label), onDecrement = { cycleLanguage(-1) }, onIncrement = { cycleLanguage(1) })
        }
    },
    SettingsRow(key = SettingKeys.TEXT_SIZE) {
        SettingRow(
            icon = R.drawable.ic_text_size,
            title = stringResource(R.string.settings_text_size),
            hint = stringResource(R.string.settings_text_size_hint),
            onClick = { extra.shiftTextSize(context, 1) },
            onAdjust = { extra.shiftTextSize(context, it) }
        ) {
            SettingsStepper("${appPrefs.textSize} %", onDecrement = { extra.shiftTextSize(context, -1) }, onIncrement = { extra.shiftTextSize(context, 1) })
        }
    },
    SettingsRow(key = SettingKeys.ACCENT) {
        SettingRow(
            icon = R.drawable.ic_colorize,
            title = stringResource(R.string.settings43_accent),
            hint = stringResource(R.string.settings43_accent_hint),
            onClick = { cycleAccent(1) },
            onAdjust = { cycleAccent(it) }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(accentName(ui.accent)), modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AccentSwatch(ui.accent, if (isLandscape) 24.dp else 32.dp, onClick = { dialogs.showAccentDialog = true })
                ActionPill(stringResource(R.string.settings_change), { dialogs.showAccentDialog = true }, icon = R.drawable.ic_edit)
            }
        }
    },
    SettingsRow(key = SettingKeys.BOLD_FOCUS) {
        SettingRow(
            icon = R.drawable.ic_center_focus_strong,
            title = stringResource(R.string.settings_bold_focus),
            hint = stringResource(R.string.settings_bold_focus_hint),
            onClick = { extra.setBoldFocus(context, !appPrefs.boldFocus) },
            onAdjust = { extra.setBoldFocus(context, it > 0) }
        ) { ThemedSwitch(appPrefs.boldFocus) { extra.setBoldFocus(context, it) } }
    },
    SettingsRow(key = SettingKeys.A11Y_PALETTE) {
        SettingRow(
            icon = R.drawable.ic_palette,
            title = stringResource(R.string.v90_a11y_palette),
            hint = stringResource(R.string.v90_a11y_palette_hint),
            onClick = { extra.setAccessiblePalette(context, !appPrefs.accessiblePalette) },
            onAdjust = { extra.setAccessiblePalette(context, it > 0) }
        ) { ThemedSwitch(appPrefs.accessiblePalette) { extra.setAccessiblePalette(context, it) } }
    },
    SettingsRow(key = SettingKeys.ANIMATIONS) {
        SettingRow(
            icon = R.drawable.ic_animation,
            title = stringResource(R.string.settings_v5_animations),
            hint = stringResource(R.string.settings_v5_animations_hint),
            onClick = { extra.setAnimations(context, !look.animations) },
            onAdjust = { extra.setAnimations(context, it > 0) }
        ) { ThemedSwitch(look.animations) { extra.setAnimations(context, it) } }
    },
    SettingsRow(key = SettingKeys.GLOW) {
        SettingRow(
            icon = R.drawable.ic_blur_on,
            title = stringResource(R.string.settings_v5_glow),
            hint = stringResource(R.string.settings43_glow_hint),
            onClick = { extra.setGlow(context, !look.glow) },
            onAdjust = { extra.setGlow(context, it > 0) }
        ) { ThemedSwitch(look.glow) { extra.setGlow(context, it) } }
    },
    SettingsRow(key = SettingKeys.COMPACT) {
        SettingRow(
            icon = R.drawable.ic_list,
            title = stringResource(R.string.disc6_compact_title),
            hint = stringResource(R.string.disc6_compact_hint),
            onClick = { extra.setCompactLists(context, !look.compactLists) },
            onAdjust = { extra.setCompactLists(context, it > 0) }
        ) { ThemedSwitch(look.compactLists) { extra.setCompactLists(context, it) } }
    }
)

/** The rows of the Controls card (see [SettingsLayout.groups] for their order). */
internal fun SettingsEnv.controlsCardRows(): List<SettingsRow> = listOf(
    SettingsRow(key = SettingKeys.GAMEPAD_LAYOUT) {
        SettingRow(
            icon = R.drawable.ic_gamepad,
            title = stringResource(R.string.settings_gamepad_layout),
            hint = stringResource(R.string.settings_gamepad_layout_hint),
            onClick = { cycleGamepadLayout(1) },
            onAdjust = { cycleGamepadLayout(it) }
        ) {
            SettingsStepper(
                stringResource(ui.gamepadLayout.labelRes),
                onDecrement = { cycleGamepadLayout(-1) },
                onIncrement = { cycleGamepadLayout(1) }
            )
        }
    },
    SettingsRow(key = SettingKeys.SWAP_BUTTONS) {
        SettingRow(
            icon = R.drawable.ic_swap_horiz,
            title = stringResource(R.string.settings_swap_face_buttons),
            hint = stringResource(R.string.settings_swap_face_buttons_hint),
            onClick = { viewModel.onSwapFaceButtonsChanged(context, !ui.swapFaceButtons) },
            onAdjust = { viewModel.onSwapFaceButtonsChanged(context, it > 0) }
        ) {
            ThemedSwitch(ui.swapFaceButtons) { viewModel.onSwapFaceButtonsChanged(context, it) }
        }
    },
    SettingsRow(key = SettingKeys.SECOND_SCREEN) {
        SettingRow(
            icon = R.drawable.ic_tv,
            title = stringResource(R.string.settings_second_screen),
            hint = stringResource(R.string.settings_second_screen_hint),
            onClick = { extra.setSecondScreen(context, !appPrefs.secondScreen) },
            onAdjust = { extra.setSecondScreen(context, it > 0) }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Only where the system lists another display (a dual-screen handheld); a single screen sees no change.
                if (remember(context) { SecondScreenLauncher.targetDisplayId(context) != null }) {
                    ActionPill(stringResource(R.string.dual60_open_here), {
                        if (!SecondScreenLauncher.launch(context)) ToastUtil.showInfo(context, context.getString(R.string.dual60_open_failed))
                    })
                }
                ThemedSwitch(appPrefs.secondScreen) { extra.setSecondScreen(context, it) }
            }
        }
    },
    SettingsRow(key = SettingKeys.TV_MODE) { TvModeSettingRow() }
)

/** The rows of the Library card (see [SettingsLayout.groups] for their order). */
internal fun SettingsEnv.libraryCardRows(): List<SettingsRow> = listOf(
    SettingsRow(key = SettingKeys.START_VIEW) {
        // Only the views the Library tab offers with a game page to open (all four); a stepper walks through them.
        val views = LibraryBrowse.availableViews(true)
        fun shift(by: Int) = extra.setStartView(context, views[(views.indexOf(look.startView).coerceAtLeast(0) + by + views.size) % views.size])
        SettingRow(
            icon = R.drawable.ic_dashboard,
            title = stringResource(R.string.home60_start_view),
            hint = stringResource(R.string.home60_start_view_hint),
            onClick = { shift(1) },
            onAdjust = { shift(it) }
        ) {
            SettingsStepper(
                stringResource(look.startView.labelRes()),
                onDecrement = { shift(-1) },
                onIncrement = { shift(1) }
            )
        }
    },
    SettingsRow(key = SettingKeys.LIST_COVERS) {
        SettingRow(
            icon = R.drawable.ic_image,
            title = stringResource(R.string.settings_v5_list_covers),
            hint = stringResource(R.string.settings_v5_list_covers_hint),
            onClick = { extra.setListCovers(context, !look.listCovers) },
            onAdjust = { extra.setListCovers(context, it > 0) }
        ) { ThemedSwitch(look.listCovers) { extra.setListCovers(context, it) } }
    },
    SettingsRow(key = SettingKeys.COVERS_RETRY) {
        CoverSourcesRow(onOpen = { navController.navigate(NavRoutes.CoverSources.route) })
    },
    SettingsRow(key = SettingKeys.MAX_RESULTS) {
        SettingRow(
            icon = R.drawable.ic_format_list_numbered,
            title = stringResource(R.string.settings_max_results),
            hint = stringResource(R.string.settings_max_results_hint),
            onClick = { adjustMaxSearchResults(1) },
            onAdjust = { adjustMaxSearchResults(it) }
        ) {
            SettingsStepper(
                if (ui.maxSearchResults <= 0) stringResource(R.string.settings_unlimited) else ui.maxSearchResults.toString(),
                onDecrement = { adjustMaxSearchResults(-1) },
                onIncrement = { adjustMaxSearchResults(1) }
            )
        }
    },
    SettingsRow(key = SettingKeys.FAVORITE_LANGUAGES) {
        SettingRow(
            icon = R.drawable.ic_translate,
            title = stringResource(R.string.settings43_favorite_languages),
            about = stringResource(R.string.v106_about_fav_languages),
            hint = ui.favoriteLanguages.sorted().joinToString(" · ")
                .ifBlank { stringResource(R.string.settings_favorite_languages_hint) },
            onClick = { dialogs.showLanguagesDialog = true }
        ) {
            ActionPill(stringResource(R.string.settings_change), { dialogs.showLanguagesDialog = true }, icon = R.drawable.ic_edit)
        }
    },
    SettingsRow(key = SettingKeys.VERSION_PREF) {
        VersionPreferenceRow(onOpen = { navController.navigate(NavRoutes.VersionPreference.route) })
    },
    SettingsRow(key = SettingKeys.RECENT_MENU) { RecentGamesMenuSettingRow() },
    SettingsRow(key = SettingKeys.MANUALS_SOURCES) {
        val vm: ManualSettingsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
        val m by vm.ui.collectAsStateWithLifecycle()
        SettingRow(
            icon = R.drawable.ic_cloud_sync,
            title = stringResource(R.string.man77_setting_sources),
            hint = stringResource(R.string.man77_setting_sources_hint),
            onClick = { vm.setSource(ManualSource.ROMM, ManualSource.ROMM !in m.sources) }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(ManualSource.ROMM, ManualSource.SCREENSCRAPER, ManualSource.ARCHIVE).forEach { source ->
                    val on = source in m.sources
                    ActionPill(
                        label = stringResource(when (source) {
                            ManualSource.ROMM -> R.string.man77_romm
                            ManualSource.SCREENSCRAPER -> R.string.man77_screenscraper
                            else -> R.string.man77_archive
                        }),
                        onClick = { vm.setSource(source, !on) },
                        tone = if (on) ActionTone.Accent else ActionTone.Neutral
                    )
                }
            }
        }
    },
    SettingsRow(key = SettingKeys.MANUALS_WITH_GAME) {
        val vm: ManualSettingsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
        val m by vm.ui.collectAsStateWithLifecycle()
        SettingRow(
            icon = R.drawable.ic_description,
            title = stringResource(R.string.man60_setting_with_game),
            hint = stringResource(R.string.man60_setting_with_game_hint),
            onClick = { vm.setWithGame(!m.withGame) },
            onAdjust = { vm.setWithGame(it > 0) }
        ) { ThemedSwitch(m.withGame) { vm.setWithGame(it) } }
    },
    SettingsRow(key = SettingKeys.MANUALS_CAP) {
        val vm: ManualSettingsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
        val m by vm.ui.collectAsStateWithLifecycle()
        SettingRow(
            icon = R.drawable.ic_storage,
            title = stringResource(R.string.man60_setting_cap),
            hint = stringResource(R.string.man60_setting_cap_hint),
            onClick = { vm.stepCap(1) },
            onAdjust = { vm.stepCap(it) }
        ) {
            SettingsStepper(
                if (m.capMb >= 1000) "${m.capMb / 1000} GB" else "${m.capMb} MB",
                onDecrement = { vm.stepCap(-1) }, onIncrement = { vm.stepCap(1) }
            )
        }
    },
    SettingsRow(key = SettingKeys.MANUALS_REMOVE_ALL) {
        val vm: ManualSettingsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
        val m by vm.ui.collectAsStateWithLifecycle()
        if (m.usedBytes > 0) {
            var confirm by remember { mutableStateOf(false) }
            SettingRow(
                icon = R.drawable.ic_trash,
                title = stringResource(R.string.man60_setting_remove_all),
                hint = stringResource(R.string.man60_setting_remove_all_hint, Formatter.formatShortFileSize(context, m.usedBytes)),
                onClick = { confirm = true }
            ) {
                ActionPill(
                    stringResource(R.string.man60_setting_remove_all),
                    { confirm = true },
                    icon = R.drawable.ic_trash,
                    tone = ActionTone.Danger
                )
            }
            if (confirm) ConfirmDialog(
                title = stringResource(R.string.man60_setting_remove_all),
                message = stringResource(R.string.confirm_destructive_message),
                confirmText = stringResource(R.string.dialog_delete),
                onConfirm = { vm.removeAll() },
                onDismiss = { confirm = false },
                icon = R.drawable.ic_trash,
                destructive = true
            )
        }
    },
    SettingsRow(key = SettingKeys.PLAY_REMINDER) {
        val vm: PlayReminderViewModel = androidx.hilt.navigation.compose.hiltViewModel()
        val minutes by vm.minutes.collectAsStateWithLifecycle()
        fun step(delta: Int) {
            vm.step(delta)
            // Android 13+ asks before the reminder may be shown.
            if (delta > 0 && minutes == 0) askNotificationPermission()
        }
        SettingRow(
            icon = R.drawable.ic_timer,
            title = stringResource(R.string.v101_setting),
            hint = stringResource(R.string.v101_setting_hint),
            onClick = { step(1) },
            onAdjust = { step(it) }
        ) {
            SettingsStepper(
                if (minutes <= 0) stringResource(R.string.v101_off)
                else if (minutes < 60) stringResource(R.string.v101_minutes_only, minutes)
                else stringResource(R.string.v101_play_time, minutes / 60, minutes % 60),
                onDecrement = { step(-1) }, onIncrement = { step(1) }
            )
        }
    },
    SettingsRow(key = SettingKeys.PROFILES) {
        SettingRow(
            icon = R.drawable.ic_account,
            title = stringResource(R.string.settings_profiles),
            about = stringResource(R.string.v106_about_profiles),
            hint = activeProfileName?.let { stringResource(R.string.settings_profiles_active, it) } ?: stringResource(R.string.settings_profiles_hint),
            onClick = { navController.navigate(NavRoutes.Profiles.route) },
        ) { NavChevron() }
    }
)
