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
     *
     * 名字不再写死 `android.permission.`：厂商和第三方应用也会定义自己的权限
     * （`com.meizu.flyme.permission.PUSH`、`com.tencent.mm.permission.MM_MESSAGE`），
     * 应用申请了它们，dumpsys 里同样有 `granted=` 行。只认 android 前缀的话，
     * 这些行会被当成「系统里没有记录」，界面就显示成「未授予」—— 明明装的时候就给了。
     * 要求名字里带点号，是为了不误吃 `install permissions:` 这类段标题。
     */
    private val PERM_RE = Regex(
        """^\s+([A-Za-z][A-Za-z0-9_.]*\.[A-Za-z0-9_]+): granted=(true|false)(?:,\s*flags=\[([^\]]*)\])?""",
        RegexOption.MULTILINE
    )

    private fun toState(granted: String, flags: String?): PermState =
        PermState(granted == "true", flags ?: "")

    private val PKG_RE = Regex("""^\s*Package \[([^\]]+)\]""")

    /**
     * `appops get` 的一行 op：`READ_CLIPBOARD: allow`、`android:read_clipboard: ignore`。
     * 名字允许带包前缀（公共名写法），值随便（含 `; time=…` 后缀）——
     * 以前这里要求「大写 + 下划线」，带前缀的公共名和小写写法整条都读不出来，
     * 界面就显示「未设置」。值交给 [Catalog.normalizeOpMode] 归一。
     * 段标题（`Package com.x:`、`Uid 10123:`）里带空格，这里匹配不上，天然被跳过。
     */
    private val OP_LINE_RE = Regex("""^([A-Za-z][A-Za-z0-9_.]*(?::[A-Za-z0-9_.]+)?)\s*:\s*(.+)$""")

    /** `Uid mode: READ_CLIPBOARD: ignore` —— uid 层的模式，优先级高于包模式 */
    private val UID_MODE_LINE_RE = Regex("""^Uid\s+mode:\s*(.+)$""", RegexOption.IGNORE_CASE)

    /** 只写了 `Uid mode:` 一行、后面跟一串缩进的 op 行 —— 另一种 ROM 的输出形状 */
    private val UID_MODE_HEAD_RE = Regex("""^Uid\s+mode:\s*$""", RegexOption.IGNORE_CASE)

    /** `pm list permissions -g -d` 里的一行：`permission:android.permission.CAMERA` */
    private val DANGER_RE = Regex("""permission:(android\.permission\.[A-Z0-9_]+)""")

    /** `appops query-op` 能反查的模式，顺序无所谓，后面写进 map 的覆盖前面的 */
    private val OP_QUERY_MODES = listOf("allow", "foreground", "ignore", "deny", "default")

    /** 快照多久算过期。5 分钟内多次进出页面都不重读，超过就重来一次 */
    private const val TTL = 5 * 60 * 1000L

    /** 超过这么多包要刷新时，全量 dumpsys 比逐包重读更划算 */
    private const val BULK_REFRESH = 8

    // ---------------- 缓存 ----------------

    @Volatile
    private var snapCache: MutableMap<String, MutableMap<String, PermState>>? = null

    @Volatile
    private var snapAt = 0L

    /**
     * 快照代数。改权限、作废缓存都会 +1。
     *
     * 用来挡住一个不容易发现的竞态：`dumpsys package` 要跑一两秒，
     * 如果这期间用户改了某项权限，解析完的结果就是旧的 —— 直接写回去会把
     * 刚改的东西"改回原样"。所以解析前记下代数，写回前再比一次。
     */
    @Volatile
    private var snapGen = 0

    @Volatile
    private var declaredCache: Map<String, List<String>>? = null

    @Volatile
    private var sysCache: Set<String>? = null

    private val opModeCache = ConcurrentHashMap<String, Map<String, String>>()
    private val opModeAt = ConcurrentHashMap<String, Long>()

    /** 每条 op「哪些应用允许」的缓存，按权限页那一列用 */
    private val opAllowCache = ConcurrentHashMap<String, List<String>>()
    private val opAllowAt = ConcurrentHashMap<String, Long>()

    private val labelCache = ConcurrentHashMap<String, String>()
    private val iconCache = ConcurrentHashMap<String, Drawable>()
    private val changeCache = ConcurrentHashMap<String, Boolean>()
    private val permLabelCache = ConcurrentHashMap<String, String>()

    /** 有快照就可以直接渲染，不必先显示「读取中…」 */
    fun hasSnapshot(): Boolean = snapCache != null

    /** 改完东西之后调用：下次读会重新 dumpsys */
    fun invalidate() {
        snapGen++
        snapCache = null
        snapAt = 0L
        declaredCache = null
        sysCache = null
        opModeCache.clear()
        opModeAt.clear()
        opAllowCache.clear()
        opAllowAt.clear()
    }

    /**
     * 只重读指定几个包，把最新的权限状态写回快照。
     *
     * 改完一项权限用它刷新界面：一次 `dumpsys package <pkg>` 只要几十毫秒，
     * 比「全量 dumpsys 重来一遍」快一个数量级，界面能立刻反映真相 ——
     * 而不是先显示一个猜出来的状态、过一会儿又变回去。
     *
     * 这是「不退出界面连续改两次，第一次会失效」的根因修复：
     * 以前改完只是往缓存里塞一个猜的值，列表行里的 `state` 还是旧的；
     * 第二次改的时候如果拿旧值做判断（比如「本来是允许的所以撤销」），
     * 就会把第一次的结果覆盖回去。现在改完立刻回读真相，行和缓存永远一致。
     */
    fun refreshPackages(pkgs: Collection<String>) {
        val cache = snapCache ?: return
        if (pkgs.isEmpty()) return
        // 一个包一次 `dumpsys package <pkg>` 只要几十毫秒；但要改的是几十个应用时，
        // 逐包重读反而比一次全量 dumpsys 慢，这时候直接作废缓存让下一次全量重读。
        if (pkgs.size > BULK_REFRESH) {
            invalidate()
            return
        }
        var hit = false
        for (pkg in pkgs) {
            if (!ok(pkg)) continue
            val fresh = permStates(pkg)
            if (fresh.isEmpty()) continue
            val target = cache.getOrPut(pkg) { ConcurrentHashMap() }
            target.clear()
            target.putAll(fresh)
            hit = true
        }
        if (hit) {
            // 让正在跑的 snapshotAll 别把旧结果写回来
            snapGen++
            snapAt = System.currentTimeMillis()
        }
    }

    /** 当前快照（可能为空）。界面统一从这里读，不要各自再存一份，否则两边会不一致 */
    fun snap(): Map<String, Map<String, PermState>> = snapCache ?: emptyMap()

    /**
     * 把「op 反查」这一族缓存全丢掉，**不动**快照和包清单。
     *
     * 从系统设置、别的权限工具回来时用：那边改了 AppOp，权限快照可以由
     * `snapshotAll(force = true)` 重读，但 op 反查（按权限页的徽标、应用详情里
     * 的 AppOp 段）是另外一套 5 分钟 TTL 的缓存，不一起丢掉就还是旧值 ——
     * 表现就是「权限状态更新了，徽标还是老样子」。
     *
     * 不用 [invalidate]：那会连包清单、系统包集合一起作废，而这些跟权限无关，
     * 每次回前台都重算一遍是白等。
     */
    fun invalidateOps() {
        opModeCache.clear()
        opModeAt.clear()
        opAllowCache.clear()
        opAllowAt.clear()
    }

    /** 改了某个 op 之后让它那条反查缓存失效 */
    fun invalidateOp(op: String) {
        opModeCache.remove(op)
        opModeAt.remove(op)
        opAllowCache.remove(op)
        opAllowAt.remove(op)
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
            val pkg = pi.packageName
            // 名字和图标走的是同一份缓存（详情页、按权限页也在用）：
            // 以前这里每次刷新都重新 loadLabel / loadIcon 一遍三百个应用，
            // 从详情页返回主界面就要多等一两百毫秒，还顺带重新分配三百个 Drawable。
            val cachedLabel = labelCache[pkg]
            val label: String = if (cachedLabel != null) {
                cachedLabel
            } else {
                val v = try {
                    ai.loadLabel(pm).toString()
                } catch (_: Throwable) {
                    pkg
                }
                labelCache[pkg] = v
                v
            }

            val cachedIcon = iconCache[pkg]
            val icon: Drawable? = if (cachedIcon != null) {
                cachedIcon
            } else {
                val d = try {
                    ai.loadIcon(pm)
                } catch (_: Throwable) {
                    null
                }
                if (d != null) iconCache[pkg] = d
                d
            }

            out.add(
                AppEntry(
                    pkg = pkg,
                    label = label,
                    uid = ai.uid,
                    system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    icon = icon,
                    firstInstall = pi.firstInstallTime,
                    lastUpdate = pi.lastUpdateTime
                )
            )
        }
        // 按拼音排，不是按码位排 —— 后者对汉字来说等于乱序
        out.sortWith(Comparator<AppEntry> { a, b -> Catalog.zhCompare(a.label, b.label) })
        return out
    }

    /** 系统认定的 dangerous 运行时权限，由 [dangerousPerms] 填一次 */
    @Volatile
    private var dangerousSet: Set<String>? = null

    /**
     * 系统里全部 dangerous 运行时权限的名字。
     *
     * 系统自己就是拿这份清单决定「哪些权限能运行时授予」的，比读
     * `PermissionInfo.protectionLevel` 准 —— 那个字段在 API 37 已经废弃，
     * 而且每个权限都要各查一次 PackageManager。
     * 权限定义不会热更新，所以一条命令读一次就够，进程活多久用多久。
     */
    fun dangerousPerms(): Set<String> {
        dangerousSet?.let { return it }
        val out = HashSet<String>()
        val text = RootShell.run("pm list permissions -g -d").text()
        for (m in DANGER_RE.findAll(text)) out.add(m.groupValues[1])
        if (out.isNotEmpty()) {
            // 之前没这份清单时，「能不能改」走的是 PackageManager 那条兜底路，
            // 结果已经按权限名缓存下来了。清单到手后口径变了（以系统自己的危险
            // 权限表为准），旧答案一律作废 —— 否则没 root 时打开过一次，
            // 之后就算拿到 root，界面还是按兜底判据给选项。
            changeCache.clear()
            dangerousSet = out
        }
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
        val v = dangerousSet?.contains(perm) ?: changeableByPm(ctx, perm)
        changeCache[perm] = v
        return v
    }

    /**
     * 兜底判断。`protectionLevel` / `PROTECTION_MASK_BASE` 在 API 37 已废弃，
     * 但只有这条路能在「系统权限清单没读出来」时立刻给出答案
     * （比如没 root、或某个 ROM 的 `pm list permissions` 输出格式不一样），
     * 所以留着它并显式抑制警告 —— 正常路径走不到这里。
     */
    @Suppress("DEPRECATION")
    private fun changeableByPm(ctx: Context, perm: String): Boolean = try {
        val info = ctx.packageManager.getPermissionInfo(perm, 0)
        (info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) ==
            PermissionInfo.PROTECTION_DANGEROUS
    } catch (_: Throwable) {
        // 查不到（设备上没定义这个权限）就当改不了
        false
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
     *     Uid mode: READ_CLIPBOARD: ignore
     *
     * 最后那种是最容易读错的：同一条 op 有「包模式」和「uid 模式」两层，
     * **系统判断时 uid 模式完全覆盖包模式**。以前这里只认形状规整的那几行，
     * `Uid mode:` 这行直接被丢掉 —— 于是在「按权限」里设了忽略，回到应用详情
     * 只看到包模式（或什么都没有），显示成「未设置」，两个页面对不上。
     * 现在两层都收，uid 模式覆盖包模式，显示的才是真正生效的那个值。
     *
     * 名字也一并归一（`android:read_clipboard` → `READ_CLIPBOARD`），
     * 否则同一条 op 会因为写法不同被算成两条。
     */
    fun opStates(pkg: String): MutableMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (!ok(pkg)) return out
        val text = RootShell.run("cmd appops get $pkg").text()
        val uidModes = HashMap<String, String>()
        // 有的 ROM 写成 `Uid mode: OP: ignore` 一行，有的写成 `Uid mode:` 独占一行、
        // 后面所有缩进更深的 op 行都属于 uid 层。两种都认，否则后者整段被当成
        // 包模式，uid 层设的值在界面上永远是「未设置」。
        var inUidSection = false
        var uidIndent = -1
        for (raw in text.lineSequence()) {
            if (raw.isBlank()) continue
            val indent = raw.length - raw.trimStart().length
            var line = raw.trim()

            if (UID_MODE_HEAD_RE.matches(line)) {
                inUidSection = true
                uidIndent = indent
                continue
            }
            // `Uid mode:` 这一段只有缩进更深的行属于它。回到同级或更浅就说明这一段完了 ——
            // 少了这句，紧跟在后面的包模式行会被算进 uid 层：包模式那条 `allow`
            // 会盖掉 uid 层的 `ignore`，界面上又变回「允许」，看起来像没改成功。
            if (inUidSection && indent <= uidIndent) inUidSection = false
            // 顶格的段标题（`com.foo:` / `Uid 10123:`）意味着上一段结束
            if (indent == 0 && line.endsWith(':')) {
                inUidSection = false
                continue
            }

            var isUid = inUidSection
            val um = UID_MODE_LINE_RE.find(line)
            if (um != null) {
                isUid = true
                line = um.groupValues[1].trim()
            }
            val m = OP_LINE_RE.find(line) ?: continue
            val name = Catalog.normalizeOpName(m.groupValues[1])
            if (name.isEmpty()) continue
            val rawVal = m.groupValues[2].trim()
            // 认不出来的写法保留原值（去掉 `; time=…`）：显示原词也比显示「未设置」诚实
            val mode = Catalog.normalizeOpMode(rawVal)
                .ifEmpty { rawVal.substringBefore(';').trim() }
            if (mode.isEmpty()) continue
            // default 等于「没设」：两边都当没记录，和按权限页的口径保持一致
            if (mode == "default") continue
            if (isUid) uidModes[name] = mode else out[name] = mode
        }
        out.putAll(uidModes)
        return out
    }

    /**
     * 某条 AppOp 现在被哪些应用「允许」。
     *
     * 只跑一条 `query-op <op> allow` —— 这一列只需要个数，把另外几个模式
     * 也查一遍纯属浪费。返回包名列表而不是数字，是为了让调用方自己按
     * 「显示系统应用」过滤，和权限那一列用同一套口径。
     */
    fun opAllowPackages(op: String, force: Boolean = false): List<String> {
        if (!ok(op)) return emptyList()
        val cached = opAllowCache[op]
        if (!force && cached != null &&
            System.currentTimeMillis() - (opAllowAt[op] ?: 0L) < TTL
        ) {
            return cached
        }
        val text = RootShell.run("cmd appops query-op $op allow").text()
        val out = ArrayList<String>()
        for (line in text.lineSequence()) {
            val s = line.trim()
            // 一行一个包名；表头 / 提示行（`No operations.`）带空格或标点，跳过。
            // 不再要求「必须含点号」—— 系统框架包就叫 `android`，没有点
            if (!SAFE.matches(s)) continue
            out.add(s)
        }
        opAllowCache[op] = out
        opAllowAt[op] = System.currentTimeMillis()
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
            // `default` 不收。它的意思是「这条 op 没设过 / 被恢复成默认」，
            // 和应用详情里读不到记录是同一件事；留在表里会让按权限页把这些应用
            // 算成「有设置」，徽标却只能显示「恢复默认」，和「未设置」自相矛盾。
            if (mode == "default") continue
            val text = RootShell.run("cmd appops query-op $op $mode").text()
            for (line in text.lineSequence()) {
                val s = line.trim()
                if (!SAFE.matches(s)) continue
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

        // 记住开工时的代数：dumpsys 要跑一两秒，这期间用户完全可能改了一项权限。
        // 那种情况下解析出来的结果是「改之前」的，写回去就等于把用户的修改抹掉。
        val gen = snapGen
        val out = ConcurrentHashMap<String, MutableMap<String, PermState>>()
        val text = RootShell.run("dumpsys package").text()
        if (text.length < 2000) return cached ?: out

        var cur: String? = null
        for (line in text.lineSequence()) {
            // 先做一次廉价的子串判断再上正则：几 MB 输出十几万行，绝大多数既不是
            // 包名行也不是权限行。每行都跑两遍正则的话，光匹配就要几百毫秒 ——
            // 这才是「读取中…」里那一段纯 CPU 的开销。
            if (line.indexOf("Package [") >= 0) {
                val pm = PKG_RE.find(line) ?: continue
                cur = pm.groupValues[1]
                // 内层用并发容器：改一项权限时是就地 patch，而另一个线程可能正在遍历
                //
                // 用 getOrPut 而不是直接覆盖：同一个包名在输出里会出现不止一次
                // （`Hidden system packages:` / 逐用户段也打 `Package [x]` 头，
                // 且这些段里没有 granted 行）。直接赋空表等于把前面已经解析到的
                // 权限记录整段清掉，界面上就成了「这个系统应用一条权限都没有」。
                out.getOrPut(cur) { ConcurrentHashMap<String, PermState>() }
                continue
            }
            val pkg = cur ?: continue
            if (line.indexOf(": granted=") < 0) continue
            val m = PERM_RE.find(line) ?: continue
            out[pkg]?.put(m.groupValues[1], toState(m.groupValues[2], m.groupValues[3]))
        }
        if (out.isEmpty()) return cached ?: out

        // 期间没被改过才收下；被改过就丢掉这份旧结果，继续用内存里那份（它带着最新的改动）
        if (gen != snapGen) return cached ?: out
        snapCache = out
        snapAt = System.currentTimeMillis()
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

    /** Android 自带权限。其余前缀（com.meizu.*、com.tencent.mm.*…）都是厂商/应用自己定义的 */
    fun isPlatformPerm(name: String): Boolean = name.startsWith("android.permission.")

    private val ownerCache = HashMap<String, String>()

    /**
     * 这条权限是谁定义的（定义方的包名）。
     *
     * `com.meizu.flyme.permission.PUSH` 不是「组件」，而是 Flyme 框架声明的一条权限，
     * 应用只是在清单里 `uses-permission` 了它。要讲清楚这件事，得说得出定义方是谁 ——
     * 优先问 PackageManager（`PermissionInfo.packageName` 就是定义它的那个包），
     * 查不到再按 `xxx.permission.YYY` 的命名惯例截前一段。
     */
    fun permOwner(ctx: Context, name: String): String {
        ownerCache[name]?.let { return it }
        var v = ""
        try {
            v = ctx.packageManager.getPermissionInfo(name, 0).packageName ?: ""
        } catch (_: Throwable) {
        }
        if (v.isEmpty()) {
            val i = name.lastIndexOf(".permission.")
            if (i > 0) v = name.substring(0, i)
        }
        ownerCache[name] = v
        return v
    }

    /**
     * 权限的中文名。
     *
     * 四级回落：
     *  1. [Catalog] 手写的中文目录 —— 常用权限都在这里
     *  2. 系统自带的中文名 —— 目录没收录时问 PackageManager 要 `loadLabel`
     *  3. **按词直译** —— 系统只给了英文（`loadLabel` 返回常量名）时，
     *     用 [Catalog.literalLabel] 逐词翻译成「读取网络状态」这种
     *  4. 常量名（去掉 `android.permission.` 前缀）
     *
     * 第 2 步会拒绝两种情况：和常量名一样（说明没翻译）、太长（那是描述不是名字）。
     *
     * 第三方权限（`com.meizu.flyme.permission.PUSH`）走另一条路：它们的名字里带包名，
     * 按 `_` 拆词直译只会得到半成品，所以直接用系统给的名字；系统没有中文名时
     * 取最后一段（`PUSH`），完整名字留在副标题里 —— 那一整串写进标题会把行挤爆。
     */
    fun permLabel(ctx: Context, name: String): String {
        if (Catalog.isKnownPerm(name)) return Catalog.permLabel(name)
        permLabelCache[name]?.let { return it }

        val platform = isPlatformPerm(name)
        val short = name.removePrefix("android.permission.")
        var sys = ""
        try {
            val info = ctx.packageManager.getPermissionInfo(name, 0)
            sys = info.loadLabel(ctx.packageManager).toString().trim()
            if (sys == name || sys == short || sys.length > 20) sys = ""
        } catch (_: Throwable) {
        }
        val v = when {
            sys.isNotEmpty() && Catalog.hasCjk(sys) -> sys
            // 系统给的名字是英文（没有汉字）就不如按词直译：用户要的是中文界面
            platform -> Catalog.literalLabel(short).ifEmpty { sys.ifEmpty { short } }
            // 第三方权限：不拆词翻译，末段就是它的本名（PUSH / C2D_MESSAGE）
            sys.isNotEmpty() -> sys
            else -> short.substringAfterLast('.').ifEmpty { short }
        }
        permLabelCache[name] = v
        return v
    }
}
