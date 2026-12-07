package com.lieqijun.permctl

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「新装应用权限」那套配置的导出 / 导入。
 *
 * 只搬两样东西：规则（新装时的默认动作）和白名单（永远不套规则的应用）。
 *
 * 刻意不导出 `known`（已经处理过的包名）：
 *  - 那是「谁已经被套过一次」的记账，跟着规则走没有意义；
 *  - 换个手机导进来，全是陌生包名，等于把一整张表变成垃圾；
 *  - 更糟的是「导出 → 卸载重装某个应用 → 导入」会把那个包名一起带回来，
 *    新装规则对它直接失效，而界面上看不出任何原因。
 *
 * 也刻意不导出权限的当前状态：那是系统里的真相，本地存一份只会过期。
 */
object ConfigIO {

    private const val APP = "permctl"

    /** 文件格式版本。以后加字段就 +1，老版本读到新文件会明确拒绝，而不是猜着读 */
    private const val FORMAT = 1

    /**
     * 包名、权限名、AppOp 名的合法字符。
     *
     * 这些字符串最后会被拼进 root 命令，虽然 [Shell] 自己也会做校验，
     * 但导进来的文件是外部输入（可以是别人手写的），在这里先挡一道。
     * `:` 留给厂商自定义的 op（比如 `android:read_clipboard`）。
     */
    private val SAFE = Regex("^[A-Za-z0-9_.:]+$")

    /** 规则只允许收紧，导入时同样只认这几种动作 —— 别人手写的文件也不能塞进 grant */
    private val OP_ACTIONS = setOf("ignore", "deny", "foreground")

    /** 权限类的收紧动作：revoke 彻底撤，coarse 只撤精确、保留大致（仅对精确位置有意义） */
    private val PERM_ACTIONS = setOf("revoke", "coarse")

    class Loaded(
        val rules: List<Rule>,
        val whitelist: Set<String>,
        /** 格式不对被跳过的条目数，导入前告诉用户，别让人以为全导进去了 */
        val skipped: Int
    )

    // ---------------- 导出 ----------------

    fun toJson(ctx: Context): String {
        val root = JSONObject()
        root.put("app", APP)
        root.put("format", FORMAT)
        root.put("exportedAt", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date()))

        val rules = JSONArray()
        for (r in Store.rules(ctx)) {
            val o = JSONObject()
            o.put("kind", r.kind)
            o.put("key", r.key)
            o.put("label", r.label)
            o.put("action", r.action)
            o.put("enabled", r.enabled)
            rules.put(o)
        }
        root.put("rules", rules)

        val wl = JSONArray()
        for (p in Store.whitelist(ctx).sorted()) wl.put(p)
        root.put("whitelist", wl)

        return root.toString(2)
    }

    fun write(ctx: Context, uri: Uri, text: String) {
        val out = ctx.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("拿不到写入通道")
        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    // ---------------- 导入 ----------------

    /** 文件在文件管理器里显示的名字。有些 provider 查不到，就退回 uri 末段 */
    fun displayName(ctx: Context, uri: Uri): String {
        try {
            val proj = arrayOf(OpenableColumns.DISPLAY_NAME)
            ctx.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) return c.getString(i) ?: ""
                }
            }
        } catch (_: Throwable) {
        }
        return uri.lastPathSegment ?: ""
    }

    fun read(ctx: Context, uri: Uri): String {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("拿不到读取通道")
        // 只读前 512 KB：万一挑了个别的 json（或者从别处拷来的大文件），
        // 一次性 readBytes() 会把进程撑爆。配置文件再大也就几十 KB。
        val limit = 512 * 1024
        return input.use { stream ->
            val buf = ByteArray(limit + 1)
            var n = 0
            while (n < buf.size) {
                val r = stream.read(buf, n, buf.size - n)
                if (r <= 0) break
                n += r
            }
            if (n > limit) throw IllegalArgumentException("文件太大，不像配置文件")
            String(buf, 0, n, Charsets.UTF_8)
        }
    }

    /**
     * 解析配置文件。
     *
     * 也接受「根节点就是规则数组」的写法：这份文件是给人看、也可以手改的，
     * 只写一个数组比套一层对象顺手。白名单那种情况就当没有。
     */
    fun parse(text: String): Loaded {
        // 去掉 BOM：用别的编辑器改过一遍再存，前面很可能多一个 U+FEFF，
        // 直接喂给 JSONObject 会报「unexpected character」，用户看不出是哪儿错了
        val raw = text.trim().trimStart('\uFEFF').trim()
        if (raw.isEmpty()) throw IllegalArgumentException("文件是空的")

        var rulesArr: JSONArray? = null
        var wlArr: JSONArray? = null
        try {
            if (raw.startsWith("[")) {
                rulesArr = JSONArray(raw)
            } else {
                val root = JSONObject(raw)
                val app = root.optString("app", "")
                if (app.isNotEmpty() && app != APP) {
                    throw IllegalArgumentException("这不是权限台导出的配置（app=$app）")
                }
                val fmt = root.optInt("format", FORMAT)
                if (fmt > FORMAT) {
                    throw IllegalArgumentException("文件来自更新版本的权限台（格式 $fmt），请先升级应用")
                }
                rulesArr = root.optJSONArray("rules") ?: JSONArray()
                wlArr = root.optJSONArray("whitelist")
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Throwable) {
            // 不把 org.json 的原文抛给用户：那是「Value this of type java.lang.String
            // cannot be converted to JSONObject」这种，除了显得吓人没有任何信息量。
            // 真正能帮上忙的判断（是不是本应用导出的、格式版本对不对）都在上面。
            throw IllegalArgumentException("不是合法的 json，可能选错了文件")
        }
        val rulesJson = rulesArr ?: JSONArray()

        val rules = ArrayList<Rule>()
        var skipped = 0
        val seen = HashSet<String>()
        for (i in 0 until rulesJson.length()) {
            val o = rulesJson.optJSONObject(i)
            if (o == null) {
                skipped++
                continue
            }
            val kind = o.optInt("kind", 0)
            val key = o.optString("key", "").trim()
            val action = o.optString("action", "").trim().lowercase()
            val ok = when (kind) {
                KIND_PERM -> PERM_ACTIONS.contains(action)
                KIND_OP -> OP_ACTIONS.contains(action)
                else -> false
            }
            if (!ok || key.isEmpty() || !SAFE.matches(key)) {
                skipped++
                continue
            }
            // 同一个 key 出现两次时保留第一条：文件被手工拼过很容易重复，
            // 后一条覆盖前一条会让人对着文件看不出到底哪条生效
            if (!seen.add("$kind/$key")) {
                skipped++
                continue
            }
            // 名字的处理分两种：
            //  - 目录里有的（常见权限 / op）：以当前目录为准。导出的文件可能是旧版本写的，
            //    目录后来补过中文词（比如「血氧饱和度」），照搬文件里的旧名就白补了。
            //  - 目录里没有的（厂商自定义的 com.xxx.permission.YYY）：保留文件里的名字。
            //    那种名字当初是问系统要的中文翻译，目录里的直译只会更差（甚至退回英文常量名）。
            val inTable = if (kind == KIND_PERM) {
                Catalog.permOrder.containsKey(key)
            } else {
                Catalog.opOrder.containsKey(key)
            }
            val fallback = if (kind == KIND_PERM) Catalog.permLabel(key) else Catalog.opLabel(key)
            val label = if (inTable) fallback else o.optString("label", "").trim().ifEmpty { fallback }
            rules.add(
                Rule(
                    kind = kind,
                    key = key,
                    label = label,
                    action = action,
                    enabled = o.optBoolean("enabled", true)
                )
            )
        }

        val wl = LinkedHashSet<String>()
        if (wlArr != null) {
            for (i in 0 until wlArr.length()) {
                val p = wlArr.optString(i, "").trim()
                if (p.isNotEmpty() && SAFE.matches(p)) wl.add(p) else skipped++
            }
        }

        if (rules.isEmpty() && wl.isEmpty()) {
            throw IllegalArgumentException(
                if (skipped > 0) "文件里没有可用的规则（$skipped 条格式不对）" else "文件里没有规则和白名单"
            )
        }
        return Loaded(rules, wl, skipped)
    }

    /** 合并：同一条规则（kind + key 相同）以文件里的为准，其余保留 */
    fun merge(existing: List<Rule>, incoming: List<Rule>): List<Rule> {
        val out = ArrayList(existing)
        for (r in incoming) {
            val i = out.indexOfFirst { it.kind == r.kind && it.key == r.key }
            if (i >= 0) out[i] = r else out.add(r)
        }
        return out
    }
}
