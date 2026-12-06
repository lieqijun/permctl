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
        permStateOverride: Map<String, Boolean>? = null
    ): List<Change> {
        val out = ArrayList<Change>()
        if (rules.isEmpty() || !SAFE.matches(pkg)) return out

        val declared = declaredOverride ?: PkgRepo.requested(ctx, pkg).toSet()
        var permState: MutableMap<String, Boolean>? = permStateOverride?.let { HashMap(it) }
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
                val cur = ps[r.key]
                // 已经是拒绝状态，不用动（避免无意义的 pm revoke 把进程杀一遍）
                if (cur == false) continue

                val applied = if (dryRun) false else Shell.setPerm(pkg, r.key, false)
                out.add(
                    Change(
                        pkg = pkg,
                        target = "权限·" + r.label,
                        from = Catalog.permStateText(cur),
                        to = "已拒绝",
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
                if (cur == r.action) continue

                val applied = if (dryRun) false else Shell.setOp(pkg, r.key, r.action)
                out.add(
                    Change(
                        pkg = pkg,
                        target = "AppOps·" + r.label,
                        from = Catalog.opStateText(cur),
                        to = Catalog.opStateText(r.action),
                        applied = applied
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
        Store.log(ctx, "首次启动：记录 ${known.size} 个已装应用作为基线，规则从下一个新装开始生效")
    }

    /**
     * 新装应用的入口。广播收到 / 启动回补都走这里。
     * 同一个包只会真正执行一次。
     */
    fun applyNew(ctx: Context, pkg: String) {
        val known = Store.known(ctx)
        if (known.contains(pkg)) return

        if (Store.whitelist(ctx).contains(pkg)) {
            known.add(pkg)
            Store.saveKnown(ctx, known)
            return
        }

        val rules = Store.rules(ctx).filter { it.enabled }
        if (rules.isNotEmpty()) {
            val changes = apply(ctx, pkg, rules, dryRun = false)
            if (changes.isEmpty()) {
                Store.log(ctx, "新装 $pkg：没有匹配到需要收紧的项")
            } else {
                for (ch in changes) {
                    val mark = if (ch.applied) "" else "（失败）"
                    Store.log(ctx, "新装 $pkg · ${ch.target} ${ch.from}→${ch.to}$mark")
                }
                // 刚改过权限，全量快照已经不准了
                PkgRepo.invalidate()
            }
        }

        known.add(pkg)
        Store.saveKnown(ctx, known)
    }

    /**
     * 启动回补：应用被强制停止期间收不到 PACKAGE_ADDED，靠这里补上。
     * 只处理 known 里没有的包，所以不会重复动手。
     */
    fun catchUp(ctx: Context): Int {
        if (!Store.seeded(ctx)) return 0
        val known = Store.known(ctx)
        val fresh = PkgRepo.apps(ctx).filter { !known.contains(it.pkg) }
        for (a in fresh) {
            try {
                applyNew(ctx, a.pkg)
            } catch (_: Throwable) {
            }
        }
        return fresh.size
    }
}
