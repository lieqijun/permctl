package com.lieqijun.permctl

/**
 * 写系统状态。全部走 root。
 *
 * 这里刻意不做「命令返回码就代表成功」的判断 —— `pm` 出错时经常仍然返回 0，
 * 真正的判据是改完之后重新读一遍状态。所以调用方一律「写 → 重读 → 按真相刷新界面」。
 */
object Shell {

    private val SAFE = Regex("^[A-Za-z0-9_.]+$")

    private val MODES = setOf("allow", "ignore", "deny", "default", "foreground")

    private fun ok(s: String) = s.isNotEmpty() && SAFE.matches(s)

    /** 授予 / 撤销运行时权限。撤销会立刻杀掉目标应用进程，这是系统行为。 */
    fun setPerm(pkg: String, perm: String, granted: Boolean): Boolean {
        if (!ok(pkg) || !ok(perm)) return false
        val cmd = if (granted) "pm grant $pkg $perm" else "pm revoke $pkg $perm"
        return RootShell.run(cmd).ok
    }

    /**
     * 设一条 AppOp 的模式。
     *
     * 必须写 **uid 模式**（`--uid`），不能写包模式。每条 op 有两层记录：
     * 包模式（`appops set <pkg>`）和 uid 模式（`appops set --uid <pkg>`），
     * **uid 模式的优先级更高，非默认时包模式会被完全忽略**。
     * 剪贴板、通知这类没有对应运行时权限的 op，很多 ROM 只认 uid 模式 ——
     * 写包模式会「命令返回 0、状态一点没变」，用户看到的就是「设了没反应」。
     *
     * 极少数 ROM 的 appops 不认 `--uid`，这时退回包模式：能改的那部分总比全都改不了强。
     */
    fun setOp(pkg: String, op: String, mode: String): Boolean {
        if (!ok(pkg) || !ok(op) || mode !in MODES) return false
        var r = RootShell.run("cmd appops set --uid $pkg $op $mode")
        val failed = !r.ok || r.err.contains("error", true) || r.text().contains("error", true)
        if (failed) r = RootShell.run("cmd appops set $pkg $op $mode")
        if (mode == "default") {
            // 「恢复默认」两层都要清：以前用包模式写过、或系统自己写过包模式，
            // 只清 uid 那层的话，旧的包模式会重新浮上来
            RootShell.run("cmd appops set $pkg $op default")
        }
        return r.ok
    }

    /**
     * 这条 AppOp 在**这台机器上**到底存不存在。
     *
     * 为什么要问：op 的名字跟着系统版本增删。目录里写着一个名字，到了新系统上
     * 可能根本没有 —— 这时 `cmd appops set` 只回一句 "Unknown operation string"，
     * 改动一点效果都没有。Android 17 的 ACCESS_LOCAL_NETWORK 就是这种情况：
     * 纯运行时权限，系统里没有同名 appop。
     *
     * 判据只认**明确的不存在**（输出里出现 unknown）。以前要求「命令退出码 0」，
     * 结果个别 ROM 的 `query-op` 因为参数校验、SELinux、输出重定向失败返回非 0，
     * 一堆明明存在的 op（START_FOREGROUND / MODIFY_AUDIO_* 这些）被当成不存在，
     * 界面上就出现了「这个权限没法用命令改」。探测失败 ≠ 不存在，
     * 这种情况按存在处理，让真正执行的那一刻给结论。
     *
     * 结果按 op 缓存 —— 同一台机器上不会变。
     */
    private val opSupport = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun opSupported(op: String): Boolean {
        if (!ok(op)) return false
        opSupport[op]?.let { return it }
        val r = RootShell.run("cmd appops query-op $op default")
        val text = (r.text() + " " + r.err).lowercase()
        val missing = text.contains("unknown operation") || text.contains("unknown op")
        opSupport[op] = !missing
        return !missing
    }

    /**
     * 把权限重置回「每次询问」。
     *
     * 只 `pm revoke` 是不够的：系统会给它打上 USER_SET（用户已表态），
     * 应用再请求就不弹窗了，界面上是「已拒绝」。所以要再清掉
     * user-set / user-fixed 两个标记，下次请求才会重新弹窗。
     *
     * `clear-permission-flags` 是 `pm` 的隐藏子命令，个别 ROM 可能没有。
     * 拿不到退出码就当失败，界面重读后会如实显示成「已拒绝」。
     */
    fun resetToAsk(pkg: String, perm: String): Boolean {
        if (!ok(pkg) || !ok(perm)) return false
        RootShell.run("pm revoke $pkg $perm")
        return RootShell.run("pm clear-permission-flags $pkg $perm user-set user-fixed").ok
    }

    /**
     * 软重启框架：杀掉 system_server，zygote 跟着重启，等于一次轻量重启（约 20 秒）。
     *
     * 用来让 PackageManagerService 重新读 `/data/system/packages.xml` —— 手改过
     * 授予记录之后不重启，系统内存里那份旧状态会把改动盖住，看起来就是「改了没用」。
     *
     * 为什么不用 `setprop ctl.restart zygote`：`ctl.*` 只允许 init 自己写，
     * 多数 ROM 连 root shell 都被 SELinux 挡住。杀 system_server 之后由 zygote
     * 的死亡回调把整个框架拉起来，这条路各系统上都一样。
     *
     * 调用之后**本进程必然被杀** —— 调用方不用等返回值，也别指望后面还有代码执行。
     */
    fun restartFramework() {
        Thread({
            RootShell.run("kill -9 \$(pidof system_server)")
        }, "permctl-restart").start()
    }
}
