@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.lijiahua1024.dsnative.ui

import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.lijiahua1024.dsnative.data.ChatStore
import io.github.lijiahua1024.dsnative.data.DebugLog
import io.github.lijiahua1024.dsnative.data.SettingsStore
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.theme.softShadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import io.github.lijiahua1024.dsnative.ui.sider.Sider
import io.github.lijiahua1024.dsnative.ui.session.SessionView
import io.github.lijiahua1024.dsnative.ui.settings.AndroidSettings
import io.github.lijiahua1024.dsnative.ui.settings.ApiKeyScreen
import kotlin.math.abs
import kotlin.math.max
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
    val apiKey by settings.apiKey.collectAsState()
    var nav by remember { mutableStateOf<NavState>(NavState.Chat) }

    
    val barView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(dark) {
        (barView.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, barView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            
            
            
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colors.bgBase.toArgb()))
        }
    }

    DsTheme(colors) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val baseDensity = LocalDensity.current
        val designDensity = if (constraints.maxWidth > 0 && constraints.maxHeight > 0) {
            min(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) / 360f
        } else baseDensity.density
        val contentFontScale = fontSizeSetting?.let { 1f + (it - 2) * 0.1f } ?: baseDensity.fontScale
        val contentDensity = Density(designDensity, fontScale = contentFontScale)
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides contentDensity) {
        
        
        
        if (apiKey == null) {
            Box(Modifier.fillMaxSize().background(DsTheme.colors.bgBase).statusBarsPadding()) {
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
        // 抽屉关闭态下，仅屏幕左边缘这一窄条起手唤出侧边栏；边缘外的横向拖拽归内容自身滚动。
        // 可横滚内容（宽图表 / 公式 / 代码 / 表格）虽登记为抽屉排除区，但边缘窄条内仍让位抽屉。
        val edgeTouchPx = with(density) { 24.dp.toPx() }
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
            DebugLog.log("drawer", "settleTo $t (start=$start)")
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

        
        var drawerBackActive by remember { mutableStateOf(false) }
        androidx.activity.compose.PredictiveBackHandler(enabled = nav == NavState.Chat && !searchExpanded && (drawerAtRestOpen || drawerBackActive)) { flow ->
            drawerBackActive = true
            try {
                flow.collect { ev -> progress = (1f - ev.progress).coerceIn(0f, 1f) }
                drawerBackActive = false
                settleTo(0f)
            } catch (e: kotlinx.coroutines.CancellationException) {
                drawerBackActive = false
                settleTo(1f)
                throw e
            }
        }

        val curFreePan by rememberUpdatedState(freePan)

        class Gesture {
            var downX = 0f; var downY = 0f
            var startedOpen = false
            var start = -1f 
            var current = 0f
            var cancelled = false
            var armed = false
            val samples = java.util.ArrayDeque<Pair<Float, Long>>()
        }
        DisposableEffect(Unit) {
            DrawerGestureBus.progressProbe = { progress }
            onDispose { DrawerGestureBus.progressProbe = null }
        }
        DisposableEffect(edgePx, nav) {
            val slopPx = 10f * density.density
            var g: Gesture? = null
            fun record(g: Gesture, x: Float, t: Long) {
                if (t <= g.samples.last().second) return
                g.samples.add(x to t)
                while (g.samples.size > 1 && t - g.samples.first().second > 60) g.samples.removeFirst()
            }
            fun evalMove(g: Gesture, x: Float, y: Float, t: Long) {
                record(g, x, t)
                val dx = x - g.downX
                val horizontal = abs(dx)
                if (g.start < 0f) {
                    val dy = abs(y - g.downY)
                    val canScrollVertically = !curFreePan || g.startedOpen
                    if (canScrollVertically && dy >= slopPx && dy > horizontal) {
                        g.cancelled = true
                        DebugLog.log("drawer", "reject h=${horizontal.toInt()} dy=${dy.toInt()}")
                        return
                    }
                    if (horizontal <= slopPx || (canScrollVertically && horizontal < dy)) return
                    settleJob?.cancel()
                    g.start = progress
                    if ((g.start <= 0.001f && dx < 0) || (g.start >= 0.999f && dx > 0)) {
                        g.start = -1f
                        return
                    }
                    if (!g.armed) {
                        g.armed = true
                        DrawerGestureBus.setConsuming(true)
                        DebugLog.log("drawer", "drag start x=${x.toInt()} startedOpen=${g.startedOpen}")
                    }
                }
                val distance = kotlin.math.sign(dx) * max(0f, horizontal - slopPx)
                g.current = (g.start + (1.075f * distance) / edgePx).coerceIn(0f, 1f)
                progress = g.current
                DrawerGestureBus.trace.add(Triple(t, x, g.current))
            }
            DrawerGestureBus.handler = handler@{ ev ->
                if (ev.actionMasked != android.view.MotionEvent.ACTION_MOVE) {
                    DebugLog.log("drawer", "action=${ev.actionMasked} x=${ev.x.toInt()} y=${ev.y.toInt()} nav=$nav blocked=${DrawerGestureBus.isBlocked()}")
                }
                if (nav != NavState.Chat || DrawerGestureBus.isBlocked()) {
                    val active = g
                    if (active != null && active.start >= 0f) settleTo(if (active.startedOpen) 1f else 0f)
                    DrawerGestureBus.setConsuming(false)
                    g = null
                    return@handler
                }
                var cur = g
                if (cur == null) {
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                        // 排除区（可横滚的宽图表 / 公式 / 代码 / 表格）：抽屉关闭时，仅边缘窄条内起手
                        // 仍由抽屉接管，边缘外才让位给内容自身横滚；抽屉打开后右滑关闭不受排除限制。
                        val excluded = DrawerGestureBus.inExcludedZone(ev.x, ev.y)
                        val closedAtRest = progress < 0.999f
                        val onEdge = ev.x <= edgeTouchPx
                        if (drawerSkipContentGesture(excluded, closedAtRest, onEdge)) return@handler
                        cur = Gesture()
                        g = cur
                        DrawerGestureBus.trace.clear()
                        cur.downX = ev.x; cur.downY = ev.y
                        cur.startedOpen = progress >= 0.999f
                        cur.samples.add(ev.x to ev.eventTime)
                    } else return@handler
                }
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_MOVE,
                    android.view.MotionEvent.ACTION_UP -> {
                        for (i in 0 until ev.historySize) {
                            evalMove(cur, ev.getHistoricalX(i), ev.getHistoricalY(i), ev.getHistoricalEventTime(i))
                            if (cur.cancelled) break
                        }
                        if (!cur.cancelled) evalMove(cur, ev.x, ev.y, ev.eventTime)
                        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) {
                            if (cur.start >= 0f) {
                                val now = ev.eventTime
                                val first = cur.samples.first()
                                val last = cur.samples.last()
                                val velocity = if (first != last && now - last.second < 56)
                                    (last.first - first.first) / (last.second - first.second) else 0f
                                val flick = abs(velocity) >= 0.28f * density.density
                                val dragSpan = abs(cur.current - cur.start)
                                val open = when {
                                    cur.cancelled -> cur.startedOpen
                                    dragSpan < 0.08f -> cur.startedOpen
                                    flick -> velocity > 0
                                    else -> cur.current >= 0.5f
                                }
                                DebugLog.log("drawer", "up current=${"%.2f".format(cur.current)} start=${"%.2f".format(cur.start)} cancelled=${cur.cancelled} span=${"%.2f".format(dragSpan)} flick=$flick vel=${"%.2f".format(velocity)} open=$open")
                                settleTo(if (open) 1f else 0f)
                            }
                            DrawerGestureBus.setConsuming(false)
                            g = null
                        }
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> {
                        DebugLog.log("drawer", "cancel start=${"%.2f".format(cur.start)} current=${"%.2f".format(cur.current)}")
                        if (cur.start >= 0f) settleTo(if (cur.startedOpen) 1f else 0f)
                        DrawerGestureBus.setConsuming(false)
                        g = null
                    }
                }
            }
            onDispose {
                DrawerGestureBus.handler = null
                DrawerGestureBus.setConsuming(false)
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




object ScrollProbe {
    @Volatile var chat = 0f
    @Volatile var sider = 0f
}

class ScrollTracker(val name: String) : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    @Volatile private var pre = 0f
    override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
        pre = available.y
        return androidx.compose.ui.geometry.Offset.Zero
    }
    override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
        val used = pre - available.y
        if (name == "chat") ScrollProbe.chat += used else ScrollProbe.sider += used
        return androidx.compose.ui.geometry.Offset.Zero
    }
}



/**
 * 抽屉手势是否让位给内容自身滚动：
 * 仅当命中排除区（可横滚的宽图表 / 公式 / 代码 / 表格）、抽屉处于关闭态、且起手不在
 * 屏幕左边缘窄条内时，才放弃抽屉手势交内容横滚；边缘内起手或抽屉打开后右滑关闭，
 * 仍由抽屉手势接管。抽成纯函数便于在 JVM 单测里固化判定矩阵。
 */
internal fun drawerSkipContentGesture(excluded: Boolean, closedAtRest: Boolean, onEdge: Boolean): Boolean =
    excluded && closedAtRest && !onEdge

object DrawerGestureBus {
    var handler: ((android.view.MotionEvent) -> Unit)? = null
    @Volatile var lastDownAt = -1L
    @Volatile var lastDownX = -1f
    @Volatile var progressProbe: (() -> Float)? = null
    val trace = java.util.concurrent.CopyOnWriteArrayList<Triple<Long, Float, Float>>()
    private val blockers = java.util.Collections.synchronizedSet(mutableSetOf<Any>())
    private val excludeNodes = java.util.concurrent.ConcurrentHashMap<Any, androidx.compose.ui.layout.LayoutCoordinates>()

    fun addBlocker(key: Any) { blockers.add(key) }
    fun removeBlocker(key: Any) { blockers.remove(key) }
    fun isBlocked(): Boolean = blockers.isNotEmpty()

    // 当前指针是否已被抽屉手势接管。接管后 MOVE/UP 不再下发下层 Compose，
    // 避免聊天列表被带动滚动、条目按压高亮残留或误触发点击。
    @Volatile private var consuming = false
    fun setConsuming(value: Boolean) { consuming = value }
    fun isConsuming(): Boolean = consuming
    fun setExcludeNode(key: Any, coords: androidx.compose.ui.layout.LayoutCoordinates) { excludeNodes[key] = coords }
    fun removeExcludeZone(key: Any) { excludeNodes.remove(key) }
    fun inExcludedZone(x: Float, y: Float): Boolean =
        excludeNodes.values.any { coords ->
            if (!coords.isAttached) return@any false
            val it = coords.boundsInWindow()
            x in it.left..it.right && y in it.top..it.bottom
        }

    fun dispatch(ev: android.view.MotionEvent) {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            lastDownAt = ev.eventTime; lastDownX = ev.x
        }
        handler?.invoke(ev)
    }
}

@Composable
fun DrawerGestureBlocker(active: Boolean) {
    val key = remember { Any() }
    DisposableEffect(active) {
        if (active) DrawerGestureBus.addBlocker(key) else DrawerGestureBus.removeBlocker(key)
        onDispose { DrawerGestureBus.removeBlocker(key) }
    }
}

@Composable
fun Modifier.excludeFromDrawerGesture(): Modifier {
    val key = remember { Any() }
    DisposableEffect(Unit) {
        onDispose { DrawerGestureBus.removeExcludeZone(key) }
    }
    return this.onPlaced { coords ->
        if (coords.isAttached) DrawerGestureBus.setExcludeNode(key, coords)
        else DrawerGestureBus.removeExcludeZone(key)
    }
}
