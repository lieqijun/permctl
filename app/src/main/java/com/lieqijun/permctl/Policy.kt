package com.lieqijun.permctl

import android.content.Context

/**
 * 新装默认策略的执行器。
 *
 * 三条铁律：
 *  1. 只收紧，不授权 —— 规则的动作只有 revoke / ignore / deny / foreground，没有 grant
 *  2. 每个包只自动套一次 —— 记在 known 里，之后用户手动给的权限不会被回补扫描再撤掉
 *  3. 首次启动不套用任何规则 —— 只把当时的包名记成 known，规则从下一个新装开始生效
 */
object Policy {

    class Change(
        val pkg: String,
        val target: String,
        val from: String,
        val to: String,
        val applied: Boolean
    )

    private val SAFE = Regex("^[A-Za-z0-9_.]+$")

    /**
     * 对单个应用套用规则。
     *
     * dryRun = true 时只计算「会改什么」，一条命令都不执行，用于试运行预览。
     *
     * [declaredOverride] / [permStateOverride] 是批量场景的加速通道：
     * 不传就得为每个应用各跑一次 `dumpsys package <pkg>`，200 个应用等于 200 次，
     * 批量套用会卡好几分钟。调用方手上已经有全量快照，直接递进来就行。
     */
    fun apply(
        ctx: Context,
        pkg: String,
        rules: List<Rule>,
        dryRun: Boolean,
        declaredOverride: Set<String>? = null,
        permStateOverride: Map<String, PermState>? = null
    ): List<Change> {
        val out = ArrayList<Change>()
        if (rules.isEmpty() || !SAFE.matches(pkg)) return out

        val declared = declaredOverride ?: PkgRepo.requested(ctx, pkg).toSet()
        var permState: MutableMap<String, PermState>? = permStateOverride?.let { HashMap(it) }
        var opState: MutableMap<String, String>? = null

        for (r in rules) {
            if (!r.enabled) continue

            if (r.kind == KIND_PERM) {
                // 没申请这个权限的应用不用管
                if (!declared.contains(r.key)) continue

                var ps = permState
                if (ps == null) {
                    ps = PkgRepo.permStates(pkg)
                    permState = ps
                }
                // 「仅大致位置」只撤 FINE、保留 COARSE；「撤销」连 COARSE 一起撤。
                // 与手动界面里「拒绝 / 仅大致位置」两个动作保持一致 —— 否则新装规则
                // 设「拒绝」，应用装好后照样能拿到大致位置，又是「说的和做的不一样」。
                val isCoarse = r.action == "coarse"
                val isFine = r.key == PermActions.PERM_FINE
                val cur = ps[r.key]
                // 精确位置已经撤了，且大致那边也「处理完了」（本来就没给 / 或本就该留）
                // 才算不用动，避免无意义的 pm revoke 把进程杀一遍
                val fineDone = cur?.granted == false
                val coarseDone =
                    !isFine || isCoarse || ps[PermActions.PERM_COARSE]?.granted != true
                if (fineDone && coarseDone) continue

                var applied = if (dryRun) false else Shell.setPerm(pkg, r.key, false)
                if (!dryRun && isFine && !isCoarse &&
                    ps[PermActions.PERM_COARSE]?.granted == true
                ) {
                    applied = Shell.setPerm(pkg, PermActions.PERM_COARSE, false) || applied
                }
                out.add(
                    Change(
                        pkg = pkg,
                        target = "权限·" + r.label,
                        from = Catalog.permStateText(cur),
                        to = if (isCoarse) PermActions.T_COARSE else PermActions.T_DENY,
                        applied = applied
                    )
                )
            } else {
                // 有对应运行时权限的 op：应用没申请就跳过；
                // 没有对应权限的 op（剪贴板、后台运行、开机自启…）对谁都有意义，直接套
                val hint = Catalog.opPermHint[r.key]
                if (hint != null && !declared.contains(hint)) continue

                var os = opState
                if (os == null) {
                    os = PkgRepo.opStates(pkg)
                    opState = os
                }
                val cur = os[r.key] ?: ""
                val opSame = cur == r.action
                // 「忽略 / 拒绝」即使 op 已经是这个值也不能跳过：真正拦住行为靠的是
                // 权限那道门（下面会一起撤），op 只是附属开关
                val tighten = r.action == "ignore" || r.action == "deny"
                if (opSame && !tighten) continue

                var done = false
                if (!dryRun) {
                    if (!opSame) done = Shell.setOp(pkg, r.key, r.action)
                    // 只把 op 拨成忽略，很多 ROM 上拦不住行为：系统权限检查在前、
                    // op 在后，蓝牙广播 / 附近设备这类甚至根本不看 op。所以这里和
                    // 界面里手动选「忽略」做的事保持一致 —— 把挂在它上面的运行时
                    // 权限一起撤掉。不这么做的话，同一条规则手动点生效、新装时不生效。
                    if (tighten && hint != null && PkgRepo.changeable(ctx, hint)) {
                        if (permState == null) permState = PkgRepo.permStates(pkg)
                        val granted = permState?.get(hint)?.granted != false
                        if (granted && Shell.setPerm(pkg, hint, false)) done = true
                    }
                }
                out.add(
                    Change(
                        pkg = pkg,
                        target = "AppOps·" + r.label,
                        from = Catalog.opStateText(cur),
                        to = if (tighten && hint != null) {
                            Catalog.opStateText(r.action) +
                                "（并撤销「" + Catalog.permLabel(hint) + "」）"
                        } else {
                            Catalog.opStateText(r.action)
                        },
                        applied = done
                    )
                )
            }
        }
        return out
    }

    /**
     * 首次启动的基线：把当前所有包记成 known，但一条规则都不套。
     * 否则第一次打开就会把用户手上几十个应用一次性收紧一遍。
     */
    fun bootstrap(ctx: Context) {
        if (Store.seeded(ctx)) return
        val known = Store.known(ctx)
        for (a in PkgRepo.apps(ctx)) known.add(a.pkg)
        Store.saveKnown(ctx, known)
        Store.markSeeded(ctx)
    }

    /**
     * 新装应用的入口。广播收到 / 启动回补都走这里。
     * 同一个包只会真正执行一次。
     *
     * 加锁的原因：连装两个应用时，广播会各自起一条线程，两边同时读 known、
     * 各自往里加自己那个包再写回去 —— 后写的把先写的那个包名抹掉。
     * 那个包下次启动会被 catchUp 当成「新装」再套一遍规则，
     * 用户这期间手动给的权限就被撤掉了，正好破坏「只套一次」这条铁律。
     *
     * @return 这次有没有真的改到东西（没有规则 / 在白名单 / 已经处理过都返回 false）
     */
    @Synchronized
    fun applyNew(ctx: Context, pkg: String): Boolean {
        val known = Store.known(ctx)
        if (known.contains(pkg)) return false

        if (Store.whitelist(ctx).contains(pkg)) {
            known.add(pkg)
            Store.saveKnown(ctx, known)
            return false
        }

        val rules = Store.rules(ctx).filter { it.enabled }
        var changed = false
        if (rules.isNotEmpty()) {
            val changes = apply(ctx, pkg, rules, dryRun = false)
            // 只要动过权限，全量快照就不准了
            if (changes.isNotEmpty()) {
                changed = true
                PkgRepo.invalidate()
            }
        }

        known.add(pkg)
        Store.saveKnown(ctx, known)
        return changed
    }

    /**
     * 启动回补：应用被强制停止期间收不到 PACKAGE_ADDED，靠这里补上。
     * 只处理 known 里没有的包，所以不会重复动手。
     *
     * 返回**真的被套过规则**的包数，不是「新出现的包数」：没有规则、或在白名单里的
     * 包也会被记进 known，但它们一条命令都没执行过。以前按新出现的包数报
     * 「补处理了 N 个新装应用」，点完什么都没变，看着像工具在骗人。
     */
    fun catchUp(ctx: Context): Int {
        if (!Store.seeded(ctx)) return 0
        val known = Store.known(ctx)
        val fresh = PkgRepo.apps(ctx).filter { !known.contains(it.pkg) }
        var applied = 0
        for (a in fresh) {
            try {
                if (applyNew(ctx, a.pkg)) applied++
            } catch (_: Throwable) {
            }
        }
        return applied
    }
}
