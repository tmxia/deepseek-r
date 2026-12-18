package io.github.tmxia.deepseekr.ui.input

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
import io.github.tmxia.deepseekr.data.DebugLog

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
    // 原生框本次上抛文本的引用：打字路径下 onValueChange 把同一引用带回 Compose，
    // update 阶段用引用相等即可判定"外部值就是原生当前内容"，跳过整段长文本逐字符
    // 比对。草稿回灌/编辑回填路径拿到的是另一引用，仍走长度 + contentEquals 比对。
    val nativeOrigin = remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // 原生外观属性上次生效值：update 每次击键重组都会跑，缓存后仅在颜色/提示/行数/字体
    // 实际变化时才回写原生控件，避免 setTextColor 等同值调用反复触发 invalidate 重绘。
    val propsCache = remember { androidx.compose.runtime.mutableStateOf<EditProps?>(null) }

    AndroidView(
        factory = { ctx ->
            val edit = EditText(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                // 对齐官方 z63.factory：代码 new 出的 EditText 默认触摸模式不可聚焦
                // （focusableInTouchMode 取决于 clickable），前后台回前台框架在触摸模式下
                // 不把焦点/输入连接交还，残留 isFocused=true 但连接未重绑。显式置双可聚焦。
                isFocusable = true
                isFocusableInTouchMode = true
                // 显式开启长按：长按弹出发起选择/复制/剪切/全选的 ActionMode 上下文菜单，
                // 避免触摸模式下长按选区被框架默认关闭。
                isLongClickable = true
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
                // 保持 EditText 默认的 ArrowKeyMovementMethod：其 canSelectArbitrarily()=true，
                // 支持长按选中/拖拽划选与复制/剪切/全选 ActionMode。若换成
                // ScrollingMovementMethod（继承 BaseMovementMethod，canSelectArbitrarily()=false），
                // 任意文本选择会被框架禁用，长按不出选择菜单。多行竖向滚动由该方法与
                // TextView 内部滚动共同承担，无需 ScrollingMovementMethod。
                movementMethod = android.text.method.ArrowKeyMovementMethod.getInstance()
                isVerticalScrollBarEnabled = true
                scrollBarStyle = android.view.View.SCROLLBARS_INSIDE_OVERLAY
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    verticalScrollbarThumbDrawable?.setTint(
                        hintColor.copy(alpha = 0.2f).toArgb()
                    )
                }
                inputType = resolveInputType(autoCorrect, capitalization)
                // 原生编辑分段耗时：before→on 为 Editable 内容变更，on→after 为回调/布局准备。
                // 打点在 watcher 内部，落在 App 回调之外；用于区分卡顿在原生重排还是 IME 主线程。
                var beforeNs = 0L
                var onNs = 0L
                val watcher = object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                        beforeNs = System.nanoTime()
                    }
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        onNs = System.nanoTime()
                    }
                    override fun afterTextChanged(s: android.text.Editable?) {
                        val afterNs = System.nanoTime()
                        val editUs = if (beforeNs != 0L) (afterNs - beforeNs) / 1000 else 0L
                        val onUs = if (onNs != 0L && beforeNs != 0L) (onNs - beforeNs) / 1000 else 0L
                        val next = s?.toString().orEmpty()
                        if (editUs > 2000) {
                            DebugLog.logDebug("input", "native edit ${editUs}us on=${onUs}us len=${next.length}")
                        }
                        nativeOrigin.value = next
                        if (next != externalText.value) onValueChange(next)
                    }
                }
                addTextChangedListener(watcher)
                onFocusChangeListener = android.view.View.OnFocusChangeListener { _, hasFocus ->
                    onFocusChanged(hasFocus)
                }
                isCursorVisible = true
                DebugLog.logDebug(
                    "input",
                    "field init packedTypeface=${typeface != null} inputType=$inputType"
                )
                // 光标 drawable 走主题路径：AppTheme 的 android:textCursorDrawable 解析
                // @drawable/input_cursor，颜色 tint colorControlActivated（亮/暗品牌蓝），
                // 由框架在构造时读入 Editor 初始缓存。不在运行期 setTextCursorDrawable 回写，
                // 规避 setter 与 Editor 内部缓存不同步导致画的仍是旧/默认 drawable。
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
            propsCache.value = EditProps(
                textColor.toArgb(), hintColor.toArgb(), hint, maxLines,
                typeface ?: android.graphics.Typeface.DEFAULT,
            )
            onViewReady(edit)
            layout
        },
        modifier = modifier,
        update = { layout ->
            val t0 = System.nanoTime()
            val edit = layout.getChildAt(0) as? EditText
            var backfill = false
            if (edit != null) {
                externalText.value = text
                val current = edit.text
                // 原生正处于输入法组合（composing）中间态时，外部值与原生的差异来自 IME 逐
                // 击键本身，并非 Compose 主动变更。此时跳过回填：回前台重组或草稿流回灌空值
                // 时，避免 clearComposingText + setText 把尚未上屏的拼音组合清空且不恢复。
                // 对齐官方 z63.c：仅在非编辑回环的情况下才把外部文本写回原生框。
                val hasComposing = current.getSpans(0, current.length, Any::class.java)
                    .any { current.getSpanFlags(it) and android.text.Spanned.SPAN_COMPOSING != 0 }
                // 引用同源短路：本次外部文本就是原生上抛的同一串（打字路径），直接判定
                // 一致，省掉整段长文本遍历。非同源（草稿回灌/编辑回填）再比长度，不等
                // 直接判定需回填，等长再逐字符 contentEquals，避免 current.toString()
                // 再 new 一份长字符串（长草稿下每次击键少一次整段堆拷贝）。
                val sameNativeOrigin = text === nativeOrigin.value
                if (!hasComposing && !sameNativeOrigin &&
                    (current.length != text.length || !current.contentEquals(text))) {
                    backfill = true
                    edit.clearComposingText()
                    edit.setText(text)
                    nativeOrigin.value = text
                    // 有内容落末尾；空文本也显式落 0。退出编辑清空后若不显式复位，
                    // 编辑态残留的无效选区(-1/-1)会留在框内，Editor 在选区无效时不画光标。
                    edit.setSelection(if (text.isNotEmpty()) text.length else 0)
                } else if (edit.selectionStart < 0 || edit.selectionEnd < 0) {
                    // 未走进回填分支时，无效选区(-1/-1)兜底复位到 0，避免首聚焦无落点。
                    edit.setSelection(0)
                }
                val curProps = EditProps(
                    textColor.toArgb(), hintColor.toArgb(), hint, maxLines,
                    typeface ?: android.graphics.Typeface.DEFAULT,
                )
                val prevProps = propsCache.value
                if (prevProps != curProps) {
                    if (prevProps == null || prevProps.textColor != curProps.textColor)
                        edit.setTextColor(curProps.textColor)
                    if (prevProps == null || prevProps.hintColor != curProps.hintColor)
                        edit.setHintTextColor(curProps.hintColor)
                    if (prevProps == null || prevProps.hint != curProps.hint)
                        edit.setHint(curProps.hint)
                    if (prevProps == null || prevProps.maxLines != curProps.maxLines)
                        edit.maxLines = curProps.maxLines
                    if (prevProps == null || prevProps.typeface != curProps.typeface)
                        edit.typeface = curProps.typeface
                    propsCache.value = curProps
                }
            }
            DebugLog.logDebug("input", "update len=${text.length} backfill=$backfill ${(System.nanoTime() - t0) / 1000}us")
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

/** 原生输入框外观属性缓存快照，仅用于比对是否需要回写原生控件。 */
private data class EditProps(
    val textColor: Int,
    val hintColor: Int,
    val hint: String,
    val maxLines: Int,
    val typeface: android.graphics.Typeface,
)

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
