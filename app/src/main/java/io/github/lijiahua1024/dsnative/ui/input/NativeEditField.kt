package io.github.lijiahua1024.dsnative.ui.input

import android.util.TypedValue
import android.widget.EditText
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
 * 注意：inputType 只在 factory（View 尚未 attach、IMM 未连接）设置一次。绝不能在
 * update 阶段调用 [EditText.setInputType]——它会触发 restartInput 重建输入连接并向上
 * focusSearch 穿过 Compose 焦点树，而此刻处于 AndroidView update / 帧回调、pending
 * composition 尚未 apply、layout 非 idle，会抛出「pending composition has not been
 * applied」「layout state is not idle before measure starts」运行时崩溃。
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
    onFocusChanged: (Boolean) -> Unit = {},
    onViewReady: (EditText?) -> Unit = {},
) {
    val context = LocalContext.current
    // 供 TextWatcher 闭包读取的最新外部文本，update 阶段刷新，避免回环。
    val externalText = remember { androidx.compose.runtime.mutableStateOf(text) }

    AndroidView(
        factory = { ctx ->
            val edit = EditText(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                typeface = android.graphics.Typeface.DEFAULT
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp.toFloat())
                val density = ctx.resources.displayMetrics.scaledDensity
                TextViewCompat.setLineHeight(this, (lineHeightSp * density).toInt())
                setHintTextColor(hintColor.toArgb())
                setTextColor(textColor.toArgb())
                setHint(hint)
                setMaxLines(maxLines)
                minLines = 1
                isVerticalScrollBarEnabled = false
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
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    textCursorDrawable?.setTint(cursorColor.toArgb())
                }
            }
            onViewReady(edit)
            edit
        },
        modifier = modifier,
        update = { edit ->
            externalText.value = text
            if (edit.text.toString() != text) {
                edit.setText(text)
                if (text.isNotEmpty()) edit.setSelection(text.length)
            }
            edit.setTextColor(textColor.toArgb())
            edit.setHintTextColor(hintColor.toArgb())
            edit.setHint(hint)
            edit.maxLines = maxLines
        },
    )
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
