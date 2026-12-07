package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.lieqijun.permctl.databinding.ActivityPermDetailBinding
import java.util.concurrent.Executors

/**
 * 单个权限：申请了这个权限的所有应用，逐条或长按多选批量设置。
 *
 * 几个要点：
 *
 *  1. 列「申请者」而不是「持有者」。只看 `dumpsys` 里 granted=true 的，
 *     被拒绝的应用会整片消失 —— 而用户往往正是想把它们批量收紧或放开。
 *  2. 动作按「这个权限到底能不能改」来给：
 *     - dangerous 运行时权限才给「允许 / 撤销」（`pm grant/revoke` 真的有效）
 *     - 有对应 appop 才给「忽略 / 仅前台 / 拒绝 / 恢复默认」
 *     普通权限（INTERNET 之类）和签名权限（无障碍、读取日志）`pm` 会直接拒绝，
 *     系统设置里也不会跟着变，所以不给这个选项。
 *  3. 多选靠整行底色加深表示，不加勾选框、不加额外按钮；
 *     底部那颗按钮在选中状态下变成「设置选中的 N 个」。
 *  4. 不再每次进来重跑几 MB 的 `dumpsys package`。快照由主界面读好后放在
 *     [PkgRepo] 里共享，这里直接命中。
 */
class PermDetailActivity : Activity() {

    private lateinit var b: ActivityPermDetailBinding
    private lateinit var adapter: RowAdapter
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var perm = ""
    private var op = ""

    /** 在 io 线程按系统权限清单重算，界面线程读 */
    @Volatile
    private var canPerm = false

    /** 权限中文名。目录里有的直接查表，没有的要问系统翻译（binder），所以也在 io 线程取 */
    @Volatile
    private var permLabelText = ""

    /** 对应的 AppOp 在这台机器上是否存在。不存在就别给「忽略 / 仅前台」这些选项 */
    @Volatile
    private var opOk = false

    private var rows: List<Row> = emptyList()

    /** 多选集合。为空且 selectMode 为 false 时就是普通列表 */
    private val selected = LinkedHashSet<String>()
    private var selectMode = false

    private class Row(
        val pkg: String,
        val label: String,
        val icon: Drawable?,
        val state: PermState?,
        val mode: String,
        val system: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityPermDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        Edge.setup(this, b.root, b.topBar)
        b.btnBack.setOnClickListener { finish() }

        perm = intent.getStringExtra("perm") ?: ""
        if (perm.isEmpty()) {
            finish()
            return
        }
        op = Catalog.permToOp[perm] ?: ""
        // 目录里的名字是纯查表；目录没收录的要问 PackageManager 要系统翻译，
        // 那种调用留到 io 线程（load 里）再补上，别在主线程卡一帧
        permLabelText = Catalog.permLabel(perm)
        b.tvBarTitle.text = permLabelText

        adapter = RowAdapter(this)
        b.lvApps.adapter = adapter

        b.lvApps.setOnItemClickListener { _, _, pos, _ ->
            val pkg = (adapter.getItem(pos) as ListItem).payload as? String
            if (pkg != null) {
                if (selectMode) toggle(pkg) else askOne(pkg)
            }
        }
        b.lvApps.setOnItemLongClickListener { _, _, pos, _ ->
            val pkg = (adapter.getItem(pos) as ListItem).payload as? String
            if (pkg != null) {
                selectMode = true
                toggle(pkg)
                true
            } else {
                false
            }
        }

        b.btnAction.setOnClickListener {
            if (selectMode) batchAction() else selectAll()
        }

        load()
    }

    /**
     * 多选状态下按返回先退出多选，而不是直接关页面。
     *
     * `onBackPressed` 在 API 33 起被标记为废弃（改走 OnBackInvokedCallback），
     * 但清单里没有开 `enableOnBackInvokedCallback`，系统仍会调到这里。
     * 加 `@Deprecated` 是编译器要求的写法 —— 覆盖一个废弃成员就得自己也标上，
     * 否则每次构建都会报一条警告。
     */
    @Suppress("DEPRECATION")
    @Deprecated("兼容旧系统；Android 13+ 由系统返回手势分发到同一个逻辑")
    override fun onBackPressed() {
        if (selectMode) {
            clearSelection()
            return
        }
        super.onBackPressed()
    }

    // ---------------- 读取 ----------------

    private fun load() {
        // 缓存命中就不闪「读取中…」，直接拿旧内容重绘
        if (!PkgRepo.hasSnapshot()) b.tvHead.text = "读取中…"
        io.execute {
            // 先拿到系统认定的危险权限清单，「能不能改」以它为准
            PkgRepo.dangerousPerms()
            canPerm = PkgRepo.changeable(this, perm)
            permLabelText = PkgRepo.permLabel(this, perm)
            // 目录里写着的不一定在每台机器上都有（op 会随系统版本增删），探一次
            opOk = op.isEmpty() || Shell.opSupported(op)

            val snap = PkgRepo.snapshotAll()
            val declared = PkgRepo.declaredAll(this)
            val modes = if (op.isEmpty()) emptyMap() else PkgRepo.opModes(op)
            val sys = PkgRepo.systemPackages(this)
            val showSys = Store.showSys(this)

            val out = ArrayList<Row>()
            for ((pkg, state) in PkgRepo.declaredHolders(declared, snap, perm)) {
                val isSys = sys.contains(pkg)
                if (isSys && !showSys) continue
                out.add(
                    Row(
                        pkg = pkg,
                        label = PkgRepo.label(this, pkg),
                        icon = PkgRepo.icon(this, pkg),
                        state = state,
                        mode = modes[pkg] ?: "",
                        system = isSys
                    )
                )
            }
            // 已允许的排最上面，其次是还没决定的，最后是明确拒绝的；同档按应用名拼音
            out.sortWith(
                compareBy<Row> { rank(it) }
                    .thenComparator { a, b -> Catalog.zhCompare(a.label, b.label) }
            )
            ui.post {
                b.tvBarTitle.text = permLabelText
                render(out)
            }
        }
    }

    /**
     * 排序档位。必须和 [badgeOf] 显示的状态一致 —— 徽标写着「已忽略」的行
     * 就不能排在「已允许」那一档里，否则整列看起来就是没排序。
     *
     * 以前这里只看 `state.granted`，忽略了 appop：权限是允许的、但 appop 被设成
     * 忽略/拒绝的应用，徽标显示「已忽略」却仍然混在已允许的最上面。
     *
     * 0 = 真正生效的允许
     * 1 = 仅前台 / 还没问过
     * 2 = 已忽略 / 已拒绝 / 未设置
     */
    private fun rank(r: Row): Int = when {
        r.mode == "ignore" || r.mode == "deny" -> 2
        r.mode == "foreground" -> 1
        r.state?.granted == true -> 0
        r.state != null && !r.state.decided -> 1
        else -> 2
    }

    private fun render(list: List<Row>) {
        rows = list
        selected.retainAll(list.map { it.pkg }.toSet())
        if (selected.isEmpty()) selectMode = false

        // 三个档位的数量，和列表的排序档位一一对应，这样「为什么这么排」看得见
        val okN = list.count { rank(it) == 0 }
        val midN = list.count { rank(it) == 1 }
        val badN = list.count { rank(it) == 2 }
        val sb = StringBuilder()
        sb.append(permLabelText).append('\n')
        sb.append(perm.removePrefix("android.permission."))
        sb.append(" · ").append(list.size).append(" 个应用申请")
        if (okN > 0) sb.append("，").append(okN).append(" 个已允许")
        if (midN > 0) sb.append("，").append(midN).append(" 个待询问/仅前台")
        if (badN > 0) sb.append("，").append(badN).append(" 个已忽略或拒绝")

        val hints = ArrayList<String>()
        hints.add("已允许排最上面")
        if (canPerm) hints.add("点一行可设允许 / 撤销 / 每次询问")
        if (op.isNotEmpty() && opOk) {
            hints.add(
                if (canPerm) "也能设仅前台允许 / 忽略"
                else "由 AppOp 控制：可设允许 / 忽略 / 仅前台允许"
            )
        }
        if (!canPerm && op.isEmpty()) hints.add("安装时授予，没有可用的开关")
        if (list.isNotEmpty()) hints.add("长按可多选")
        sb.append('\n').append(hints.joinToString(" · "))

        if (selectMode) sb.append('\n').append("已选 ").append(selected.size).append(" 个")
        b.tvHead.text = sb.toString()

        val out = ArrayList<ListItem>()
        if (list.isEmpty()) {
            out.add(
                ListItem(
                    title = "没有应用申请这个权限",
                    sub = if (Store.showSys(this)) "" else "系统应用当前被隐藏，可在「按应用」页勾上「系统应用」"
                )
            )
        } else {
            // 分档加标题，让「已允许在最上面」这件事直接看得见，
            // 不用靠猜每一行为什么排在这里
            var curRank = -1
            for (r in list) {
                val rk = rank(r)
                if (rk != curRank) {
                    curRank = rk
                    out.add(ListItem(title = tierTitle(rk), header = true))
                }

                val sub = StringBuilder(r.pkg)
                if (r.system) sub.append(" · 系统应用")

                // appop 设成忽略/拒绝/仅前台时，权限即使还「已允许」也实际不生效。
                // 直接把生效状态顶到徽标上，比另起一行「AppOps 忽略」清楚。
                val (badge, color) = badgeOf(r)

                out.add(
                    ListItem(
                        title = r.label,
                        sub = sub.toString(),
                        badge = badge,
                        badgeColor = color,
                        icon = r.icon,
                        // 选中就整行加深，不加勾选框
                        highlight = selected.contains(r.pkg),
                        payload = r.pkg
                    )
                )
            }
        }
        adapter.submit(out)
        b.btnAction.text =
            if (selectMode) "设置选中的 ${selected.size} 个" else "全选"
    }

    /** 分档标题。数量和上面的统计一致 */
    private fun tierTitle(rk: Int): String = when (rk) {
        0 -> "已允许（${rows.count { rank(it) == 0 }}）"
        1 -> "待询问 / 仅前台（${rows.count { rank(it) == 1 }}）"
        else -> "已忽略 / 已拒绝 / 未设置（${rows.count { rank(it) == 2 }}）"
    }

    /** 徽标显示「实际生效的状态」，appop 优先于权限授予状态；文字与动作选项一致 */
    private fun badgeOf(r: Row): Pair<String, Int> = when (r.mode) {
        "allow" -> PermActions.T_ALLOW to getColor(R.color.warn)
        "ignore" -> PermActions.T_IGNORE to getColor(R.color.ok)
        "deny" -> PermActions.T_DENY to getColor(R.color.bad)
        "foreground" -> PermActions.T_FOREGROUND to getColor(R.color.accent)
        else -> Catalog.permStateText(r.state) to when {
            r.state?.granted == true -> getColor(R.color.warn)
            r.state != null && !r.state.decided -> getColor(R.color.accent)
            else -> getColor(R.color.neutral)
        }
    }

    // ---------------- 多选 ----------------

    private fun toggle(pkg: String) {
        if (!selected.remove(pkg)) selected.add(pkg)
        if (selected.isEmpty()) selectMode = false
        render(rows)
    }

    private fun clearSelection() {
        selected.clear()
        selectMode = false
        render(rows)
    }

    /** 底部按钮在非选中状态是「全选」，选中之后变成批量设置入口 */
    private fun selectAll() {
        if (rows.isEmpty()) {
            toast("没有应用")
            return
        }
        selected.clear()
        for (r in rows) selected.add(r.pkg)
        selectMode = true
        render(rows)
    }

    private fun batchAction() {
        val pkgs = selected.toList()
        if (pkgs.isEmpty()) return
        askAction("选中的 ${pkgs.size} 个应用", pkgs)
    }

    // ---------------- 改 ----------------

    /**
     * 这个权限能做的动作由 [PermActions] 统一给出：运行时权限才给允许/撤销/每次询问，
     * 有 appop 才给那几档模式；两个页面（这里和应用详情）拿的是同一份清单，
     * 文案也逐字相同。
     */
    private fun acts(): List<PermActions.Act> = PermActions.list(canPerm, op.isNotEmpty() && opOk)

    private fun askOne(pkg: String) {
        askAction(PkgRepo.label(this, pkg), listOf(pkg))
    }

    private fun askAction(who: String, pkgs: List<String>) {
        val list = acts()
        if (list.isEmpty()) {
            // 没有开关就直说原因，别丢一句「没法用命令改」让人猜
            AlertDialog.Builder(this)
                .setTitle("$permLabelText · 改不动")
                .setMessage(PermActions.noLeverNote(perm))
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("$permLabelText · $who")
            .setItems(list.map { it.label }.toTypedArray()) { _, which ->
                val key = list[which].key
                if (key == "revoke") {
                    AlertDialog.Builder(this)
                        .setTitle("撤销")
                        .setMessage("会立刻结束目标应用进程，这是系统行为。")
                        .setPositiveButton("确定") { _, _ -> runAction(pkgs, key) }
                        .setNegativeButton("取消", null)
                        .show()
                } else {
                    runAction(pkgs, key)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun runAction(pkgs: List<String>, key: String) {
        val p = perm
        val o = op
        val can = canPerm
        io.execute {
            var n = 0
            for (pkg in pkgs) {
                if (PermActions.apply(pkg, p, o, can, key)) n++
            }

            // 写完回读一次：有些权限（蓝牙广播、附近设备这类）系统在权限检查里
            // 根本不看 AppOp，`appops set` 返回 0 但模式没变 —— 用户看到的就是
            // 「改了不生效」。这里把差额数出来，直接说清楚，而不是假装成功。
            var rejected = 0
            if (o.isNotEmpty() && key != "ask" && key != "revoke") {
                PkgRepo.invalidateOp(o)
                val want = if (key == "op_allow") "allow" else key
                val now = PkgRepo.opModes(o, force = true)
                rejected = pkgs.count { pkg -> now[pkg] != null && now[pkg] != want }
            }

            // 改完立刻回读这几个包的真实状态，而不是往缓存里塞一个「猜」的值：
            //  · 界面马上显示真相，不用等下一次全量 dumpsys
            //  · 列表行和缓存始终一致，连续改第二次不会拿旧值把第一次覆盖回去
            PkgRepo.refreshPackages(pkgs)

            val what = PermActions.text(key)
            Dirty.changed = true
            ui.post {
                val tail = if (rejected > 0) {
                    "，其中 $rejected 个系统没接受这条 AppOp（这类权限实际由运行时权限控制）"
                } else ""
                toast("$what：成功 $n 个，失败 ${pkgs.size - n} 个$tail")
                // 直接清掉选择再重读，不要先 render 一遍旧状态
                selected.clear()
                selectMode = false
                load()
            }
        }
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
