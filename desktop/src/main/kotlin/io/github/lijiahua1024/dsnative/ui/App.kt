@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.lijiahua1024.dsnative.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lijiahua1024.dsnative.data.ChatStore

import io.github.lijiahua1024.dsnative.data.SettingsStore
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import io.github.lijiahua1024.dsnative.ui.sider.Sider
import io.github.lijiahua1024.dsnative.ui.session.SessionView
import io.github.lijiahua1024.dsnative.ui.settings.AndroidSettings
import io.github.lijiahua1024.dsnative.ui.settings.ApiKeyScreen
import kotlin.math.min





@Composable
fun App(settings: SettingsStore, chatStore: ChatStore) {
    val themePref by settings.themePreference.collectAsState()
    io.github.lijiahua1024.dsnative.theme.Strings.locale = settings.localePreference.collectAsState().value
    val dark = when (themePref) {
        io.github.lijiahua1024.dsnative.data.ThemePreference.LIGHT -> false
        io.github.lijiahua1024.dsnative.data.ThemePreference.DARK -> true
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    val colors = if (dark) io.github.lijiahua1024.dsnative.theme.DarkColors else io.github.lijiahua1024.dsnative.theme.LightColors
    val fontSizeSetting by settings.fontSize.collectAsState()
    val fontFamilyPref by settings.fontFamily.collectAsState()
    val bodyFamily = io.github.lijiahua1024.dsnative.theme.bodyFontFamily(fontFamilyPref)
    val monoFamily = io.github.lijiahua1024.dsnative.theme.monoFontFamily(fontFamilyPref)
    val apiKey by settings.apiKey.collectAsState()
    var nav by remember { mutableStateOf<NavState>(NavState.Chat) }

    // 桌面无 Activity window 状态栏/导航栏，系统栏外观与背景色设置整段摘除。

    DsTheme(colors, bodyFamily = bodyFamily, monoFamily = monoFamily) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val baseDensity = LocalDensity.current
        val designDensity = if (constraints.maxWidth > 0 && constraints.maxHeight > 0) {
            min(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) / 360f
        } else baseDensity.density
        val contentFontScale = fontSizeSetting?.let { 1f + (it - 2) * 0.1f } ?: baseDensity.fontScale
        val contentDensity = Density(designDensity, fontScale = contentFontScale)
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides contentDensity) {
        
        
        
        if (apiKey == null) {
            Box(Modifier.fillMaxSize().background(DsTheme.colors.bgBase)) {
                ApiKeyScreen(settings)
            }
            return@CompositionLocalProvider
        }
        val newChatRequests by chatStore.newChatRequests.collectAsState()
        var coldStartWelcome by remember { mutableStateOf(true) }
        LaunchedEffect(newChatRequests) { coldStartWelcome = newChatRequests == 0 }
        val isCurrentSessionEmpty by remember(chatStore) {
            combine(chatStore.activeId, chatStore.sessionCache) { id, cache ->
                cache[id]?.let { io.github.lijiahua1024.dsnative.data.visibleMessages(it).isNotEmpty() } != true
            }.distinctUntilChanged()
        }.collectAsState(initial = true)
        val freePan = nav == NavState.Chat && isCurrentSessionEmpty
        Box(Modifier.fillMaxSize().background(DsTheme.colors.bgBase)) {
            val settingsScope = rememberCoroutineScope()
            val settingsCtrl = remember {
                TwoPhaseController(if (nav == NavState.Settings) "settings" else "chat", settingsScope) { settled ->
                    if (settled == "chat" && nav == NavState.Settings) nav = NavState.Chat
                }
            }
            LaunchedEffect(nav) {
                if (nav == NavState.Settings && settingsCtrl.current != "settings") {
                    settingsCtrl.navigate("settings", isForward = true)
                } else if (nav == NavState.Chat && settingsCtrl.current != "chat" && !settingsCtrl.interactiveSeek) {
                    settingsCtrl.navigate("chat", isForward = false)
                }
            }
            val settingsMounted = settingsCtrl.current == "settings" || settingsCtrl.outgoing == "settings"
            val collapseDrawerBehindSettings = settingsCtrl.current == "settings" && settingsCtrl.outgoing == null
            val chatAlphaProvider = remember(settingsCtrl) { { settingsCtrl.layerAlpha("chat") } }
            val chatShiftDpProvider = remember(settingsCtrl) { { settingsCtrl.layerShiftDp("chat") } }
            val settingsBgAlphaProvider = remember(settingsCtrl) { { settingsCtrl.overlayBgAlpha("settings") } }
            val settingsAlphaProvider = remember(settingsCtrl) { { settingsCtrl.layerAlpha("settings") } }
            val settingsShiftDpProvider = remember(settingsCtrl) { { settingsCtrl.layerShiftDp("settings") } }
            BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {
                if (settingsMounted) {
                    alpha = chatAlphaProvider()
                    translationX = with(contentDensity) { chatShiftDpProvider().dp.toPx() }
                } else {
                    alpha = 1f
                    translationX = 0f
                }
            }) {
                val wideLayout = maxWidth >= 768.dp
                val siderCollapsed by settings.siderCollapsed.collectAsState()
                if (wideLayout) {
                    Row(Modifier.fillMaxSize()) {
                        if (!siderCollapsed) {
                            Box(
                                Modifier.width(260.dp)
                                    .fillMaxHeight()
                                    .background(DsTheme.colors.sidebarFill),
                            ) {
                                Sider(
                                    settings = settings,
                                    chatStore = chatStore,
                                    onNavigateSettings = { nav = NavState.Settings },
                                    onClose = {},
                                    isWideLayout = true,
                                    onCollapseWide = { settings.setSiderCollapsed(true) },
                                )
                            }
                            Box(
                                Modifier.width(1.dp)
                                    .fillMaxHeight()
                                    .background(DsTheme.colors.borderL1),
                            )
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            SessionView(
                                settings,
                                chatStore,
                                onOpenDrawer = { settings.setSiderCollapsed(false) },
                                onOpenSettings = { nav = NavState.Settings },
                                coldStartWelcome = coldStartWelcome,
                                greetingIdentity = newChatRequests,
                                showMenuButton = siderCollapsed,
                                isWideCollapsed = siderCollapsed,
                            )
                            io.github.lijiahua1024.dsnative.ui.session.DsToastHost()
                        }
                    }
                } else {
                    var drawerSearchExpanded by remember { mutableStateOf(false) }
                    DrawerFrame(
                        nav = nav,
                        dark = dark,
                        freePan = freePan,
                        closeImmediately = false,
                        collapseBehindOverlay = collapseDrawerBehindSettings,
                        searchExpanded = drawerSearchExpanded,
                        onCollapseSearch = { drawerSearchExpanded = false },
                        onNavigate = { nav = it },
                        siderContent = { close ->
                            Sider(settings, chatStore,
                                onNavigateSettings = {
                                    drawerSearchExpanded = false
                                    nav = NavState.Settings
                                },
                                onClose = {
                                    drawerSearchExpanded = false
                                    close()
                                },
                                searchExpanded = drawerSearchExpanded,
                                onSearchExpandedChange = { drawerSearchExpanded = it })
                        },
                    ) { open ->
                        SessionView(
                            settings,
                            chatStore,
                            onOpenDrawer = open,
                            onOpenSettings = { nav = NavState.Settings },
                            coldStartWelcome = coldStartWelcome,
                            greetingIdentity = newChatRequests,
                        )
                    }
                }
            }
            if (settingsMounted) {
                AndroidSettings(
                    settings = settings,
                    chatStore = chatStore,
                    bgAlpha = settingsBgAlphaProvider,
                    contentAlpha = settingsAlphaProvider,
                    contentShiftDp = settingsShiftDpProvider,
                    onRootBackProgress = { settingsCtrl.beginBackSeek("chat", it) },
                    onRootBackCommit = { settingsCtrl.commitBackSeek("chat") },
                    onRootBackCancel = { settingsCtrl.cancelBackSeek() },
                    onBack = { nav = NavState.Chat },
                )
                io.github.lijiahua1024.dsnative.ui.session.DsToastHost()
            }
        }
        }
        }
    }
}

@Composable
fun DrawerFrame(
    nav: NavState,
    dark: Boolean,
    freePan: Boolean,
    closeImmediately: Boolean = false,
    collapseBehindOverlay: Boolean = false,
    searchExpanded: Boolean = false,
    onCollapseSearch: () -> Unit = {},
    onNavigate: (NavState) -> Unit,
    siderContent: @Composable (close: () -> Unit) -> Unit,
    mainContent: @Composable (open: () -> Unit) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = constraints.maxWidth.toFloat()
        val drawerWidthPx = with(density) { min(widthPx * 0.80f, 360.dp.toPx()) }
        val edgePx = with(density) { min(drawerWidthPx + 9.dp.toPx(), widthPx - 63.dp.toPx()) }
        var progress by remember { mutableFloatStateOf(0f) }
        val drawerVisible by remember { derivedStateOf { progress > 0f } }
        val drawerPastHalf by remember { derivedStateOf { progress > 0.5f } }
        val drawerAtRestOpen by remember { derivedStateOf { progress >= 0.999f } }
        var siderWarmed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            kotlinx.coroutines.yield()
            siderWarmed = true
        }
        val searchFrac by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (searchExpanded && drawerPastHalf) 1f else 0f,
            animationSpec = androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            label = "drawerSearchExpand",
        )
        val curSearchExpanded by rememberUpdatedState(searchExpanded)
        val curOnCollapseSearch by rememberUpdatedState(onCollapseSearch)
        LaunchedEffect(Unit) {
            snapshotFlow { progress <= 0.001f && curSearchExpanded }
                .distinctUntilChanged()
                .collect { if (it) curOnCollapseSearch() }
        }
        
        val settleScope = rememberCoroutineScope()
        val settleEasing = androidx.compose.animation.core.CubicBezierEasing(0.18f, 0.23f, 0.32f, 1f)
        var settleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

        fun settleTo(target: Float) {
            val t = target.coerceIn(0f, 1f)
            val start = progress
            settleJob?.cancel()
            if (kotlin.math.abs(t - start) < 0.001f) { progress = t; return }
            settleJob = settleScope.launch {
                androidx.compose.animation.core.animate(
                    initialValue = start, targetValue = t,
                    animationSpec = androidx.compose.animation.core.tween(160, easing = settleEasing),
                ) { v, _ -> progress = v }
            }
        }

        LaunchedEffect(collapseBehindOverlay) {
            if (collapseBehindOverlay && progress > 0f) {
                settleJob?.cancel()
                progress = 0f
            }
        }

        

        Box(Modifier.fillMaxSize()) {
            val activeDrawerWidthPx = drawerWidthPx + (widthPx - drawerWidthPx) * searchFrac
            
            
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val p = progress
                    if (p > 0f && p < 1f) drawRect(Color.Black, alpha = 0.21f * (1f - p))
                }
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(DsTheme.colors.sidebarFill)
            ) {
                Box(
                    Modifier.width(with(density) { activeDrawerWidthPx.toDp() }).fillMaxSize()
                        .graphicsLayer { translationX = -activeDrawerWidthPx * (1f - progress) }
                ) {
                    if (siderWarmed || drawerVisible) {
                        siderContent {
                            if (closeImmediately) {
                                settleJob?.cancel()
                                progress = 0f
                            } else {
                                settleTo(0f)
                            }
                        }
                    }
                }
            }
            
            
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progress
                        val mainOffsetX = (edgePx * (1f - searchFrac) + widthPx * searchFrac) * p
                        translationX = mainOffsetX
                    }
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            
                            
                            val open = progress > 0.5f
                            shape = if (open)
                                androidx.compose.foundation.shape.RoundedCornerShape(36.dp)
                            else RectangleShape
                            clip = open
                        }
                        .background(DsTheme.colors.bgBase)
                ) {
                    mainContent { settleTo(1f) }
                    io.github.lijiahua1024.dsnative.ui.session.DsToastHost()
                    if (drawerVisible) {
                        
                        Box(Modifier.fillMaxSize()
                            .graphicsLayer { alpha = 0.7f * progress }
                            .background(if (dark) Color(0xFF232324) else DsTheme.colors.bgBase)
                            .semantics { contentDescription = Strings.get("collapseSiderbarButton") }
                            .pointerInput(Unit) {
                                detectTapGestures { settleTo(0f) }
                            })
                    }
                }
            }
        }
    }
}
