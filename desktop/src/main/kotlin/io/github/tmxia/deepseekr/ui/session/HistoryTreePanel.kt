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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.data.HistoryNode
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.flattenMessageTree
import io.github.tmxia.deepseekr.data.replyText
import io.github.tmxia.deepseekr.data.visibleMessageIdSet
import io.github.tmxia.deepseekr.theme.DsTheme
import io.github.tmxia.deepseekr.theme.Strings
import io.github.tmxia.deepseekr.ui.handCursor

/**
 * 会话历史导航面板：全量节点 DFS 打平后同级平铺，不做父子层级缩进、不折叠隐藏。
 *
 * 着色优先级：当前选中（[currentId]）紫色 > 可见链上节点品牌蓝 > 旁路分支灰色。
 * 点击任意节点定位到对应消息；右侧数字表示该节点下挂的分叉版本数。
 */
@Composable
fun HistoryTreePanel(
    session: Session?,
    currentId: String?,
    onSelect: (messageId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = DsTheme.colors
    val flat = remember(session) { session?.let { flattenMessageTree(it) } ?: emptyList() }
    val visibleIds = remember(session) { session?.let { visibleMessageIdSet(it) } ?: emptySet() }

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
            flat.forEach { node ->
                TreeNodeRow(
                    node = node,
                    visibleIds = visibleIds,
                    currentId = currentId,
                    onSelect = { onSelect(node.id) },
                )
            }
        }
    }
}

@Composable
private fun TreeNodeRow(
    node: HistoryNode,
    visibleIds: Set<String>,
    currentId: String?,
    onSelect: (String) -> Unit,
) {
    val c = DsTheme.colors
    val hasChildren = node.children.isNotEmpty()
    val onPath = node.id in visibleIds
    val isCurrent = currentId == node.id
    val preview = nodePreview(node.msg).replace("\n", " ").trim()

    val dotColor = when {
        isCurrent -> c.brandSelect
        onPath -> c.brandPrimary
        else -> c.labelTertiary
    }
    val rowBg = if (isCurrent) c.selectAccent else Color.Transparent
    val titleColor = when {
        isCurrent -> c.brandSelect
        onPath -> c.labelPrimary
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
                onClick = { onSelect(node.id) },
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(14.dp),
            contentAlignment = Alignment.Center,
        ) {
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
        if (hasChildren) {
            Text(
                "${node.children.size}",
                fontSize = 11.sp,
                color = c.labelTertiary,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

private fun nodePreview(msg: Message): String = when (msg) {
    is Message.User -> msg.content
    is Message.Assistant -> replyText(msg)
}
