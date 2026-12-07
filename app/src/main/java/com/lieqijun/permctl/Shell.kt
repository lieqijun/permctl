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
     * **两层都写**，这是「按应用」和「按权限」两个页面对不上的根因：
     *
     *  - 系统判断时生效的是 **uid 模式**（`appops set --uid`）。非 default 时
     *    包模式会被完全忽略；剪贴板、通知这类没有对应运行时权限的 op，
     *    很多 ROM 也只认 uid 模式。只写包模式 = 命令返回 0、状态一点没变。
     *  - 但 `cmd appops query-op` 反查时读的是 **包模式**。「按权限」页靠它
     *    列出「设过这条 op 的应用」，只写 uid 模式的话那边什么都查不到 ——
     *    于是同一个改动，按应用里显示「忽略」、按权限里显示「未设置」。
     *
     * 两层都写同一个值之后，谁读哪层都得到同一个答案。副作用只有一条：
     * uid 模式本来就是整个 uid 生效，再补一条同值的包模式不会扩大影响面。
     *
     * 极少数 ROM 不认 `--uid`，这时包模式那条照样成功；反过来也一样，
     * 所以只要有一条命令没报错就算写进去了（真正的判据始终是重读）。
     */
    fun setOp(pkg: String, op: String, mode: String): Boolean {
        if (!ok(pkg) || !ok(op) || mode !in MODES) return false
        var anyOk = false
        val uid = RootShell.run("cmd appops set --uid $pkg $op $mode")
        if (uid.ok && !(uid.err + uid.text()).contains("error", true)) anyOk = true
        val pkgLevel = RootShell.run("cmd appops set $pkg $op $mode")
        if (pkgLevel.ok && !(pkgLevel.err + pkgLevel.text()).contains("error", true)) anyOk = true
        // 「恢复默认」两层都写 default 就已经清干净了；早期版本可能留下过
        // 只清了 uid 层的残局，这里不再额外补命令 —— 重复写 default 与写一次等价
        return anyOk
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
        // 只有「明确不存在」或命令正常跑完才把结论记下来。命令本身没跑起来
        // （还没拿到 root、会话刚断）时也返回 true，但不能缓存 —— 一旦缓存，
        // 之后拿到 root 也永远按「这条 op 存在」给选项，点下去才发现没这回事。
        if (missing || r.ok) opSupport[op] = !missing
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
