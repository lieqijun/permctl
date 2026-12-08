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
     * 位置的两条权限是「精确 ⊃ 大致」的关系：撤掉 FINE 而 COARSE 还在，
     * 系统管这个状态叫「仅大致位置」，系统设置里就是那个「使用精确位置」开关。
     * 光看 FINE 一条会把它显示成「拒绝」—— 应用其实还能拿到大致位置。
     */
    const val T_COARSE = "仅大致位置"
    const val PERM_FINE = "android.permission.ACCESS_FINE_LOCATION"
    const val PERM_COARSE = "android.permission.ACCESS_COARSE_LOCATION"
    const val OP_FINE = "FINE_LOCATION"
    const val OP_COARSE = "COARSE_LOCATION"

    /**
     * @param canPerm  是运行时权限，`pm grant/revoke` 改得动
     * @param hasOp    有对应的 AppOp，`cmd appops set` 改得动
     * @param canCoarse 是「精确位置」，可以只撤它、保留「大致位置」
     *
     * 两个能力都有时只给一个「允许」和一个「拒绝」：允许本来就是权限和 AppOp
     * 一起放开、拒绝就是一起收紧，拆成两个同名项只会让人以为有什么区别。
     * 顺序按「放宽 → 中间态 → 收紧」排，允许和每次询问不挨着。
     */
    fun list(canPerm: Boolean, hasOp: Boolean, canCoarse: Boolean = false): List<Act> {
        val out = ArrayList<Act>(8)
        if (canPerm) out.add(Act("allow", T_ALLOW))
        // 紧跟在「允许」后面：它就是「允许，但只给大致」
        if (canPerm && canCoarse) out.add(Act("coarse", T_COARSE))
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
        "coarse" -> T_COARSE
        "revoke", "deny" -> T_DENY
        "ask" -> T_ASK
        "foreground" -> T_FOREGROUND
        "ignore" -> T_IGNORE
        "default" -> T_DEFAULT
        else -> key
    }

    // ---------------- 实际生效的状态 ----------------

    /** 一行实际生效的状态档。排序和配色都以它为准，两个页面才能对得上 */
    enum class Lv { ALLOW, FOREGROUND, COARSE, ASK, OFF, NONE }

    class Eff(val label: String, val lv: Lv)

    const val R_ALLOW = 0
    const val R_FOREGROUND = 1
    const val R_COARSE = 2
    const val R_ASK = 3
    const val R_OFF = 4

    /**
     * 「权限 + 对应 AppOp」合起来看，现在到底是什么状态。
     *
     * 这是两个页面「不同步」的根因修复。原来两边各算一套：应用详情的权限行只看
     * `dumpsys` 里的 granted，按权限页的徽标以 AppOp 优先 —— 于是同一条权限，
     * 应用详情写「允许」、按权限页写「忽略」，站在同一个应用上看就是两边打架。
     *
     * 现在两边都走这里，判据按两道门**先后顺序**来，而不是「谁看着更严就用谁」：
     *
     *  0. 精确位置被撤、大致位置还在 → 仅大致位置（见下）
     *  1. AppOp 被设成忽略 / 拒绝 → 就是忽略 / 拒绝。系统查权限之前先查 op，
     *     这条一旦关掉，权限给没给都没用；
     *  2. 权限没授予 → 拒绝（用户表过态）或每次询问。这时 op 是 allow 也没意义：
     *     权限检查在前，应用根本走不到 op 那一步 —— 只按 op 显示「允许」就是假象；
     *  3. 权限已授予 → 再看 op：foreground 就是仅前台允许，其余都是允许。
     *
     * @param mode    对应 AppOp 的当前模式，`""` 表示没有对应 op 或这台机器上没有记录
     * @param state   权限授予状态；`null` 表示系统里查不到这条权限的记录
     * @param hasPerm 这一行有没有「权限」这道门。剪贴板这类只有 op 的传 false，
     *                这时状态完全由 op 决定，不会因为 state 为 null 就显示「未设置」
     * @param absent  查不到状态时用的文案（安装时权限被撤掉后整条会消失）
     * @param coarse  只对「精确位置」这一行有意义：大致位置那条权限的状态
     * @param coarseMode 大致位置那条 op 的模式
     * @param opIsLever 这条权限的真开关是 AppOp 而不是 `pm` 授予态。非 dangerous
     *                  权限 + 映射了 op 的那一类（安装未知应用、悬浮窗、修改系统设置、
     *                  使用统计…）：它们的 `granted` 永远是 false、`USER_SET` 也恒在，
     *                  真值全在 op 里。这类不能走下面「!granted 就判拒绝」那段 ——
     *                  否则 op 明明设成了 allow，界面还写「拒绝」，看着像没设上。
     */
    fun effective(
        mode: String,
        state: PermState?,
        hasPerm: Boolean = true,
        absent: String = T_UNSET,
        coarse: PermState? = null,
        coarseMode: String = "",
        opIsLever: Boolean = false
    ): Eff {
        val ow = Catalog.normalizeOpMode(mode)

        // 精确位置没给、大致位置给了 —— 系统设置里那个「使用精确位置」关掉之后的样子。
        //
        // 这一条必须排在下面「op 是忽略」之前：系统撤 FINE 时会**顺手**把 uid 层
        // FINE_LOCATION 拨成 ignore（真机验过），先看 op 的话这一行永远显示「忽略」，
        // 把「其实还能拿大致位置」这件事吞掉 —— 用户就只能看到「拒绝了，但设置里还能定位」。
        if (hasPerm && state?.granted != true && coarse?.granted == true) {
            val cw = Catalog.normalizeOpMode(coarseMode)
            // 大致位置那条 op 自己也被关了，那就是真的没有位置可用
            if (cw != "ignore" && cw != "deny") return Eff(T_COARSE, Lv.COARSE)
        }

        if (ow == "ignore") return Eff(T_IGNORE, Lv.OFF)
        if (ow == "deny") return Eff(T_DENY, Lv.OFF)

        // 真开关是 op 的权限：op 已经明确放行（allow / 仅前台）就按 op 显示，
        // 不再看 pm 的 granted —— 这类权限 granted 恒 false，看了就永远是「拒绝」。
        // 只有 op 明确给了值才接管；op 空 / default 时仍走下面的权限判定，
        // 免得把「压根没设过」误显示成「允许」。
        if (opIsLever) {
            if (ow == "allow") return Eff(T_ALLOW, Lv.ALLOW)
            if (ow == "foreground") return Eff(T_FOREGROUND, Lv.FOREGROUND)
        }

        if (hasPerm) {
            if (state == null) return Eff(absent, Lv.NONE)
            if (!state.granted) {
                return if (state.decided) Eff(T_DENY, Lv.OFF) else Eff(T_ASK, Lv.ASK)
            }
            if (ow == "foreground") return Eff(T_FOREGROUND, Lv.FOREGROUND)
            return if (state.oneTime) Eff(T_ONCE, Lv.ALLOW) else Eff(T_ALLOW, Lv.ALLOW)
        }
        return when (ow) {
            "allow" -> Eff(T_ALLOW, Lv.ALLOW)
            "foreground" -> Eff(T_FOREGROUND, Lv.FOREGROUND)
            // 认不出来的写法（ROM 自造词）就原样显示：写「未设置」等于告诉用户
            // 这条根本没设过，而它明明有值 —— 那才是最难查的那种「不同步」
            else -> if (mode.isBlank()) Eff(absent, Lv.NONE) else Eff(mode.trim(), Lv.NONE)
        }
    }

    /** 档位 → 排序序号。允许在最上面，未设置垫底 */
    fun rank(lv: Lv): Int = when (lv) {
        Lv.ALLOW -> R_ALLOW
        Lv.FOREGROUND -> R_FOREGROUND
        Lv.COARSE -> R_COARSE
        Lv.ASK -> R_ASK
        else -> R_OFF
    }

    /** 档位 → 徽标颜色。和 [effective] 放在一起，免得两个页面各配一套色 */
    fun colorOf(ctx: Context, lv: Lv): Int = when (lv) {
        Lv.ALLOW -> ctx.getColor(R.color.warn)
        Lv.FOREGROUND, Lv.COARSE, Lv.ASK -> ctx.getColor(R.color.accent)
        Lv.OFF -> ctx.getColor(R.color.ok)
        Lv.NONE -> ctx.getColor(R.color.neutral)
    }

    /**
     * 真正执行。返回是否「至少有一条命令成功」——注意 `pm` / `appops` 失败时
     * 也常常返回 0，所以调用方一律要重读真相，别把这个返回值当结论。
     *
     * 四个刻意的处理：
     *
     *  1. 运行时权限 + 忽略/拒绝：**同时撤销运行时权限**。
     *     AppOp 只是权限的附属开关，很多系统版本在权限检查里根本不看它
     *     （蓝牙广播、附近 Wi-Fi 设备这类就是典型：`appops set ignore` 之后
     *     应用照样能广播），要真的拦住只能把权限撤掉。撤销会结束目标进程，
     *     这是系统行为。
     *  2. 「仅前台允许」反而要保证权限在。以前这里和忽略/拒绝一样顺手撤销，
     *     结果选完「仅前台允许」，权限没了、徽标变成「拒绝」—— 选项和结果对不上。
     *     前台的「允许」也是允许，前提是权限本身授予着。
     *  3. 「恢复默认」只把 op 拨回默认，**不动权限**。它的意思是「这条 op 交给系统决定」，
     *     不是「撤销权限」；以前顺手撤了，用户点完看到权限也没了，只会以为点错了。
     *     「每次询问」则相反：权限要清回未决定、op 也要拨回默认，否则之前设成
     *     「忽略」的那条还挂着，界面上「每次询问」等于没生效。
     *  4. 位置那两条权限（精确 / 大致）在这里是**一对**，见下面各分支的注释：
     *     「仅大致位置」只撤 FINE；「拒绝 / 忽略 / 每次询问」则连 COARSE 一起处理，
     *     否则界面上写着「拒绝」，应用还能拿到大致位置。
     */
    fun apply(pkg: String, perm: String, op: String, canPerm: Boolean, key: String): Boolean {
        return when (key) {
            "allow", "op_allow" -> {
                var ok = false
                if (canPerm) ok = Shell.setPerm(pkg, perm, true)
                if (op.isNotEmpty()) ok = Shell.setOp(pkg, op, "allow") || ok
                ok
            }
            "coarse" -> {
                // 只有「精确位置」这一行会给出这个动作。
                //
                // 只动权限、**不碰 op**：系统在撤 FINE 时会自己把 uid 层
                // FINE_LOCATION 拨成 ignore、COARSE 保持 foreground
                // （真机对着系统设置里那个「使用精确位置」开关前后读状态验过）。
                // 手写 op 反而会和系统那套打架 —— 系统认的是 uid 层。
                if (!canPerm || perm != PERM_FINE) return false
                var ok = Shell.setPerm(pkg, PERM_FINE, false)
                // 大致位置可能被之前的「拒绝」一起撤掉了，补回来
                ok = Shell.setPerm(pkg, PERM_COARSE, true) || ok
                ok
            }
            "revoke" -> when {
                canPerm -> {
                    var ok = Shell.setPerm(pkg, perm, false)
                    if (perm == PERM_FINE) ok = Shell.setPerm(pkg, PERM_COARSE, false) || ok
                    ok
                }
                op.isNotEmpty() -> Shell.setOp(pkg, op, "deny")
                else -> false
            }
            "ask" -> {
                var ok = Shell.resetToAsk(pkg, perm)
                // 「精确位置」回到每次询问时，大致那条也要回到每次询问：
                // 只清 FINE 的话 COARSE 还授予着，应用下次直接就能拿到大致位置，
                // 根本不会再问 —— 界面上写「每次询问」就成了空话。
                if (perm == PERM_FINE) ok = Shell.resetToAsk(pkg, PERM_COARSE) || ok
                if (op.isNotEmpty()) ok = Shell.setOp(pkg, op, "default") || ok
                ok
            }
            "foreground" -> {
                if (op.isEmpty()) return false
                var ok = Shell.setOp(pkg, op, "foreground")
                if (canPerm) ok = Shell.setPerm(pkg, perm, true) || ok
                ok
            }
            "ignore", "deny", "default" -> {
                if (op.isEmpty()) return false
                var ok = Shell.setOp(pkg, op, key)
                // 忽略/拒绝是收紧，权限一起撤掉；恢复默认只动 op
                if (canPerm && key != "default") {
                    ok = Shell.setPerm(pkg, perm, false) || ok
                    // 精确位置只撤 FINE 会剩下「仅大致位置」（系统会保留 COARSE），
                    // 而「拒绝」的意思是彻底不给 —— 连大致那条一起撤。
                    // 否则界面上写「拒绝」、应用照样能拿到大致位置，又成了说的和做的不一样。
                    if (perm == PERM_FINE) ok = Shell.setPerm(pkg, PERM_COARSE, false) || ok
                }
                ok
            }
            else -> false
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
