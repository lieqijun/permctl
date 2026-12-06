package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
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
        actionBar?.setDisplayHomeAsUpEnabled(true)

        perm = intent.getStringExtra("perm") ?: ""
        if (perm.isEmpty()) {
            finish()
            return
        }
        op = Catalog.permToOp[perm] ?: ""
        canPerm = PkgRepo.changeable(this, perm)
        actionBar?.title = PkgRepo.permLabel(this, perm)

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

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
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
            ui.post { render(out) }
        }
    }

    /** 0 = 已允许，1 = 还没决定，2 = 已拒绝 / 未设置 */
    private fun rank(r: Row): Int = when {
        r.state?.granted == true -> 0
        r.state != null && !r.state.decided -> 1
        else -> 2
    }

    private fun render(list: List<Row>) {
        rows = list
        selected.retainAll(list.map { it.pkg }.toSet())
        if (selected.isEmpty()) selectMode = false

        val grantedN = list.count { it.state?.granted == true }
        val askN = list.count { it.state != null && !it.state.granted && !it.state.decided }
        val sb = StringBuilder()
        sb.append(PkgRepo.permLabel(this, perm)).append('\n')
        sb.append(perm.removePrefix("android.permission."))
        sb.append(" · ").append(list.size).append(" 个应用申请")
        if (grantedN > 0) sb.append("，").append(grantedN).append(" 个已允许")
        if (askN > 0) sb.append("，").append(askN).append(" 个待询问")

        val hints = ArrayList<String>()
        if (canPerm) hints.add("点一行可设允许 / 撤销 / 每次询问")
        if (op.isNotEmpty()) hints.add("也能设忽略 / 仅前台")
        if (list.isNotEmpty()) hints.add("长按可多选")
        if (hints.isNotEmpty()) sb.append('\n').append(hints.joinToString(" · "))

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
            for (r in list) {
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

    /** 徽标显示「实际生效的状态」，appop 优先于权限授予状态 */
    private fun badgeOf(r: Row): Pair<String, Int> = when (r.mode) {
        "ignore" -> "已忽略" to getColor(R.color.ok)
        "deny" -> "已拒绝" to getColor(R.color.bad)
        "foreground" -> "仅前台" to getColor(R.color.accent)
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

    /** 这个权限能做的动作：运行时权限才给允许/撤销/每次询问，有 appop 才给那四种模式 */
    private fun actionLabels(): List<String> {
        val list = ArrayList<String>()
        if (canPerm) {
            list.add("允许")
            list.add("拒绝（撤销权限）")
            list.add("每次询问（下次使用时重新弹窗）")
        }
        if (op.isNotEmpty()) {
            list.add("忽略（拒绝但不报错）")
            list.add("仅前台允许")
            list.add("拒绝（报错给应用）")
            list.add("恢复默认")
        }
        return list
    }

    /** 与 [actionLabels] 一一对应 */
    private fun actionKeys(): List<String> {
        val list = ArrayList<String>()
        if (canPerm) {
            list.add("allow")
            list.add("revoke")
            list.add("ask")
        }
        if (op.isNotEmpty()) {
            list.add("ignore")
            list.add("foreground")
            list.add("deny")
            list.add("default")
        }
        return list
    }

    private fun askOne(pkg: String) {
        askAction(PkgRepo.label(this, pkg), listOf(pkg))
    }

    private fun askAction(who: String, pkgs: List<String>) {
        val labels = actionLabels()
        if (labels.isEmpty()) {
            toast("这个权限没法用命令改")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("${PkgRepo.permLabel(this, perm)} · $who")
            .setItems(labels.toTypedArray()) { _, which ->
                val key = actionKeys()[which]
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

    /** 与 [actionKeys] 对应的中文，写提示用 */
    private fun actionText(key: String): String = when (key) {
        "allow" -> "允许"
        "revoke" -> "撤销"
        "ask" -> "设为每次询问"
        "ignore" -> "忽略"
        "deny" -> "拒绝"
        "foreground" -> "仅前台"
        "default" -> "恢复默认"
        else -> key
    }

    private fun runAction(pkgs: List<String>, key: String) {
        val p = perm
        val o = op
        io.execute {
            var n = 0
            for (pkg in pkgs) {
                val ok = when (key) {
                    "allow" -> {
                        val r = Shell.setPerm(pkg, p, true)
                        // 权限给了但 appop 还是 ignore 的话等于没给，顺手一起放开
                        if (o.isNotEmpty()) Shell.setOp(pkg, o, "allow")
                        r
                    }
                    "revoke" -> Shell.setPerm(pkg, p, false)
                    "ask" -> Shell.resetToAsk(pkg, p)
                    else -> Shell.setOp(pkg, o, key)
                }
                if (ok) n++
            }
            // 改完立刻回读这几个包的真实状态，而不是往缓存里塞一个「猜」的值：
            //  · 界面马上显示真相，不用等下一次全量 dumpsys
            //  · 列表行和缓存始终一致，连续改第二次不会拿旧值把第一次覆盖回去
            if (o.isNotEmpty()) PkgRepo.invalidateOp(o)
            PkgRepo.refreshPackages(pkgs)

            val what = actionText(key)
            Dirty.changed = true
            ui.post {
                toast("$what：成功 $n 个，失败 ${pkgs.size - n} 个")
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
