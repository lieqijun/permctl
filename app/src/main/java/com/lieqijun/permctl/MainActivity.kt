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

    private companion object {
        const val MENU_RELOAD = 1
    }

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

    /**
     * 「按权限」「新装权限」两页共用的权限清单，在 io 线程算好后给界面线程读。
     *
     * 以前 renderPerms() 直接在界面线程调 permOptions() 和「这个权限改不改得动」：
     * 前者要问 PackageManager 要「目录没收录的权限」的中文名，后者要问
     * getPermissionInfo 判断能不能改 —— 三百来项、每项一次 binder 往返，
     * 第一次切到这两页时主线程被占住几百毫秒，手感就是「点了没反应」。
     * 现在这些全在后台算完，界面只做渲染。
     */
    @Volatile
    private var permOptionsCache: List<PermOption> = emptyList()

    /** 真正能被 `pm` / `cmd appops` 改动的权限，和 [permOptionsCache] 一起算好 */
    @Volatile
    private var manageableSet: Set<String> = emptySet()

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
            val t = (ruleAdapter.getItem(pos) as ListItem).payload as? RuleTarget
            if (t != null) askNewPermAction(t)
        }

        selectTab(0)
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

    /**
     * 右上角一个「重新读取」。
     *
     * 快照有 5 分钟 TTL，别的地方（系统设置、别的工具、应用自己申请）改过权限，
     * 主界面不会立刻跟着变。想马上看真相就点这里，别等 TTL。
     */
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_RELOAD, 0, "重新读取")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_RELOAD) {
            if (rootOk) refresh(force = true) else boot()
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
            // 有 root 时 refresh() 里会自己算（那里已经先读过系统危险权限清单，
            // 「能不能改」以清单为准）；没 root 时 refresh() 根本不会跑，
            // 但两个权限页仍然要有清单可看，所以这条路自己补一份
            if (!ok) {
                try {
                    prepareCatalog()
                } catch (_: Throwable) {
                }
            }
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
                    // 没有 root 也别让两个权限页空白，按目录先渲染出来
                    renderPerms()
                    renderNewPerms()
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

            // 权限清单 + 「能不能改」也在后台算：界面线程只拿结果
            prepareCatalog()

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
                // 「新装权限」页正在看的话也跟着刷一遍：读完之后「能不能改」才是系统清单说了算
                if (b.page2.visibility == View.VISIBLE) renderNewPerms()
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
     * 在 io 线程把「按权限」两页要用的东西一次算好：清单本身 + 哪些真的改得动。
     *
     * 「改得动」的判据两条，满足一条就算：
     *  - 是 dangerous 运行时权限 —— `pm revoke` 真能撤
     *  - 有对应的 appop —— 能用 `cmd appops set` 设忽略 / 仅前台
     * 剩下的（INTERNET、无障碍、读取日志 这些普通/签名权限）`pm` 会直接拒绝，
     * 系统设置里也不会跟着变，列出来只会点了个寂寞。
     *
     * 只在这个单线程 executor 里调用，所以两个字段的写入不会互相打架。
     */
    private fun prepareCatalog() {
        val opts = permOptions()
        val man = HashSet<String>(opts.size)
        for (o in opts) {
            if (PkgRepo.changeable(this, o.name) || Catalog.permToOp.containsKey(o.name)) {
                man.add(o.name)
            }
        }
        permOptionsCache = opts
        manageableSet = man
    }

    private class PermOption(val name: String, val label: String, val group: String)

    /**
     * 「新装权限」页的一行：一个权限 + 它对应的 appop。
     *
     * 只有 appop、没有对应权限的那些（剪贴板、后台运行）perm 为空，op 有值。
     */
    private class RuleTarget(val perm: String, val op: String, val label: String)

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
        // 分组顺序沿用目录（位置 → 相机 → …），组内按中文名拼音。
        // 排序放在这里而不是各页面各排一遍：「按权限」「新装权限」用的是同一份数据，
        // 顺序必须一致，否则同一个权限在两个页面上位置不一样。
        val groupOrder = HashMap<String, Int>()
        Catalog.permGroups.forEachIndexed { i, g -> groupOrder[g] = i }
        groupOrder["目录未收录"] = Catalog.permGroups.size
        out.sortWith(
            compareBy<PermOption> { groupOrder[it.group] ?: 9999 }
                .thenComparator { a, b -> Catalog.zhCompare(a.label, b.label) }
        )
        return out
    }

    /**
     * 每个权限「有多少应用已允许 / 有多少应用申请了」。
     *
     * 隐藏系统应用时两个计数都只算看得见的应用 —— 否则徽标写着「12 个」、
     * 点进去只看到 3 个，对不上。
     * 「按权限」和「新装权限」两页共用这一份，排序结果才会一致。
     */
    private class PermCounts(val granted: HashMap<String, Int>, val declared: HashMap<String, Int>)

    private fun permCounts(): PermCounts {
        val showSys = Store.showSys(this)
        val sys = PkgRepo.systemPackages(this)
        fun visible(pkg: String) = showSys || !sys.contains(pkg)

        val declared = HashMap<String, Int>()
        for ((pkg, list) in PkgRepo.declaredAll(this)) {
            if (!visible(pkg)) continue
            for (p in list) declared[p] = (declared[p] ?: 0) + 1
        }
        val granted = HashMap<String, Int>()
        for ((pkg, m) in PkgRepo.snap()) {
            if (!visible(pkg)) continue
            for ((perm, st) in m) {
                if (st.granted) granted[perm] = (granted[perm] ?: 0) + 1
            }
        }
        return PermCounts(granted, declared)
    }

    /** 0 = 已允许，1 = 有人申请但没给，2 = 没人申请。数字小的排上面 */
    private fun permRank(granted: Int, declared: Int): Int = when {
        granted > 0 -> 0
        declared > 0 -> 1
        else -> 2
    }

    /** 组内排序：先按上面的档位，同一档按中文名拼音 */
    private fun sortInGroup(items: List<Pair<Int, ListItem>>): List<ListItem> = items
        .sortedWith(
            compareBy<Pair<Int, ListItem>> { it.first }
                .thenComparator { a, b -> Catalog.zhCompare(a.second.title, b.second.title) }
        )
        .map { it.second }

    private fun renderPerms() {
        val out = ArrayList<ListItem>()
        // 快照统一从 PkgRepo 读：详情页改完会回写同一份缓存，这里跟着变，
        // 不像以前那样各自存一份、两边对不上。
        val hasSnap = PkgRepo.hasSnapshot()
        val counts = permCounts()
        val grantedCount = counts.granted
        val declCount = counts.declared

        // 按分组输出，分组顺序沿用目录（位置 → 相机 → …），没收录的落在最后一组。
        // 组内两级排序：
        //   1. 配置情况：已允许的最上面，其次有人申请但没给，最后没人申请
        //   2. 同一档里按中文名拼音排 —— 以前这里靠「目录原顺序」兜着，
        //      目录是手写的、顺序没什么道理，条目一多（比如「系统与特殊」）
        //      看起来就是没排序。
        val options = permOptionsCache
        if (options.isEmpty()) {
            // 清单还在后台算（或算失败了）：给一句话，别留一个白板页面
            permAdapter.submit(
                listOf(
                    ListItem(
                        title = "权限清单还没读出来",
                        sub = "稍等片刻自动刷新；没有 root 也能看清单，只是改不动状态"
                    )
                )
            )
            return
        }

        val groups = LinkedHashMap<String, ArrayList<Pair<Int, ListItem>>>()
        // 这里**不**再按「改得动」过滤：过滤掉的那些（INTERNET、无障碍、签名权限…）
        // 恰恰是用户想确认「这个应用申请了没」的部分。全都列出来，改不动的
        // 点进去会直说原因，比整个不显示要诚实 —— 反过来说，「界面上没有」
        // 很容易被当成「系统里没有」。
        for (opt in options) {
            val n = grantedCount[opt.name] ?: 0
            val decl = declCount[opt.name] ?: 0
            groups.getOrPut(opt.group) { ArrayList() }.add(
                permRank(n, decl) to ListItem(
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
            out.addAll(sortInGroup(items))
        }
        permAdapter.submit(out)
    }

    /**
     * 「新装权限」页：把所有管得动的权限摊成一张表，每行显示「新装应用时」的动作，
     * 默认全是「不修改」。
     *
     * 以前这一页是「规则列表 + 新增规则按钮」：空表看不出能设什么，得先点按钮、
     * 再在两层的弹窗里挑，挑完才看得到自己设了啥。摊开之后一眼就能扫。
     */
    private fun renderNewPerms() {
        val rules = Store.rules(this)
        val out = ArrayList<ListItem>()
        val options = permOptionsCache
        if (options.isEmpty()) {
            ruleAdapter.submit(
                listOf(
                    ListItem(
                        title = "权限清单还没读出来",
                        sub = "稍等片刻自动刷新；没有 root 也能看清单，只是改不动状态"
                    )
                )
            )
            return
        }

        val groups = LinkedHashMap<String, ArrayList<ListItem>>()
        for (opt in options) {
            if (!manageableSet.contains(opt.name)) continue
            val op = Catalog.permToOp[opt.name] ?: ""
            val (badge, color) = newPermBadge(rules, opt.name, op)
            groups.getOrPut(opt.group) { ArrayList() }.add(
                ListItem(
                    title = opt.label,
                    sub = opt.name.removePrefix("android.permission."),
                    badge = badge,
                    badgeColor = color,
                    payload = RuleTarget(opt.name, op, opt.label)
                )
            )
        }
        for ((g, items) in groups) {
            out.add(ListItem(title = g, header = true))
            out.addAll(
                items.sortedWith(Comparator<ListItem> { a, b -> Catalog.zhCompare(a.title, b.title) })
            )
        }

        // 只有 appop、没有对应权限的那些（剪贴板、后台运行…）也得列出来，
        // 否则这类规则既设不了，以前设过的也看不见、删不掉。
        val opOnly = LinkedHashSet<String>()
        for (o in Catalog.commonOps) if (!Catalog.opPermHint.containsKey(o)) opOnly.add(o)
        for (r in rules) {
            if (r.kind == KIND_OP && !Catalog.opPermHint.containsKey(r.key)) opOnly.add(r.key)
        }
        if (opOnly.isNotEmpty()) {
            out.add(ListItem(title = "仅 AppOps（没有对应的权限）", header = true))
            for (op in opOnly.sortedBy { Catalog.opOrder[it] ?: 9999 }) {
                val (badge, color) = newPermBadge(rules, "", op)
                out.add(
                    ListItem(
                        title = Catalog.opLabel(op),
                        sub = op,
                        badge = badge,
                        badgeColor = color,
                        payload = RuleTarget("", op, Catalog.opLabel(op))
                    )
                )
            }
        }

        ruleAdapter.submit(out)
        val n = rules.count { it.enabled }
        b.tvRuleHint.text = "新装应用时的默认动作，默认全部「不修改」；点一行可改成撤销 / 忽略 / 拒绝 / 仅前台。" +
            "规则只做收紧，不会自动授权；每个新装应用只自动套一次，之后你手动改的不再被覆盖。" +
            (if (n == 0) "" else "当前启用了 $n 条。")
    }

    /** 新装动作 → (徽标文案, 颜色)。没有任何规则就是「不修改」 */
    private fun newPermBadge(rules: List<Rule>, perm: String, op: String): Pair<String, Int> {
        val parts = ArrayList<String>()
        if (perm.isNotEmpty()) {
            val p = rules.firstOrNull { it.kind == KIND_PERM && it.key == perm && it.enabled }
            if (p != null) parts.add("撤销")
        }
        if (op.isNotEmpty()) {
            val o = rules.firstOrNull { it.kind == KIND_OP && it.key == op && it.enabled }
            if (o != null) parts.add(Catalog.opStateText(o.action))
        }
        return if (parts.isEmpty()) "不修改" to getColor(R.color.neutral)
        else parts.joinToString("·") to getColor(R.color.ok)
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
            2 -> renderNewPerms()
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

    private fun askNewPermAction(t: RuleTarget) {
        val canPerm = t.perm.isNotEmpty() && PkgRepo.changeable(this, t.perm)
        val labels = ArrayList<String>()
        val keys = ArrayList<String>()

        labels.add("不修改（保持应用自己的申请）")
        keys.add("")
        if (canPerm) {
            labels.add("撤销权限（新装时直接拒绝）")
            keys.add("revoke")
        }
        if (t.op.isNotEmpty()) {
            labels.add("忽略（拒绝但不报错）")
            keys.add("ignore")
            labels.add("拒绝（报错给应用）")
            keys.add("deny")
            labels.add("仅前台允许")
            keys.add("foreground")
        }
        if (keys.size == 1) {
            toast("「${t.label}」既不是运行时权限，也没有可用的 AppOps，改不动")
            return
        }

        AlertDialog.Builder(this)
            .setTitle("${t.label}：新装应用时")
            .setItems(labels.toTypedArray()) { _, which -> setNewPermRule(t, keys[which]) }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 一个权限只保留一条新装动作。
     *
     * 先把它名下的权限规则和 appop 规则都删掉再按选择重建 —— 否则「撤销」和「忽略」
     * 会同时存在，界面上一个徽标说不清到底会怎么处理。
     */
    private fun setNewPermRule(t: RuleTarget, key: String) {
        val list = Store.rules(this)
        list.removeAll {
            (t.perm.isNotEmpty() && it.kind == KIND_PERM && it.key == t.perm) ||
                (t.op.isNotEmpty() && it.kind == KIND_OP && it.key == t.op)
        }
        when (key) {
            "revoke" -> list.add(Rule(KIND_PERM, t.perm, t.label, "revoke", true))
            "", "allow" -> Unit
            else -> list.add(Rule(KIND_OP, t.op, t.label, key, true))
        }
        Store.saveRules(this, list)
        renderNewPerms()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
