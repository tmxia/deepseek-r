package io.github.tmxia.deepseekr.ui.input

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.theme.DsTheme
import kotlinx.coroutines.flow.collect

/**
 * 输入框（内部为 Compose [BasicTextField]，编辑态由 [androidx.compose.foundation.text.input.TextFieldState] 持有）。
 *
 * 对齐 #769 桌面口径：裸 String 受控重载会把选区强制拉到末尾，点选定位、中间插入、
 * 粘贴后光标都会跳末尾；内部状态持有后选区由 Compose 维护，仅当外部受控文本（草稿回灌 /
 * 编辑回填 / 清空）与内部不一致时才回填，回填光标落末尾。
 *
 * 改用 Compose 状态重载（[TextFieldState]）：旧的 `TextFieldValue` 回调重载每次击键要经「IME → 回调 →
 * 外部状态更新 → 重组 → 回填 value」异步往返，长文本下产生多余重组与整段重排；[TextFieldState]
 * 在内部同步更新编辑态，击键不再驱动外部状态往返。状态用普通 remember 持有（不参与 instance state
 * 保存），避免长文本/撤销栈进 Binder 事务超限。外观与原原生框一致：顶部对齐、多行内部竖向
 * 滚动、指定字号/行高/字体、提示色；长按划选、复制/剪切/全选由 Compose 内建选择能力承担。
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
    val c = DsTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    // 不走 rememberTextFieldState：其内部是 rememberSaveable，会把完整文本、选区与撤销/重做栈
    // 序列化进 Activity instance state Bundle；超长会话/长文本切后台时该 Bundle 进 Binder 事务，
    // 超限抛 TransactionTooLargeException。草稿/编辑内容由 ChatStore 落盘，配置变更与进程回收
    // 后由下方受控文本回填恢复，无需 Compose 自动保存输入框。
    val state = remember { TextFieldState(text) }

    // 外部受控文本变化（草稿回灌 / 编辑回填 / 清空）与内部不一致时回填，光标落末尾。
    LaunchedEffect(text) {
        if (state.text.toString() != text) state.setTextAndPlaceCursorAtEnd(text)
    }
    // 内部编辑态同步回上层：走 snapshotFlow 订阅，击键不经过外部 String 状态异步往返。
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { onValueChange(it) }
    }

    val selectionColors = remember(c.brandText, c.brandPrimary) {
        TextSelectionColors(
            handleColor = c.brandText,
            backgroundColor = c.brandPrimary.copy(alpha = 0.22f),
        )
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

    CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
        BasicTextField(
            state = state,
            modifier = fieldModifier.onFocusChanged { onFocusChanged(it.isFocused) },
            textStyle = textStyle,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = maxLines),
            keyboardOptions = KeyboardOptions(
                capitalization = capitalization,
                autoCorrectEnabled = autoCorrect,
            ),
            cursorBrush = SolidColor(c.brandText),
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
}
