package io.github.lijiahua1024.dsnative.data

/** 拼接助手回复的纯文本段落（过滤工程名前缀）。 */
fun replyText(reply: Message.Assistant): String =
    stripProjectName(reply.blocks.filterIsInstance<ReplyBlock.Text>().joinToString("") { it.text })
