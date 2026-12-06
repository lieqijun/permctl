package com.lieqijun.permctl

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.graphics.drawable.Drawable
import java.util.concurrent.ConcurrentHashMap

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
 *
 * 快照缓存是全局共享的：主界面读一次，按权限详情直接命中。
 * 以前每次进「按权限」里的某个权限都重跑一遍几 MB 的 dumpsys，
 * 这就是那个「读取中…」要等半天的原因。
 */
object PkgRepo {

    private val SAFE = Regex("^[A-Za-z0-9_.]+$")

    /** 包名 / 权限名 / op 名都只含这些字符，含别的直接不执行，避免拼出奇怪命令 */
    private fun ok(s: String) = s.isNotEmpty() && SAFE.matches(s)

    /**
     * `dumpsys package` 里的权限行，三种形态都要吃得下：
     *   android.permission.CAMERA: granted=true
     *   android.permission.CAMERA: granted=true, flags=[ USER_SET|USER_SENSITIVE_WHEN_GRANTED]
     *   android.permission.CAMERA: granted=false, flags=[]
     * flags 那一段是可选的，install permissions 段就没有。
     */
    private val PERM_RE = Regex(
        """^\s+(android\.permission\.[A-Z0-9_]+): granted=(true|false)(?:,\s*flags=\[([^\]]*)\])?""",
        RegexOption.MULTILINE
    )

    private fun toState(granted: String, flags: String?): PermState =
        PermState(granted == "true", flags ?: "")

    private val PKG_RE = Regex("""^\s*Package \[([^\]]+)\]""")

    private val OP_RE = Regex("""^\s+([A-Z][A-Z0-9_]+): ([a-z]+)""", RegexOption.MULTILINE)

    /** `appops query-op` 能反查的模式，顺序无所谓，后面写进 map 的覆盖前面的 */
    private val OP_QUERY_MODES = listOf("allow", "foreground", "ignore", "deny", "default")

    /** 快照多久算过期。5 分钟内多次进出页面都不重读，超过就重来一次 */
    private const val TTL = 5 * 60 * 1000L

    // ---------------- 缓存 ----------------

    @Volatile
    private var snapCache: MutableMap<String, MutableMap<String, PermState>>? = null

    @Volatile
    private var snapAt = 0L

    @Volatile
    private var declaredCache: Map<String, List<String>>? = null

    @Volatile
    private var sysCache: Set<String>? = null

    private val opModeCache = ConcurrentHashMap<String, Map<String, String>>()
    private val opModeAt = ConcurrentHashMap<String, Long>()

    private val labelCache = ConcurrentHashMap<String, String>()
    private val iconCache = ConcurrentHashMap<String, Drawable>()
    private val changeCache = ConcurrentHashMap<String, Boolean>()

    /** 有快照就可以直接渲染，不必先显示「读取中…」 */
    fun hasSnapshot(): Boolean = snapCache != null

    /** 改完东西之后调用：下次读会重新 dumpsys */
    fun invalidate() {
        snapCache = null
        snapAt = 0L
        declaredCache = null
        sysCache = null
        opModeCache.clear()
        opModeAt.clear()
    }

    /**
     * 改了一项权限后就地修正缓存。
     *
     * `pm grant/revoke` 的结果是确定的，没必要为了刷新一行而把几 MB 的 dumpsys 重跑一遍。
     * 补上 USER_SET：命令改权限等于用户明确表了态，之后不该再算「每次询问」。
     */
    fun patchPerm(pkg: String, perm: String, granted: Boolean) {
        snapCache?.get(pkg)?.put(perm, PermState(granted, "USER_SET"))
    }

    /** 改了某个 op 之后让它那条反查缓存失效 */
    fun invalidateOp(op: String) {
        opModeCache.remove(op)
        opModeAt.remove(op)
    }

    // ---------------- 应用清单 ----------------

    /**
     * 应用清单。
     *
     * 用 `getInstalledPackages` 而不是 `getInstalledApplications`：
     * 排序要按安装时间 / 更新时间，那两个字段只有 PackageInfo 上有。
     */
    @Suppress("DEPRECATION")
    fun apps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val list: List<PackageInfo> = try {
            pm.getInstalledPackages(0)
        } catch (_: Throwable) {
            emptyList()
        }
        val out = ArrayList<AppEntry>(list.size)
        for (pi in list) {
            val ai = pi.applicationInfo ?: continue
            val label = try {
                ai.loadLabel(pm).toString()
            } catch (_: Throwable) {
                pi.packageName
            }
            val icon = try {
                ai.loadIcon(pm)
            } catch (_: Throwable) {
                null
            }
            out.add(
                AppEntry(
                    pkg = pi.packageName,
                    label = label,
                    uid = ai.uid,
                    system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    icon = icon,
                    firstInstall = pi.firstInstallTime,
                    lastUpdate = pi.lastUpdateTime
                )
            )
        }
        out.sortBy { it.label.lowercase() }
        return out
    }

    /**
     * 这个权限能不能被 `pm grant` / `pm revoke` 真正改动。
     *
     * 只有 protectionLevel 是 dangerous 的运行时权限才行。别的都是白费力气：
     *  - INTERNET、WAKE_LOCK、RECEIVE_BOOT_COMPLETED 这类普通权限
     *  - 无障碍、通知使用权、读取日志 这类签名权限
     * `pm revoke` 对它们只会回一句 "not a changeable permission type"，
     * 状态不动，系统设置里的开关也不会变 —— 所以界面上压根不该给这个选项。
     */
    fun changeable(ctx: Context, perm: String): Boolean {
        changeCache[perm]?.let { return it }
        val v = try {
            val info = ctx.packageManager.getPermissionInfo(perm, 0)
            (info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) ==
                PermissionInfo.PROTECTION_DANGEROUS
        } catch (_: Throwable) {
            // 查不到（设备上没定义这个权限）就当改不了
            false
        }
        changeCache[perm] = v
        return v
    }

    /** 应用名，按包名缓存 —— 按权限页一次要显示上百个，逐个查会拖慢渲染 */
    fun label(ctx: Context, pkg: String): String {
        labelCache[pkg]?.let { return it }
        val v = try {
            ctx.packageManager.getApplicationLabel(
                ctx.packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        } catch (_: Throwable) {
            pkg
        }
        labelCache[pkg] = v
        return v
    }

    /** 图标，同样缓存。PackageManager 自己也缓存，这里只是省掉重复的 binder 往返 */
    fun icon(ctx: Context, pkg: String): Drawable? {
        iconCache[pkg]?.let { return it }
        return try {
            val d = ctx.packageManager.getApplicationIcon(pkg)
            iconCache[pkg] = d
            d
        } catch (_: Throwable) {
            null
        }
    }

    /** 哪些是系统应用。按权限页要靠它把上百个系统包默认藏起来 */
    fun systemPackages(ctx: Context): Set<String> {
        sysCache?.let { return it }
        val out = HashSet<String>()
        try {
            for (ai in ctx.packageManager.getInstalledApplications(0)) {
                if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) out.add(ai.packageName)
            }
        } catch (_: Throwable) {
        }
        sysCache = out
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
     * 全部应用「申请过」哪些权限，一次 PackageManager 调用拿全，不用 root。
     *
     * 这是「按权限页列出申请者而不只是持有者」的数据来源：
     * 光看 `dumpsys` 只能知道谁被授予了，被拒绝的那些应用根本不会出现在里面。
     */
    @Suppress("DEPRECATION")
    fun declaredAll(ctx: Context): Map<String, List<String>> {
        declaredCache?.let { return it }
        val out = HashMap<String, List<String>>()
        try {
            for (pi in ctx.packageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
                val rp = pi.requestedPermissions ?: continue
                if (rp.isNotEmpty()) out[pi.packageName] = rp.toList()
            }
        } catch (_: Throwable) {
        }
        if (out.isNotEmpty()) declaredCache = out
        return out
    }

    // ---------------- 权限状态 ----------------

    /**
     * 单个应用的权限授予状态。
     *
     * 解析 `dumpsys package <pkg>` 里的 `xxx: granted=true/false` 行。
     * 同一个权限可能在 install / runtime 两段各出现一次，值一致，后者覆盖前者无影响。
     */
    fun permStates(pkg: String): MutableMap<String, PermState> {
        val out = HashMap<String, PermState>()
        if (!ok(pkg)) return out
        val text = RootShell.run("dumpsys package $pkg").text()
        for (m in PERM_RE.findAll(text)) {
            out[m.groupValues[1]] = toState(m.groupValues[2], m.groupValues[3])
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
     * 某个 AppOps 当前在哪些应用上是什么模式。
     *
     * 用 `cmd appops query-op <op> <mode>` 反查，5 条命令拿到全部应用，
     * 比「每个应用跑一次 appops get」快两个数量级。
     * 输出是一行一个包名；带空格的（提示行、表头）一律跳过。
     */
    fun opModes(op: String, force: Boolean = false): Map<String, String> {
        if (!ok(op)) return emptyMap()
        val cached = opModeCache[op]
        if (!force && cached != null &&
            System.currentTimeMillis() - (opModeAt[op] ?: 0L) < TTL
        ) {
            return cached
        }
        val out = HashMap<String, String>()
        for (mode in OP_QUERY_MODES) {
            val text = RootShell.run("cmd appops query-op $op $mode").text()
            for (line in text.lineSequence()) {
                val s = line.trim()
                if (s.isEmpty() || s.contains(' ') || !s.contains('.')) continue
                out[s] = mode
            }
        }
        if (out.isNotEmpty()) {
            opModeCache[op] = out
            opModeAt[op] = System.currentTimeMillis()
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
    fun snapshotAll(force: Boolean = false): MutableMap<String, MutableMap<String, PermState>> {
        val cached = snapCache
        if (!force && cached != null && System.currentTimeMillis() - snapAt < TTL) return cached

        val out = HashMap<String, MutableMap<String, PermState>>()
        val text = RootShell.run("dumpsys package").text()
        if (text.length < 2000) return cached ?: out

        var cur: String? = null
        for (line in text.lineSequence()) {
            val pm = PKG_RE.find(line)
            if (pm != null) {
                cur = pm.groupValues[1]
                // 内层用并发容器：改一项权限时是就地 patch，而另一个线程可能正在遍历
                out[cur] = ConcurrentHashMap<String, PermState>()
                continue
            }
            val m = PERM_RE.find(line)
            if (m != null && cur != null) {
                out[cur]?.put(m.groupValues[1], toState(m.groupValues[2], m.groupValues[3]))
            }
        }
        if (out.isNotEmpty()) {
            snapCache = out
            snapAt = System.currentTimeMillis()
        }
        return out
    }

    /** 某个权限当前被哪些应用持有 */
    fun holders(snap: Map<String, Map<String, PermState>>, perm: String): List<String> {
        val out = ArrayList<String>()
        for ((pkg, m) in snap) {
            if (m[perm]?.granted == true) out.add(pkg)
        }
        out.sort()
        return out
    }

    /**
     * 申请了某个权限的全部应用，以及每个应用当前的状态。
     *
     * 状态为 null 表示「申请了但系统里查不到」—— 界面上显示「未设置」，
     * 不再像以前那样把这类应用直接从列表里漏掉。
     */
    fun declaredHolders(
        declared: Map<String, List<String>>,
        snap: Map<String, Map<String, PermState>>,
        perm: String
    ): List<Pair<String, PermState?>> {
        val out = LinkedHashMap<String, PermState?>()
        for ((pkg, list) in declared) {
            if (list.contains(perm)) out[pkg] = snap[pkg]?.get(perm)
        }
        // 快照里有记录但 PackageManager 没报申请（共享 uid、系统预装等），也补进来
        for ((pkg, m) in snap) {
            if (m.containsKey(perm) && !out.containsKey(pkg)) out[pkg] = m[perm]
        }
        return out.keys.sorted().map { it to out[it] }
    }

    /**
     * 已装应用实际声明过、但 [Catalog] 里没收录的权限。
     *
     * Android 自带的权限有两百多个，目录是手挑的常用子集。
     * 列目录时把这些补在后面，免得「界面上没有」被误当成「系统里没有」。
     */
    fun extraPermissions(ctx: Context): List<String> {
        val out = LinkedHashSet<String>()
        for (list in declaredAll(ctx).values) {
            for (p in list) {
                if (p.startsWith("android.permission.") && !Catalog.isKnownPerm(p)) out.add(p)
            }
        }
        return out.sorted()
    }
}
