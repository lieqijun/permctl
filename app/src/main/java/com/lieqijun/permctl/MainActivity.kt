package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import com.lieqijun.permctl.databinding.ActivityMainBinding
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var appAdapter: RowAdapter
    private lateinit var permAdapter: RowAdapter
    private lateinit var ruleAdapter: RowAdapter

    /** 所有 root 命令都在这个单线程里排队：常驻 shell 本身不并发，排队比抢锁省心 */
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var rootOk = false
    private var busy = false
    private var apps: List<AppEntry> = emptyList()
    private var counts: Map<String, Int> = emptyMap()
    private var query = ""
    private var sort = SORT_NAME

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        appAdapter = RowAdapter(this)
        permAdapter = RowAdapter(this)
        ruleAdapter = RowAdapter(this)

        b.lvApps.adapter = appAdapter
        b.lvPerms.adapter = permAdapter
        b.lvRules.adapter = ruleAdapter

        b.tab0.setOnClickListener { selectTab(0) }
        b.tab1.setOnClickListener { selectTab(1) }
        b.tab2.setOnClickListener { selectTab(2) }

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

        sort = Store.sort(this)
        b.tvSort.setOnClickListener { pickSort() }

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

        selectTab(0)
        renderRules()
        boot()
    }

    override fun onResume() {
        super.onResume()
        if (Dirty.changed) {
            Dirty.changed = false
            // 详情页改完已经回读过那几个包，缓存是准的，这里命中缓存就能秒回
            if (rootOk) refresh()
        }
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

            // 顺带把按权限页要用的几份数据在后台线程热起来，别留到渲染时再算
            PkgRepo.dangerousPerms()
            PkgRepo.declaredAll(this)
            PkgRepo.systemPackages(this)

            val snap = PkgRepo.snapshotAll(force)
            val c = HashMap<String, Int>()
            for ((pkg, m) in snap) {
                var n = 0
                for ((perm, st) in m) {
                    if (st.granted && Catalog.isSensitive(perm)) n++
                }
                c[pkg] = n
            }
            ui.post {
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
                ui.post { toast("补处理了 $caught 个新装应用") }
            }
        }
    }

    // ---------------- 渲染 ----------------

    private fun renderApps() {
        val wl = Store.whitelist(this)
        // 搜索时不套系统应用过滤：搜 "com.android" 就是想找系统包
        val showSys = b.cbSys.isChecked || query.isNotEmpty()

        val sorted = when (sort) {
            SORT_INSTALL_DESC -> apps.sortedByDescending { it.firstInstall }
            SORT_INSTALL_ASC -> apps.sortedBy { it.firstInstall }
            SORT_UPDATE_DESC -> apps.sortedByDescending { it.lastUpdate }
            SORT_UPDATE_ASC -> apps.sortedBy { it.lastUpdate }
            else -> apps
        }

        val out = ArrayList<ListItem>()
        for (a in sorted) {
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
        b.tvSort.text = "排序：" + SORT_LABELS[sort]
    }

    private fun pickSort() {
        AlertDialog.Builder(this)
            .setTitle("排序方式")
            .setSingleChoiceItems(SORT_LABELS, sort) { d, which ->
                sort = which
                Store.saveSort(this, which)
                renderApps()
                d.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 「按权限」列表只留真正管得动的权限。
     *
     * 判据两条，满足一条就留：
     *  - 是 dangerous 运行时权限 —— `pm revoke` 真能撤
     *  - 有对应的 appop —— 能用 `cmd appops set` 设忽略 / 仅前台
     * 剩下的（INTERNET、无障碍、读取日志 这些普通/签名权限）`pm` 会直接拒绝，
     * 系统设置里也不会跟着变，列出来只会点了个寂寞。
     */
    private fun manageable(perm: String): Boolean =
        PkgRepo.changeable(this, perm) || Catalog.permToOp.containsKey(perm)

    private class PermOption(val name: String, val label: String, val group: String)

    /**
     * 全部权限：目录收录的 + 已装应用实际申请过但目录没收录的。
     *
     * Android 自带的权限两百多个，[Catalog] 只是手挑的常用子集。
     * 把没收录的补在最后，免得「界面上没有」被当成「系统里没有」。
     */
    private fun permOptions(): List<PermOption> {
        val out = ArrayList<PermOption>()
        for (p in Catalog.perms) out.add(PermOption(p.name, p.label, p.group))
        for (name in PkgRepo.extraPermissions(this)) {
            // 目录没收录的也要有中文名：先问系统自带的翻译，实在没有才退回常量名
            out.add(PermOption(name, PkgRepo.permLabel(this, name), "目录未收录"))
        }
        return out
    }

    private fun renderPerms() {
        val out = ArrayList<ListItem>()
        // 快照统一从 PkgRepo 读：详情页改完会回写同一份缓存，这里跟着变，
        // 不像以前那样各自存一份、两边对不上。
        val snapshot = PkgRepo.snap()
        val hasSnap = snapshot.isNotEmpty()

        // 隐藏系统应用时，两个计数都只算看得见的应用 ——
        // 否则徽标写着「12 个」、点进去只看到 3 个，对不上。
        val showSys = Store.showSys(this)
        val sys = PkgRepo.systemPackages(this)
        fun visible(pkg: String) = showSys || !sys.contains(pkg)

        val declared = PkgRepo.declaredAll(this)
        val declCount = HashMap<String, Int>()
        for ((pkg, list) in declared) {
            if (!visible(pkg)) continue
            for (p in list) declCount[p] = (declCount[p] ?: 0) + 1
        }

        val grantedCount = HashMap<String, Int>()
        for ((pkg, m) in snapshot) {
            if (!visible(pkg)) continue
            for ((perm, st) in m) {
                if (st.granted) grantedCount[perm] = (grantedCount[perm] ?: 0) + 1
            }
        }

        // 按分组输出，分组顺序沿用目录（位置 → 相机 → …），没收录的落在最后一组。
        // 组内两级排序：
        //   1. 配置情况：已允许的最上面，其次有人申请但没给，最后没人申请
        //   2. 同一档里按中文名拼音排 —— 以前这里靠「目录原顺序」兜着，
        //      目录是手写的、顺序没什么道理，条目一多（比如「系统与特殊」）
        //      看起来就是没排序。
        val groups = LinkedHashMap<String, ArrayList<Pair<Int, ListItem>>>()
        for (opt in permOptions()) {
            if (!manageable(opt.name)) continue
            val n = grantedCount[opt.name] ?: 0
            val decl = declCount[opt.name] ?: 0
            val rank = when {
                n > 0 -> 0
                decl > 0 -> 1
                else -> 2
            }
            groups.getOrPut(opt.group) { ArrayList() }.add(
                rank to ListItem(
                    title = opt.label,
                    sub = opt.name.removePrefix("android.permission.") +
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
                    payload = opt.name
                )
            )
        }
        for ((g, items) in groups) {
            if (items.isEmpty()) continue
            out.add(ListItem(title = g, header = true))
            val sorted = items.sortedWith(
                compareBy<Pair<Int, ListItem>> { it.first }
                    .thenComparator { a, b -> Catalog.zhCompare(a.second.title, b.second.title) }
            )
            out.addAll(sorted.map { it.second })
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
            "点一行启用/停用，长按删除。每个新装应用只自动套用一次，之后你手动改的不再被覆盖。" +
            "注意：权限规则只对运行时权限真正生效，普通权限和签名权限 pm 改不动。"
    }

    private fun selectTab(n: Int) {
        b.page0.visibility = if (n == 0) View.VISIBLE else View.GONE
        b.page1.visibility = if (n == 1) View.VISIBLE else View.GONE
        b.page2.visibility = if (n == 2) View.VISIBLE else View.GONE

        val tabs = arrayOf(b.tab0, b.tab1, b.tab2)
        for (i in tabs.indices) {
            tabs[i].setTextColor(getColor(if (i == n) R.color.text_on_primary else R.color.text_secondary))
            tabs[i].setBackgroundColor(getColor(if (i == n) R.color.primary else R.color.card))
        }

        when (n) {
            1 -> renderPerms()
            2 -> renderRules()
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
        // 全部权限都列出来（含目录没收录的），不按「能不能改」过滤
        val options = permOptions()
        val labels = options.map { "${it.group} · ${it.label}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("选择权限（共 ${options.size} 项）")
            .setItems(labels) { _, i ->
                val p = options[i]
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
                }
                known.add(a.pkg)
            }
            Store.saveKnown(this, known)
            ui.post {
                toast("完成：成功 $ok 项，失败 $fail 项")
                PkgRepo.invalidate()
                refresh(force = true)
            }
        }
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
