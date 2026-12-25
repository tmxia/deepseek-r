package io.github.tmxia.deepseekr.ui.input

import android.util.TypedValue
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.widget.EditText
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.TextViewCompat

/**
 * 原生 [EditText] 经 [AndroidView] 桥接的多行输入框。
 *
 * 为什么用原生而不是 Compose 文本框：Compose 的 [androidx.compose.foundation.text.BasicTextField]
 * 每次击键都按新文本重跑整篇文本测量（换行 + 字形排布），成本随草稿长度线性增长；几十 KB 的草稿
 * （粘贴长文/长代码后继续打字）单帧测量就会到百毫秒级，表现为「打字卡死」。原生 TextView/EditText
 * 走 [android.text.DynamicLayout]，文本按块缓存行信息，击键只对变更所在块做增量 reflow，其余块复用
 * 既有行布局，因此打字成本与草稿总长度基本无关。滚动、选区、光标、输入法组合态同样由框架维护。
 *
 * 与 Compose 侧的状态同步只做必要工作，热路径不分配、不打点：
 * - 上抛：afterTextChanged 把 Editable 转成 String 交给上层（草稿落盘需要字符串），上层把同一引用
 *   回灌时用引用相等短路，跳过整段比对。
 * - 回填：仅当外部受控文本（草稿回灌/编辑回填/清空）与原生内容不一致时 setText，且回填前先
 *   clearComposingText 清掉输入法组合态；打字路径永远不触发 setText，避免整篇重建布局。
 * - 外观：颜色/提示/行数/字体走缓存快照比对，仅实际变化时回写，避免同值 setter 反复 invalidate。
 *
 * 时序约束（对齐官方 z63 / WorkaroundFocusSearchLayout）：
 * - inputType 只在 factory（View 尚未 attach、IMM 未连接）设置一次，update 阶段不重设，
 *   避免 setInputType 触发 restartInput 重建输入连接、丢弃组合态与光标。
 * - 外层 [FocusSearchBlockLayout] 截断向上的 focusSearch：restartInput 会沿 View 树 focusSearch，
 *   若穿进 Compose 焦点宿主，而此刻正处于 AndroidView update / 帧回调、pending composition 尚未
 *   apply、layout 非 idle，会抛「pending composition has not been applied」崩溃。返回 null 即在本层
 *   截断，不再上探 Compose 树。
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
    // 最新外部受控文本，供 TextWatcher 判定是否需要上抛。
    val externalText = remember { mutableStateOf(text) }
    // 原生本次上抛串的引用：打字路径上层回灌的就是同一引用，update 阶段据此跳过整段比对。
    val nativeOrigin = remember { mutableStateOf<String?>(null) }
    // 原生外观属性上次生效值，避免每次重组都回写同值 setter。
    val propsCache = remember { mutableStateOf<EditProps?>(null) }
    val resolvedTypeface = typeface ?: android.graphics.Typeface.DEFAULT

    AndroidView(
        factory = { ctx ->
            val edit = EditText(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                // 代码 new 出的 EditText 默认触摸模式不可聚焦（focusableInTouchMode 取决于 clickable），
                // 前后台回前台时框架在触摸模式下不把焦点/输入连接交还，残留 isFocused=true 但连接未重绑。
                isFocusable = true
                isFocusableInTouchMode = true
                // 显式开启长按：长按弹出发起选择/复制/剪切/全选的 ActionMode 上下文菜单。
                isLongClickable = true
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                this.typeface = resolvedTypeface
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp.toFloat())
                val density = ctx.resources.displayMetrics.scaledDensity
                TextViewCompat.setLineHeight(this, (lineHeightSp * density).toInt())
                setHintTextColor(hintColor.toArgb())
                setTextColor(textColor.toArgb())
                setHint(hint)
                setMaxLines(maxLines)
                minLines = 1
                // 关闭 TextView 自带字体上下留白，避免行高被额外撑松（对齐官方 z63.b）。
                includeFontPadding = false
                // 框架主题给 EditText 带默认内边距，会叠加在文字行高之上把卡片顶高；垂直间距
                // 完全由外层卡片 padding 控制，这里清零，与 Compose 零内边距口径对齐。
                setPadding(0, 0, 0, 0)
                // 保持 EditText 默认 ArrowKeyMovementMethod：canSelectArbitrarily()=true，
                // 长按选中/拖拽划选与复制/剪切/全选 ActionMode 可用；多行竖向滚动由其与
                // TextView 内部滚动共同承担。
                movementMethod = android.text.method.ArrowKeyMovementMethod.getInstance()
                isVerticalScrollBarEnabled = true
                scrollBarStyle = android.view.View.SCROLLBARS_INSIDE_OVERLAY
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    verticalScrollbarThumbDrawable?.setTint(hintColor.copy(alpha = 0.2f).toArgb())
                }
                inputType = resolveInputType(autoCorrect, capitalization)
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: android.text.Editable?) {
                        val next = s?.toString().orEmpty()
                        nativeOrigin.value = next
                        val ext = externalText.value
                        if (next !== ext && next != ext) onValueChange(next)
                    }
                })
                onFocusChangeListener = android.view.View.OnFocusChangeListener { _, hasFocus ->
                    onFocusChanged(hasFocus)
                }
                isCursorVisible = true
                // 光标 drawable 走主题路径：AppTheme 的 android:textCursorDrawable 解析
                // @drawable/input_cursor，颜色 tint colorControlActivated（亮/暗品牌蓝），
                // 由框架在构造时读入 Editor 初始缓存。不在运行期 setTextCursorDrawable 回写，
                // 规避 setter 与 Editor 内部缓存不同步导致画的仍是旧/默认 drawable。
            }
            val layout = FocusSearchBlockLayout(ctx)
            // 对齐官方 WorkaroundFocusSearchLayout：宽 MATCH_PARENT、高 WRAP_CONTENT，高度跟随
            // 内容行数（受 minLines/maxLines 约束），不被父约束拉满；否则键盘 resize 时容器随父
            // 高度拉伸，文字顶部对齐后下方空出大片留白。
            layout.addView(
                edit,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            propsCache.value = EditProps(
                textColor.toArgb(), hintColor.toArgb(), hint, maxLines, resolvedTypeface,
            )
            onViewReady(edit)
            layout
        },
        modifier = modifier,
        // 离开组合（切语音态等）时清掉外部持有的引用，避免后续对已销毁的 EditText
        // 请求焦点/隐藏输入法。
        onRelease = { onViewReady(null) },
        update = { layout ->
            val edit = layout.getChildAt(0) as? EditText ?: return@AndroidView
            externalText.value = text
            val current = edit.text
            // 输入法组合中间态：外部值与原生的差异来自 IME 逐击键本身，不是上层主动变更。
            // 此时跳过回填，避免 clearComposingText + setText 把尚未上屏的拼音清空且不恢复。
            // BaseInputConnection.getComposingSpanStart 直接读组合 span，不分配 span 数组。
            val hasComposing = BaseInputConnection.getComposingSpanStart(current) != -1
            // 打字路径上层回灌的是原生刚上抛的同一串，引用相等即一致，不做整段比对；
            // 草稿回灌/编辑回填非同源，先比长度、等长再 contentEquals（避免 toString 再拷一份）。
            val sameNativeOrigin = text === nativeOrigin.value
            if (!hasComposing && !sameNativeOrigin &&
                (current.length != text.length || !current.contentEquals(text))
            ) {
                edit.clearComposingText()
                edit.setText(text)
                nativeOrigin.value = text
                // 有内容落末尾；空文本也显式落 0，避免编辑态残留的无效选区(-1/-1)让 Editor 不画光标。
                edit.setSelection(if (text.isNotEmpty()) text.length else 0)
            } else if (edit.selectionStart < 0 || edit.selectionEnd < 0) {
                edit.setSelection(0)
            }
            val curProps = EditProps(
                textColor.toArgb(), hintColor.toArgb(), hint, maxLines, resolvedTypeface,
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
