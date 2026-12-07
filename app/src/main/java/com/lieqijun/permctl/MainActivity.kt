package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import com.lieqijun.permctl.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private companion object {
        /** 导出 / 导入的文件选择器请求码，onActivityResult 里靠它们区分回来的结果 */
        const val REQ_EXPORT = 4001
        const val REQ_IMPORT = 4002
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

    /**
     * 有没有一次读取正在跑。
     *
     * 「重新读取」是全量 `dumpsys package`（几 MB、一两秒），连点五下就是五份排队，
     * 后面几下全在算同一件事 —— 界面看着像卡住。用这个标记把重复点击挡在外面，
     * 只在用户手动触发的那条路上判断（内部的重读比如补处理之后要照常执行）。
     */
    @Volatile
    private var refreshing = false

    /** 这次读取是什么时候开始的。用来给 [refreshing] 兜底：中途抛异常时别把按钮永远锁死 */
    @Volatile
    private var refreshAt = 0L
    private var apps: List<AppEntry> = emptyList()
    private var counts: Map<String, Int> = emptyMap()
    private var query = ""
    private var sort = SORT_NAME

    /**
     * 「没有对应权限的 AppOp」那组：每条 op 现在被哪些应用「允许」。
     *
     * 权限那几行显示「N 个应用」，这组以前只写一个「AppOp」——同样的列表，
     * 一半有数一半没数，看起来像没读完。数字在后台算（每条 op 一次 query-op），
     * 算完再刷一次列表，不挡着页面先出来。
     *
     * 存包名列表而不是数：勾「系统应用」时得重算一遍过滤，存个数就永远对不上了。
     */
    @Volatile
    private var opAllow: Map<String, List<String>> = emptyMap()

    /** 「按权限」「新装应用权限」两页各自的搜索词，互不影响 */
    private var permQuery = ""
    private var ruleQuery = ""

    /**
     * 「按权限」「新装应用权限」两页共用的权限清单，在 io 线程算好后给界面线程读。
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

    /**
     * 「每个权限多少个已允许 / 多少申请」的缓存。
     *
     * [permCounts] 会遍历全量快照和申请清单，几百包乘几十条权限。搜索每敲一个字、
     * 每切一次页都会触发 [renderPerms] / [renderNewPerms]，每次都现场算一遍等于
     * 白白在主线程扫几万次。改权限、勾「系统应用」、读完快照时作废，其余复用。
     */
    @Volatile
    private var permCountsCache: PermCounts? = null

    /** 上次渲染时 [Dirty.gen] 是多少。回来比一下就知道详情页有没有改过东西 */
    private var seenGen = 0

    /** 第一次 onResume 是 onCreate 带出来的，boot() 已经 force 读过一遍，别再来一次 */
    private var firstResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        Edge.setup(this, b.root, b.topBar)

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
        // 顶栏上的「重新读取」：快照有 5 分钟 TTL，想马上看真相就点这里
        b.btnReload.setOnClickListener { reload() }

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
            // 「按权限」页的计数按这个开关算（系统应用是否可见），开关变了计数就作废
            permCountsCache = null
            renderApps()
            // 「按权限」页的「N 个应用」也按这个开关算，不重绘就还是旧数
            renderPerms()
        }

        // 「按权限」页：默认只列有应用被允许的权限。想连「有人申请但没给」的一起看，
        // 勾上「显示未授予权限」就变成全量。
        b.cbUngranted.isChecked = Store.showUngranted(this)
        b.cbUngranted.setOnCheckedChangeListener { _, checked ->
            Store.saveShowUngranted(this, checked)
            renderPerms()
        }

        b.etPermSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                permQuery = s?.toString()?.trim()?.lowercase() ?: ""
                renderPerms()
            }
        })

        b.etRuleSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                ruleQuery = s?.toString()?.trim()?.lowercase() ?: ""
                renderNewPerms()
            }
        })

        // 存的值理论上只可能是 0..4，但 SharedPreferences 里是什么都有可能
        // （降级安装、手动改、写坏了），越界会直接在 renderApps 里数组越界崩掉
        sort = Store.sort(this).coerceIn(0, SORT_LABELS.size - 1)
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
            when (val p = (permAdapter.getItem(pos) as ListItem).payload) {
                is String -> startActivity(
                    Intent(this, PermDetailActivity::class.java).putExtra("perm", p)
                )
                // 没有对应权限、只有 AppOp 的那些（剪贴板读写…）：按 op 打开详情
                is OpTarget -> startActivity(
                    Intent(this, PermDetailActivity::class.java).putExtra("op", p.op)
                )
            }
        }

        b.lvRules.setOnItemClickListener { _, _, pos, _ ->
            val t = (ruleAdapter.getItem(pos) as ListItem).payload as? RuleTarget
            if (t != null) askNewPermAction(t)
        }

        b.btnExport.setOnClickListener { exportConfig() }
        b.btnImport.setOnClickListener { importConfig() }

        selectTab(0)
        boot()
    }

    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
            return
        }
        if (!rootOk) return
        // 一次读取还没跑完（比如刚启动那份还在算）就别再叠一份
        if (refreshing && System.currentTimeMillis() - refreshAt < 20_000L) return
        // 本应用刚改过：详情页已经把新状态写回快照，用缓存重画就够 ——
        // 比代数而不是布尔：连着改几处，只要代数变了就重画一次
        if (seenGen != Dirty.gen) {
            seenGen = Dirty.gen
            refresh()
            return
        }
        // 没改过却回到前台：多半是刚从系统设置、别的权限工具那边回来。
        // 快照有 5 分钟 TTL、op 反查也有一份缓存，不重读的话界面就停在你离开前
        // 的状态 —— 这正是「系统里改完了，权限台没同步」。这里丢掉缓存静默重读：
        // 不闪「读取中…」，读完直接把列表替换掉。
        refresh(force = true, quiet = true)
    }

    /**
     * 右上角「重新读取」的动作。
     *
     * 快照有 5 分钟 TTL，别的地方（系统设置、别的工具、应用自己申请）改过权限，
     * 主界面不会立刻跟着变。想马上看真相就点顶栏那个按钮，别等 TTL。
     */
    private fun reload() {
        // 60 秒还挂着说明那次读取中途出了岔子，别把按钮永远锁死
        if (refreshing && System.currentTimeMillis() - refreshAt < 60_000L) {
            toast("正在读取…")
            return
        }
        if (!rootOk) {
            boot()
            return
        }
        // 从这一行开始就算「一次读取」：连点只排一次，别让两次检查叠在一起
        refreshing = true
        refreshAt = System.currentTimeMillis()
        b.btnReload.text = "读取中…"
        // 手动重读时顺手确认一次 root 还在。
        //
        // 以前 rootOk 一旦变成 true 就再也不会重新检测，那条「点这里重试」的横幅
        // 也早就隐藏了 —— 用户在 Magisk 里关掉授权、或常驻会话被系统杀掉之后，
        // 每次读取都静默失败，界面永远停在旧数据上，还找不到地方重新授权。
        // 成本只有一条 `id`（走常驻会话时是毫秒级）。
        io.execute {
            val ok = RootShell.available()
            val mode = if (ok) RootShell.mode() else ""
            ui.post {
                if (ok) {
                    b.tvRoot.text = "root：已授权 · $mode"
                    refresh(force = true)
                } else {
                    refreshing = false
                    rootOk = false
                    b.barRoot.visibility = View.VISIBLE
                    b.tvRoot.setTextColor(getColor(R.color.bad))
                    b.tvRoot.text = "root：已失效 —— 点这里重新授权"
                    b.btnReload.text = "重新读取"
                    toast("root 已失效，点顶上那行重试")
                }
            }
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
            // 每次启动 / 点「重试」都重新允许建立常驻会话：上一次可能因为
            // su 还没授权而建失败，那之后所有命令都会退回一次性 su（每条一次进程创建）
            RootShell.reset()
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
     * @param auto  true 表示这次是「补处理新装之后」的续读。续读自己不再触发续读，
     *              递归只有一层 —— 以前用「一辈子只补刷一次」的布尔，第二次装应用
     *              就不再刷新，界面停在新装之前的数字上。
     * @param quiet true 表示后台静默重读：不把顶栏改成「读取中…」，读完直接替换。
     *              从系统设置回来时用 —— 用户刚在那边看到「已允许」，回来却先看到
     *              满屏「读取中」，比多等半秒更难受。
     */
    private fun refresh(force: Boolean = false, auto: Boolean = false, quiet: Boolean = false) {
        refreshing = true
        refreshAt = System.currentTimeMillis()
        // 拿到 root 之后 barRoot 整行会被隐藏（那一行只剩 root 状态，没必要一直占着），
        // 而 tvStat 就在那一行里 —— 写在它上面的「读取中…」和「N 个应用」谁也看不见。
        // 顶栏那颗按钮一直可见，进度放它身上；应用数放标题后面。
        if (!quiet) {
            b.btnReload.text = "读取中…"
            b.tvStat.text = "读取中…"
        }
        // 重读权限的同时把 op 反查缓存也丢掉：那一套是另外的 5 分钟 TTL，
        // 只 force 快照的话会出现「权限状态新了、徽标还是旧的」。
        if (force) PkgRepo.invalidateOps()
        io.execute {
            try {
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
                // 快照换了，每个权限的「已允许 / 申请」计数也作废，下次读时按新快照重算
                permCountsCache = null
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
                    // 「新装应用权限」页正在看的话也跟着刷一遍：读完之后「能不能改」才是系统清单说了算
                    if (b.page2.visibility == View.VISIBLE) renderNewPerms()
                    b.tvStat.text = "${list.size} 个应用"
                    // 读完了：把顶栏恢复成按钮（应用数由 renderApps 写在标题里）
                    b.btnReload.text = "重新读取"
                }

                // 「没有对应权限的 AppOp」那组的「N 个应用允许」。
                // 每条 op 一条 query-op，十来条而已；算完单独刷一次列表，
                // 不挡着上面那批先渲染 —— 页面先出来，数字后补上。
                if (Catalog.opOnly.isNotEmpty()) {
                    val lists = HashMap<String, List<String>>()
                    for (op in Catalog.opOnly) {
                        // 这台机器上没有这条 op（系统版本增删过）也要塞一个空表：
                        // 跳过的话这一行永远是「…」，看起来像一直在读，其实永远读不出东西
                        lists[op] = if (Shell.opSupported(op)) PkgRepo.opAllowPackages(op) else emptyList()
                    }
                    ui.post {
                        opAllow = lists
                        if (b.page1.visibility == View.VISIBLE) renderPerms()
                    }
                }

                // 被强停期间漏掉的 PACKAGE_ADDED，靠这里补
                val caught = try {
                    Policy.catchUp(this)
                } catch (_: Throwable) {
                    0
                }
                // 补处理动过权限，快照已经被作废，上面刚渲染的那批数字是旧的。
                // 再走一次 refresh 把真相读回来 —— 但只允许「续读一层」：
                // 万一某个包因为异常没被写进 known（下次 catchUp 又会被算成「新装」），
                // 不加这个门就会 refresh → catchUp → refresh 无限套下去，每次一份几 MB 的 dumpsys。
                if (caught > 0 && !auto) {
                    ui.post {
                        toast("补处理了 $caught 个新装应用")
                        // 内部重读，不走 reload() 的重复点击判断
                        refresh(auto = true)
                    }
                } else {
                    ui.post { refreshing = false }
                }
            } catch (t: Throwable) {
                // 任何一步炸掉都要把「读取中…」放掉：以前这里没有兜底，
                // 一旦抛异常，顶栏那颗按钮就永远停在「读取中…」，
                // 六十秒内点它只会回一句「正在读取…」—— 用户只能杀进程。
                ui.post {
                    refreshing = false
                    b.btnReload.text = "重新读取"
                    if (!quiet) toast("读取失败：${t.javaClass.simpleName}")
                }
            }
        }
    }

    // ---------------- 渲染 ----------------

    private fun renderApps() {
        // 以视图里的文字为准：屏幕旋转后系统会把输入框内容恢复回来，
        // 而 query 字段还是空的 —— 否则会出现「框里有搜索词、列表却是全部」
        query = b.etSearch.text?.toString()?.trim()?.lowercase() ?: ""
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
        // 标题带上「列表里现在有多少个」：root 授权后顶上那行统计条会被整行隐藏，
        // 这里是唯一还看得见的数字。跟着筛选走，搜完一眼就知道命中几个。
        b.tvTitle.text = if (apps.isEmpty()) "权限台" else "权限台 · ${out.size} 个应用"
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
     * 「新装应用权限」页的一行：一个权限 + 它对应的 AppOp。
     *
     * 只有 appop、没有对应权限的那些（剪贴板、后台运行）perm 为空，op 有值。
     */
    private class RuleTarget(val perm: String, val op: String, val label: String)

    /** 「按权限」页里只有 AppOp 的那些行（剪贴板读写、后台运行…） */
    private class OpTarget(val op: String)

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
        // 排序放在这里而不是各页面各排一遍：「按权限」「新装应用权限」用的是同一份数据，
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
     * 「按权限」和「新装应用权限」两页共用这一份，排序结果才会一致。
     */
    private class PermCounts(val granted: HashMap<String, Int>, val declared: HashMap<String, Int>)

    private fun permCounts(): PermCounts {
        permCountsCache?.let { return it }
        val v = computePermCounts()
        permCountsCache = v
        return v
    }

    private fun computePermCounts(): PermCounts {
        val showSys = Store.showSys(this)
        val sys = PkgRepo.systemPackages(this)
        val declaredAll = PkgRepo.declaredAll(this)
        val snap = PkgRepo.snap()
        fun visible(pkg: String) = showSys || !sys.contains(pkg)

        val declared = HashMap<String, Int>()
        for ((pkg, list) in declaredAll) {
            if (!visible(pkg)) continue
            for (p in list) declared[p] = (declared[p] ?: 0) + 1
        }
        val granted = HashMap<String, Int>()
        for ((pkg, m) in snap) {
            if (!visible(pkg)) continue
            for ((perm, st) in m) {
                if (st.granted) granted[perm] = (granted[perm] ?: 0) + 1
                // 快照里有记录、清单里却没报申请的（共享 uid、系统预装、被别处授过）
                // 也要算进「申请数」。详情页列的是这两边的并集，只按清单数的话
                // 这里写「3 个申请」、点进去却看到 5 行 —— 又是两边对不上。
                if (declaredAll[pkg]?.contains(perm) != true) {
                    declared[perm] = (declared[perm] ?: 0) + 1
                }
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
        //   1. 配置情况：已允许的最上面，其次有人申请但没给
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
        // 这里不按「改得动」过滤：INTERNET、无障碍、签名权限这些 `pm` 动不了，
        // 但「这个应用申请了没」本身就是信息，点进去会直说能不能改、不能改就
        // 跳系统设置页。过滤掉反而会被当成「系统里没有」。
        val showUngranted = b.cbUngranted.isChecked
        permQuery = b.etPermSearch.text?.toString()?.trim()?.lowercase() ?: ""
        val q = permQuery
        var shown = 0
        for (opt in options) {
            if (q.isNotEmpty() &&
                !opt.label.lowercase().contains(q) &&
                !opt.name.lowercase().contains(q)
            ) continue
            val n = grantedCount[opt.name] ?: 0
            val decl = declCount[opt.name] ?: 0
            // 没搜索时：没人申请、也没人被授予的直接不列。系统里上千个权限条目，绝大多数
            // 在任何机器上都没出现过，全列出来只会把真正在用的挤到看不见的地方。
            // 搜了就是明确想找它，哪怕这台机器上没人用也列出来。
            if (q.isEmpty()) {
                if (decl == 0 && n == 0) continue
                // 没勾「显示未授予权限」时只留有应用被允许的那些
                if (!showUngranted && n == 0) continue
            }
            shown++
            groups.getOrPut(opt.group) { ArrayList() }.add(
                permRank(n, decl) to ListItem(
                    title = opt.label,
                    sub = opt.name.removePrefix("android.permission.") + " · $decl 个申请",
                    badge = when {
                        !hasSnap -> "—"
                        n > 0 -> "$n 个"
                        else -> "未授予"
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

        // 只有 AppOp、没有对应权限的那些（剪贴板读写、后台运行…）。
        // 这组以前完全不在「按权限」页出现，用户搜「剪贴板」永远搜不到 ——
        // 因为 Android 压根没有剪贴板权限，只有两条同名 AppOp。
        val opOnly = Catalog.opOnly.filter { op ->
            q.isEmpty() ||
                Catalog.opLabel(op).lowercase().contains(q) ||
                op.lowercase().contains(q)
        }
        if (opOnly.isNotEmpty()) {
            out.add(ListItem(title = "没有对应权限的 AppOp", header = true))
            // 和上面权限那几行同一套口径：只数当前可见的应用
            val sys = PkgRepo.systemPackages(this)
            val withSys = Store.showSys(this)
            for (op in opOnly) {
                val list = opAllow[op]
                // 按可见应用算数：勾掉「系统应用」时，徽标写着「7 个」、这 7 个
                // 又全是看不见的系统包，等于给了个查无此人的数字
                val n = list?.count { withSys || !sys.contains(it) } ?: 0
                out.add(
                    ListItem(
                        title = Catalog.opLabel(op),
                        sub = "$op · 这类没有权限可申请，只有 AppOp 开关",
                        // 和权限那几行同一列含义：几个应用现在是「允许」
                        badge = when {
                            !hasSnap -> "—"
                            list == null -> "…"
                            else -> "$n 个"
                        },
                        badgeColor = when {
                            n > 0 -> getColor(R.color.warn)
                            else -> getColor(R.color.neutral)
                        },
                        payload = OpTarget(op)
                    )
                )
            }
        }

        if (out.isEmpty()) {
            out.add(
                ListItem(
                    title = if (q.isEmpty()) "没有符合条件的权限" else "没搜到「$q」",
                    sub = when {
                        q.isNotEmpty() -> "换中文名或英文常量名试试，例如「剪贴板」或 CLIPBOARD"
                        showUngranted -> "勾上「系统应用」或换个筛选条件再看"
                        else -> "当前只显示有应用被允许的权限，勾上「显示未授予权限」看全部"
                    }
                )
            )
        }
        b.tvPermHint.text = when {
            !hasSnap -> "读取中…"
            q.isNotEmpty() -> "搜索「$q」：$shown 项权限"
            showUngranted -> "共 $shown 项（含未授予）"
            else -> "共 $shown 项（仅允许）"
        }
        permAdapter.submit(out)
    }

    /**
     * 「新装应用权限」页：把应用真申请过的权限摊成一张表，每行显示「新装应用时」的动作，
     * 默认全是「不修改」；安装时授予的那些标「改不动」，说明为什么管不了。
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

        // 和「按权限」页同一套口径：只列真的有应用申请过的权限，
        // 顺序、分组完全一致。两页列的东西不一样时，用户会以为漏了。
        val declCount = permCounts().declared
        // 已经设过规则的权限即使现在没有应用申请，也得留在表里 ——
        // 否则「设了规则 → 那个应用被卸载 → 这行消失」，规则就成了看不见也删不掉的幽灵。
        //
        // 注意 op 规则也要算进来：在权限那一行选「忽略」时存的是 KIND_OP（key 是 op 名），
        // 只收 KIND_PERM 的话，最后那个申请它的应用一卸载，这一行照样消失，
        // 规则却还挂在 Store 里 —— 同一类幽灵，只是换了个入口。
        val ruled = HashSet<String>()
        for (r in rules) {
            if (r.kind == KIND_PERM) {
                ruled.add(r.key)
            } else {
                Catalog.opPermHint[r.key]?.let { ruled.add(it) }
            }
        }
        val groups = LinkedHashMap<String, ArrayList<ListItem>>()
        ruleQuery = b.etRuleSearch.text?.toString()?.trim()?.lowercase() ?: ""
        val q = ruleQuery
        for (opt in options) {
            if (q.isNotEmpty() &&
                !opt.label.lowercase().contains(q) &&
                !opt.name.lowercase().contains(q)
            ) continue
            val decl = declCount[opt.name] ?: 0
            if (q.isEmpty() && decl == 0 && !ruled.contains(opt.name)) continue
            val op = Catalog.permToOp[opt.name] ?: ""
            val can = manageableSet.contains(opt.name)
            if (!can) {
                // 安装时授予的普通权限（INTERNET、修改音频设置、读取网络状态…）：
                // 新装规则对它没有任何作用。照样列出来，但明说「改不动」——
                // 假装能管比不显示更糟。
                groups.getOrPut(opt.group) { ArrayList() }.add(
                    ListItem(
                        title = opt.label,
                        sub = opt.name.removePrefix("android.permission.") +
                            " · $decl 个申请 · 安装时授予，改不动",
                        badge = "改不动",
                        badgeColor = getColor(R.color.neutral),
                        payload = RuleTarget(opt.name, "", opt.label)
                    )
                )
                continue
            }
            val (badge, color) = newPermBadge(rules, opt.name, op)
            groups.getOrPut(opt.group) { ArrayList() }.add(
                ListItem(
                    title = opt.label,
                    sub = opt.name.removePrefix("android.permission.") + " · $decl 个申请" +
                        if (decl == 0) " · 规则还在，当前没有应用申请" else "",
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
        for (o in Catalog.opOnly) opOnly.add(o)
        for (o in Catalog.commonOps) if (!Catalog.opPermHint.containsKey(o)) opOnly.add(o)
        for (r in rules) {
            if (r.kind == KIND_OP && !Catalog.opPermHint.containsKey(r.key)) opOnly.add(r.key)
        }
        val opOnlyShown = opOnly.filter { op ->
            q.isEmpty() ||
                Catalog.opLabel(op).lowercase().contains(q) ||
                op.lowercase().contains(q)
        }
        if (opOnlyShown.isNotEmpty()) {
            out.add(ListItem(title = "仅 AppOps（没有对应的权限）", header = true))
            for (op in opOnlyShown.sortedBy { Catalog.opOrder[it] ?: 9999 }) {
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

        if (out.isEmpty()) {
            out.add(
                ListItem(
                    title = "没搜到「$q」",
                    sub = "换中文名或英文常量名试试，例如「剪贴板」或 CLIPBOARD"
                )
            )
        }

        ruleAdapter.submit(out)
        val n = rules.count { it.enabled }
        b.tvRuleHint.text = "新装应用时的默认动作，默认全部「不修改」；点一行可改成撤销 / 仅大致位置 / 忽略 / 拒绝 / 仅前台允许。" +
            "规则只做收紧，不会自动授权；每个新装应用只自动套一次，之后你手动改的不再被覆盖。" +
            "标「改不动」的是安装时授予的普通权限，规则对它不起作用。" +
            (if (n == 0) "" else "当前启用了 $n 条。")
    }

    /** 新装动作 → (徽标文案, 颜色)。没有任何规则就是「不修改」 */
    private fun newPermBadge(rules: List<Rule>, perm: String, op: String): Pair<String, Int> {
        val parts = ArrayList<String>()
        if (perm.isNotEmpty()) {
            val p = rules.firstOrNull { it.kind == KIND_PERM && it.key == perm && it.enabled }
            if (p != null) parts.add(if (p.action == "coarse") PermActions.T_COARSE else "撤销")
        }
        if (op.isNotEmpty()) {
            val o = rules.firstOrNull { it.kind == KIND_OP && it.key == op && it.enabled }
            if (o != null) parts.add(Catalog.opStateText(o.action))
        }
        return if (parts.isEmpty()) "不修改" to getColor(R.color.neutral)
        else parts.joinToString("·") to getColor(R.color.ok)
    }

    // ---------------- 配置导出 / 导入 ----------------

    /**
     * 导出规则和白名单。
     *
     * 走系统文件选择器（SAF）而不是自己往某个目录里写：
     *  - 不用申请存储权限，Android 10 以后也没有合适的权限可申请；
     *  - 存哪儿、叫什么由用户决定，导出的文件还能直接进网盘 / 聊天窗口。
     */
    private fun exportConfig() {
        if (Store.rules(this).isEmpty() && Store.whitelist(this).isEmpty()) {
            toast("还没有可导出的配置：规则和白名单都是空的")
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date())
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "permctl-$stamp.json")
        }
        try {
            startActivityForResult(i, REQ_EXPORT)
        } catch (_: Throwable) {
            toast("这台设备没有可用的文件管理器，导不出来")
        }
    }

    private fun importConfig() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // 只认 json。除了标准类型，还带上 octet-stream：从电脑拷进来的 .json
            // 经常被登记成这个，只写 application/json 的话自家导出的文件都选不到。
            // 真正把关的是选完之后的后缀检查，类型只是让选择器少列一堆无关文件。
            type = "application/json"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/json", "application/octet-stream")
            )
        }
        try {
            startActivityForResult(i, REQ_IMPORT)
        } catch (_: Throwable) {
            toast("这台设备没有可用的文件管理器，选不了文件")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when (requestCode) {
            REQ_EXPORT -> doExport(uri)
            REQ_IMPORT -> doImport(uri)
        }
    }

    private fun doExport(uri: Uri) {
        io.execute {
            var err: String? = null
            var n = 0
            var m = 0
            try {
                n = Store.rules(this).size
                m = Store.whitelist(this).size
                ConfigIO.write(this, uri, ConfigIO.toJson(this))
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            }
            ui.post {
                if (err == null) toast("已导出 $n 条规则、$m 个白名单应用")
                else toast("导出失败：$err")
            }
        }
    }

    private fun doImport(uri: Uri) {
        io.execute {
            var loaded: ConfigIO.Loaded? = null
            var err: String? = null
            try {
                // 只收 .json。类型过滤挡不住所有 provider（有些压根不上报类型），
                // 后缀是最后一道：选错了文件就在这儿说清楚，别等解析报个看不懂的错。
                val name = ConfigIO.displayName(this, uri)
                if (!name.lowercase().endsWith(".json")) {
                    throw IllegalArgumentException("只能导入 .json 文件（选中的是「$name」）")
                }
                val l = ConfigIO.parse(ConfigIO.read(this, uri))
                // 「撤销某个权限」这条规则只对 dangerous 权限有意义，别的 `pm revoke` 会直接拒绝。
                // 从别的机器导进来的文件可能带着这种规则，留着它只会变成一行写着
                // 「改不动」、徽标却是「不修改」的幽灵 —— 规则在，界面上看不出。
                // 这里直接筛掉，并算进「跳过」里告诉用户。
                val (usable, dead) = l.rules.partition {
                    it.kind != KIND_PERM || PkgRepo.changeable(this, it.key)
                }
                loaded = if (dead.isEmpty()) l
                else ConfigIO.Loaded(usable, l.whitelist, l.skipped + dead.size)
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            }
            ui.post {
                val l = loaded
                if (l == null) toast("导入失败：$err") else confirmImport(l)
            }
        }
    }

    /**
     * 导入前先把「会发生什么」摊开说：文件里有多少、现在有多少、跳过了几条。
     *
     * 直接照文件把攒了几个月的规则换掉，是最不该发生的意外；
     * 而「合并」和「覆盖」差得远，不能替用户默认选一个。
     */
    private fun confirmImport(l: ConfigIO.Loaded) {
        val cur = Store.rules(this).size
        val curWl = Store.whitelist(this).size
        val skip = if (l.skipped > 0) "，另有 ${l.skipped} 条跳过（格式不对或这台机器改不动）" else ""
        AlertDialog.Builder(this)
            .setTitle("导入配置")
            .setMessage(
                "文件里：${l.rules.size} 条规则、${l.whitelist.size} 个白名单应用$skip。\n" +
                    "当前：$cur 条规则、$curWl 个白名单应用。\n\n" +
                    "覆盖 —— 清掉现有的，只留文件里的。\n" +
                    "合并 —— 保留现有的，同一个权限以文件里的为准。\n\n" +
                    "导入只影响以后新装的应用，已经装好的不会被重新套一遍。"
            )
            .setPositiveButton("覆盖") { _, _ -> applyImport(l, replace = true) }
            .setNeutralButton("合并") { _, _ -> applyImport(l, replace = false) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun applyImport(l: ConfigIO.Loaded, replace: Boolean) {
        val rules = if (replace) l.rules else ConfigIO.merge(Store.rules(this), l.rules)
        Store.saveRules(this, rules)
        val wl = Store.whitelist(this)
        if (replace) wl.clear()
        wl.addAll(l.whitelist)
        Store.saveWhitelist(this, wl)
        renderNewPerms()
        // 这里刻意不调 renderApps()：它会把标题改成「权限台 · N 个应用」，
        // 而此刻人在「新装应用权限」页上，标题就会莫名其妙带个应用数（老问题）。
        // 按应用页每次切过去都会自己 renderApps()，白名单标记不会漏。
        toast("已导入：${l.rules.size} 条规则、${l.whitelist.size} 个白名单应用")
    }

    private fun selectTab(n: Int) {
        // 切页时把焦点和输入法一起收掉。
        //
        // 三个页签是三个并存的 View，只是切换 visibility —— 上一页的搜索框还留着焦点，
        // 输入法就赖在屏幕上不走，切到「按权限」后半个屏幕被键盘盖住，
        // 而且那时并没有任何输入框在等输入。
        currentFocus?.clearFocus()
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        } catch (_: Throwable) {
        }

        b.page0.visibility = if (n == 0) View.VISIBLE else View.GONE
        b.page1.visibility = if (n == 1) View.VISIBLE else View.GONE
        b.page2.visibility = if (n == 2) View.VISIBLE else View.GONE

        val tabs = arrayOf(b.tab0, b.tab1, b.tab2)
        for (i in tabs.indices) {
            tabs[i].setTextColor(getColor(if (i == n) R.color.text_on_primary else R.color.text_secondary))
            tabs[i].setBackgroundColor(getColor(if (i == n) R.color.primary else R.color.card))
        }

        when (n) {
            // 标题上的「· N 个应用」是「按应用」页的筛选结果，切到别的页还挂着
            // 就会变成「按权限页顶上写着 1 个应用」，看着像数错了
            0 -> renderApps()
            1 -> {
                b.tvTitle.text = "权限台"
                renderPerms()
            }
            2 -> {
                b.tvTitle.text = "权限台"
                renderNewPerms()
            }
        }
    }

    // ---------------- 交互 ----------------

    private fun toggleWhitelist(pkg: String) {
        val wl = Store.whitelist(this)
        val inList = wl.contains(pkg)
        AlertDialog.Builder(this)
            .setTitle(pkg)
            .setMessage(
                // 移出白名单不会立刻补跑一次规则（那要看它下次算不算「新装」），
                // 这里别写成「移出就马上重新套用」—— 那种话点完没反应最招人烦
                if (inList) "从白名单移出？移出后，它下次被当成新装应用时会重新套用规则。"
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
            // 「精确位置」还多一档「仅大致位置」：撤掉精确、保留大致，和手动界面一致。
            // 新装时这两个权限默认都没授予，coarse 的作用是「万一从备份恢复 / 预装给了
            // 精确，就撤掉它；大致保持系统默认（应用请求时仍会弹窗，但只能拿大致）」。
            if (t.perm == PermActions.PERM_FINE) {
                labels.add(PermActions.T_COARSE + "（撤精确、保留大致）")
                keys.add("coarse")
            }
        }
        if (t.op.isNotEmpty()) {
            labels.add(PermActions.T_IGNORE)
            keys.add("ignore")
            labels.add(PermActions.T_DENY)
            keys.add("deny")
            labels.add(PermActions.T_FOREGROUND)
            keys.add("foreground")
        }
        if (keys.size == 1) {
            AlertDialog.Builder(this)
                .setTitle("${t.label} · 改不动")
                .setMessage(PermActions.noLeverNote(t.perm))
                .setPositiveButton("知道了", null)
                .show()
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
            "coarse" -> list.add(Rule(KIND_PERM, t.perm, t.label, "coarse", true))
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
