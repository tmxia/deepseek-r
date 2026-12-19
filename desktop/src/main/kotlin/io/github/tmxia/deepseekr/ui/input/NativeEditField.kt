package io.github.tmxia.deepseekr.ui.input

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collect

/**
 * 编辑框桌面复刻：采用 Compose [TextFieldState] 状态重载。
 *
 * 旧的 `BasicTextField(value: TextFieldValue, onValueChange)` 回调重载需要把文本提升到外部
 * String/状态，每次击键经「IME → 回调 → 外部状态更新 → 重组 → 回填 value」的异步往返，
 * 长文本下会产生多余重组与整段重排；[TextFieldState] 在内部同步更新编辑态，击键不再
 * 驱动外部状态往返。状态用普通 remember 持有（不参与 instance state 保存），避免长文本/
 * 撤销栈进保存事务。对外契约（外部受控文本回填、光标落末尾、焦点回调、字号/行高/字体、
 * 最大行数、大小写与自动纠正）与原实现保持一致。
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
