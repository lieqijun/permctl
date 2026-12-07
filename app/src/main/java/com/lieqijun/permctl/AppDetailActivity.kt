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

        b.btnRevokeAll.setOnClickListener { confirmRevokeAll() }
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
        b.tvName.text = label
        b.tvBarTitle.text = label

        val sb = StringBuilder(target)
        if (system) sb.append(" · 系统应用")
        sb.append(" · uid ").append(uid)
        b.tvPkg.text = sb.toString()

        if (icon != null) {
            b.ivIcon.setImageDrawable(icon)
        } else {
            b.ivIcon.visibility = View.GONE
        }

        // ---- 运行时权限 ----
        b.llPerms.removeAllViews()
        // 声明过的权限**全部**列出，不再按「目录收录 / 改得动」过滤。
        // 过滤掉的那些（INTERNET、WAKE_LOCK、签名权限…）正是用户想核对的部分，
        // 「界面上没有」很容易被当成「系统里没申请」。改不动的点进去会直说原因。
        // 排序：目录顺序在前、未收录的按拼音排后面。
        val permList = declared
            .sortedWith(Comparator<String> { x, y ->
                val ox = Catalog.permOrder[x] ?: 9999
                val oy = Catalog.permOrder[y] ?: 9999
                if (ox != oy) ox.compareTo(oy)
                else Catalog.zhCompare(PkgRepo.permLabel(this, x), PkgRepo.permLabel(this, y))
            })
        if (permList.isEmpty()) {
            note(b.llPerms, "这个应用没有申请任何权限")
        }
        for (name in permList) {
            val st = perms[name]
            val can = PkgRepo.changeable(this, name)
            // 普通权限 / 签名权限 `pm` 改不动，但很多是「权限 + AppOp 双闸门」，
            // 真正的开关是 appop（悬浮窗、使用情况、修改系统设置、管理全部文件…）
            val op = Catalog.permToOp[name]
            // 连 appop 都没有的，就只能去系统那个开关页；能跳过去就别让人自己翻
            val page = if (can || op != null) null else systemPageFor(name)
            addRow(
                container = b.llPerms,
                title = PkgRepo.permLabel(this, name),
                sub = name.removePrefix("android.permission.") + when {
                    can -> ""
                    op != null -> " · 用 AppOp 控制"
                    page != null -> " · 命令改不动，点这里去系统开关"
                    else -> " · 系统自动授予，改不动"
                },
                state = Catalog.permStateText(st),
                color = when {
                    st?.granted == true -> getColor(R.color.warn)
                    st?.decided == false -> getColor(R.color.accent)
                    else -> getColor(R.color.neutral)
                }
            ) {
                when {
                    can -> askPerm(name)
                    op != null -> askOpForPerm(name, op)
                    page != null -> openSystemPage(name, page)
                    else -> toast(
                        "「${PkgRepo.permLabel(this, name)}」是普通权限，装的时候就定了，" +
                            "系统和 root 都没有开关能关掉它（能关的都会列在上面）"
                    )
                }
            }
        }

        // ---- AppOps ----
        b.llOps.removeAllViews()
        // 有记录的 op 全部列出（以前只列目录里认识的那些，用别的工具设过的 op
        // 就成了「改过但看不见」）。目录认识的在前面按目录顺序，其余按名字排。
        val recorded = ops.keys.sortedWith(
            compareBy<String> { Catalog.opOrder[it] ?: 9999 }.thenBy { it }
        )
        // `appops get` 只列有记录的 op，常用项靠目录补齐，否则界面上一片空
        val extra = Catalog.commonOps.filter { !ops.containsKey(it) }
        val all = recorded + extra
        if (all.isEmpty()) {
            note(b.llOps, "没有可显示的 AppOps")
        }
        for (op in all) {
            val mode = ops[op] ?: ""
            addRow(
                container = b.llOps,
                title = opTitle(op),
                sub = op,
                state = if (mode.isEmpty()) "未设置" else Catalog.opStateText(mode),
                color = when (mode) {
                    "allow" -> getColor(R.color.warn)
                    "ignore", "deny" -> getColor(R.color.ok)
                    "foreground" -> getColor(R.color.accent)
                    else -> getColor(R.color.neutral)
                }
            ) { askOp(op) }
        }
    }

    /**
     * AppOp 的中文名。
     *
     * 目录里手写的那些直接用；目录没收录的（系统新增、厂商定制）回落到
     * 同名权限的系统翻译 —— `READ_LOGS` 这类 op 名和权限短名刚好一致，
     * 所以多数未收录的 op 也能显示成中文，而不是一串大写英文。
     */
    private fun opTitle(op: String): String = when {
        Catalog.isKnownOp(op) -> Catalog.opLabel(op)
        else -> PkgRepo.permLabel(this, "android.permission.$op")
    }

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

    private fun askPerm(perm: String) {
        AlertDialog.Builder(this)
            .setTitle(PkgRepo.permLabel(this, perm))
            .setItems(arrayOf("允许", "拒绝（撤销）")) { _, which ->
                val want = which == 0
                val target = pkg
                io.execute {
                    Shell.setPerm(target, perm, want)
                    Catalog.permToOp[perm]?.let { PkgRepo.invalidateOp(it) }
                    // 回读真相再刷新：pm 失败时也常返回 0，只有重读才知道到底成没成
                    PkgRepo.refreshPackages(listOf(target))
                    Dirty.changed = true
                    reload()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 点一个「用 AppOp 控制」的权限时走这里。
     *
     * 先探一次这条 op 在这台机器上到底存不存在（系统版本不同，op 会增删），
     * 不存在就给一句明确的话，而不是弹出一堆点了没反应的选项。
     * 探测要跑 root 命令，所以放 io 线程。
     */
    private fun askOpForPerm(perm: String, op: String) {
        io.execute {
            val supported = Shell.opSupported(op)
            ui.post {
                if (supported) {
                    askOp(op)
                } else {
                    // 这台机器没有这条 op（系统版本不同会增删）：能跳系统开关就跳，
                    // 跳不了才解释一句
                    val page = systemPageFor(perm)
                    if (page != null) {
                        openSystemPage(perm, page)
                    } else {
                        toast(
                            "「${Catalog.permLabel(perm)}」在你这台机器上没有对应的 AppOp：" +
                                "它不是运行时权限，也没有 appop 可设，命令改不动"
                        )
                    }
                }
            }
        }
    }

    private fun askOp(op: String) {
        AlertDialog.Builder(this)
            .setTitle(opTitle(op))
            .setItems(Catalog.OP_MODE_LABELS.toTypedArray()) { _, which ->
                val mode = Catalog.OP_MODES[which]
                val target = pkg
                io.execute {
                    Shell.setOp(target, op, mode)
                    PkgRepo.invalidateOp(op)
                    Dirty.changed = true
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
                    Dirty.changed = true
                    ui.post {
                        if (n > 0) toast("已撤销 $n 项")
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
