package io.github.tmxia.deepseekr.ui.input

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.theme.DsTheme

/**
 * 输入框（内部为 Compose [BasicTextField]，文本/光标/选区由 [TextFieldValue] 持有）。
 *
 * 对齐 #769 桌面口径：裸 String 受控重载会把选区强制拉到末尾，点选定位、中间插入、
 * 粘贴后光标都会跳末尾；内部状态持有后选区由 Compose 维护，仅当外部受控文本（草稿回灌 /
 * 编辑回填 / 清空）与内部不一致时才回填，回填光标落末尾。
 *
 * 外观与原原生框一致：顶部对齐、多行内部竖向滚动、指定字号/行高/字体、提示色；长按划选、
 * 复制/剪切/全选由 Compose 内建选择能力承担，选择手柄/高亮色与消息正文保持一致。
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

    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text, selection = TextRange(text.length)))
    }
    // 外部受控文本变化（草稿回灌 / 编辑回填 / 清空）时才回填内部值，避免打断正在进行的选区。
    LaunchedEffect(text) {
        if (fieldValue.text != text) {
            fieldValue = TextFieldValue(text, selection = TextRange(text.length))
        }
    }

    val selectionColors = remember(c.brandText, c.brandPrimary) {
        TextSelectionColors(
            handleColor = c.brandText,
            backgroundColor = c.brandPrimary.copy(alpha = 0.22f),
        )
    }

    val fieldModifier = if (focusRequester != null) {
        modifier.focusRequester(focusRequester)
    } else {
        modifier
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
        BasicTextField(
            value = fieldValue,
            onValueChange = { next ->
                fieldValue = next
                onValueChange(next.text)
            },
            modifier = fieldModifier.onFocusChanged { onFocusChanged(it.isFocused) },
            textStyle = TextStyle(
                color = textColor,
                fontSize = fontSizeSp.sp,
                lineHeight = lineHeightSp.sp,
                fontFamily = fontFamily,
            ),
            maxLines = maxLines,
            keyboardOptions = KeyboardOptions(
                capitalization = capitalization,
                autoCorrect = autoCorrect,
            ),
            cursorBrush = SolidColor(c.brandText),
            interactionSource = interactionSource,
            decorationBox = { innerTextField ->
                Box {
                    if (fieldValue.text.isEmpty()) {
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
