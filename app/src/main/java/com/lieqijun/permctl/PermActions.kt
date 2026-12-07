package com.lieqijun.permctl

/**
 * 一个权限 / 一条 AppOp 能做的动作。
 *
 * 为什么单独抽出来：应用详情、按权限详情、新装应用权限三个页面都要给这套选项，
 * 各写一份的结果是同一件事叫三个名字 —— 列表徽标写「仅前台」，菜单里叫「仅前台允许」，
 * 用户没法把两边对上。所以动作文案和状态文案在这里各定义一次，
 * 两边都从这里取，改一处就全对上。
 */
object PermActions {

    class Act(val key: String, val label: String)

    /** 状态徽标用的文字，与 [list] 里的选项逐字一致（去掉括号里的解释） */
    const val T_ALLOW = "允许"
    const val T_FOREGROUND = "仅前台允许"
    const val T_IGNORE = "忽略"
    const val T_DENY = "拒绝"
    const val T_DEFAULT = "恢复默认"
    const val T_UNSET = "未设置"

    /**
     * @param canPerm 是运行时权限，`pm grant/revoke` 改得动
     * @param hasOp   有对应的 AppOp，`cmd appops set` 改得动
     *
     * 两者都成立时不再单列「AppOp 允许」：允许本来就是两边一起放开，
     * 分成两个「允许」只会让人以为有什么区别。
     */
    fun list(canPerm: Boolean, hasOp: Boolean): List<Act> {
        val out = ArrayList<Act>(7)
        if (canPerm) {
            out.add(Act("allow", T_ALLOW))
            out.add(Act("revoke", "拒绝（撤销权限）"))
            out.add(Act("ask", "每次询问"))
        }
        if (hasOp) {
            if (!canPerm) out.add(Act("op_allow", T_ALLOW))
            out.add(Act("foreground", T_FOREGROUND))
            out.add(Act("ignore", T_IGNORE))
            out.add(Act("deny", T_DENY))
            out.add(Act("default", T_DEFAULT))
        }
        return out
    }

    /** 动作 → 结果提示里用的说法 */
    fun text(key: String): String = when (key) {
        "allow", "op_allow" -> "允许"
        "revoke" -> "撤销权限"
        "ask" -> "设为每次询问"
        "foreground" -> "仅前台允许"
        "ignore" -> "忽略"
        "deny" -> "拒绝"
        "default" -> "恢复默认"
        else -> key
    }

    /**
     * 真正执行。返回是否「至少有一条命令成功」——注意 `pm` / `appops` 失败时
     * 也常常返回 0，所以调用方一律要重读真相，别把这个返回值当结论。
     *
     * 两个刻意的处理：
     *
     *  1. 运行时权限 + 忽略/拒绝/仅前台：**同时撤销运行时权限**。
     *     AppOp 只是权限的附属开关，很多系统版本在权限检查里根本不看它
     *     （蓝牙广播、附近 Wi-Fi 设备这类就是典型：`appops set ignore` 之后
     *     应用照样能广播），要真的拦住只能把权限撤掉。撤销会结束目标进程，
     *     这是系统行为。
     *  2. 普通权限没有运行时开关，「拒绝」只能落在 AppOp 上。
     */
    fun apply(pkg: String, perm: String, op: String, canPerm: Boolean, key: String): Boolean {
        return when (key) {
            "allow", "op_allow" -> {
                var ok = false
                if (canPerm) ok = Shell.setPerm(pkg, perm, true)
                if (op.isNotEmpty()) ok = Shell.setOp(pkg, op, "allow") || ok
                ok
            }
            "revoke" -> when {
                canPerm -> Shell.setPerm(pkg, perm, false)
                op.isNotEmpty() -> Shell.setOp(pkg, op, "deny")
                else -> false
            }
            "ask" -> Shell.resetToAsk(pkg, perm)
            else -> {
                if (op.isEmpty()) return false
                var ok = Shell.setOp(pkg, op, key)
                if (canPerm && key != "allow") {
                    ok = Shell.setPerm(pkg, perm, false) || ok
                }
                ok
            }
        }
    }

    /**
     * 「命令改不动」的权限，说清楚到底为什么。
     *
     * 以前只有一句「这个权限没法用命令改」，用户没法判断是工具没做还是系统不给。
     * 实际情况分两种：安装时授予的普通权限（系统在安装那一刻就给了，没有运行时开关），
     * 或者签名权限（状态在 secure settings 里）。前者往往还有一个真正管用的闸门，
     * 一并说出来。
     */
    fun noLeverNote(perm: String): String {
        val short = perm.removePrefix("android.permission.")
        val gated = Catalog.gatedBy[short]
        val sb = StringBuilder()
        sb.append("这是「安装时授予」的普通权限：系统在安装那一刻就给了，没有运行时开关，")
        sb.append("`pm` 和 `appops` 都改不动 —— 不是这个工具没做。")
        if (!gated.isNullOrEmpty()) {
            sb.append("\n\n它的实际能力挂在「")
            sb.append(gated.joinToString("」「") { Catalog.permLabel("android.permission.$it") })
            sb.append("」上。想拦住行为，去关那一个才有用。")
        }
        return sb.toString()
    }
}
