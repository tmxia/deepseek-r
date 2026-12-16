package io.github.lijiahua1024.dsnative.ui.input

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp

/**
 * 编辑框桌面复刻：Android 端为 AndroidView 包裹原生 EditText（TextWatcher/焦点监听/行高/光标）；
 * 桌面等价用 Compose [BasicTextField]，文本/提示/颜色/字号/行高/最大行数/大小写自动纠正口径对齐。
 * 原生 EditText 句柄（editTextRef → requestFocus/clearFocus/IMM）在桌面由 FocusRequester 链替代，
 * 随 ChatInput 平移时接入；本组件只暴露文本与焦点回调。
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

    val fieldModifier = if (focusRequester != null) {
        modifier.focusRequester(focusRequester)
    } else {
        modifier
    }

    BasicTextField(
        value = text,
        onValueChange = onValueChange,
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
        interactionSource = interactionSource,
        decorationBox = { innerTextField ->
            if (text.isEmpty()) {
                androidx.compose.foundation.layout.Box {
                    androidx.compose.material3.Text(
                        hint,
                        color = hintColor,
                        fontSize = fontSizeSp.sp,
                        lineHeight = lineHeightSp.sp,
                        fontFamily = fontFamily,
                    )
                    innerTextField()
                }
            } else {
                innerTextField()
            }
        },
    )
}
