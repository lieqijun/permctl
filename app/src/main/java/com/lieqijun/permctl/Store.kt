package com.lieqijun.permctl

import android.content.Context
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本地存储：全部塞 SharedPreferences。
 *
 * 规则、日志、已知包名、白名单都是几百条量级，建个 Room 反而是负担。
 * 包名不可能含换行，所以集合直接按 '\n' 拼串存。
 */
object Store {

    private const val NAME = "permctl"
    private const val K_RULES = "rules"
    private const val K_LOGS = "logs"
    private const val K_KNOWN = "known"
    private const val K_WL = "whitelist"
    private const val K_SEEDED = "seeded"
    private const val K_SHOW_SYS = "show_sys"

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

    // ---------------- 日志 ----------------

    fun log(c: Context, text: String) {
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = "$stamp  $text"
        try {
            val old = JSONArray(p(c).getString(K_LOGS, "[]"))
            val out = JSONArray()
            out.put(line)
            for (i in 0 until minOf(old.length(), 499)) {
                out.put(old.optString(i))
            }
            p(c).edit().putString(K_LOGS, out.toString()).apply()
        } catch (_: Throwable) {
        }
    }

    fun logs(c: Context): List<String> {
        val raw = p(c).getString(K_LOGS, "[]") ?: "[]"
        val out = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) out.add(arr.optString(i))
        } catch (_: Throwable) {
        }
        return out
    }

    fun clearLogs(c: Context) {
        p(c).edit().putString(K_LOGS, "[]").apply()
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
}
