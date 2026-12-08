package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.lieqijun.permctl.databinding.ActivityAppDetailBinding
import com.lieqijun.permctl.databinding.ItemRowBinding
import java.util.concurrent.Executors

/**
 * 单个应用：运行时权限 + AppOps，逐项可改。
 *
 * 每次改完都重新 `dumpsys` / `appops get` 读一遍真相再刷新界面 ——
 * `pm` 命令失败时经常仍然返回 0，只有重读才知道到底成没成。
 */
class AppDetailActivity : Activity() {

    private lateinit var b: ActivityAppDetailBinding
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private var pkg = ""

    /** 搜索词（中文名 / 英文常量都匹配） */
    private var filter = ""

    /** 是否连「这个应用没申请对应权限」的 AppOp 也列出来，默认关 */
    private var allOps = false

    /**
     * 「厂商 / 第三方权限」那一段是否展开，默认折叠。
     *
     * 存在 Activity 的字段里而不是 Store：它是「这一次查看时的视图状态」，
     * 不是跨应用、跨时段的偏好 —— 换个应用默认还是折起来更干净。
     * 页面内重绘（搜索、改完刷新）都复用它，所以不会莫名其妙自己弹回折叠。
     */
    private var vendorOpen = false

    /** 最近一次读到的数据。搜索、切「显示全部」都拿它重绘，不重新跑 root 命令 */
    private var loaded = false
    private var curDeclared: List<String> = emptyList()
    private var curPerms: Map<String, PermState> = emptyMap()
    private var curOps: Map<String, String> = emptyMap()

    /** 第一次 onResume 是 onCreate 带出来的，不该再读一遍 */
    private var firstResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityAppDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        Edge.setup(this, b.root, b.topBar)
        b.btnBack.setOnClickListener { finish() }

        pkg = intent.getStringExtra("pkg") ?: ""
        if (pkg.isEmpty()) {
            finish()
            return
        }

        b.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                filter = s?.toString()?.trim()?.lowercase() ?: ""
                if (loaded) draw()
            }
        })
        b.cbAllOps.isChecked = false
        b.cbAllOps.setOnCheckedChangeListener { _, checked ->
            allOps = checked
            if (loaded) draw()
        }

        b.btnRevokeAll.setOnClickListener { confirmRevokeAll() }
        reload()
    }

    /**
     * 从别处回来时重读一遍。
     *
     * 这个页面能跳出去的地方不少：「打开实际权限」（跳到按权限详情改 op）、
     * 系统设置页（改完系统开关）、软重启后自己回来。这些改动都不会经过本页面，
     * 不重读就一直是离开前那份旧状态 —— 用户看到的正是「按权限里改了，
     * 按应用里还是老的」。
     *
     * 第一次 onResume 紧跟 onCreate 的那次 reload，跳过，别重复跑一遍 root 命令。
     */
    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
            return
        }
        reload()
    }

    private fun reload() {
        val target = pkg
        io.execute {
            // 先拿系统认定的危险权限清单，下面判断「能不能改」全靠它
            PkgRepo.dangerousPerms()

            var label = target
            var icon: Drawable? = null
            var system = false
            var uid = 0
            try {
                val ai = packageManager.getApplicationInfo(target, 0)
                label = ai.loadLabel(packageManager).toString()
                icon = ai.loadIcon(packageManager)
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                uid = ai.uid
            } catch (_: Throwable) {
            }

            val declared = PkgRepo.requested(this, target)
            val perms = PkgRepo.permStates(target)
            val ops = PkgRepo.opStates(target)
            ui.post { render(target, label, icon, system, uid, declared, perms, ops) }
        }
    }

    private fun render(
        target: String,
        label: String,
        icon: Drawable?,
        system: Boolean,
        uid: Int,
        declared: List<String>,
        perms: Map<String, PermState>,
        ops: Map<String, String>
    ) {
        // 屏幕旋转后系统会把输入框文字、勾选框状态恢复回来，但这里的字段还是初值。
        // 不同步的话会出现「框里写着搜索词、列表却是全部」。以视图为准最省事。
        filter = b.etSearch.text?.toString()?.trim()?.lowercase() ?: ""
        allOps = b.cbAllOps.isChecked

        b.tvName.text = label
        b.tvBarTitle.text = label

        val sb = StringBuilder(target)
        if (system) sb.append(" · 系统应用")
        sb.append(" · uid ").append(uid)
        b.tvPkg.text = sb.toString()

        if (icon != null) {
            b.ivIcon.setImageDrawable(icon)
            // 上一次读的时候图标没拿到会把这块设成 GONE，这里必须显式改回来 ——
            // 否则之后图标拿到了也一直不显示，看着像这个应用没有图标
            b.ivIcon.visibility = View.VISIBLE
        } else {
            b.ivIcon.visibility = View.GONE
        }

        // 存下这一份数据：搜索和「显示全部」都靠它重绘，
        // 不然每敲一个字都要重跑一次 dumpsys + appops，键盘都跟不上
        curDeclared = declared
        curPerms = perms
        curOps = ops
        loaded = true
        draw()
    }

    /**
     * 按当前搜索词和「显示全部」开关画两段列表。
     *
     * AppOps 段默认只留「和这个应用申请过的权限有关」的那些：
     * `cmd appops get` 会把系统给这个 uid 记过的一切都吐出来，
     * 里面大量 op 对应的是它根本没申请的权限（系统预装、共享 uid、别处设过）。
     * 全列出来的结果就是用户说的「AppOp 现在不是他申请的权限」。
     */
    private fun draw() {
        val q = filter
        val permSet = (curDeclared + curPerms.keys).toSet()

        fun match(text: String, name: String): Boolean =
            q.isEmpty() || text.lowercase().contains(q) || name.lowercase().contains(q)

        /** 这条 op 是不是这个应用「用得上」的：没有对应权限的（剪贴板等）一律算 */
        fun relevant(op: String): Boolean {
            val p = Catalog.opPermHint[op] ?: return true
            // 已经被显式设过的（忽略 / 拒绝 / 仅前台 / 允许）一定列出来。
            // 只按「有没有申请这条权限」过滤的话，会有一些应用在按权限页能查到、
            // 在应用详情里却翻不到 —— 两个页面看起来就是不同步
            val m = curOps[op] ?: ""
            if (m.isNotEmpty() && m != "default") return true
            return permSet.contains(p)
        }

        // ---- 权限 ----
        b.llPerms.removeAllViews()
        // 声明的 + 系统实际记录的，取并集。有些权限不是应用主动申请来的
        // （共享 uid、系统预装、被别处授过），只读 requestedPermissions 会漏，
        // 表现就是「系统里明明有、这个页面上没有」。
        val permList = (curDeclared + curPerms.keys).distinct()
            .filter { match(PkgRepo.permLabel(this, it), it.removePrefix("android.permission.")) }
            .sortedWith(Comparator<String> { x, y ->
                val ox = Catalog.permOrder[x] ?: 9999
                val oy = Catalog.permOrder[y] ?: 9999
                if (ox != oy) ox.compareTo(oy)
                else Catalog.zhCompare(PkgRepo.permLabel(this, x), PkgRepo.permLabel(this, y))
            })
        // Android 自带的权限和厂商/第三方定义的权限分开摆。
        //
        // 后者不是「组件」，是别的包声明的一条权限（`com.meizu.flyme.permission.PUSH`
        // 就是 Flyme 框架定义的推送权限）：应用在清单里 `uses-permission` 了它，
        // 系统安装时按它的保护级别直接授予。名字里带定义方的包名，混在系统权限里
        // 看着像乱码，还会把真正能改的那几条挤到下面。
        val platformPerms = permList.filter { PkgRepo.isPlatformPerm(it) }
        val vendorPerms = permList.filter { !PkgRepo.isPlatformPerm(it) }

        b.tvPermHead.text = when {
            q.isNotEmpty() -> "申请的权限 · 搜索「$q」"
            vendorPerms.isEmpty() -> "申请的权限 · ${platformPerms.size} 项"
            else -> "申请的权限 · ${platformPerms.size} 项 · 另有 ${vendorPerms.size} 项厂商/第三方"
        }

        if (permList.isEmpty()) {
            note(
                b.llPerms,
                if (q.isEmpty()) "这个应用没有申请任何权限" else "没有匹配「$q」的权限"
            )
        }
        // 用 packages.xml 撤过的条目：应用升级/重装时系统会按权限等级重新授予，
        // 而且不会通知任何人。这里对照真实状态，发现又变回「授予」就摆一条重写入口，
        // 否则用户只会觉得「过几天它自己又回来了」。
        val drifted = Store.xmlRevokedOf(this, pkg).filter { curPerms[it]?.granted == true }
        if (drifted.isNotEmpty()) {
            addRow(
                container = b.llPerms,
                title = "${drifted.size} 项安装时权限仍是授予状态",
                sub = if (q.isEmpty()) {
                    "改动要重启框架才生效；应用升级/重装后系统也会重新授予 · 点此重写"
                } else {
                    "点此重写"
                },
                state = "重写",
                color = getColor(R.color.accent)
            ) { confirmXml(drifted, false) }
        }
        for (name in platformPerms) {
            val st = curPerms[name]
            val can = PkgRepo.changeable(this, name)
            // 普通权限 / 签名权限 `pm` 改不动，但很多是「权限 + AppOp 双闸门」，
            // 真正的开关是 appop（悬浮窗、使用情况、修改系统设置、管理全部文件…）
            val op = Catalog.permToOp[name]
            // 这条权限对应的 AppOp 现在是什么模式。权限和 AppOp 是两道门，
            // 只看 granted 会把「权限还开着、AppOp 已经拦掉」的应用显示成「允许」——
            // 按权限页那边是以 AppOp 优先的，两边就对不上了。统一问 [PermActions.effective]。
            val mode = if (op != null) curOps[op] ?: "" else ""
            // 「精确位置」还要看大致位置那一条：FINE 撤了而 COARSE 还在，
            // 系统里就是「仅大致位置」，只看 FINE 会显示成「拒绝」
            val isFine = name == PermActions.PERM_FINE
            val eff = PermActions.effective(
                mode,
                st,
                hasPerm = true,
                absent = if (!can) "未授予" else PermActions.T_UNSET,
                coarse = if (isFine) curPerms[PermActions.PERM_COARSE] else null,
                coarseMode = if (isFine) curOps[PermActions.OP_COARSE] ?: "" else "",
                // 非运行时权限 + 有对应 op：真开关是 op（安装未知应用、悬浮窗…）。
                // 这类 granted 恒 false，不能按它判成「拒绝」，否则 op 设了 allow 也看不出来。
                opIsLever = !can && op != null
            )
            addRow(
                container = b.llPerms,
                title = PkgRepo.permLabel(this, name),
                sub = permSub(name, can, op, mode, eff.lv == PermActions.Lv.COARSE),
                // 安装时授予的权限被撤掉之后，dumpsys 里这条就整个消失了（不是
                // granted=false），所以查不到状态要按「未授予」说，而不是「未设置」
                state = eff.label,
                color = PermActions.colorOf(this, eff.lv)
            ) { askPermActions(name, can, op) }
        }

        // 厂商 / 第三方权限单独一段，默认折叠：它们不是系统权限、也基本没有开关，
        // 折起来既不占屏幕，又不会让人以为「列表里混进了一堆奇怪的东西」。
        // 搜索时强制展开 —— 用户正在找东西，把命中项藏在折叠区里等于没找到。
        if (vendorPerms.isNotEmpty()) {
            val searching = q.isNotEmpty()
            val open = searching || vendorOpen
            section(
                b.llPerms,
                "厂商 / 第三方权限（${vendorPerms.size}）",
                if (open) {
                    "不是 Android 自带权限：由别的包（框架或应用）定义，本应用在清单里申请了它们"
                } else {
                    "不是 Android 自带权限：由别的包定义，本应用申请了它们 · 点这一行展开"
                },
                expanded = open,
                onToggle = if (searching) null else {
                    { vendorOpen = !vendorOpen; draw() }
                }
            )
            if (open) {
                for (name in vendorPerms) vendorRow(name)
            }
        }

        // ---- AppOps ----
        b.llOps.removeAllViews()
        // 有记录的 op 里，只留和已申请权限有关的；「显示全部」才把剩下的也摆出来。
        // 目录认识的在前面按目录顺序，其余按名字排。
        val recorded = curOps.keys
            .filter { match(Catalog.opLabel(it), it) }
            .filter { allOps || relevant(it) }
            .sortedWith(compareBy<String> { Catalog.opOrder[it] ?: 9999 }.thenBy { it })
        // `appops get` 只列有记录的 op，常用项靠目录补齐，否则界面上一片空。
        // 补齐项同样要过滤：给一个没申请存储权限的应用补「读取存储」纯属噪音。
        val extra = Catalog.commonOps.filter { op ->
            val p = Catalog.opPermHint[op]
            !curOps.containsKey(op) && match(Catalog.opLabel(op), op) &&
                (allOps || p == null || permSet.contains(p))
        }
        val all = recorded + extra
        val scope = if (allOps) "系统里全部的 AppOp" else "只列出与它申请过的权限有关的 AppOp"
        b.tvOpHint.text = if (q.isEmpty()) {
            "$scope；勾「显示全部」看其余记录"
        } else {
            "$scope · 搜索「$q」"
        }
        if (all.isEmpty()) {
            note(
                b.llOps,
                if (q.isEmpty()) "没有相关的 AppOp" else "没有匹配「$q」的 AppOp"
            )
        }
        for (op in all) {
            val mode = curOps[op] ?: ""
            // 副标题带上它挂在哪个权限上：AppOps 段和上面的权限段是同一套开关的
            // 两个视角，不写出来就永远对不上号（「这两行说的是不是一件事？」）
            val gated = Catalog.opPermHint[op]
            val gatedOk = gated == null || curPerms[gated]?.granted == true
            val sub = when {
                gated == null -> "$op · 没有对应的 Android 权限"
                gatedOk -> "$op · 对应「" + PkgRepo.permLabel(this, gated) + "」"
                // 权限那道门关着，op 设成什么应用都用不上 —— 直说，
                // 免得以为「这里设了允许，上面那条权限也会跟着变」
                else -> "$op · 对应「" + PkgRepo.permLabel(this, gated) + "」，权限未授予"
            }
            // 徽标和颜色与权限行同一套判据（同样走 effective），
            // 两边显示同一个模式时文字和颜色必定一致
            val eff = PermActions.effective(mode, null, hasPerm = false)
            addRow(
                container = b.llOps,
                title = opTitle(op),
                sub = sub,
                state = eff.label,
                color = PermActions.colorOf(this, eff.lv)
            ) { askOp(op) }
        }
    }

    /**
     * AppOp 的中文名，统一走目录：目录查不到会按词直译，直译不出来才留英文。
     */
    private fun opTitle(op: String): String = Catalog.opLabel(op)

    private fun addRow(
        container: LinearLayout,
        title: String,
        sub: String,
        state: String,
        color: Int,
        onClick: () -> Unit
    ) {
        val v = layoutInflater.inflate(R.layout.item_row, container, false)
        val bind = ItemRowBinding.bind(v)
        bind.tvTitle.text = title
        if (sub.isEmpty()) {
            bind.tvSub.visibility = View.GONE
        } else {
            bind.tvSub.text = sub
            bind.tvSub.visibility = View.VISIBLE
        }
        bind.tvBadge.text = state
        bind.tvBadge.setTextColor(color)
        bind.tvBadge.visibility = View.VISIBLE
        bind.ivIcon.visibility = View.GONE
        v.setOnClickListener { onClick() }
        container.addView(v)
    }

    private fun note(container: LinearLayout, text: String) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 12f
        tv.setTextColor(getColor(R.color.text_secondary))
        val pad = (14 * resources.displayMetrics.density).toInt()
        tv.setPadding(pad, pad, pad, pad)
        container.addView(tv)
    }

    /**
     * 权限段里的小标题（系统权限 / 厂商第三方权限）。
     *
     * 用和页面顶部同样的 header 底色，让它看起来是「分组」而不是「一行数据」。
     *
     * 传了 [onToggle] 就是可折叠的：整条标题（含说明）都能点，右侧「展开 ▸ / 收起 ▾」。
     * 用文字而不是图标资源 —— 这个 APK 不带多余 drawable，两个字符在各家 ROM 字体里都能渲染。
     */
    private fun section(
        container: LinearLayout,
        title: String,
        sub: String,
        expanded: Boolean = true,
        onToggle: (() -> Unit)? = null
    ) {
        val d = resources.displayMetrics.density

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setBackgroundColor(getColor(R.color.header_bg))
        head.setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), 0)
        if (onToggle != null) {
            head.isClickable = true
            head.setOnClickListener { onToggle() }
        }

        val label = TextView(this)
        label.text = title
        label.textSize = 12f
        label.setTextColor(getColor(R.color.text_primary))
        head.addView(
            label,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        if (onToggle != null) {
            // 「展开 ▸ / 收起 ▾」写全，而不是只放一个箭头：
            // 光一个 ▸ 有人读成「菜单」，写成字就不用猜了
            val arrow = TextView(this)
            arrow.text = if (expanded) "收起 ▾" else "展开 ▸"
            arrow.textSize = 12f
            arrow.setTextColor(getColor(R.color.accent))
            val pad = (10 * d).toInt()
            arrow.setPadding(pad, 0, 0, 0)
            head.addView(arrow)
        }
        container.addView(head)

        val tail = TextView(this)
        tail.text = sub
        tail.textSize = 11f
        tail.setTextColor(getColor(R.color.text_secondary))
        tail.setBackgroundColor(getColor(R.color.header_bg))
        tail.setPadding((16 * d).toInt(), (2 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
        container.addView(tail)
    }

    /**
     * 一行「厂商 / 第三方权限」。
     *
     * 这类权限（`com.meizu.flyme.permission.PUSH` 这种）不是组件，是别的包声明的一条权限，
     * 本应用在清单里申请了它。没有运行时开关、也没有对应 AppOp，所以点开只说明
     * 它是什么、谁定义的、真要去掉能怎么做。
     *
     * 标题只放短名（PUSH）：整串 `com.meizu.flyme.permission.PUSH` 写进标题，
     * 右边那列状态会被挤掉，看起来更乱。完整名字放在副标题里，随时能核对。
     */
    private fun vendorRow(name: String) {
        val st = curPerms[name]
        val owner = PkgRepo.permOwner(this, name)
        // 少数厂商权限的保护级别就是 dangerous（例如某些推送/账号权限），
        // 那种 `pm` 是能改的，别一律当「改不动」处理
        val can = PkgRepo.changeable(this, name)
        val eff = PermActions.effective("", st, hasPerm = true, absent = "未记录")
        val sub = buildString {
            append(name)
            if (owner.isNotEmpty()) append(" · 由 ").append(owner).append(" 定义")
            if (can) append(" · 运行时权限")
        }
        addRow(
            container = b.llPerms,
            title = PkgRepo.permLabel(this, name),
            sub = sub,
            state = eff.label,
            color = PermActions.colorOf(this, eff.lv)
        ) {
            if (can) showPermActionDialog(name, true, null) else showNoLever(name)
        }
    }

    // ---------------- 改权限 ----------------

    /**
     * 「命令改不动」时对应的系统开关页。
     *
     * 这类权限（无障碍、通知使用权、管理全部文件…）真正的状态存在 secure settings
     * 或系统自己的数据库里，`pm` / `cmd appops` 写了也不生效。与其干说一句
     * 「去系统设置里改」，不如把那个页面直接打开，少点几下。
     * 返回 null 表示系统里没有专门的入口（INTERNET 这种装的时候就定了）。
     */
    private fun systemPageFor(perm: String): String? =
        when (perm.removePrefix("android.permission.")) {
            "BIND_ACCESSIBILITY_SERVICE" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "BIND_NOTIFICATION_LISTENER_SERVICE", "ACCESS_NOTIFICATIONS" ->
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "SYSTEM_ALERT_WINDOW" -> Settings.ACTION_MANAGE_OVERLAY_PERMISSION
            "WRITE_SETTINGS" -> Settings.ACTION_MANAGE_WRITE_SETTINGS
            "PACKAGE_USAGE_STATS" -> Settings.ACTION_USAGE_ACCESS_SETTINGS
            "MANAGE_EXTERNAL_STORAGE" -> Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
            "REQUEST_INSTALL_PACKAGES" -> Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
            "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM" -> Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
            "ACCESS_NOTIFICATION_POLICY" -> Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            "BIND_VPN_SERVICE" -> Settings.ACTION_VPN_SETTINGS
            "BIND_DEVICE_ADMIN" -> Settings.ACTION_SECURITY_SETTINGS
            "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" -> Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
            "MANAGE_OWN_CALLS" -> Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS
            else -> null
        }

    /** 打开上面那张表里的页面；带 package: 的能直接落到本应用那一项 */
    private fun openSystemPage(perm: String, action: String) {
        // 这几种页面不接受 package: 参数，带上会被当成无效 Intent
        val global = setOf(
            Settings.ACTION_ACCESSIBILITY_SETTINGS,
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            Settings.ACTION_USAGE_ACCESS_SETTINGS,
            Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
            Settings.ACTION_SECURITY_SETTINGS,
            Settings.ACTION_VPN_SETTINGS,
            Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS
        )
        val i = Intent(action)
        if (action !in global) i.data = Uri.parse("package:$pkg")
        try {
            startActivity(i)
        } catch (_: Throwable) {
            // 少数 ROM 没有这个页面，退回应用详情 —— 至少别让人停在原地
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$pkg")
                    )
                )
            } catch (_: Throwable) {
                toast("这台机器上没有对应设置页，去系统设置里找「${PkgRepo.permLabel(this, perm)}」")
            }
        }
    }

    /**
     * 权限行的副标题：一眼看出这条权限靠什么开关、为什么改不动，
     * 以及 AppOp 那道门现在是开是关。
     *
     * 最后一段是这次补的：徽标写「忽略」而副标题只写「运行时权限 + AppOp」，
     * 看不出「忽略」是从哪儿来的；把 op 的取值写出来，权限和 AppOp 两条门
     * 各自什么状态就一目了然了。
     */
    private fun permSub(
        name: String,
        can: Boolean,
        op: String?,
        mode: String,
        coarseOnly: Boolean = false
    ): String {
        val short = name.removePrefix("android.permission.")
        val gated = Catalog.gatedBy[short]
        val tail = when {
            can && op != null -> " · 运行时权限 + AppOp"
            can -> " · 运行时权限"
            op != null -> " · 由 AppOp 控制"
            gated != null -> " · 安装时授予 · 实际受" +
                gated.joinToString("、") { "「" + Catalog.permLabel("android.permission.$it") + "」" } +
                "控制"
            else -> " · 安装时授予，命令改不动"
        }
        // 「仅大致位置」时 FINE 的 op 必然是忽略（系统撤权限时顺手设的），
        // 照直写「AppOp 忽略」会和徽标打架，看不出是同一件事
        val opText = when {
            op == null || mode.isEmpty() -> ""
            coarseOnly -> " · 精确位置已关，大致位置仍可用"
            else -> " · AppOp " + Catalog.opStateText(mode)
        }
        return short + tail + opText
    }

    /**
     * 点一行权限：先确认这条 op 在机器上存不存在，再按实际能力给选项。
     *
     * 探测要跑 root 命令，所以放 io 线程；探测结果只决定「给不给 AppOp 那几档」，
     * 不影响运行时权限那几档。
     */
    private fun askPermActions(perm: String, canPerm: Boolean, op: String?) {
        if (op == null) {
            showPermActionDialog(perm, canPerm, null)
            return
        }
        io.execute {
            val ok = Shell.opSupported(op)
            ui.post { showPermActionDialog(perm, canPerm, if (ok) op else null) }
        }
    }

    private fun showPermActionDialog(perm: String, canPerm: Boolean, op: String?) {
        val acts = PermActions.list(canPerm, op != null, canCoarse = perm == PermActions.PERM_FINE)
        if (acts.isEmpty()) {
            showNoLever(perm)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(PkgRepo.permLabel(this, perm))
            .setItems(acts.map { it.label }.toTypedArray()) { _, which ->
                runPermAction(perm, op, canPerm, acts[which].key)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 「pm 改不动、也没有 AppOp」的兜底：说清它实际受谁控制，能跳就跳过去。
     *
     * 先探一次 packages.xml：有的权限这个包里有授予记录、有的没有（系统按包属性
     * 直接给的常常不落记录）。没记录就翻不了，所以「写入撤销」只在确实能写时才给 ——
     * 而不是点了才回一句「找不到记录」，那正是「有的能写有的不能写」看起来莫名其妙的原因。
     */
    private fun showNoLever(perm: String) {
        io.execute {
            val state = PackagesXml.probe(pkg, perm)
            ui.post { drawNoLever(perm, state) }
        }
    }

    private fun drawNoLever(perm: String, state: Int) {
        val label = PkgRepo.permLabel(this, perm)
        val gated = Catalog.gatedBy[perm.removePrefix("android.permission.")]
        val page = systemPageFor(perm)

        // 第三方权限用另一套说法：它压根不是系统权限，说「安装时授予的普通权限」会误导
        val msg = StringBuilder()
        if (!PkgRepo.isPlatformPerm(perm)) {
            val owner = PkgRepo.permOwner(this, perm)
            msg.append("这不是 Android 自带权限，是")
            if (owner.isNotEmpty()) msg.append("「").append(owner).append("」") else msg.append("别的包")
            msg.append("自己定义的一条权限，完整名字是 ")
            msg.append(perm).append("。\n\n")
            msg.append("本应用只是在清单里申请了它（uses-permission），")
            msg.append("由定义它的那个包按保护级别（普通 / 签名 / 危险）决定谁能拿到 —— ")
            msg.append("系统在安装时就定好了，没有运行时开关，也没有对应的 AppOp，")
            msg.append("所以界面上那些开关跟它不是一回事。\n\n")
            msg.append("这类权限控制的是「应用之间」的信任关系（比如能不能接收 Flyme 推送），")
            msg.append("撤掉通常只会让对应功能失效，不会让它更安全。")
            if (state == PackagesXml.ST_GRANTED || state == PackagesXml.ST_REVOKED) {
                msg.append("\n\n真要撤，只能改 packages.xml 的授予记录，改完必须重启。")
            }
        } else {
            msg.append(PermActions.noLeverNote(perm))
        }
        when (state) {
            PackagesXml.ST_MISSING -> msg.append(
                "\n\npackages.xml 里没有它的授予记录（系统按包属性直接给的常常不落记录），" +
                    "所以没法从这里写。"
            )
            PackagesXml.ST_ERROR -> msg.append("\n\n读不到 packages.xml（root 被拒？），这条路暂时用不了。")
            PackagesXml.ST_REVOKED -> msg.append("\n\npackages.xml 里现在记的是「未授予」，重启之后才真的生效。")
        }

        // 动作按「最想点的」排序：先跳到真正管这条能力的权限，再是写记录，最后是系统页面
        val keys = ArrayList<String>(2)
        val labels = ArrayList<String>(2)
        if (!gated.isNullOrEmpty()) {
            keys.add("gate")
            labels.add(Gate.buttonText(this, gated))
        }
        if (state == PackagesXml.ST_GRANTED || state == PackagesXml.ST_REVOKED) {
            keys.add("xml")
            labels.add(if (state == PackagesXml.ST_GRANTED) "写入撤销" else "写回授予")
        }
        if (page != null && keys.size < 2) {
            keys.add("page")
            labels.add("打开系统设置页")
        }

        val d = AlertDialog.Builder(this)
            .setTitle("$label · 改不动")
            .setMessage(msg.toString())
        when (keys.size) {
            0 -> d.setPositiveButton("知道了", null)
            1 -> {
                d.setPositiveButton(labels[0]) { _, _ -> runLever(keys[0], perm, gated, page, state) }
                d.setNegativeButton("取消", null)
            }
            else -> {
                d.setPositiveButton(labels[0]) { _, _ -> runLever(keys[0], perm, gated, page, state) }
                d.setNeutralButton(labels[1]) { _, _ -> runLever(keys[1], perm, gated, page, state) }
                d.setNegativeButton("取消", null)
            }
        }
        d.show()
    }

    private fun runLever(key: String, perm: String, gated: List<String>?, page: String?, state: Int) {
        when (key) {
            "gate" -> if (gated != null) Gate.open(this, gated)
            "xml" -> confirmXml(listOf(perm), state != PackagesXml.ST_GRANTED)
            "page" -> if (page != null) openSystemPage(perm, page)
        }
    }

    /** 二次确认：把「改的是系统的内部文件」和「要重启」说在前面 */
    private fun confirmXml(list: List<String>, want: Boolean) {
        val what = if (list.size == 1) PkgRepo.permLabel(this, list[0]) else "${list.size} 项安装时权限"
        AlertDialog.Builder(this)
            .setTitle(if (want) "写回授予记录" else "写入未授予记录")
            .setMessage(
                "会改 /data/system/packages.xml 里「$what」的授予记录：\n\n" +
                    "① 先把原文件备份到 " + PackagesXml.backupPath() + "；\n" +
                    "② 只把这一个属性 granted 改成 " + (if (want) "true" else "false") +
                    "，其它字节一个不动；写盘前用 XML 解析 + 包数量核对校验一遍，不过就不写；\n" +
                    "③ 写完必须重启（或软重启框架）才生效。\n\n" +
                    "这是系统的内部文件，写坏会导致所有应用的权限记录一起丢 —— " +
                    "所以这里只改一个属性值，校验不过就一个字都不写。"
            )
            .setPositiveButton("写入") { _, _ -> doXml(list, want) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun doXml(list: List<String>, want: Boolean) {
        val target = pkg
        io.execute {
            var ok = 0
            val fails = ArrayList<String>()
            for (p in list) {
                val r = PackagesXml.setGranted(this, target, p, want)
                if (r.ok) {
                    ok++
                    if (want) Store.removeXmlRevoked(this, target, p)
                    else Store.addXmlRevoked(this, target, p)
                } else {
                    fails.add(PkgRepo.permLabel(this, p) + "：" + r.msg)
                }
            }
            ui.post {
                // 生效前读到的还是旧状态，所以界面上仍显示「授予」——
                // 上面那条「仍是授予状态」的提示正好用来说这件事
                draw()
                if (ok == 0) {
                    AlertDialog.Builder(this)
                        .setTitle("没写成")
                        .setMessage(fails.joinToString("\n\n"))
                        .setPositiveButton("知道了", null)
                        .show()
                } else {
                    askRestart(ok, fails)
                }
            }
        }
    }

    private fun askRestart(ok: Int, fails: List<String>) {
        val sb = StringBuilder()
        sb.append("已写入 ").append(ok).append(" 项。")
        sb.append("\n\n改动要等系统重新读一次 packages.xml 才生效：重启手机，或点下面的「软重启框架」。")
        sb.append("\n\n软重启会结束所有正在运行的应用（约 20 秒），没保存的东西会丢；")
        sb.append("不着急就点「稍后自己重启」，之后随便重启一次效果一样。")
        sb.append("\n\n备份：").append(PackagesXml.backupPath())
        if (fails.isNotEmpty()) sb.append("\n\n未写入：\n").append(fails.joinToString("\n"))
        AlertDialog.Builder(this)
            .setTitle("需要重启才生效")
            .setMessage(sb.toString())
            .setPositiveButton("软重启框架") { _, _ ->
                toast("正在重启框架…")
                Shell.restartFramework()
            }
            .setNegativeButton("稍后自己重启", null)
            .show()
    }

    private fun runPermAction(perm: String, op: String?, canPerm: Boolean, key: String) {
        val target = pkg
        io.execute {
            PermActions.apply(target, perm, op ?: "", canPerm, key)
            if (op != null) PkgRepo.invalidateOp(op)
            // 「仅大致位置」动的是位置那两条权限，大致那条 op 的缓存也得作废
            if (key == "coarse") PkgRepo.invalidateOp(PermActions.OP_COARSE)
            // 回读真相再刷新：pm / appops 失败时也常返回 0，只有重读才知道成没成
            PkgRepo.refreshPackages(listOf(target))
            Dirty.mark()
            reload()
        }
    }

    /**
     * 点一行 AppOp。
     *
     * 先探一次这条 op 在这台机器上存不存在：op 会随系统版本增删（目录里写着的
     * 名字，到了新系统上可能根本没有）。不探就直接给选项，用户点完只会看到
     * 「命令返回成功、状态一点没变」—— 正是那种「点了没反应」。
     */
    private fun askOp(op: String) {
        io.execute {
            val supported = Shell.opSupported(op)
            ui.post {
                if (supported) showOpModes(op) else showOpMissing(op)
            }
        }
    }

    private fun showOpMissing(op: String) {
        AlertDialog.Builder(this)
            .setTitle("$op · 这台机器上没有")
            .setMessage(
                "系统里查不到这条 AppOp（不同 Android 版本的 op 会增删），" +
                    "所以没法从这里改。目录里的名字是通用写法，实际以系统为准。"
            )
            .setPositiveButton("知道了", null)
            .show()
    }

    private fun showOpModes(op: String) {
        AlertDialog.Builder(this)
            .setTitle(opTitle(op))
            .setItems(Catalog.OP_MODE_LABELS.toTypedArray()) { _, which ->
                val mode = Catalog.OP_MODES[which]
                val target = pkg
                io.execute {
                    Shell.setOp(target, op, mode)
                    PkgRepo.invalidateOp(op)
                    Dirty.mark()
                    reload()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmRevokeAll() {
        AlertDialog.Builder(this)
            .setTitle("撤销全部运行时权限")
            .setMessage("该应用已允许的运行时权限会被全部撤销。撤销会立刻结束该应用进程，这是系统行为。")
            .setPositiveButton("撤销") { _, _ ->
                val target = pkg
                io.execute {
                    val declared = PkgRepo.requested(this, target)
                    val perms = PkgRepo.permStates(target)
                    var n = 0
                    for (p in declared) {
                        // 只有运行时权限撤得动，别的 pm 会直接拒绝
                        if (perms[p]?.granted == true && PkgRepo.changeable(this, p)) {
                            if (Shell.setPerm(target, p, false)) n++
                            Catalog.permToOp[p]?.let { PkgRepo.invalidateOp(it) }
                        }
                    }
                    PkgRepo.refreshPackages(listOf(target))
                    Dirty.mark()
                    ui.post {
                        // 一项都没撤的时候以前什么都不说，看起来就是「点了没反应」——
                        // 这个应用可能本来就没有已允许的运行时权限
                        if (n > 0) toast("已撤销 $n 项") else toast("没有可撤销的运行时权限")
                        reload()
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
