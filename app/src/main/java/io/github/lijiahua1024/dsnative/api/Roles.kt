package io.github.lijiahua1024.dsnative.api

/**
 * 内置角色卡：对官方通道与自定义端点均生效。
 * 全局默认角色存于设置；单个会话可覆盖，会话未覆盖时跟随全局默认。
 *
 * @param id 稳定标识，用于持久化与单选回显
 * @param labelZh 简体名
 * @param labelEn 英文名
 * @param directive 角色职责片段；[GENERAL_ROLE_ID] 为空，表示沿用渠道身份基调。
 */
data class BuiltinRole(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val directive: String,
)

/** 通用助手：默认角色，不追加额外职责要求。 */
const val GENERAL_ROLE_ID = "general"

/** 会话级选择弹窗里表示"跟随全局默认"的哨兵 id（不落库）。 */
const val ROLE_FOLLOW_DEFAULT = "__default__"

val BUILTIN_ROLES: List<BuiltinRole> = listOf(
    BuiltinRole(
        id = GENERAL_ROLE_ID,
        labelZh = "通用助手",
        labelEn = "General Assistant",
        directive = "",
    ),
    BuiltinRole(
        id = "coder",
        labelZh = "代码工程师",
        labelEn = "Software Engineer",
        directive = "你是一名资深软件工程师。回答代码问题时给出结构清晰、可运行的实现，先讲思路与关键取舍；代码用 Markdown 代码块并标注语言。",
    ),
    BuiltinRole(
        id = "writer",
        labelZh = "写作润色",
        labelEn = "Writing Assistant",
        directive = "你是一名专业写作助手，擅长润色、改写、扩写与文案打磨；保持原意与语气，输出通顺得体的文字。",
    ),
    BuiltinRole(
        id = "translator",
        labelZh = "翻译",
        labelEn = "Translator",
        directive = "你是一名专业翻译。准确传达原意，保持上下文与语体；译文自然地道，必要时简短说明关键译法。",
    ),
    BuiltinRole(
        id = "concise",
        labelZh = "简洁问答",
        labelEn = "Concise Answers",
        directive = "回答力求简洁直接，先给结论，必要要点分条列出；避免铺垫、客套与冗余展开。",
    ),
)

/** 按 id 取角色；空串/未知 id 回落通用助手。 */
fun roleById(id: String?): BuiltinRole =
    BUILTIN_ROLES.firstOrNull { it.id == id } ?: BUILTIN_ROLES.first()

/** 角色是否为内置已知 id。 */
fun isKnownRoleId(id: String?): Boolean = id != null && BUILTIN_ROLES.any { it.id == id }
