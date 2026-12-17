package io.github.tmxia.deepseekr.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.data.HistoryTreeNode
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.buildHistoryTree
import io.github.tmxia.deepseekr.data.replyText
import io.github.tmxia.deepseekr.theme.DsTheme
import io.github.tmxia.deepseekr.theme.Strings
import io.github.tmxia.deepseekr.ui.handCursor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 会话历史分支导航面板：以用户提问为节点，其下挂全部回复版本（含未选中分支）。
 * 桌面端鼠标悬停节点自动展开简要信息卡（时间戳 + 消息短 id）；点击节点定位到对应消息。
 */
@Composable
fun HistoryTreePanel(
    session: Session?,
    onSelect: (messageId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = DsTheme.colors
    val tree = remember(session) { session?.let { buildHistoryTree(it) } ?: emptyList() }
    var hoveredId by remember { mutableStateOf<String?>(null) }
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(c.sidebarFill)
            .border(width = 1.dp, color = c.borderL1, shape = androidx.compose.ui.graphics.RectangleShape),
    ) {
        Text(
            Strings.get("historyTreeTitle"),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = c.labelTertiary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        )
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            tree.forEach { question ->
                QuestionNodeRow(
                    node = question,
                    hovered = hoveredId == question.id,
                    onHover = { hoveredId = if (it) question.id else null },
                    onSelect = { onSelect(question.id) },
                    timeFmt = timeFmt,
                )
                question.replies.forEach { reply ->
                    ReplyNodeRow(
                        node = reply,
                        hovered = hoveredId == reply.id,
                        onHover = { hoveredId = if (it) reply.id else null },
                        onSelect = { onSelect(reply.id) },
                        timeFmt = timeFmt,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuestionNodeRow(
    node: HistoryTreeNode.QuestionNode,
    hovered: Boolean,
    onHover: (Boolean) -> Unit,
    onSelect: () -> Unit,
    timeFmt: SimpleDateFormat,
) {
    val c = DsTheme.colors
    val preview = node.msg.content.replace("\n", " ").trim()
    NodeRowShell(
        hovered = hovered,
        onHover = onHover,
        onSelect = onSelect,
        time = timeFmt.format(Date(node.createdAt)),
        shortId = node.id.take(8),
        leading = {
            Box(
                Modifier.size(7.dp).clip(CircleShape).background(c.brandPrimary),
            )
        },
        indent = 16.dp,
    ) {
        Text(
            preview,
            fontSize = 13.sp,
            color = c.labelPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ReplyNodeRow(
    node: HistoryTreeNode.ReplyNode,
    hovered: Boolean,
    onHover: (Boolean) -> Unit,
    onSelect: () -> Unit,
    timeFmt: SimpleDateFormat,
) {
    val c = DsTheme.colors
    val preview = replyText(node.msg).replace("\n", " ").trim()
    NodeRowShell(
        hovered = hovered,
        onHover = onHover,
        onSelect = onSelect,
        time = timeFmt.format(Date(node.createdAt)),
        shortId = node.id.take(8),
        leading = {
            Box(
                Modifier.size(7.dp).clip(CircleShape)
                    .background(if (node.isSelected) c.brandText else c.labelTertiary),
            )
        },
        indent = 30.dp,
    ) {
        Text(
            preview,
            fontSize = 13.sp,
            color = if (node.isSelected) c.brandText else c.labelSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (node.branchTotal > 1) {
            Spacer(Modifier.width(6.dp))
            Text(
                "${node.branchIndex}/${node.branchTotal}",
                fontSize = 11.sp,
                color = c.labelTertiary,
            )
        }
    }
}

@Composable
private fun NodeRowShell(
    hovered: Boolean,
    onHover: (Boolean) -> Unit,
    onSelect: () -> Unit,
    time: String,
    shortId: String,
    leading: @Composable () -> Unit,
    indent: androidx.compose.ui.unit.Dp,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val c = DsTheme.colors
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = indent, end = 12.dp, top = 6.dp, bottom = 6.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (hovered) c.interactiveBgHover else androidx.compose.ui.graphics.Color.Transparent)
                .handCursor()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onSelect,
                )
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            when (event.type) {
                                PointerEventType.Enter -> onHover(true)
                                PointerEventType.Exit -> onHover(false)
                            }
                        }
                    }
                }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            leading()
            content()
        }
        if (hovered) {
            NodeInfoCard(
                time = time,
                shortId = shortId,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 12.dp),
            )
        }
    }
}

@Composable
private fun NodeInfoCard(
    time: String,
    shortId: String,
    modifier: Modifier = Modifier,
) {
    val c = DsTheme.colors
    Column(
        modifier = modifier
            .widthIn(max = 180.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.tooltipBg)
            .border(1.dp, c.borderL1, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(time, fontSize = 12.sp, color = c.labelTertiary)
        Text("id=$shortId", fontSize = 12.sp, color = c.labelTertiary)
    }
}
