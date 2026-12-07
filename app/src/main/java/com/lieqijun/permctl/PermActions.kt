package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent

/**
 * 一个权限 / 一条 AppOp 能做的动作。
 *
 * 为什么单独抽出来：应用详情、按权限详情、新装应用权限三个页面都要给这套选项，
 * 各写一份的结果是同一件事叫三个名字 —— 列表徽标写「仅前台」，菜单里叫「仅前台允许」，
 * 用户没法把两边对上。所以动作文案和状态文案在这里各定义一次，
 * 两边都从这里取，改一处就全对上。
 *
 * 一条硬规则：**列表徽标上的字，必须能在选项里一字不差地找到**。
 * 徽标写「已允许」、选项写「允许」这种差别看着小，实际就是「这行到底对应哪个选项」
 * 说不清 —— 所以状态文案里不再带「已」字。
 */
object PermActions {

    class Act(val key: String, val label: String)

    /** 状态徽标用的文字，与 [list] 里的选项逐字一致 */
    const val T_ALLOW = "允许"
    const val T_FOREGROUND = "仅前台允许"
    const val T_IGNORE = "忽略"
    const val T_DENY = "拒绝"
    const val T_DEFAULT = "恢复默认"
    const val T_UNSET = "未设置"
    const val T_ASK = "每次询问"
    const val T_ONCE = "仅本次"

    /**
     * @param canPerm 是运行时权限，`pm grant/revoke` 改得动
     * @param hasOp   有对应的 AppOp，`cmd appops set` 改得动
     *
     * 两个能力都有时只给一个「允许」和一个「拒绝」：允许本来就是权限和 AppOp
     * 一起放开、拒绝就是一起收紧，拆成两个同名项只会让人以为有什么区别。
     * 顺序按「放宽 → 中间态 → 收紧」排，允许和每次询问不挨着。
     */
    fun list(canPerm: Boolean, hasOp: Boolean): List<Act> {
        val out = ArrayList<Act>(7)
        if (canPerm) out.add(Act("allow", T_ALLOW))
        if (hasOp) {
            if (!canPerm) out.add(Act("op_allow", T_ALLOW))
            out.add(Act("foreground", T_FOREGROUND))
        }
        if (canPerm) out.add(Act("ask", T_ASK))
        if (hasOp) {
            out.add(Act("ignore", T_IGNORE))
            out.add(Act("deny", T_DENY))
            out.add(Act("default", T_DEFAULT))
        } else if (canPerm) {
            out.add(Act("revoke", T_DENY))
        }
        return out
    }

    /** 动作 → 结果提示里用的说法 */
    fun text(key: String): String = when (key) {
        "allow", "op_allow" -> T_ALLOW
        "revoke", "deny" -> T_DENY
        "ask" -> T_ASK
        "foreground" -> T_FOREGROUND
        "ignore" -> T_IGNORE
        "default" -> T_DEFAULT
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
     *  2. 「每次询问」也要把 AppOp 拨回默认。否则之前设成「忽略」的那条还挂着，
     *     权限清成未决定、AppOp 仍然拦着，界面上「每次询问」等于没生效。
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
            "ask" -> {
                var ok = Shell.resetToAsk(pkg, perm)
                if (op.isNotEmpty()) ok = Shell.setOp(pkg, op, "default") || ok
                ok
            }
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
     * 「命令改不动」的权限：只说两件事 —— 为什么改不动，以及它实际受谁控制。
     *
     * 这里原来挂着「四条可行的路」，越写越长，而人点这一行时想要的其实是一个按钮。
     * 现在路径交给按钮（打开对应权限 / 写入撤销），文字只负责解释。
     */
    fun noLeverNote(perm: String): String {
        val short = perm.removePrefix("android.permission.")
        val gated = Catalog.gatedBy[short]
        val sb = StringBuilder()
        sb.append("这是「安装时授予」的普通权限：装上的那一刻系统就给了，没有运行时开关，")
        sb.append("`pm` 和 `appops` 都改不动 —— 不是这个工具没做。")
        if (!gated.isNullOrEmpty()) {
            sb.append("\n\n它的实际能力挂在「")
            sb.append(gated.joinToString("」「") { Catalog.permLabel("android.permission.$it") })
            sb.append("」上，想拦住行为只能去关那一条。")
        } else {
            sb.append("\n\n它没有对应的 AppOp，也不依赖别的权限，所以除了它自己的授予记录，")
            sb.append("没有别的闸门可关。")
        }
        return sb.toString()
    }
}

/**
 * 「这条权限实际受谁控制」的跳转。
 *
 * `FOREGROUND_SERVICE_CAMERA` 受 `CAMERA` 管、`HIGH_SAMPLING_RATE_SENSORS` 受
 * `BODY_SENSORS` 管 —— 这种权限自己改不动，但那条闸门是可改的运行时权限。
 * 这里统一负责按钮文字和跳转，两个弹窗（应用详情、按权限）共用一份，
 * 免得同一个动作在两边叫两个名字。
 */
object Gate {

    private const val FULL = "android.permission."

    /** 只有一个就写清名字，多个就走「…」弹选择 */
    fun buttonText(ctx: Context, gated: List<String>): String =
        if (gated.size == 1) "打开「" + PkgRepo.permLabel(ctx, FULL + gated[0]) + "」"
        else "打开实际权限…"

    fun open(activity: Activity, gated: List<String>) {
        if (gated.isEmpty()) return
        if (gated.size == 1) {
            jump(activity, gated[0])
            return
        }
        val labels = gated.map { PkgRepo.permLabel(activity, FULL + it) }
        AlertDialog.Builder(activity)
            .setTitle("实际能力挂在")
            .setItems(labels.toTypedArray()) { _, w -> jump(activity, gated[w]) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun jump(activity: Activity, short: String) {
        activity.startActivity(
            Intent(activity, PermDetailActivity::class.java).putExtra("perm", FULL + short)
        )
    }
}
