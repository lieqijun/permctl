package com.lieqijun.permctl

import android.graphics.drawable.Drawable

/** 列表里的一个应用 */
data class AppEntry(
    val pkg: String,
    val label: String,
    val uid: Int,
    val system: Boolean,
    val icon: Drawable?,
    /** PackageInfo.firstInstallTime，毫秒 */
    val firstInstall: Long = 0L,
    /** PackageInfo.lastUpdateTime，毫秒 */
    val lastUpdate: Long = 0L
)

/** 所有列表共用的一行，靠 header 区分分组标题 */
class ListItem(
    val title: String,
    val sub: String = "",
    val badge: String = "",
    val badgeColor: Int = 0,
    val icon: Drawable? = null,
    val header: Boolean = false,
    /** 多选时选中：整行底色加深，代替勾选框 */
    val highlight: Boolean = false,
    val payload: Any? = null
)

/**
 * 一条权限的当前状态。
 *
 * `dumpsys package` 里除了 `granted=true/false`，后面还跟着一串 flags，
 * 那里才藏着「用户到底有没有做过决定」：
 *
 *  - granted=true                          → 已允许
 *  - granted=true + ONE_TIME               → 仅本次允许（进程退出就自动收回）
 *  - granted=false + USER_SET / USER_FIXED → 用户明确拒绝过，下次请求不再弹窗
 *  - granted=false + 没有上述 flag          → 还没问过，下次使用时会弹窗询问
 *
 * 后两种在系统里的表现完全不同，混成一个「已拒绝」会让人误以为应用再也不会问了。
 */
class PermState(val granted: Boolean, val flags: String) {

    /** 仅本次允许 */
    val oneTime: Boolean
        get() = flags.contains("ONE_TIME")

    /** 用户是否明确表过态（允许过或拒绝过），而不是「从没问过」 */
    val decided: Boolean
        get() = flags.contains("USER_SET") ||
            flags.contains("USER_FIXED") ||
            flags.contains("USER_POLICY")
}

const val KIND_PERM = 1
const val KIND_OP = 2

// ---------------- 应用列表排序 ----------------

const val SORT_NAME = 0
const val SORT_INSTALL_DESC = 1
const val SORT_INSTALL_ASC = 2
const val SORT_UPDATE_DESC = 3
const val SORT_UPDATE_ASC = 4

/** 下标就是上面那组常量，弹窗里按这个顺序列 */
val SORT_LABELS = arrayOf(
    "按应用名称",
    "按安装时间（新 → 旧）",
    "按安装时间（旧 → 新）",
    "按更新时间（新 → 旧）",
    "按更新时间（旧 → 新）"
)

/**
 * 详情页改过东西之后，别的页面回来要重新读一遍状态。
 *
 * 为什么是「代数」而不是一个布尔：布尔只能表达「有人改过」。两个页面同时开着时，
 * A 改完回到 B、B 改完回到 A，先回去的那个把布尔清掉，后回去的看到 false，
 * 就永远停在旧状态上 —— 用户看到的就是「按应用里改了，按权限里还是老的」。
 * 代数只增不减，每个页面记下自己上次画的是哪一代，回来比一下就知道要不要重读。
 */
object Dirty {

    @Volatile
    var gen = 0

    fun mark() {
        gen++
    }
}

/**
 * 新装默认规则。
 *
 * 只允许「收紧」类动作：
 *  - kind = KIND_PERM，action 是 revoke（撤销）/ coarse（仅大致位置，只对精确位置有意义）
 *  - kind = KIND_OP，action 是 ignore / deny / foreground
 * 永远不提供 grant / allow —— 规则写错最坏是某个应用缺权限，
 * 而不是一批应用被静默授权。coarse 也属于收紧：它撤掉精确、保留大致，
 * 绝不主动授给应用更多位置能力。
 */
data class Rule(
    val kind: Int,
    val key: String,
    val label: String,
    val action: String,
    var enabled: Boolean = true
)
