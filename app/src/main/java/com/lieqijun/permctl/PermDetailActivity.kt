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
 * 单个权限：申请了这个权限的所有应用，逐条或批量设置。
 *
 * 三件事跟以前不一样：
 *
 *  1. 列「申请者」而不是「持有者」。只看 `dumpsys` 里 granted=true 的，
 *     被拒绝的应用会整片消失 —— 而用户往往正是想把它们批量收紧或放开。
 *  2. 除了撤销，还能设 appop 的忽略 / 仅前台 / 拒绝 / 恢复默认。
 *     这几个模式只能走 `cmd appops set`，所以用 [Catalog.permToOp] 找到对应的 op。
 *  3. 不再每次进来重跑几 MB 的 `dumpsys package`。快照由主界面读好后放在
 *     [PkgRepo] 里共享，这里直接命中，那个「读取中…」基本不会再出现。
 */
class PermDetailActivity : Activity() {

    private lateinit var b: ActivityPermDetailBinding
    private lateinit var adapter: RowAdapter
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var perm = ""
    private var op = ""
    private var rows: List<Row> = emptyList()

    /** 多选集合。为空且 selectMode 为 false 时就是普通列表 */
    private val selected = LinkedHashSet<String>()
    private var selectMode = false

    private class Row(
        val pkg: String,
        val label: String,
        val icon: Drawable?,
        val granted: Boolean?,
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
        actionBar?.title = Catalog.permLabel(perm)

        adapter = RowAdapter(this)
        b.lvApps.adapter = adapter

        b.lvApps.setOnItemClickListener { _, _, pos, _ ->
            val pkg = (adapter.getItem(pos) as ListItem).payload as? String ?: return@setOnItemClickListener
            if (selectMode) toggle(pkg) else askOne(pkg)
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

        b.btnBatch.setOnClickListener { onBatchButton() }
        b.btnRevokeAll.setOnClickListener { confirmRevokeAll() }

        load()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    /** 多选状态下按返回先退出多选，而不是直接关页面 */
    @Suppress("DEPRECATION")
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
            val snap = PkgRepo.snapshotAll()
            val declared = PkgRepo.declaredAll(this)
            val modes = if (op.isEmpty()) emptyMap() else PkgRepo.opModes(op)
            val sys = PkgRepo.systemPackages(this)
            val showSys = Store.showSys(this)

            val out = ArrayList<Row>()
            for ((pkg, granted) in PkgRepo.declaredHolders(declared, snap, perm)) {
                val isSys = sys.contains(pkg)
                if (isSys && !showSys) continue
                out.add(
                    Row(
                        pkg = pkg,
                        label = PkgRepo.label(this, pkg),
                        icon = PkgRepo.icon(this, pkg),
                        granted = granted,
                        mode = modes[pkg] ?: "",
                        system = isSys
                    )
                )
            }
            out.sortBy { it.label.lowercase() }
            ui.post { render(out) }
        }
    }

    private fun render(list: List<Row>) {
        rows = list
        selected.retainAll(list.map { it.pkg }.toSet())
        if (selected.isEmpty()) selectMode = false

        val grantedN = list.count { it.granted == true }
        val sb = StringBuilder()
        sb.append(Catalog.permLabel(perm)).append('\n')
        sb.append(perm.removePrefix("android.permission."))
        sb.append(" · ").append(list.size).append(" 个应用申请")
        if (grantedN > 0) sb.append("，").append(grantedN).append(" 个已允许")
        if (op.isNotEmpty()) {
            sb.append('\n').append("对应 AppOps：").append(Catalog.opLabel(op))
            sb.append(" · 点一行可选忽略 / 仅前台 / 拒绝")
        } else {
            sb.append('\n').append("这个权限没有对应的 AppOps，只能允许或撤销")
        }
        if (selectMode) sb.append('\n').append("已选 ").append(selected.size).append(" 个")
        b.tvHead.text = sb.toString()

        val out = ArrayList<ListItem>()
        if (list.isEmpty()) {
            out.add(
                ListItem(
                    title = "没有应用申请这个权限",
                    sub = if (Store.showSys(this)) "" else "系统应用当前被隐藏，可到「按应用」页勾上「系统应用」"
                )
            )
        } else {
            for (r in list) {
                val state = when (r.granted) {
                    true -> "已允许"
                    false -> "已拒绝"
                    null -> "未设置"
                }
                val sub = StringBuilder(r.pkg)
                if (r.system) sub.append(" · 系统应用")
                if (r.mode.isNotEmpty()) sub.append(" · AppOps ").append(Catalog.opStateText(r.mode))

                val title = if (selectMode) {
                    (if (selected.contains(r.pkg)) "☑ " else "☐ ") + r.label
                } else {
                    r.label
                }
                out.add(
                    ListItem(
                        title = title,
                        sub = sub.toString(),
                        badge = state,
                        badgeColor = if (r.granted == true) getColor(R.color.warn) else getColor(R.color.neutral),
                        icon = r.icon,
                        payload = r.pkg
                    )
                )
            }
        }
        adapter.submit(out)
        b.btnBatch.text = if (selected.isEmpty()) "长按应用多选" else "设置选中的 ${selected.size} 个"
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

    private fun onBatchButton() {
        if (selected.isEmpty()) {
            toast("长按一行进入多选，再点其它行加减")
            return
        }
        val pkgs = selected.toList()
        askAction("选中的 ${pkgs.size} 个应用", pkgs)
    }

    // ---------------- 改 ----------------

    /** 这个权限能做的动作。有对应 appop 才把 appop 那几项带上 */
    private fun actionLabels(): List<String> {
        val list = ArrayList<String>()
        list.add("允许")
        list.add("拒绝（撤销权限）")
        if (op.isNotEmpty()) {
            list.add("忽略（拒绝但不报错）")
            list.add("仅前台允许")
            list.add("拒绝（报错给应用）")
            list.add("恢复默认")
        }
        return list
    }

    /** 与 [actionLabels] 一一对应 */
    private fun actionKeys(): List<String> =
        if (op.isEmpty()) {
            listOf("allow", "revoke")
        } else {
            listOf("allow", "revoke", "ignore", "foreground", "deny", "default")
        }

    private fun askOne(pkg: String) {
        askAction(PkgRepo.label(this, pkg), listOf(pkg))
    }

    private fun askAction(who: String, pkgs: List<String>) {
        val labels = actionLabels().toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("${Catalog.permLabel(perm)} · $who")
            .setItems(labels) { _, which ->
                val key = actionKeys()[which]
                if (key == "revoke") {
                    confirm("撤销", "会立刻结束目标应用进程，这是系统行为。", pkgs, key)
                } else {
                    runAction(pkgs, key)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirm(title: String, msg: String, pkgs: List<String>, key: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("确定") { _, _ -> runAction(pkgs, key) }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 与 [actionKeys] 对应的中文，写日志和提示用 */
    private fun actionText(key: String): String = when (key) {
        "allow" -> "允许"
        "revoke" -> "撤销"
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
                        PkgRepo.patchPerm(pkg, p, true)
                        // 权限给了但 appop 还是 ignore 的话等于没给，顺手一起放开
                        if (o.isNotEmpty()) {
                            Shell.setOp(pkg, o, "allow")
                            PkgRepo.invalidateOp(o)
                        }
                        r
                    }
                    "revoke" -> {
                        val r = Shell.setPerm(pkg, p, false)
                        PkgRepo.patchPerm(pkg, p, false)
                        r
                    }
                    else -> {
                        val r = Shell.setOp(pkg, o, key)
                        PkgRepo.invalidateOp(o)
                        r
                    }
                }
                if (ok) n++
            }
            val what = actionText(key)
            Store.log(this, "$what ${Catalog.permLabel(p)}：$n/${pkgs.size} 个应用")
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

    private fun confirmRevokeAll() {
        val targets = rows.filter { it.granted == true }.map { it.pkg }
        if (targets.isEmpty()) {
            toast("没有已允许的应用")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("全部撤销")
            .setMessage("将从 ${targets.size} 个应用撤销「${Catalog.permLabel(perm)}」。")
            .setPositiveButton("全部撤销") { _, _ -> runAction(targets, "revoke") }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
