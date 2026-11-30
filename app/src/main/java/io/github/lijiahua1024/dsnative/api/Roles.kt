package io.github.lijiahua1024.dsnative.api










data class BuiltinRole(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val directive: String,
)


const val GENERAL_ROLE_ID = "general"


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


fun roleById(id: String?): BuiltinRole =
    BUILTIN_ROLES.firstOrNull { it.id == id } ?: BUILTIN_ROLES.first()


fun isKnownRoleId(id: String?): Boolean = id != null && BUILTIN_ROLES.any { it.id == id }
