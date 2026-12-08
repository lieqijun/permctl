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

    /**
     * 只有 AppOp、没有对应权限的那些（读取剪贴板这类）走另一条路：
     * 列的是「这条 op 在哪些应用上被设过」，而不是「谁申请了这个权限」。
     * Android 从来就没有剪贴板权限，只有 READ_CLIPBOARD / WRITE_CLIPBOARD 两条 op。
     */
    private var opOnlyMode = false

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

    /** 第一次 onResume 是 onCreate 带出来的，不该再读一遍 */
    private var firstResume = true

    /** 上次读取时 [Dirty.gen] 是多少。用来区分「本页刚改过」和「从系统设置回来」 */
    private var seenGen = 0

    private class Row(
        val pkg: String,
        val label: String,
        val icon: Drawable?,
        val state: PermState?,
        val mode: String,
        val system: Boolean,
        /** 只在「精确位置」这一页用：大致位置那条权限的状态 */
        val coarse: PermState? = null,
        /** 同上：大致位置那条 op 的模式 */
        val coarseMode: String = ""
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityPermDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        Edge.setup(this, b.root, b.topBar)
        b.btnBack.setOnClickListener { finish() }

        perm = intent.getStringExtra("perm") ?: ""
        opOnlyMode = perm.isEmpty()
        op = if (opOnlyMode) intent.getStringExtra("op") ?: "" else Catalog.permToOp[perm] ?: ""
        if (perm.isEmpty() && op.isEmpty()) {
            finish()
            return
        }
        // 目录里的名字是纯查表；目录没收录的要问 PackageManager 要系统翻译，
        // 那种调用留到 io 线程（load 里）再补上，别在主线程卡一帧
        permLabelText = if (opOnlyMode) Catalog.opLabel(op) else Catalog.permLabel(perm)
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
     * 从别处回来时重读。这个页面能跳出去的地方：非运行时权限点「打开系统设置页」，
     * 在系统里改完回来，不重读就还是离开前那份状态。
     */
    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
            return
        }
        // 本页刚改过（点行设了动作）：快照已经就地更新，用缓存重画就够。
        // 没改过却回到前台，多半是刚从系统设置回来 —— 那边改的东西不会改 Dirty，
        // 缓存里还是 5 分钟前的旧值，必须丢掉重读，否则就是「系统里改完、这里没变」。
        if (seenGen != Dirty.gen) {
            seenGen = Dirty.gen
            load()
        } else {
            load(force = true)
        }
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

    /**
     * @param force 丢掉快照和 op 反查缓存重读。从系统设置回来时必须为 true ——
     *              那边改的是权限和 AppOp，两边缓存都有 5 分钟 TTL，不丢就看不到。
     */
    private fun load(force: Boolean = false) {
        // 缓存命中就不闪「读取中…」，直接拿旧内容重绘
        if (!PkgRepo.hasSnapshot() || force) b.tvHead.text = "读取中…"
        if (force) PkgRepo.invalidateOps()
        io.execute {
            // 先拿到系统认定的危险权限清单，「能不能改」以它为准
            PkgRepo.dangerousPerms()
            canPerm = perm.isNotEmpty() && PkgRepo.changeable(this, perm)
            permLabelText = if (opOnlyMode) Catalog.opLabel(op) else PkgRepo.permLabel(this, perm)
            // 目录里写着的不一定在每台机器上都有（op 会随系统版本增删），探一次
            opOk = op.isEmpty() || Shell.opSupported(op)

            val sys = PkgRepo.systemPackages(this)
            val showSys = Store.showSys(this)
            val out = ArrayList<Row>()

            if (opOnlyMode) {
                // 只列「被显式设过」的应用：query-op 连 default 一起返回，
                // 把 default 也收进来就是全机三百个应用，列表还不如不列
                for ((pkg, mode) in PkgRepo.opModes(op, force)) {
                    if (mode == "default") continue
                    val isSys = sys.contains(pkg)
                    if (isSys && !showSys) continue
                    out.add(
                        Row(
                            pkg = pkg,
                            label = PkgRepo.label(this, pkg),
                            icon = PkgRepo.icon(this, pkg),
                            state = null,
                            mode = mode,
                            system = isSys
                        )
                    )
                }
            } else {
                val snap = PkgRepo.snapshotAll(force)
                val declared = PkgRepo.declaredAll(this)
                // op 在这台机器上不存在时不用去反查：四条 query-op 只会各回一句
                // Unknown operation，页面照样是空的，还白白多等四次 su
                val modes =
                    if (op.isEmpty() || !opOk) emptyMap()
                    else refineModes(PkgRepo.opModes(op, force), snap, perm, op)
                // 「精确位置」这一页要多看一条：大致位置给了没、它的 op 关没关。
                // 只看 FINE 会把「只给大致」的那些应用显示成「拒绝」，而它们其实还能定位。
                val isFine = perm == PermActions.PERM_FINE
                val coarseModes =
                    if (isFine) {
                        refineModes(
                            PkgRepo.opModes(PermActions.OP_COARSE, force),
                            snap,
                            PermActions.PERM_COARSE,
                            PermActions.OP_COARSE
                        )
                    } else {
                        emptyMap()
                    }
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
                            system = isSys,
                            coarse = if (isFine) snap[pkg]?.get(PermActions.PERM_COARSE) else null,
                            coarseMode = if (isFine) coarseModes[pkg] ?: "" else ""
                        )
                    )
                }
            }
            // 允许的排最上面，其次仅前台，再次还没决定的，最后是明确收紧的；同档按应用名拼音
            out.sortWith(
                compareBy<Row> { rank(it) }
                    .thenComparator { a, b -> Catalog.zhCompare(a.label, b.label) }
            )
            ui.post {
                b.tvBarTitle.text = permLabelText
                // 记下这次读的是哪一代：之后回到前台时，代数没变才说明是外部改动，
                // 那时必须丢缓存重读，不能拿这一份当「最新的」
                seenGen = Dirty.gen
                render(out)
            }
        }
    }

    /**
     * 用 uid 层的真实模式校正「包层反查」的结果。
     *
     * `cmd appops query-op` 只认**包模式**，而系统设置改权限时写的是 **uid 模式**：
     * 在系统里把某个权限改成「允许」之后，系统会把 uid 层拨成 allow，
     * 包层还留着我们早先写进去的 ignore。这时反查照样把这个应用算在「忽略」里，
     * 页面上写「忽略」、系统里其实已经允许 —— 又是一次「两边对不上」。
     *
     * 只对**自相矛盾**的那些包补查（包层收紧、权限却授予着），这种包通常只有一两个，
     * 逐包 `cmd appops get` 的成本可以忽略；正常的包一条命令都不多跑。
     */
    private fun refineModes(
        modes: Map<String, String>,
        snap: Map<String, Map<String, PermState>>,
        perm: String,
        op: String
    ): Map<String, String> {
        if (modes.isEmpty() || perm.isEmpty() || op.isEmpty()) return modes
        var out: MutableMap<String, String>? = null
        for ((p, m) in modes) {
            if (m != "ignore" && m != "deny") continue
            // 权限没授予时「包层收紧」和真相一致，不用补查
            if (snap[p]?.get(perm)?.granted != true) continue
            val uidMode = PkgRepo.opStates(p)[op] ?: continue
            if (uidMode == m) continue
            if (out == null) out = HashMap(modes)
            out[p] = uidMode
        }
        return out ?: modes
    }

    /**
     * 排序档位。和徽标同源，都来自 [PermActions.effective] ——
     * 徽标写着「忽略」的行绝不会排在「允许」那一档里。
     *
     * 以前这里自己判一遍 `mode`、`badgeOf` 又判一遍，还各有一套「default 算什么」：
     * rank 把 default 当最紧的一档，badge 却因为 when 落空显示成权限状态，
     * 结果就是「徽标写允许、行却被排到忽略那一堆」。
     *
     * 0 = 允许　1 = 仅前台允许　2 = 仅大致位置　3 = 每次询问　4 = 忽略 / 拒绝 / 未授予
     */
    private fun rank(r: Row): Int = PermActions.rank(effOf(r).lv)

    /**
     * 这一行的实际生效状态。opOnly 那一组（剪贴板这类）没有权限这道门，
     * 状态完全由 op 决定；普通权限组则是「权限 + op」两道门一起判。
     */
    private fun effOf(r: Row): PermActions.Eff =
        PermActions.effective(
            r.mode,
            r.state,
            hasPerm = !opOnlyMode,
            coarse = r.coarse,
            coarseMode = r.coarseMode,
            // 非运行时权限 + 有对应 op：真开关是 op，pm granted 恒 false，
            // 不能按「没授予」判成拒绝（安装未知应用、悬浮窗这一类）
            opIsLever = !opOnlyMode && !canPerm && op.isNotEmpty()
        )

    private fun render(list: List<Row>) {
        rows = list
        selected.retainAll(list.map { it.pkg }.toSet())
        if (selected.isEmpty()) selectMode = false

        // 四个档位的数量，和列表的排序档位一一对应，这样「为什么这么排」看得见
        val okN = list.count { rank(it) == PermActions.R_ALLOW }
        val fgN = list.count { rank(it) == PermActions.R_FOREGROUND }
        val coarseN = list.count { rank(it) == PermActions.R_COARSE }
        val askN = list.count { rank(it) == PermActions.R_ASK }
        val badN = list.count { rank(it) == PermActions.R_OFF }
        val sb = StringBuilder()
        sb.append(permLabelText).append('\n')
        if (opOnlyMode) {
            // 「按权限」页那行的徽标是「N 个允许」，这里列的是「设过的所有应用」，
            // 两个数不一样很正常，但得写出来是哪两个数，否则又成了「两边对不上」
            sb.append(op).append(" · ").append(list.size).append(" 个应用设过")
            if (okN > 0) sb.append("，其中 ").append(okN).append(" 个允许")
        } else {
            sb.append(perm.removePrefix("android.permission."))
            sb.append(" · ").append(list.size).append(" 个应用申请")
        }
        // opOnly 那一支上面已经写过「其中 N 个允许」了，这里不能再写一遍 ——
        // 否则头部会出现「3 个应用设过，其中 3 个允许，3 个允许」
        if (okN > 0 && !opOnlyMode) sb.append("，").append(okN).append(" 个允许")
        if (fgN > 0) sb.append("，").append(fgN).append(" 个仅前台允许")
        if (coarseN > 0) sb.append("，").append(coarseN).append(" 个仅大致位置")
        if (askN > 0) sb.append("，").append(askN).append(" 个每次询问")
        if (badN > 0) sb.append("，").append(badN).append(" 个忽略 / 拒绝 / 未授予")

        val hints = ArrayList<String>()
        hints.add("允许排最上面")
        // 「没有对应权限」这一组最容易被误会成「改了没用」：这类 op 系统里没有
        // 对应的 android.permission.*，能不能拦住行为全看系统代码里怎么查它 ——
        // 有的用 checkOp 真拦（剪贴板），有的只 noteOp 记一笔。这句写在最上面，
        // 省得用户改完发现没动静，以为工具坏了。
        if (opOnlyMode) {
            hints.add("没有对应的 Android 权限，只有这条 AppOp 在管；其中一部分系统只用来记账，设了不拦行为")
        }
        if (canPerm) {
            hints.add(
                if (perm == PermActions.PERM_FINE) "点一行可设允许 / 仅大致位置 / 每次询问 / 拒绝"
                else "点一行可设允许 / 每次询问 / 拒绝"
            )
        }
        if (op.isNotEmpty() && opOk) {
            hints.add(
                if (canPerm) "也能设仅前台允许 / 忽略 / 恢复默认"
                else "由 AppOp 控制：可设允许 / 仅前台允许 / 忽略 / 拒绝"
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
                    title = if (opOnlyMode) "没有应用设过这条 AppOp" else "没有应用申请这个权限",
                    sub = if (opOnlyMode) {
                        "它默认跟随系统行为；想给某个应用单独设，去「按应用」里点开那个应用"
                    } else if (Store.showSys(this)) {
                        ""
                    } else {
                        "系统应用当前被隐藏，可在「按应用」页勾上「系统应用」"
                    }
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

    /** 分档标题。数量和上面的统计一致，一档只写一种状态 */
    private fun tierTitle(rk: Int): String = when (rk) {
        PermActions.R_ALLOW -> PermActions.T_ALLOW + "（${rows.count { rank(it) == rk }}）"
        PermActions.R_FOREGROUND -> PermActions.T_FOREGROUND + "（${rows.count { rank(it) == rk }}）"
        PermActions.R_COARSE -> PermActions.T_COARSE + "（${rows.count { rank(it) == rk }}）"
        PermActions.R_ASK -> PermActions.T_ASK + "（${rows.count { rank(it) == rk }}）"
        else -> "忽略 / 拒绝 / 未授予（${rows.count { rank(it) == rk }}）"
    }

    /** 徽标显示「实际生效的状态」：权限和 AppOp 同源判定，和应用详情一字不差 */
    private fun badgeOf(r: Row): Pair<String, Int> {
        val e = effOf(r)
        return e.label to PermActions.colorOf(this, e.lv)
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
    private fun acts(): List<PermActions.Act> =
        PermActions.list(
            canPerm,
            op.isNotEmpty() && opOk,
            canCoarse = perm == PermActions.PERM_FINE
        )

    private fun askOne(pkg: String) {
        askAction(PkgRepo.label(this, pkg), listOf(pkg))
    }

    private fun askAction(who: String, pkgs: List<String>) {
        val list = acts()
        if (list.isEmpty()) {
            // 没有开关就直说原因，别丢一句「没法用命令改」让人猜
            val msg = if (opOnlyMode) {
                "这台机器上没有这条 AppOp（不同系统版本的 op 会增删），所以改不了。"
            } else {
                PermActions.noLeverNote(perm)
            }
            val gated = if (opOnlyMode) null else Catalog.gatedBy[perm.removePrefix("android.permission.")]
            val d = AlertDialog.Builder(this)
                .setTitle("$permLabelText · 改不动")
                .setMessage(msg)
            // 它自己改不动，但它挂着的那条闸门往往能改 —— 直接把入口摆出来，
            // 比让人读完一段「实际上受 XX 控制」再自己去翻列表强
            if (!gated.isNullOrEmpty()) {
                d.setPositiveButton(Gate.buttonText(this, gated)) { _, _ -> Gate.open(this, gated) }
                d.setNegativeButton("取消", null)
            } else {
                d.setPositiveButton("知道了", null)
            }
            d.show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("$permLabelText · $who")
            .setItems(list.map { it.label }.toTypedArray()) { _, which ->
                val key = list[which].key
                // 「拒绝」在运行时权限上等于撤销权限，会立刻结束目标进程，
                // 这一步要在执行前说清楚，不能让用户点完才发现应用被杀了
                if (key == "revoke" || (key == "deny" && canPerm)) {
                    AlertDialog.Builder(this)
                        .setTitle(PermActions.T_DENY)
                        .setMessage("会撤销运行时权限，并立刻结束目标应用进程，这是系统行为。")
                        .setPositiveButton("确定") { _, _ -> runAction(pkgs, key) }
                        .setNegativeButton("取消", null)
                        .show()
                } else if (key == "coarse") {
                    // 同样是 pm revoke，同样会杀进程；差别只在「大致位置还留着」
                    AlertDialog.Builder(this)
                        .setTitle(PermActions.T_COARSE)
                        .setMessage(
                            "会撤销「精确位置」并结束目标应用进程，大致位置保留 ——" +
                                "和系统设置里关掉「使用精确位置」是同一个效果。"
                        )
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
            // 「仅大致位置」动的是位置那两条权限，大致那条 op 的缓存也得作废
            if (key == "coarse") PkgRepo.invalidateOp(PermActions.OP_COARSE)
            if (o.isNotEmpty()) {
                // 「每次询问」也会把 op 拨回 default，所以缓存一律要作废
                PkgRepo.invalidateOp(o)
                // 只核验「确实动了 op」的那几个动作。以前只排除了 ask / default，
                // 于是「撤销权限」（key = revoke）也拿 op 模式去比 —— 比出来的
                // 永远是「全都没接受」。op 在这台机器上不存在时同理：选项里本来
                // 就没给那几档，再核验只会给一条假警报。
                val want = when {
                    !opOk -> null
                    key == "op_allow" -> "allow"
                    key == "allow" || key == "foreground" ||
                        key == "ignore" || key == "deny" -> key
                    else -> null
                }
                if (want != null) {
                    val now = PkgRepo.opModes(o, force = true)
                    // opModes 不再收 default（那等于「没设」），所以「查不到这个人」
                    // 就是「模式没变成想要的样子」；整个查询为空时不下结论，
                    // 否则一次命令失败会把所有应用都报成「系统没接受」
                    if (now.isNotEmpty()) rejected = pkgs.count { now[it] != want }
                }
            }

            // 改完立刻回读这几个包的真实状态，而不是往缓存里塞一个「猜」的值：
            //  · 界面马上显示真相，不用等下一次全量 dumpsys
            //  · 列表行和缓存始终一致，连续改第二次不会拿旧值把第一次覆盖回去
            PkgRepo.refreshPackages(pkgs)

            val what = PermActions.text(key)
            Dirty.mark()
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
