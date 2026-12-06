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
