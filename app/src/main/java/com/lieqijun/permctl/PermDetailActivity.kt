package com.lieqijun.permctl

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import com.lieqijun.permctl.databinding.ActivityPermDetailBinding
import java.util.concurrent.Executors

/** 单个权限：谁持有，可以单个撤或全部撤 */
class PermDetailActivity : Activity() {

    private lateinit var b: ActivityPermDetailBinding
    private lateinit var adapter: RowAdapter
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var perm = ""
    private var holders: List<String> = emptyList()
    private var labels: Map<String, String> = emptyMap()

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
        actionBar?.title = Catalog.permLabel(perm)

        adapter = RowAdapter(this)
        b.lvApps.adapter = adapter
        b.lvApps.setOnItemClickListener { _, _, pos, _ ->
            val pkg = (adapter.getItem(pos) as ListItem).payload as? String
            if (pkg != null) confirmRevokeOne(pkg)
        }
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

    private fun load() {
        runOnUiThread { b.tvHead.text = "读取中…" }
        io.execute {
            val snap = PkgRepo.snapshotAll()
            val pkgs = PkgRepo.holders(snap, perm)
            val map = HashMap<String, String>()
            for (p in pkgs) map[p] = labelOf(p)
            ui.post { render(pkgs, map) }
        }
    }

    private fun labelOf(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Throwable) {
        pkg
    }

    private fun render(pkgs: List<String>, map: Map<String, String>) {
        holders = pkgs
        labels = map

        b.tvHead.text = "${Catalog.permLabel(perm)}\n" +
            "${perm.removePrefix("android.permission.")} · ${pkgs.size} 个应用持有"

        val out = ArrayList<ListItem>()
        if (pkgs.isEmpty()) {
            out.add(ListItem(title = "没有应用持有这个权限"))
        } else {
            for (p in pkgs) {
                out.add(
                    ListItem(
                        title = labels[p] ?: p,
                        sub = p,
                        badge = "已允许",
                        badgeColor = getColor(R.color.warn),
                        payload = p
                    )
                )
            }
        }
        adapter.submit(out)
    }

    private fun confirmRevokeOne(pkg: String) {
        AlertDialog.Builder(this)
            .setTitle(labels[pkg] ?: pkg)
            .setMessage("撤销「${Catalog.permLabel(perm)}」？会立刻结束该应用进程。")
            .setPositiveButton("撤销") { _, _ ->
                io.execute {
                    Shell.setPerm(pkg, perm, false)
                    Store.log(this, "撤销 $pkg 的 ${Catalog.permLabel(perm)}")
                    Dirty.changed = true
                    load()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmRevokeAll() {
        if (holders.isEmpty()) return
        val list = holders
        AlertDialog.Builder(this)
            .setTitle("全部撤销")
            .setMessage("将从 ${list.size} 个应用撤销「${Catalog.permLabel(perm)}」。")
            .setPositiveButton("全部撤销") { _, _ ->
                io.execute {
                    var n = 0
                    for (p in list) {
                        if (Shell.setPerm(p, perm, false)) n++
                    }
                    Store.log(this, "批量撤销 ${Catalog.permLabel(perm)}：$n/${list.size}")
                    Dirty.changed = true
                    load()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
