package io.github.lijiahua1024.dsnative.ui.input

import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.TextViewCompat

/**
 * 原生 [EditText] 经 [AndroidView] 桥接的多行输入框，对齐官方 ChatInputField 载体：
 * 文本排版、滚动、选区与输入法走 Android 框架实现，超长文本（长代码）不再走
 * Compose 文本折行测量。外观与行为与原 Compose BasicTextField 保持一致：
 * 普通字体、软折行、顶部对齐、多行内部纵向滚动。
 *
 * 文本同步采用「外部值比对」防回环：watcher 回写时与最新外部值比对，不一致才上抛；
 * update 回填时 setText 后光标落到末尾。
 *
 * 时序约束（对齐官方 z63 / WorkaroundFocusSearchLayout）：
 * - inputType 只在 factory（View 尚未 attach、IMM 未连接）设置一次，update 阶段不重设，
 *   避免 setInputType 触发 restartInput。
 * - 外层 [FocusSearchBlockLayout] 截断向上的 focusSearch：restartInput 重建输入连接时
 *   会沿 View 树 focusSearch，若穿进 Compose 焦点宿主，而此刻处于 AndroidView update /
 *   帧回调、pending composition 尚未 apply、layout 非 idle，会抛出
 *   「pending composition has not been applied」「layout state is not idle before
 *   measure starts」崩溃。返回 null 即在此层截断，不再上探 Compose 树。
 * - 回填文本前先 [EditText.clearComposingText]，清掉输入法组合态，降低 setText 调度
 *   restartInput 的概率。
 */
@Composable
internal fun NativeEditField(
    text: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color,
    hint: String,
    hintColor: Color,
    cursorColor: Color,
    fontSizeSp: Int = 15,
    lineHeightSp: Int = 24,
    maxLines: Int,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    autoCorrect: Boolean = true,
    typeface: android.graphics.Typeface? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    onViewReady: (EditText?) -> Unit = {},
) {
    val context = LocalContext.current
    // 供 TextWatcher 闭包读取的最新外部文本，update 阶段刷新，避免回环。
    val externalText = remember { androidx.compose.runtime.mutableStateOf(text) }

    AndroidView(
        factory = { ctx ->
            val edit = DiagnosticEditText(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                // 对齐官方 z63.factory：代码 new 出的 EditText 默认触摸模式不可聚焦
                // （focusableInTouchMode 取决于 clickable），前后台回前台框架在触摸模式下
                // 不把焦点/输入连接交还，残留 isFocused=true 但连接未重绑。显式置双可聚焦。
                isFocusable = true
                isFocusableInTouchMode = true
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                this.typeface = typeface ?: android.graphics.Typeface.DEFAULT
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp.toFloat())
                val density = ctx.resources.displayMetrics.scaledDensity
                TextViewCompat.setLineHeight(this, (lineHeightSp * density).toInt())
                setHintTextColor(hintColor.toArgb())
                setTextColor(textColor.toArgb())
                setHint(hint)
                setMaxLines(maxLines)
                minLines = 1
                // 对齐官方 z63.b：关闭 TextView 自带的字体上下留白，避免行高被额外撑松。
                includeFontPadding = false
                // 框架主题给 EditText 带默认上下（及左右）内边距：探针实测 padT=10/padB=7，
                // 这部分叠加在文字行高之上，wrap 测量时超出 Compose 卡片预留的输入区，把卡片
                // 在聚焦/出字时顶高。垂直间距完全由外层卡片 padding(top16/bottom10) 控制，
                // 这里清零原生内边距，与原 Compose BasicTextField 零内边距口径对齐。
                setPadding(0, 0, 0, 0)
                // 对齐官方 scrollbar_style：限高内竖向滚动，超长代码在框内滚动而不是把卡片撑高。
                movementMethod = android.text.method.ScrollingMovementMethod.getInstance()
                isVerticalScrollBarEnabled = true
                scrollBarStyle = android.view.View.SCROLLBARS_INSIDE_OVERLAY
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    verticalScrollbarThumbDrawable?.setTint(
                        hintColor.copy(alpha = 0.2f).toArgb()
                    )
                }
                inputType = resolveInputType(autoCorrect, capitalization)
                val watcher = object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) {
                        val next = s?.toString().orEmpty()
                        if (next != externalText.value) onValueChange(next)
                    }
                }
                addTextChangedListener(watcher)
                onFocusChangeListener = android.view.View.OnFocusChangeListener { _, hasFocus ->
                    onFocusChanged(hasFocus)
                }
                isCursorVisible = true
                // factory 阶段主题 textCursorDrawable 尚未 lazy 解析，getter 返回 null，直接
                // setTint 是空操作；attach 后框架才解析默认光标，部分 ROM/主题下默认光标对比
                // 不足或被清，表现为获焦、键盘已开但不画光标。显式构造一枚确定颜色/宽度的竖条
                // 挂上，不依赖主题默认光标。宽度 intrinsicWidth 决定光标粗细，高度绘制时由
                // TextView 按当前行高 setBounds，不读 intrinsicHeight。
                val cursorDensity = ctx.resources.displayMetrics.density
                val cursorDrawable = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    setColor(cursorColor.toArgb())
                    cornerRadius = 1f * cursorDensity
                    setSize((2f * cursorDensity).toInt(), 1)
                }
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    setTextCursorDrawable(cursorDrawable)
                }
            }
            val layout = FocusSearchBlockLayout(ctx)
            // 对齐官方 WorkaroundFocusSearchLayout：宽 MATCH_PARENT、高 WRAP_CONTENT，
            // 高度跟随内容行数（受 minLines/maxLines 约束），不被父约束拉满；否则键盘
            // resize 时容器随父高度拉伸，文字顶部对齐后下方空出大片留白。
            layout.addView(
                edit,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            onViewReady(edit)
            layout
        },
        modifier = modifier,
        update = { layout ->
            val edit = layout.getChildAt(0) as? EditText
            if (edit != null) {
                externalText.value = text
                val current = edit.text
                // 原生正处于输入法组合（composing）中间态时，外部值与原生的差异来自 IME 逐
                // 击键本身，并非 Compose 主动变更。此时跳过回填：回前台重组或草稿流回灌空值
                // 时，避免 clearComposingText + setText 把尚未上屏的拼音组合清空且不恢复。
                // 对齐官方 z63.c：仅在非编辑回环的情况下才把外部文本写回原生框。
                val hasComposing = current.getSpans(0, current.length, Any::class.java)
                    .any { current.getSpanFlags(it) and android.text.Spanned.SPAN_COMPOSING != 0 }
                // 先比长度：不等直接判定需回填，省掉整段长文本 toString 拷贝；等长才逐字比较，
                // 与原 toString().equals(text) 结果完全等价。
                if (!hasComposing &&
                    (current.length != text.length || current.toString() != text)) {
                    edit.clearComposingText()
                    edit.setText(text)
                    if (text.isNotEmpty()) edit.setSelection(text.length)
                }
                edit.setTextColor(textColor.toArgb())
                edit.setHintTextColor(hintColor.toArgb())
                edit.setHint(hint)
                edit.maxLines = maxLines
                edit.typeface = typeface ?: android.graphics.Typeface.DEFAULT
            }
        },
    )
}

/**
 * 对齐官方 WorkaroundFocusSearchLayout：包住输入框并在本层截断 focusSearch，
 * 阻止重启输入连接时的焦点搜索上探到 Compose 焦点宿主引发运行时崩溃。
 */
private class FocusSearchBlockLayout(ctx: android.content.Context) : FrameLayout(ctx) {
    override fun focusSearch(focused: View?, direction: Int): View? = null
}

/**
 * 诊断用 EditText：记录附着/分离、窗口焦点、输入连接创建时机，用于定位前后台
 * 回前台后「View 有焦但 IME 连接/光标未重连」落在哪一层。仅打日志，不改行为。
 */
private class DiagnosticEditText(ctx: android.content.Context) : EditText(ctx) {
    private val tag = "input"
    override fun onAttachedToWindow() {
        io.github.lijiahua1024.dsnative.data.DebugLog.log(
            tag, "edit attach focused=$isFocused attached=$isAttachedToWindow")
        super.onAttachedToWindow()
    }
    override fun onDetachedFromWindow() {
        io.github.lijiahua1024.dsnative.data.DebugLog.log(tag, "edit detach")
        super.onDetachedFromWindow()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        io.github.lijiahua1024.dsnative.data.DebugLog.log(
            tag, "edit windowFocus=$hasFocus focused=$isFocused")
        super.onWindowFocusChanged(hasFocus)
    }
    override fun onCreateInputConnection(
        outAttrs: android.view.inputmethod.EditorInfo
    ): android.view.inputmethod.InputConnection? {
        val ic = super.onCreateInputConnection(outAttrs)
        // 连接建立时点的分层只读快照：选区/窗口焦点归属/输入法接受态/光标可见性。
        // 全部只读查询，try/catch 包裹，任何读数异常都不影响 InputConnection 返回。
        val snapshot = runCatching {
            val activity = context as? android.app.Activity
            val imm = context.getSystemService(
                android.content.Context.INPUT_METHOD_SERVICE
            ) as? android.view.inputmethod.InputMethodManager
            val curFocus = activity?.window?.currentFocus
            "sel=$selectionStart/$selectionEnd len=${length()} " +
                "cursor=$isCursorVisible winThis=${curFocus === this} " +
                "win=${curFocus?.javaClass?.simpleName} " +
                "accepting=${imm?.isAcceptingText() == true} " +
                describeCursorDrawable() + " touch=$isInTouchMode"
        }.getOrElse { "snapshot-failed ${it.javaClass.simpleName}" }
        io.github.lijiahua1024.dsnative.data.DebugLog.log(
            tag, "edit createInputConnection conn=${ic != null} " +
            "focused=$isFocused attached=$isAttachedToWindow $snapshot")
        return ic
    }

    /** 反射读最终生效的光标 drawable：非空/类名/内禀宽高。29 以下方法不存在则记 reflect-*，
     *  运行期反射查找，不在字节码直接引用该方法符号，规避低版本类加载链接校验。 */
    private fun describeCursorDrawable(): String = runCatching {
        val method = javaClass.getMethod("getTextCursorDrawable")
        val d = method.invoke(this) as? android.graphics.drawable.Drawable
        when (d) {
            null -> "cursorDr=null"
            else -> "cursorDr=${d.javaClass.simpleName} w=${d.intrinsicWidth} h=${d.intrinsicHeight}"
        }
    }.getOrElse { "cursorDr=reflect-${it.javaClass.simpleName}" }
}

private fun resolveInputType(
    autoCorrect: Boolean,
    capitalization: KeyboardCapitalization,
): Int {
    var inputType = android.text.InputType.TYPE_CLASS_TEXT or
        android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
    if (autoCorrect) {
        inputType = inputType or android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
    }
    val capFlag = when (capitalization) {
        KeyboardCapitalization.Sentences -> android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        KeyboardCapitalization.Words -> android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        KeyboardCapitalization.Characters -> android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        KeyboardCapitalization.None -> 0
        else -> 0
    }
    return inputType or capFlag
}
