package io.github.lijiahua1024.dsnative.api

import kotlinx.serialization.Serializable


data class BuiltinRole(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val directive: String,
)


/** 用户自定义角色；name 为用户母语名称，指令为空时等同通用助手。 */
@Serializable
data class CustomRole(
    val id: String,
    val name: String,
    val directive: String,
    val createdAt: Long,
    val updatedAt: Long,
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


/** 统一角色描述：内置与自定义角色共用，供文案展示与指令注入。 */
data class RoleInfo(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val directive: String,
    val custom: Boolean,
)


/** 自定义角色内存快照，由 data 层 RoleStore 初始化与变更时同步；api 层不反向依赖 data。 */
@Volatile
var customRoleSnapshot: List<CustomRole> = emptyList()


fun resolveRole(id: String?): RoleInfo {
    BUILTIN_ROLES.firstOrNull { it.id == id }?.let {
        return RoleInfo(it.id, it.labelZh, it.labelEn, it.directive, false)
    }
    customRoleSnapshot.firstOrNull { it.id == id }?.let {
        return RoleInfo(it.id, it.name, it.name, it.directive, true)
    }
    val general = BUILTIN_ROLES.first()
    return RoleInfo(general.id, general.labelZh, general.labelEn, general.directive, false)
}


fun isKnownRoleId(id: String?): Boolean = id != null &&
    (BUILTIN_ROLES.any { it.id == id } || customRoleSnapshot.any { it.id == id })
