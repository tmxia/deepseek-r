package io.github.tmxia.deepseekr.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import io.github.tmxia.deepseekr.theme.dsPainterResource as painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.data.HistoryGroup
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.groupMessagesByQuestion
import io.github.tmxia.deepseekr.data.replyText
import io.github.tmxia.deepseekr.theme.DsTheme
import io.github.tmxia.deepseekr.theme.Strings
import io.github.tmxia.deepseekr.ui.handCursor

/**
 * 会话历史导航面板：以提问（User）为组头顺序排列；该提问下的回复（Assistant，
 * 含多个重生版本）默认折叠、缩进降级在对应提问气泡之下，展开后才列出。
 *
 * 着色优先级：当前选中（[currentId]）紫色 > 展开节点品牌蓝 > 其余默认灰色。
 * 点击组头展开/收起其下回复；点击回复定位到对应消息。
 */
@Composable
fun HistoryTreePanel(
    session: Session?,
    currentId: String?,
    onSelect: (messageId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = DsTheme.colors
    val groups = remember(session) { session?.let { groupMessagesByQuestion(it) } ?: emptyList() }
    // 当前选中回复所属的提问 id，默认展开该组，使紫色当前项可见。
    val currentParentId = remember(session, currentId) {
        session?.messages?.firstOrNull { it.id == currentId }?.parentId
    }
    // 展开态只随会话切换重置；选中跳转/消息切换不重置用户手动展开的组，避免面板闪烁。
    var expandedIds by remember(session?.id) {
        mutableStateOf(currentParentId?.let { setOf(it) } ?: emptySet())
    }
    // 选中切到新组时并入当前组（不收起其他组），保证紫色当前项可见。
    LaunchedEffect(currentParentId) {
        val p = currentParentId ?: return@LaunchedEffect
        if (p !in expandedIds) expandedIds = expandedIds + p
    }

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
        // 惰性列表：长会话只组合可视区行，打开与滚动不因全量组合掉帧。
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            groups.forEach { group ->
                val question = group.question
                val replies = group.replies
                val expanded = question.id in expandedIds
                item(key = "q-${question.id}") {
                    QuestionRow(
                        group = group,
                        expanded = expanded,
                        currentId = currentId,
                        hasReplies = replies.isNotEmpty(),
                        onToggle = {
                            expandedIds = if (question.id in expandedIds) expandedIds - question.id else expandedIds + question.id
                        },
                        onSelect = { onSelect(question.id) },
                    )
                }
                if (expanded) {
                    items(replies, key = { "r-${it.id}" }) { reply ->
                        ReplyRow(
                            reply = reply,
                            currentId = currentId,
                            onSelect = { onSelect(reply.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionRow(
    group: HistoryGroup,
    expanded: Boolean,
    currentId: String?,
    hasReplies: Boolean,
    onToggle: () -> Unit,
    onSelect: () -> Unit,
) {
    val c = DsTheme.colors
    val id = group.question.id
    val isCurrent = currentId == id
    val preview = remember(id) { group.question.preview().replace("\n", " ").trim() }

    val arrowTint = when {
        isCurrent -> c.brandSelect
        expanded -> c.brandPrimary
        else -> c.labelTertiary
    }
    val dotColor = when {
        isCurrent -> c.brandSelect
        expanded -> c.brandPrimary
        else -> c.labelTertiary
    }
    val rowBg = if (isCurrent) c.selectAccent else Color.Transparent
    val titleColor = when {
        isCurrent -> c.brandSelect
        expanded -> c.labelPrimary
        else -> c.labelSecondary
    }

    Row(
        Modifier.fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 3.dp, bottom = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .handCursor()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (hasReplies) onToggle() else onSelect() },
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            if (hasReplies) {
                Icon(
                    painterResource(if (expanded) io.github.tmxia.deepseekr.R.drawable.ic_chevron_down_14
                    else io.github.tmxia.deepseekr.R.drawable.ic_chevron_right),
                    null,
                    tint = arrowTint,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Box(Modifier.width(14.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            preview,
            fontSize = 13.sp,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (hasReplies) {
            Text(
                "${group.replies.size}",
                fontSize = 11.sp,
                color = c.labelTertiary,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

@Composable
private fun ReplyRow(
    reply: Message.Assistant,
    currentId: String?,
    onSelect: () -> Unit,
) {
    val c = DsTheme.colors
    val id = reply.id
    val isCurrent = currentId == id
    val preview = remember(id) { replyText(reply).replace("\n", " ").trim() }

    val dotColor = if (isCurrent) c.brandSelect else c.labelTertiary
    val rowBg = if (isCurrent) c.selectAccent else Color.Transparent
    val titleColor = if (isCurrent) c.brandSelect else c.labelSecondary

    Row(
        Modifier.fillMaxWidth()
            // 回复缩进一级，视觉降级在提问气泡之下。
            .padding(start = 16.dp + 18.dp, end = 12.dp, top = 3.dp, bottom = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .handCursor()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSelect,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(14.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            preview,
            fontSize = 13.sp,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun Message.preview(): String = when (this) {
    is Message.User -> content
    is Message.Assistant -> replyText(this)
}
