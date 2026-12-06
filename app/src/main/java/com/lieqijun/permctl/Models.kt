package com.lieqijun.permctl

import android.graphics.drawable.Drawable

/** 列表里的一个应用 */
data class AppEntry(
    val pkg: String,
    val label: String,
    val uid: Int,
    val system: Boolean,
    val icon: Drawable?
)

/** 所有列表共用的一行，靠 header 区分分组标题 */
class ListItem(
    val title: String,
    val sub: String = "",
    val badge: String = "",
    val badgeColor: Int = 0,
    val icon: Drawable? = null,
    val header: Boolean = false,
    val payload: Any? = null
)

const val KIND_PERM = 1
const val KIND_OP = 2

/** 详情页改过东西之后，主界面回来要重新读一遍状态 */
object Dirty {
    @Volatile
    var changed = false
}

/**
 * 新装默认规则。
 *
 * 只允许「收紧」类动作：
 *  - kind = KIND_PERM，action 固定 revoke
 *  - kind = KIND_OP，action 是 ignore / deny / foreground
 * 永远不提供 grant / allow —— 规则写错最坏是某个应用缺权限，
 * 而不是一批应用被静默授权。
 */
data class Rule(
    val kind: Int,
    val key: String,
    val label: String,
    val action: String,
    var enabled: Boolean = true
) {
    fun actionText(): String = when {
        kind == KIND_PERM -> "撤销"
        action == "ignore" -> "忽略"
        action == "deny" -> "拒绝"
        action == "foreground" -> "仅前台"
        else -> action
    }

    fun targetText(): String = if (kind == KIND_PERM) "权限" else "AppOps"
}
