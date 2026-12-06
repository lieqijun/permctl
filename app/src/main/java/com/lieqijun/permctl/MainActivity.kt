package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import com.lieqijun.permctl.databinding.ActivityMainBinding
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var appAdapter: RowAdapter
    private lateinit var permAdapter: RowAdapter
    private lateinit var ruleAdapter: RowAdapter
    private lateinit var logAdapter: RowAdapter

    /** 所有 root 命令都在这个单线程里排队：常驻 shell 本身不并发，排队比抢锁省心 */
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var rootOk = false
    private var busy = false
    private var apps: List<AppEntry> = emptyList()
    private var snapshot: Map<String, Map<String, Boolean>> = emptyMap()
    private var counts: Map<String, Int> = emptyMap()
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        appAdapter = RowAdapter(this)
        permAdapter = RowAdapter(this)
        ruleAdapter = RowAdapter(this)
        logAdapter = RowAdapter(this)

        b.lvApps.adapter = appAdapter
        b.lvPerms.adapter = permAdapter
        b.lvRules.adapter = ruleAdapter
        b.lvLogs.adapter = logAdapter

        b.tab0.setOnClickListener { selectTab(0) }
        b.tab1.setOnClickListener { selectTab(1) }
        b.tab2.setOnClickListener { selectTab(2) }
        b.tab3.setOnClickListener { selectTab(3) }

        b.tvRoot.setOnClickListener { boot() }

        b.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim()?.lowercase() ?: ""
                renderApps()
            }
        })

        // 系统应用默认藏起来：一二百个 com.android.* 混在用户应用里，列表没法看。
        // 按权限页的申请者列表也认这个开关，两处行为保持一致。
        b.cbSys.isChecked = Store.showSys(this)
        b.cbSys.setOnCheckedChangeListener { _, checked ->
            Store.saveShowSys(this, checked)
            renderApps()
        }

        b.lvApps.setOnItemClickListener { _, _, pos, _ ->
            val pkg = (appAdapter.getItem(pos) as ListItem).payload as? String
            if (pkg != null) {
                startActivity(Intent(this, AppDetailActivity::class.java).putExtra("pkg", pkg))
            }
        }
        b.lvApps.setOnItemLongClickListener { _, _, pos, _ ->
            val pkg = (appAdapter.getItem(pos) as ListItem).payload as? String
            if (pkg != null) {
                toggleWhitelist(pkg)
                true
            } else {
                false
            }
        }

        b.lvPerms.setOnItemClickListener { _, _, pos, _ ->
            val perm = (permAdapter.getItem(pos) as ListItem).payload as? String
            if (perm != null) {
                startActivity(Intent(this, PermDetailActivity::class.java).putExtra("perm", perm))
            }
        }

        b.lvRules.setOnItemClickListener { _, _, pos, _ ->
            val rule = (ruleAdapter.getItem(pos) as ListItem).payload as? Rule
            if (rule != null) toggleRule(rule)
        }
        b.lvRules.setOnItemLongClickListener { _, _, pos, _ ->
            val rule = (ruleAdapter.getItem(pos) as ListItem).payload as? Rule
            if (rule != null) {
                confirmDeleteRule(rule)
                true
            } else {
                false
            }
        }

        b.btnAddRule.setOnClickListener { pickRuleKind() }
        b.btnApplyAll.setOnClickListener { previewApplyAll() }
        b.btnClearLog.setOnClickListener {
            Store.clearLogs(this)
            renderLogs()
        }

        selectTab(0)
        renderRules()
        renderLogs()
        boot()
    }

    override fun onResume() {
        super.onResume()
        if (Dirty.changed) {
            Dirty.changed = false
            // 详情页改完一项会就地修正快照，所以这里不用重跑 dumpsys，命中缓存即可秒回
            if (rootOk) refresh()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.mRefresh) {
            if (!rootOk) {
                boot()
            } else {
                PkgRepo.invalidate()
                refresh(force = true)
            }
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    // ---------------- 启动与刷新 ----------------

    private fun boot() {
        if (busy) return
        busy = true
        b.tvRoot.text = "root：检测中…"
        b.tvRoot.setTextColor(getColor(R.color.text_primary))
        b.tvStat.text = ""
        io.execute {
            val ok = RootShell.available()
            val mode = if (ok) RootShell.mode() else ""
            ui.post {
                busy = false
                rootOk = ok
                if (ok) {
                    // 授权成功了就别再占着屏幕顶上那一行
                    b.tvRoot.text = "root：已授权 · $mode"
                    b.barRoot.visibility = View.GONE
                    refresh(force = true)
                } else {
                    b.barRoot.visibility = View.VISIBLE
                    b.tvRoot.setTextColor(getColor(R.color.bad))
                    b.tvRoot.text = "root：未授权 —— 点这里重试"
                    toast("拿不到 root，什么都改不了")
                }
            }
        }
    }

    /**
     * @param force true 时丢掉缓存重新 `dumpsys package`；false 时用 PkgRepo 里 5 分钟内的快照。
     *
     * 平时进页面走缓存（秒开），只有从详情页改完东西回来、或者手动点「重新读取」才强制重读。
     */
    private fun refresh(force: Boolean = false) {
        b.tvStat.text = "读取中…"
        io.execute {
            try {
                Policy.bootstrap(this)
            } catch (_: Throwable) {
            }

            val list = PkgRepo.apps(this)
            ui.post {
                apps = list
                renderApps()
            }

            // 顺带把按权限页要用的两份数据在后台线程热起来，别留到渲染时再算
            PkgRepo.declaredAll(this)
            PkgRepo.systemPackages(this)

            val snap = PkgRepo.snapshotAll(force)
            val c = HashMap<String, Int>()
            for ((pkg, m) in snap) {
                var n = 0
                for ((perm, granted) in m) {
                    if (granted && Catalog.isSensitive(perm)) n++
                }
                c[pkg] = n
            }
            ui.post {
                snapshot = snap
                counts = c
                renderApps()
                renderPerms()
                b.tvStat.text = "${list.size} 个应用"
            }

            // 被强停期间漏掉的 PACKAGE_ADDED，靠这里补
            val caught = try {
                Policy.catchUp(this)
            } catch (_: Throwable) {
                0
            }
            if (caught > 0) {
                ui.post {
                    renderLogs()
                    toast("补处理了 $caught 个新装应用")
                }
            }
        }
    }

    // ---------------- 渲染 ----------------

    private fun renderApps() {
        val wl = Store.whitelist(this)
        // 搜索时不套系统应用过滤：搜 "com.android" 就是想找系统包
        val showSys = b.cbSys.isChecked || query.isNotEmpty()
        val out = ArrayList<ListItem>()
        for (a in apps) {
            if (a.system && !showSys) continue
            if (query.isNotEmpty() &&
                !a.label.lowercase().contains(query) &&
                !a.pkg.lowercase().contains(query)
            ) continue

            val n = counts[a.pkg] ?: 0
            val sub = StringBuilder(a.pkg)
            if (a.system) sub.append(" · 系统应用")
            if (wl.contains(a.pkg)) sub.append(" · 白名单")

            out.add(
                ListItem(
                    title = a.label,
                    sub = sub.toString(),
                    badge = if (n > 0) "$n 项" else "",
                    badgeColor = when {
                        n >= 5 -> getColor(R.color.bad)
                        n > 0 -> getColor(R.color.warn)
                        else -> 0
                    },
                    icon = a.icon,
                    payload = a.pkg
                )
            )
        }
        appAdapter.submit(out)
    }

    private fun renderPerms() {
        val out = ArrayList<ListItem>()
        val hasSnap = snapshot.isNotEmpty()

        // 「谁申请了」来自 PackageManager（一次调用拿全），「谁被允许」来自快照。
        // 两个都算出来，徽标才能区分「没人申请」和「申请了但被拒」。
        val declared = PkgRepo.declaredAll(this)
        val declCount = HashMap<String, Int>()
        for (list in declared.values) {
            for (p in list) {
                if (Catalog.isKnownPerm(p)) declCount[p] = (declCount[p] ?: 0) + 1
            }
        }

        for (g in Catalog.permGroups) {
            out.add(ListItem(title = g, header = true))
            for (p in Catalog.perms) {
                if (p.group != g) continue
                var n = 0
                for (m in snapshot.values) {
                    if (m[p.name] == true) n++
                }
                val decl = declCount[p.name] ?: 0
                out.add(
                    ListItem(
                        title = p.label,
                        sub = p.name.removePrefix("android.permission.") +
                            if (decl > 0) " · $decl 个申请" else "",
                        badge = when {
                            !hasSnap -> "—"
                            n > 0 -> "$n 个"
                            decl > 0 -> "未授予"
                            else -> "无人申请"
                        },
                        badgeColor = when {
                            !hasSnap -> getColor(R.color.neutral)
                            n > 0 -> getColor(R.color.warn)
                            else -> getColor(R.color.neutral)
                        },
                        payload = p.name
                    )
                )
            }
        }
        permAdapter.submit(out)
    }

    private fun renderRules() {
        val list = Store.rules(this)
        val out = ArrayList<ListItem>()
        if (list.isEmpty()) {
            out.add(
                ListItem(
                    title = "还没有规则",
                    sub = "点下面「新增规则」挑一个权限或 AppOps，之后新装的应用会自动按规则收紧"
                )
            )
        } else {
            for (r in list) {
                out.add(
                    ListItem(
                        title = r.label,
                        sub = "${r.targetText()} · 新装时${r.actionText()} · ${r.key.removePrefix("android.permission.")}",
                        badge = if (r.enabled) "已启用" else "已停用",
                        badgeColor = if (r.enabled) getColor(R.color.ok) else getColor(R.color.neutral),
                        payload = r
                    )
                )
            }
        }
        ruleAdapter.submit(out)
        b.tvRuleHint.text = "规则只做「收紧」：撤销权限或忽略 AppOps，不会自动授权。" +
            "点一行启用/停用，长按删除。每个新装应用只自动套用一次，之后你手动改的不再被覆盖。"
    }

    private fun renderLogs() {
        val logs = Store.logs(this)
        val out = ArrayList<ListItem>()
        if (logs.isEmpty()) {
            out.add(ListItem(title = "暂无记录"))
        } else {
            for (l in logs) out.add(ListItem(title = l))
        }
        logAdapter.submit(out)
    }

    private fun selectTab(n: Int) {
        b.page0.visibility = if (n == 0) View.VISIBLE else View.GONE
        b.page1.visibility = if (n == 1) View.VISIBLE else View.GONE
        b.page2.visibility = if (n == 2) View.VISIBLE else View.GONE
        b.page3.visibility = if (n == 3) View.VISIBLE else View.GONE

        val tabs = arrayOf(b.tab0, b.tab1, b.tab2, b.tab3)
        for (i in tabs.indices) {
            tabs[i].setTextColor(getColor(if (i == n) R.color.text_on_primary else R.color.text_secondary))
            tabs[i].setBackgroundColor(getColor(if (i == n) R.color.primary else R.color.card))
        }

        when (n) {
            1 -> renderPerms()
            2 -> renderRules()
            3 -> renderLogs()
        }
    }

    // ---------------- 交互 ----------------

    private fun toggleWhitelist(pkg: String) {
        val wl = Store.whitelist(this)
        val inList = wl.contains(pkg)
        AlertDialog.Builder(this)
            .setTitle(pkg)
            .setMessage(
                if (inList) "从白名单移出？移出后它会被当成新装应用重新套用规则。"
                else "加入白名单？白名单里的应用永远不会被新装规则处理。"
            )
            .setPositiveButton(if (inList) "移出" else "加入") { _, _ ->
                if (inList) wl.remove(pkg) else wl.add(pkg)
                Store.saveWhitelist(this, wl)
                renderApps()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun toggleRule(rule: Rule) {
        val list = Store.rules(this)
        val idx = list.indexOfFirst { it.kind == rule.kind && it.key == rule.key }
        if (idx < 0) return
        list[idx].enabled = !list[idx].enabled
        Store.saveRules(this, list)
        renderRules()
    }

    private fun confirmDeleteRule(rule: Rule) {
        AlertDialog.Builder(this)
            .setTitle("删除规则")
            .setMessage("删除「${rule.label}」的新装默认规则？")
            .setPositiveButton("删除") { _, _ ->
                val list = Store.rules(this)
                list.removeAll { it.kind == rule.kind && it.key == rule.key }
                Store.saveRules(this, list)
                renderRules()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickRuleKind() {
        AlertDialog.Builder(this)
            .setTitle("新增规则")
            .setItems(arrayOf("运行时权限（撤销）", "AppOps（忽略 / 拒绝 / 仅前台）")) { _, which ->
                if (which == 0) pickPerm() else pickOp()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickPerm() {
        val labels = Catalog.perms.map { "${it.group} · ${it.label}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("选择权限")
            .setItems(labels) { _, i ->
                val p = Catalog.perms[i]
                chooseAction(KIND_PERM, p.name, p.label)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickOp() {
        val labels = Catalog.ops.map { "${it.group} · ${it.label}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("选择 AppOps")
            .setItems(labels) { _, i ->
                val o = Catalog.ops[i]
                chooseAction(KIND_OP, o.name, o.label)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun chooseAction(kind: Int, key: String, label: String) {
        val actions: Array<String>
        val modes: List<String>
        if (kind == KIND_PERM) {
            actions = arrayOf("撤销（拒绝）")
            modes = listOf("revoke")
        } else {
            actions = arrayOf("忽略（拒绝但不报错）", "拒绝（报错给应用）", "仅前台允许")
            modes = listOf("ignore", "deny", "foreground")
        }
        AlertDialog.Builder(this)
            .setTitle("$label：新装应用时")
            .setItems(actions) { _, w ->
                val list = Store.rules(this)
                if (list.any { it.kind == kind && it.key == key }) {
                    toast("这条规则已经有了")
                    return@setItems
                }
                list.add(Rule(kind, key, label, modes[w], true))
                Store.saveRules(this, list)
                renderRules()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 先试算再执行：一条命令都不跑，只列出会改什么 */
    private fun previewApplyAll() {
        val rules = Store.rules(this).filter { it.enabled }
        if (rules.isEmpty()) {
            toast("先加一条规则")
            return
        }
        toast("正在试算…")
        io.execute {
            val wl = Store.whitelist(this)
            val targets = PkgRepo.apps(this).filter {
                !it.system && it.pkg != packageName && !wl.contains(it.pkg)
            }
            // 用已有的全量快照代替「每个应用各跑一次 dumpsys package」，
            // 否则 200 个应用要等好几分钟
            val snap = PkgRepo.snapshotAll()
            val decl = PkgRepo.declaredAll(this)
            val changes = ArrayList<Policy.Change>()
            for (a in targets) {
                changes.addAll(
                    Policy.apply(
                        this, a.pkg, rules, dryRun = true,
                        declaredOverride = if (decl.isEmpty()) null else (decl[a.pkg]?.toSet() ?: emptySet()),
                        permStateOverride = snap[a.pkg]
                    )
                )
            }
            ui.post {
                if (changes.isEmpty()) {
                    toast("没有需要改的项")
                    return@post
                }
                val head = changes.take(10).joinToString("\n") {
                    "${it.pkg}\n    ${it.target}  ${it.from} → ${it.to}"
                }
                val more = if (changes.size > 10) "\n… 还有 ${changes.size - 10} 项" else ""
                AlertDialog.Builder(this)
                    .setTitle("将修改 ${changes.size} 项，涉及 ${changes.map { it.pkg }.distinct().size} 个应用")
                    .setMessage(head + more)
                    .setPositiveButton("执行") { _, _ -> doApplyAll(rules) }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
    }

    private fun doApplyAll(rules: List<Rule>) {
        toast("正在执行…")
        io.execute {
            val wl = Store.whitelist(this)
            val targets = PkgRepo.apps(this).filter {
                !it.system && it.pkg != packageName && !wl.contains(it.pkg)
            }
            val known = Store.known(this)
            val snap = PkgRepo.snapshotAll()
            val decl = PkgRepo.declaredAll(this)
            var ok = 0
            var fail = 0
            for (a in targets) {
                val changes = try {
                    Policy.apply(
                        this, a.pkg, rules, dryRun = false,
                        declaredOverride = if (decl.isEmpty()) null else (decl[a.pkg]?.toSet() ?: emptySet()),
                        permStateOverride = snap[a.pkg]
                    )
                } catch (_: Throwable) {
                    emptyList<Policy.Change>()
                }
                for (c in changes) {
                    if (c.applied) ok++ else fail++
                    Store.log(this, "批量 ${a.pkg} · ${c.target} ${c.from}→${c.to}")
                }
                known.add(a.pkg)
            }
            Store.saveKnown(this, known)
            Store.log(this, "批量套用完成：成功 $ok 项，失败 $fail 项")
            ui.post {
                toast("完成：成功 $ok 项，失败 $fail 项")
                renderLogs()
                PkgRepo.invalidate()
                refresh(force = true)
            }
        }
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
