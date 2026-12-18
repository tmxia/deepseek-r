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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.data.HistoryTreeNode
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
 *
 * 交互：
 * - 单版本提问：点击跳转到该回复顶部，面板不另列回复简介；
 * - 多版本提问：默认折叠，点击展开版本列表并跳到最新版本顶部，再点收起；
 * - 回复节点：点击跳转到对应消息，并切换简要信息卡（时间戳 + 消息短 id），再次点击收起。
 * 除当前点击选中的条目做品牌色差外，其余条目保持正常色；节点默认仅显示圆点与标题。
 */
@Composable
fun HistoryTreePanel(
    session: Session?,
    onSelect: (messageId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = DsTheme.colors
    val tree = remember(session) { session?.let { buildHistoryTree(it) } ?: emptyList() }
    // 折叠/信息卡/选中态均绑定当前会话，切换会话后重置，避免残留旧高亮与展开。
    var expandedIds by remember(session?.id) { mutableStateOf<Set<String>>(emptySet()) }
    var infoId by remember(session?.id) { mutableStateOf<String?>(null) }
    // 当前点击选中的条目：仅此条目做品牌色差，其余保持正常色。
    var selectedId by remember(session?.id) { mutableStateOf<String?>(null) }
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
                val expanded = question.id in expandedIds
                val replies = question.replies
                val multi = replies.size > 1
                // 多版本时的最新版本：按创建时间取最新一条。
                val latest = replies.maxByOrNull { it.createdAt }
                QuestionNodeRow(
                    node = question,
                    expanded = expanded,
                    multi = multi,
                    selected = selectedId == question.id,
                    onToggle = {
                        when {
                            replies.isEmpty() -> Unit
                            // 单版本：点击直接切到该回复顶部，提问行做选中色差，面板不另列回复行。
                            !multi -> {
                                selectedId = question.id
                                onSelect(replies[0].id)
                            }
                            // 多版本：首次点击展开版本列表并跳到最新版本顶部；已展开再点收起。
                            !expanded -> {
                                expandedIds = expandedIds + question.id
                                latest?.let {
                                    selectedId = it.id
                                    onSelect(it.id)
                                }
                            }
                            else -> expandedIds = expandedIds - question.id
                        }
                    },
                )
                // 仅多版本在展开后列出各版本；单版本不显示回复简介。
                if (multi && expanded) {
                    replies.forEach { reply ->
                        ReplyNodeRow(
                            node = reply,
                            selected = selectedId == reply.id,
                            info = infoId == reply.id,
                            onSelect = {
                                selectedId = reply.id
                                onSelect(reply.id)
                                infoId = if (infoId == reply.id) null else reply.id
                            },
                            timeFmt = timeFmt,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionNodeRow(
    node: HistoryTreeNode.QuestionNode,
    expanded: Boolean,
    multi: Boolean,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val c = DsTheme.colors
    val preview = node.msg.content.replace("\n", " ").trim()
    // 多版本：箭头可见，展开为品牌色、折叠为弱色；单版本无箭头。
    val arrowTint = when {
        !multi -> Color.Transparent
        expanded -> c.brandPrimary
        else -> c.labelTertiary
    }
    val dotColor = when {
        selected -> c.brandPrimary
        multi -> c.brandPrimary
        else -> c.labelTertiary
    }
    val rowBg = if (selected) c.sidebarNavItemActiveAccent else Color.Transparent
    val titleColor = if (selected) c.brandText else c.labelPrimary
    Row(
        Modifier.fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 3.dp, bottom = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .handCursor()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            if (multi) {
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
        if (multi) {
            Text(
                "${node.replies.size}",
                fontSize = 11.sp,
                color = c.labelTertiary,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

@Composable
private fun ReplyNodeRow(
    node: HistoryTreeNode.ReplyNode,
    selected: Boolean,
    info: Boolean,
    onSelect: () -> Unit,
    timeFmt: SimpleDateFormat,
) {
    val c = DsTheme.colors
    val preview = replyText(node.msg).replace("\n", " ").trim()
    val rowBg = if (selected) c.sidebarNavItemActiveAccent else Color.Transparent
    val titleColor = if (selected) c.brandText else c.labelSecondary
    val dotColor = if (selected) c.brandPrimary else c.labelTertiary
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp)) {
        Row(
            Modifier.fillMaxWidth()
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
            Spacer(Modifier.width(18.dp))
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
            if (node.branchTotal > 1) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "${node.branchIndex}/${node.branchTotal}",
                    fontSize = 11.sp,
                    color = c.labelTertiary,
                )
            }
        }
        if (info) {
            NodeInfoCard(
                time = timeFmt.format(Date(node.createdAt)),
                shortId = node.id.take(8),
                modifier = Modifier.padding(start = 40.dp, bottom = 6.dp),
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
