package com.lieqijun.permctl

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/**
 * 读系统状态。
 *
 * 取数策略（这是这个 app 会不会卡的关键）：
 *  - 应用清单：PackageManager，一次拿全，不用 root
 *  - 单个应用的权限状态：`dumpsys package <pkg>`，一条命令
 *  - 单个应用的 AppOps：`cmd appops get <pkg>`，一条命令
 *  - 全部应用的权限状态：`dumpsys package` 全量一次，解析后缓存
 *
 * 绝不「每个应用各跑一次 su」—— 200 个包就是 200 次进程创建，界面直接废掉。
 */
object PkgRepo {

    private val SAFE = Regex("^[A-Za-z0-9_.]+$")

    /** 包名 / 权限名 / op 名都只含这些字符，含别的直接不执行，避免拼出奇怪命令 */
    private fun ok(s: String) = s.isNotEmpty() && SAFE.matches(s)

    private val PERM_RE = Regex(
        """^\s+(android\.permission\.[A-Z0-9_]+): granted=(true|false)""",
        RegexOption.MULTILINE
    )

    private val PKG_RE = Regex("""^\s*Package \[([^\]]+)\]""")

    private val OP_RE = Regex("""^\s+([A-Z][A-Z0-9_]+): ([a-z]+)""", RegexOption.MULTILINE)

    fun apps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val list: List<ApplicationInfo> = try {
            pm.getInstalledApplications(0)
        } catch (_: Throwable) {
            emptyList()
        }
        val out = ArrayList<AppEntry>(list.size)
        for (ai in list) {
            val label = try {
                ai.loadLabel(pm).toString()
            } catch (_: Throwable) {
                ai.packageName
            }
            val icon = try {
                ai.loadIcon(pm)
            } catch (_: Throwable) {
                null
            }
            out.add(
                AppEntry(
                    pkg = ai.packageName,
                    label = label,
                    uid = ai.uid,
                    system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    icon = icon
                )
            )
        }
        out.sortBy { it.label.lowercase() }
        return out
    }

    /** 应用在清单里声明了哪些权限（不是「已授予」，是「申请过」） */
    @Suppress("DEPRECATION")
    fun requested(ctx: Context, pkg: String): List<String> {
        if (!ok(pkg)) return emptyList()
        return try {
            val pi = ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
            pi.requestedPermissions?.toList() ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * 单个应用的权限授予状态。
     *
     * 解析 `dumpsys package <pkg>` 里的 `xxx: granted=true/false` 行。
     * 同一个权限可能在 install / runtime 两段各出现一次，值一致，后者覆盖前者无影响。
     */
    fun permStates(pkg: String): MutableMap<String, Boolean> {
        val out = HashMap<String, Boolean>()
        if (!ok(pkg)) return out
        val text = RootShell.run("dumpsys package $pkg").text()
        for (m in PERM_RE.findAll(text)) {
            out[m.groupValues[1]] = m.groupValues[2] == "true"
        }
        return out
    }

    /**
     * 单个应用的 AppOps 状态。
     *
     * `cmd appops get <pkg>` 输出形如：
     *   com.foo:
     *     COARSE_LOCATION: allow
     *     FINE_LOCATION: allow; time=+1h2m3s ago
     * 首行是包名（顶格，不含空格），所以 `^\s+` 天然把它排除掉。
     */
    fun opStates(pkg: String): MutableMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (!ok(pkg)) return out
        val text = RootShell.run("cmd appops get $pkg").text()
        for (m in OP_RE.findAll(text)) {
            out[m.groupValues[1]] = m.groupValues[2]
        }
        return out
    }

    /**
     * 全部应用的权限状态快照。
     *
     * `dumpsys package` 无参数会把所有包 dump 一遍，几 MB 文本，但只有一次 su 调用，
     * 解析也就百来毫秒 —— 比逐包调用快两个数量级。
     * 输出过短说明命令失败（没 root / 被拦），返回空表让界面显示「未知」而不是瞎显示。
     */
    fun snapshotAll(): MutableMap<String, MutableMap<String, Boolean>> {
        val out = HashMap<String, MutableMap<String, Boolean>>()
        val text = RootShell.run("dumpsys package").text()
        if (text.length < 2000) return out
        var cur: String? = null
        for (line in text.lineSequence()) {
            val pm = PKG_RE.find(line)
            if (pm != null) {
                cur = pm.groupValues[1]
                out[cur] = HashMap()
                continue
            }
            val m = PERM_RE.find(line)
            if (m != null && cur != null) {
                out[cur]?.put(m.groupValues[1], m.groupValues[2] == "true")
            }
        }
        return out
    }

    /** 某个权限当前被哪些应用持有 */
    fun holders(snap: Map<String, Map<String, Boolean>>, perm: String): List<String> {
        val out = ArrayList<String>()
        for ((pkg, m) in snap) {
            if (m[perm] == true) out.add(pkg)
        }
        out.sort()
        return out
    }
}
