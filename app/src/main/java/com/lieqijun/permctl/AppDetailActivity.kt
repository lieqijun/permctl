package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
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
        actionBar?.setDisplayHomeAsUpEnabled(true)

        pkg = intent.getStringExtra("pkg") ?: ""
        if (pkg.isEmpty()) {
            finish()
            return
        }

        b.btnRevokeAll.setOnClickListener { confirmRevokeAll() }
        reload()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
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
        // 目录收录的按目录顺序在前，没收录的（系统新增的运行时权限）按拼音排后面。
        // 以前这里只留目录收录的，结果新系统的权限在应用详情里根本不出现。
        val permList = declared
            .filter { Catalog.isKnownPerm(it) || PkgRepo.changeable(this, it) }
            .sortedWith(Comparator<String> { x, y ->
                val ox = Catalog.permOrder[x] ?: 9999
                val oy = Catalog.permOrder[y] ?: 9999
                if (ox != oy) ox.compareTo(oy)
                else Catalog.zhCompare(PkgRepo.permLabel(this, x), PkgRepo.permLabel(this, y))
            })
        if (permList.isEmpty()) {
            note(b.llPerms, "这个应用没有申请可管理的权限")
        }
        for (name in permList) {
            val st = perms[name]
            val can = PkgRepo.changeable(this, name)
            addRow(
                container = b.llPerms,
                title = PkgRepo.permLabel(this, name),
                sub = name.removePrefix("android.permission.") +
                    if (can) "" else " · 只能去系统设置里改",
                state = Catalog.permStateText(st),
                color = when {
                    st?.granted == true -> getColor(R.color.warn)
                    st?.decided == false -> getColor(R.color.accent)
                    else -> getColor(R.color.neutral)
                }
            ) {
                if (can) askPerm(name) else toast(
                    "「${PkgRepo.permLabel(this, name)}」不是运行时权限，pm 改不动，请到系统设置里改"
                )
            }
        }

        // ---- AppOps ----
        b.llOps.removeAllViews()
        val known = ops.keys
            .filter { Catalog.isKnownOp(it) }
            .sortedBy { Catalog.opOrder[it] ?: 9999 }
        // `appops get` 只列有记录的 op，常用项靠目录补齐，否则界面上一片空
        val extra = Catalog.commonOps.filter { !ops.containsKey(it) }
        val all = known + extra
        if (all.isEmpty()) {
            note(b.llOps, "没有可显示的 AppOps")
        }
        for (op in all) {
            val mode = ops[op] ?: ""
            addRow(
                container = b.llOps,
                title = Catalog.opLabel(op),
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

    private fun askOp(op: String) {
        AlertDialog.Builder(this)
            .setTitle(Catalog.opLabel(op))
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
