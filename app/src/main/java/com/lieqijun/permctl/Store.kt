package com.lieqijun.permctl

import android.content.Context
import org.json.JSONArray

/**
 * 本地存储：全部塞 SharedPreferences。
 *
 * 规则、已知包名、白名单都是几百条量级，建个 Room 反而是负担。
 * 包名不可能含换行，所以集合直接按 '\n' 拼串存。
 *
 * 注意这里**不存权限状态**：权限/AppOps 的当前状态每次都从系统读，
 * 存在本地只会变成一份迟早对不上的副本。
 */
object Store {

    private const val NAME = "permctl"
    private const val K_RULES = "rules"
    private const val K_KNOWN = "known"
    private const val K_WL = "whitelist"
    private const val K_SEEDED = "seeded"
    private const val K_SHOW_SYS = "show_sys"
    private const val K_SHOW_UNGRANTED = "show_ungranted"
    private const val K_SORT = "sort"
    private const val K_XML_REVOKED = "xml_revoked"

    /** 登记表里包名和权限名的分隔符：两者都不会含 '|'，拼串比存 JSON 省事 */
    private const val SEP = "|"

    private fun p(c: Context) = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    // ---------------- 规则 ----------------

    fun rules(c: Context): MutableList<Rule> {
        val raw = p(c).getString(K_RULES, null) ?: return mutableListOf()
        val out = mutableListOf<Rule>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    Rule(
                        kind = o.optInt("kind", KIND_PERM),
                        key = o.optString("key"),
                        label = o.optString("label"),
                        action = o.optString("action", "revoke"),
                        enabled = o.optBoolean("enabled", true)
                    )
                )
            }
        } catch (_: Throwable) {
            // 存坏了就当没有，不要让首页崩在启动路径上
        }
        return out
    }

    fun saveRules(c: Context, list: List<Rule>) {
        val arr = JSONArray()
        for (r in list) {
            val o = org.json.JSONObject()
            o.put("kind", r.kind)
            o.put("key", r.key)
            o.put("label", r.label)
            o.put("action", r.action)
            o.put("enabled", r.enabled)
            arr.put(o)
        }
        p(c).edit().putString(K_RULES, arr.toString()).apply()
    }

    // ---------------- 包名集合 ----------------

    private fun getSet(c: Context, key: String): MutableSet<String> {
        val raw = p(c).getString(key, "") ?: ""
        if (raw.isEmpty()) return mutableSetOf()
        return raw.split('\n').filter { it.isNotEmpty() }.toMutableSet()
    }

    private fun putSet(c: Context, key: String, set: Set<String>) {
        p(c).edit().putString(key, set.joinToString("\n")).apply()
    }

    /** 已经见过（已经套过规则）的包，避免回补扫描把用户后来手动给的权限又撤掉 */
    fun known(c: Context): MutableSet<String> = getSet(c, K_KNOWN)

    fun saveKnown(c: Context, set: Set<String>) = putSet(c, K_KNOWN, set)

    /**
     * 应用被卸载时把它从 known 里去掉。
     *
     * 不清理的话「卸载 → 重装」会失效：重装后包名还在 known 里，
     * [Policy.applyNew] 认为「这个包已经自动套过一次」直接返回，
     * 新装规则一条都不生效，用户只会觉得规则时灵时不灵。
     */
    fun removeKnown(c: Context, pkg: String) {
        val set = known(c)
        if (set.remove(pkg)) saveKnown(c, set)
    }

    fun whitelist(c: Context): MutableSet<String> = getSet(c, K_WL)

    fun saveWhitelist(c: Context, set: Set<String>) = putSet(c, K_WL, set)

    /**
     * 首次启动标记。
     *
     * 第一次运行时不能对全部已装应用套规则 —— 那等于把用户手上几十个应用
     * 一次性收紧一遍。所以首次只把当前包名记成 known，规则只对之后新装的生效。
     */
    fun seeded(c: Context): Boolean = p(c).getBoolean(K_SEEDED, false)

    fun markSeeded(c: Context) {
        p(c).edit().putBoolean(K_SEEDED, true).apply()
    }

    /**
     * 是否显示系统应用。默认关 —— 系统包有一两百个，混在用户应用里根本没法看。
     * 按应用页的勾选框和按权限页的列表共用这一个开关。
     */
    fun showSys(c: Context): Boolean = p(c).getBoolean(K_SHOW_SYS, false)

    fun saveShowSys(c: Context, v: Boolean) {
        p(c).edit().putBoolean(K_SHOW_SYS, v).apply()
    }

    /** 应用列表排序方式，见 Models.kt 里的 SORT_* */
    fun sort(c: Context): Int = p(c).getInt(K_SORT, SORT_NAME)

    fun saveSort(c: Context, v: Int) {
        p(c).edit().putInt(K_SORT, v).apply()
    }

    /**
     * 「按权限」页是否连一条都没授予的权限也列出来。默认关 ——
     * 打开时一眼扫到的是「有人被允许」的权限，这才是按权限查看时最常找的；
     * 想看「谁申请了但没给」再勾上，勾了就是全量。
     */
    fun showUngranted(c: Context): Boolean = p(c).getBoolean(K_SHOW_UNGRANTED, false)

    fun saveShowUngranted(c: Context, v: Boolean) {
        p(c).edit().putBoolean(K_SHOW_UNGRANTED, v).apply()
    }

    // ---------------- 改过 packages.xml 的条目 ----------------

    /**
     * 记录「哪些『应用 + 安装时权限』是我们手动写成未授予的」。
     *
     * 必须记：`packages.xml` 里的 false 在应用升级/重装时会被系统按权限等级重算掉，
     * 而系统不会通知任何人。没有这份登记，用户看到的只是「过几天它又自己回来了」。
     * 有了它，打开应用详情时就能对照真实状态，发现被重置就提示重写。
     */
    fun xmlRevoked(c: Context): MutableSet<String> = getSet(c, K_XML_REVOKED)

    private fun saveXmlRevoked(c: Context, set: Set<String>) = putSet(c, K_XML_REVOKED, set)

    /** 这个应用下登记过的权限名 */
    fun xmlRevokedOf(c: Context, pkg: String): List<String> =
        xmlRevoked(c).filter { it.startsWith(pkg + SEP) }.map { it.substringAfter(SEP) }

    fun addXmlRevoked(c: Context, pkg: String, perm: String) {
        val set = xmlRevoked(c)
        if (set.add(pkg + SEP + perm)) saveXmlRevoked(c, set)
    }

    fun removeXmlRevoked(c: Context, pkg: String, perm: String) {
        val set = xmlRevoked(c)
        if (set.remove(pkg + SEP + perm)) saveXmlRevoked(c, set)
    }

    /** 卸载时清掉这个应用的登记，免得包名被别的应用复用时提示乱弹 */
    fun clearXmlRevokedOf(c: Context, pkg: String) {
        val set = xmlRevoked(c)
        val keep = set.filter { !it.startsWith(pkg + SEP) }
        if (keep.size != set.size) saveXmlRevoked(c, keep.toSet())
    }
}
