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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.data.HistoryNode
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.buildMessageTree
import io.github.tmxia.deepseekr.data.replyText
import io.github.tmxia.deepseekr.data.visibleMessageIdSet
import io.github.tmxia.deepseekr.theme.DsTheme
import io.github.tmxia.deepseekr.theme.Strings
import io.github.tmxia.deepseekr.ui.handCursor

/**
 * 会话历史分支导航面板：按父子关系递归呈现整棵消息树（含未选中旁路分叉）。
 *
 * 交互：
 * - 内部节点（有子消息）：点击展开/收起其下分支，不跳转；
 * - 叶子节点（无子消息）：点击跳转到对应消息；
 * - 当前可见链上的节点默认展开并以主文字色呈现，旁路分支弱色。
 */
@Composable
fun HistoryTreePanel(
    session: Session?,
    onSelect: (messageId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = DsTheme.colors
    val tree = remember(session) { session?.let { buildMessageTree(it) } ?: emptyList() }
    val visibleIds = remember(session) { session?.let { visibleMessageIdSet(it) } ?: emptySet() }
    // 默认展开当前可见链路径；旁路分叉保持折叠。
    var expandedIds by remember(session?.id) { mutableStateOf(visibleIds) }
    var selectedId by remember(session?.id) { mutableStateOf<String?>(null) }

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
            tree.forEach { node ->
                TreeNodeRow(
                    node = node,
                    depth = 0,
                    visibleIds = visibleIds,
                    expandedIds = expandedIds,
                    selectedId = selectedId,
                    onToggle = { id ->
                        expandedIds = if (id in expandedIds) expandedIds - id else expandedIds + id
                    },
                    onSelect = { id ->
                        selectedId = id
                        onSelect(id)
                    },
                )
            }
        }
    }
}

@Composable
private fun TreeNodeRow(
    node: HistoryNode,
    depth: Int,
    visibleIds: Set<String>,
    expandedIds: Set<String>,
    selectedId: String?,
    onToggle: (String) -> Unit,
    onSelect: (String) -> Unit,
) {
    val c = DsTheme.colors
    val expanded = node.id in expandedIds
    val hasChildren = node.children.isNotEmpty()
    val onPath = node.id in visibleIds
    val selected = selectedId == node.id
    val preview = nodePreview(node.msg).replace("\n", " ").trim()

    val arrowTint = if (expanded) c.brandPrimary else c.labelTertiary
    val dotColor = when {
        selected -> c.brandPrimary
        onPath -> c.brandPrimary
        else -> c.labelTertiary
    }
    val rowBg = if (selected) c.sidebarNavItemActiveAccent else Color.Transparent
    val titleColor = when {
        selected -> c.brandText
        onPath -> c.labelPrimary
        else -> c.labelSecondary
    }

    Row(
        Modifier.fillMaxWidth()
            .padding(start = (16 + depth * 14).dp, end = 12.dp, top = 3.dp, bottom = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .handCursor()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (hasChildren) onToggle(node.id) else onSelect(node.id) },
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 固定箭头列：仅有子节点的内部节点显示展开箭头。
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            if (hasChildren) {
                Icon(
                    painterResource(if (expanded) io.github.tmxia.deepseekr.R.drawable.ic_chevron_down_14
                    else io.github.tmxia.deepseekr.R.drawable.ic_chevron_right),
                    null,
                    tint = arrowTint,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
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

    if (expanded) {
        node.children.forEach { child ->
            TreeNodeRow(
                node = child,
                depth = depth + 1,
                visibleIds = visibleIds,
                expandedIds = expandedIds,
                selectedId = selectedId,
                onToggle = { onToggle(it) },
                onSelect = { onSelect(it) },
            )
        }
    }
}

private fun nodePreview(msg: Message): String = when (msg) {
    is Message.User -> msg.content
    is Message.Assistant -> replyText(msg)
}
