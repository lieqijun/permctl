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

    fun setOp(pkg: String, op: String, mode: String): Boolean {
        if (!ok(pkg) || !ok(op) || mode !in MODES) return false
        return RootShell.run("cmd appops set $pkg $op $mode").ok
    }

    /**
     * 这条 AppOp 在**这台机器上**到底存不存在。
     *
     * 为什么要问：op 的名字是跟着系统版本增删的。目录里写着一个名字，
     * 到了新系统上可能根本不存在 —— 这时 `cmd appops set` 只会回一句
     * "Error: Unknown operation string"，改动一点效果都没有。
     * Android 17 的 ACCESS_LOCAL_NETWORK 就是这种情况：它是个纯运行时权限，
     * 系统里没有同名 appop。以前把它映射成同名 op，用户点了「忽略」什么都不会发生。
     *
     * 探法用 `query-op ... default`：存在的 op 返回 0，
     * 不存在的会带 "Unknown operation string" 并且退出码非 0。
     * 结果按 op 缓存 —— 同一台机器上不会变。
     */
    private val opSupport = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun opSupported(op: String): Boolean {
        if (!ok(op)) return false
        opSupport[op]?.let { return it }
        val r = RootShell.run("cmd appops query-op $op default")
        val text = (r.text() + " " + r.err).lowercase()
        val yes = r.ok && !text.contains("unknown") && !text.contains("error")
        opSupport[op] = yes
        return yes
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
}
