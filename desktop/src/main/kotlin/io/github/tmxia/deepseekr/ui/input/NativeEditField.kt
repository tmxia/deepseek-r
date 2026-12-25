package io.github.tmxia.deepseekr.ui.input

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collect
import java.awt.Font as AwtFont
import java.awt.FontMetrics as AwtFontMetrics
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Insets
import java.awt.RenderingHints
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.geom.Rectangle2D
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.undo.UndoManager
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/**
 * 超过该字符数改用 AWT 内核（Swing 的 WrappedPlainView 按段落增量重排 + 损伤区域重绘，
 * 几十万字符打字仍跟手）；未超过继续走 Compose 输入框，观感与行为完全不变。
 * 进出阈值不同（迟滞）：避免在阈值附近逐字增删时来回换内核、丢光标。
 */
private const val SWING_ENTER_CHARS = 10_000
private const val SWING_EXIT_CHARS = 4_000

/** 内核切换后把焦点交回新控件的判定窗口（用户刚粘贴/刚打完字，光标不能丢）。 */
private const val FOCUS_CARRY_MS = 1_500L

/**
 * 编辑框桌面复刻。两个内核按草稿长度切换：
 *
 * - 常规草稿走 Compose [TextFieldState] 状态重载，保持原观感（字号/行高/提示/选择色）。
 * - 超长草稿走 AWT [JTextArea]：Compose 文本框每次击键都按新文本重跑整篇排版
 *   （换行 + 字形排布），成本随文本长度线性增长，几十 KB 时单帧测量到几十毫秒，
 *   表现为打字迟钝；AWT 的 WrappedPlainView 只重排变更段落、按损伤区域重绘，
 *   打字成本与全文长度基本无关。
 *
 * 两个内核共用同一对外契约：外部受控文本回填（光标落末尾）、焦点回调、字号/行高、
 * 最大高度（由调用方 modifier 约束）。AWT 侧额外三件事对齐观感：行高用包装
 * FontMetrics 撑到指定值（AWT 默认行高由字体度量决定，比 24sp 行高更紧）、空文档自绘
 * 提示语、背景与光标/选区色显式对齐卡片。
 */
@Composable
internal fun NativeEditField(
    text: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color,
    hint: String,
    hintColor: Color,
    fontSizeSp: Int = 15,
    lineHeightSp: Int = 24,
    maxLines: Int,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    autoCorrect: Boolean = true,
    fontFamily: FontFamily? = null,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    // AWT 内核需要与卡片同色的不透明背景：SwingPanel 的内容始终压在 Compose 之上，
    // 透不出 Compose 绘制的卡片底色，只能自己填同色。
    background: Color = Color.Transparent,
    // AWT 内核的组件出口：调用方请求/清理焦点要直接操作真实编辑控件。
    onEditorReady: (java.awt.Component?) -> Unit = {},
) {
    // 迟滞切换：已在高字符数内核时，只有掉到 SWING_EXIT_CHARS 以下才回 Compose。
    var swingKernel by remember { mutableStateOf(false) }
    val swingMode = text.length >
        (if (swingKernel) SWING_EXIT_CHARS else SWING_ENTER_CHARS)
    LaunchedEffect(swingMode) { swingKernel = swingMode }

    // 换内核时焦点跟随：记录最近一次「用户正在这个框里编辑」的时刻，切完在新控件上补一次取焦。
    // 只看聚焦时刻不够——长草稿往往是先聚焦、再粘贴一大段，粘贴也可能发生在聚焦很久之后。
    val lastFocusAt = remember { AtomicLong(0L) }
    val focusedRef = remember { AtomicBoolean(false) }
    val carryFocus = System.currentTimeMillis() - lastFocusAt.get() < FOCUS_CARRY_MS
    val focusRelay: (Boolean) -> Unit = { hasFocus ->
        focusedRef.set(hasFocus)
        if (hasFocus) lastFocusAt.set(System.currentTimeMillis())
        onFocusChanged(hasFocus)
    }
    // 用 rememberUpdatedState 转发最新回调：内部收集/监听器只拿一份闭包，
    // 会话切换后仍写到当前会话的草稿上。
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val valueRelay: (String) -> Unit = { value ->
        if (focusedRef.get()) lastFocusAt.set(System.currentTimeMillis())
        currentOnValueChange(value)
    }

    if (swingMode) {
        AwtEditField(
            text = text,
            onValueChange = valueRelay,
            modifier = modifier,
            textColor = textColor,
            background = background,
            hint = hint,
            hintColor = hintColor,
            fontSizeSp = fontSizeSp,
            lineHeightSp = lineHeightSp,
            carryFocus = carryFocus,
            onFocusChanged = focusRelay,
            onEditorReady = onEditorReady,
        )
    } else {
        ComposeEditField(
            text = text,
            onValueChange = valueRelay,
            modifier = modifier,
            textColor = textColor,
            hint = hint,
            hintColor = hintColor,
            fontSizeSp = fontSizeSp,
            lineHeightSp = lineHeightSp,
            maxLines = maxLines,
            capitalization = capitalization,
            autoCorrect = autoCorrect,
            fontFamily = fontFamily,
            focusRequester = focusRequester,
            carryFocus = carryFocus,
            onFocusChanged = focusRelay,
        )
    }
}

@Composable
private fun ComposeEditField(
    text: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color,
    hint: String,
    hintColor: Color,
    fontSizeSp: Int = 15,
    lineHeightSp: Int = 24,
    maxLines: Int,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    autoCorrect: Boolean = true,
    fontFamily: FontFamily? = null,
    focusRequester: FocusRequester? = null,
    carryFocus: Boolean = false,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    val interactionSource = remember { MutableInteractionSource() }
    // 普通 remember 持有，不参与 instance state 保存（rememberTextFieldState 会把长文本/撤销栈
    // 序列化进保存 Bundle）；草稿由 ChatStore 落盘，受控文本回填即可恢复。
    val state = remember { TextFieldState(text) }

    // 外部受控文本变化（草稿回灌 / 编辑回填 / 清空）与内部不一致时回填，光标落末尾。
    LaunchedEffect(text) {
        if (state.text.toString() != text) state.setTextAndPlaceCursorAtEnd(text)
    }
    // 内部编辑态同步回上层：走 snapshotFlow 订阅，击键不经过外部 String 状态异步往返。
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { onValueChange(it) }
    }
    // 从 AWT 内核切回来时，如果用户刚在输入，把焦点交回文本框。
    LaunchedEffect(Unit) {
        if (carryFocus && focusRequester != null) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val textStyle = remember(textColor, fontSizeSp, lineHeightSp, fontFamily) {
        TextStyle(
            color = textColor,
            fontSize = fontSizeSp.sp,
            lineHeight = lineHeightSp.sp,
            fontFamily = fontFamily,
        )
    }

    val fieldModifier = if (focusRequester != null) {
        modifier.focusRequester(focusRequester)
    } else {
        modifier
    }

    BasicTextField(
        state = state,
        modifier = fieldModifier.onFocusChanged { onFocusChanged(it.isFocused) },
        textStyle = textStyle,
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = maxLines),
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            autoCorrectEnabled = autoCorrect,
        ),
        interactionSource = interactionSource,
        decorator = { innerTextField ->
            Box {
                if (state.text.isEmpty()) {
                    Text(
                        hint,
                        color = hintColor,
                        fontSize = fontSizeSp.sp,
                        lineHeight = lineHeightSp.sp,
                        fontFamily = fontFamily,
                    )
                }
                innerTextField()
            }
        },
    )
}

/**
 * 超长草稿用的 AWT 编辑器：JTextArea 包在无滚动条的 JScrollPane 里（滚轮仍可滚动），
 * 高度由外层 Compose 约束决定，超出部分在内部滚动。
 */
@Composable
private fun AwtEditField(
    text: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
    textColor: Color,
    background: Color,
    hint: String,
    hintColor: Color,
    fontSizeSp: Int,
    lineHeightSp: Int,
    carryFocus: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onEditorReady: (java.awt.Component?) -> Unit,
) {
    val density = LocalDensity.current
    val fontPx = with(density) { fontSizeSp.sp.toPx() }.toInt()
    val lineHeightPx = with(density) { lineHeightSp.sp.toPx() }.toInt()

    // 最近一次「由编辑器上抛」或「外部写入编辑器」的文本引用：打字路径据此跳过整段比对，
    // 也保证自己写入的回填不会再反向回抛一次。
    val pushed = remember { AtomicReference<String?>(null) }
    // 外部回填期间文档事件由自己产生，标记期间直接吞掉，不回抛。
    val selfWrite = remember { AtomicBoolean(false) }
    // 外观取值放状态里，update 阶段只在真正变化时才回写 AWT 属性（避免每击键 setter/repaint）。
    val style = remember { mutableStateOf(AwtStyle(0, 0, 0, 0, "")) }
    val currentStyle = AwtStyle(
        textArgb = textColor.toArgb(),
        bgArgb = background.toArgb(),
        hintArgb = hintColor.toArgb(),
        lineHeightPx = lineHeightPx,
        hint = hint,
    )

    SwingPanel(
        background = background,
        modifier = modifier,
        factory = {
            val editor = DsAwtEditor(
                initialText = text,
                initialFont = AwtFont("SansSerif", AwtFont.PLAIN, fontPx),
                initialStyle = currentStyle,
            )
            pushed.set(text)
            editor.document.addDocumentListener(object : DocumentListener {
                override fun insertUpdate(e: DocumentEvent) = push(editor)
                override fun removeUpdate(e: DocumentEvent) = push(editor)
                override fun changedUpdate(e: DocumentEvent) = push(editor)
                private fun push(ed: JTextArea) {
                    if (selfWrite.get()) return
                    val next = ed.text
                    // 自己写入产生的文档事件（回填）不再上抛，避免回环。
                    if (pushed.getAndSet(next) === next) return
                    onValueChange(next)
                }
            })
            editor.addFocusListener(object : FocusAdapter() {
                override fun focusGained(e: FocusEvent) = onFocusChanged(true)
                override fun focusLost(e: FocusEvent) = onFocusChanged(false)
            })
            val scroll = JScrollPane(
                editor,
                JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER,
            ).apply {
                border = null
                isOpaque = true
                setBackground(java.awt.Color(currentStyle.bgArgb))
                viewport.isOpaque = false
                verticalScrollBar.unitIncrement = lineHeightPx
                horizontalScrollBar.unitIncrement = 16
            }
            style.value = currentStyle
            // 出口给可聚焦的编辑控件本身（JScrollPane 不可聚焦，请求焦点会落空）。
            onEditorReady(editor)
            // 换内核前的瞬间用户还在输入：把焦点交到这个控件上，别让光标丢到窗口。
            if (carryFocus) SwingUtilities.invokeLater { editor.requestFocusInWindow() }
            scroll
        },
        update = { scroll ->
            val editor = scroll.viewport.view as? DsAwtEditor ?: return@SwingPanel
            // 外部受控文本（草稿回灌 / 编辑回填 / 清空）与编辑器内容不一致时回填，光标落末尾。
            if (text !== pushed.get()) {
                selfWrite.set(true)
                try {
                    editor.text = text
                    editor.caretPosition = text.length
                } finally {
                    selfWrite.set(false)
                }
                // 回填后仍以外部实例为基准，避免下一帧被判成又变了而重复回填。
                pushed.set(text)
            }
            val prev = style.value
            if (prev != currentStyle) {
                editor.applyStyle(currentStyle)
                scroll.background = java.awt.Color(currentStyle.bgArgb)
                scroll.verticalScrollBar.unitIncrement = currentStyle.lineHeightPx
                style.value = currentStyle
            }
        },
    )
    DisposableEffect(Unit) {
        onDispose {
            // 只交还组件出口；焦点状态交给 AWT 自身的 focusLost（组件被移除时会触发），
            // 否则这里补的 false 会盖掉新内核刚取到的焦点。
            onEditorReady(null)
        }
    }
}

/** AWT 编辑器外观快照，仅用于比对是否需要回写控件。 */
private data class AwtStyle(
    val textArgb: Int,
    val bgArgb: Int,
    val hintArgb: Int,
    val lineHeightPx: Int,
    val hint: String,
)

/**
 * AWT 侧输入框：行高按 Compose 口径撑开、空文档自绘提示语、去掉边框与内边距。
 */
private class DsAwtEditor(
    initialText: String,
    initialFont: AwtFont,
    initialStyle: AwtStyle,
) : JTextArea(initialText) {
    private var hintText: String = initialStyle.hint
    private var hintColor = java.awt.Color(initialStyle.hintArgb, true)
    private var lineHeightPx: Int = initialStyle.lineHeightPx

    private val undo = UndoManager().also { it.limit = 1000 }

    init {
        border = null
        margin = Insets(0, 0, 0, 0)
        lineWrap = true
        wrapStyleWord = true
        font = initialFont
        caret.blinkRate = 500
        // 与 Compose 侧一致：无边框、无滚动条、双缓冲。
        isDoubleBuffered = true
        document.addUndoableEditListener(undo)
        applyStyle(initialStyle)
    }

    // Swing 文本组件默认没有右键菜单，Compose 输入框有；这里补齐同一组操作，标签沿用中文。
    override fun getComponentPopupMenu(): JPopupMenu = JPopupMenu().apply {
        add(menuItem("剪切", "control X") { cut() })
        add(menuItem("复制", "control C") { copy() })
        add(menuItem("粘贴", "control V") { paste() })
        addSeparator()
        add(menuItem("全选", "control A") { selectAll() })
    }

    private fun menuItem(label: String, accelerator: String, run: () -> Unit): JMenuItem =
        JMenuItem(label).apply {
            this.accelerator = KeyStroke.getKeyStroke(accelerator)
            addActionListener { run() }
        }

    // 撤销/重做：Compose 输入框自带 Ctrl+Z / Ctrl+Y，AWT 侧用 UndoManager 接上。
    init {
        val whenFocused = JComponent.WHEN_FOCUSED
        getInputMap(whenFocused).put(KeyStroke.getKeyStroke("control Z"), "undo")
        getInputMap(whenFocused).put(KeyStroke.getKeyStroke("control Y"), "redo")
        actionMap.put("undo", object : AbstractAction() {
            override fun actionPerformed(e: java.awt.event.ActionEvent?) {
                if (undo.canUndo()) undo.undo()
            }
        })
        actionMap.put("redo", object : AbstractAction() {
            override fun actionPerformed(e: java.awt.event.ActionEvent?) {
                if (undo.canRedo()) undo.redo()
            }
        })
    }

    fun applyStyle(style: AwtStyle) {
        val textColor = java.awt.Color(style.textArgb, true)
        background = java.awt.Color(style.bgArgb, true)
        isOpaque = true
        foreground = textColor
        caretColor = textColor
        selectionColor = java.awt.Color(style.textArgb and 0x00FFFFFF or (56 shl 24), true)
        selectedTextColor = textColor
        hintColor = java.awt.Color(style.hintArgb, true)
        hintText = style.hint
        if (lineHeightPx != style.lineHeightPx) {
            lineHeightPx = style.lineHeightPx
            // 行高变化会改变行缓存，重建一次视图。
            revalidate()
        }
        repaint()
    }

    /**
     * 行高对齐：WrappedPlainView 所有行距都取 `host.getFontMetrics(font).getHeight()`，
     * 这里返回撑到指定行高的包装度量，并把多出来的行距一半分到上沿、一半分到下沿
     * （与 Compose lineHeight 的半行距分配一致，基线位置不偏移）。
     */
    override fun getFontMetrics(f: AwtFont): AwtFontMetrics =
        LineHeightMetrics(super.getFontMetrics(f), lineHeightPx)

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        // 空文档自绘提示语：JTextArea 没有 hint，Compose 侧由 decorator 画，这里用同一字号/
        // 行高在同一基线位置画，切内核时提示语位置不跳。
        if (document.length == 0 && hintText.isNotEmpty()) {
            val g2 = g as? Graphics2D ?: return
            g2.setRenderingHint(
                RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            )
            g2.color = hintColor
            g2.font = font
            g2.drawString(hintText, insets.left, insets.top + getFontMetrics(font).ascent)
        }
    }
}

/**
 * 把字体度量撑到指定行高的包装：宽度/字形度量全部委托真实度量，只改高度与上下沿分配。
 */
private class LineHeightMetrics(
    private val base: AwtFontMetrics,
    requestedLineHeight: Int,
) : AwtFontMetrics(base.font) {
    private val extra = (requestedLineHeight - base.height).coerceAtLeast(0)

    override fun getHeight(): Int = base.height + extra
    override fun getAscent(): Int = base.ascent + extra / 2
    override fun getDescent(): Int = base.descent + (extra - extra / 2)
    override fun getLeading(): Int = base.leading
    override fun getMaxAscent(): Int = base.maxAscent + extra / 2
    override fun getMaxDescent(): Int = base.maxDescent + (extra - extra / 2)
    override fun getMaxAdvance(): Int = base.maxAdvance
    override fun charWidth(codePoint: Int): Int = base.charWidth(codePoint)
    override fun charWidth(ch: Char): Int = base.charWidth(ch)
    override fun charsWidth(data: CharArray, off: Int, len: Int): Int = base.charsWidth(data, off, len)
    override fun bytesWidth(data: ByteArray, off: Int, len: Int): Int = base.bytesWidth(data, off, len)
    override fun getWidths(): IntArray = base.widths
    override fun stringWidth(str: String): Int = base.stringWidth(str)
    override fun getFontRenderContext(): java.awt.font.FontRenderContext = base.fontRenderContext
    override fun getMaxCharBounds(gc: Graphics): Rectangle2D = base.getMaxCharBounds(gc)
    override fun toString(): String = base.toString()
}
