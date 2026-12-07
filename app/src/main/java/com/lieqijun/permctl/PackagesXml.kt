package com.lieqijun.permctl

import android.content.Context
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File

/**
 * 直接改 `/data/system/packages.xml` 里的「安装时授予」记录。
 *
 * 为什么非要有这条路：普通权限（normal，例如读取网络状态、修改音频设置、震动）
 * 在安装那一刻就授予了，没有运行时开关 —— `pm grant/revoke` 会回一句
 * "not a changeable permission type"，`cmd appops` 也找不到对应 op。
 * 系统里唯一记着「给没给」的地方，就是这个包下面的 `<perms>` 块：
 *
 *     <perms>
 *       <item name="android.permission.ACCESS_NETWORK_STATE" granted="true" flags="0" />
 *     </perms>
 *
 * 把这一个属性改成 false，再让 PackageManagerService 重新读一次文件
 * （重启手机，或软重启框架），权限就真的没了。`dumpsys package` 里也会跟着消失。
 *
 * 三条硬约束决定了这段代码为什么写得这么啰嗦：
 *
 *  1. **只改值，不动结构**。文件解析失败 = PMS 认为整份包信息损坏，所有应用的
 *     权限记录一起丢。所以这里一个字节都不新增/删除，只把 `granted="true"` 换成
 *     `granted="false"`（长度正好差 1），改完先做 XML 解析校验、再核对 `<package>`
 *     数量没变，全过才写盘。
 *  2. **整文件原子替换**。系统随时会把这个文件整体重写（任何安装、卸载、改权限
 *     都会），在原文件上做局部修补等于给自己埋雷。所以先写到临时文件、
 *     把 owner/mode/SELinux 标签对齐，再 `mv` 原子替换。
 *  3. **系统只会重算，不会记住**。应用升级或重装时 PMS 按权限等级重新授予，
 *     手改的 false 会被覆盖 —— 这不是 bug，是设计。所以改过的条目要登记
 *     （[Store.xmlRevoked]），下次打开这个应用时对照真实状态，发现又变回授予了
 *     就提示重写。
 *
 * 编码上刻意用 ISO-8859-1 读写：它跟字节一一对应，非 ASCII 内容（应用名里的中文、
 * 路径里的怪字符）都能原样进出。用 UTF-8 解码会把非法字节换成 U+FFFD，那才是
 * 真的把系统文件写坏。
 */
object PackagesXml {

    private const val FILE = "/data/system/packages.xml"

    /** 备份目录。放 /data/local/tmp：root 可读写，不占用户分区配额，重启不清 */
    private const val DIR = "/data/local/tmp/permctl"
    private const val BAK = "$DIR/packages.xml.bak"

    /** 包名 / 权限名只允许这些字符，避免把奇怪的东西拼进 shell 命令 */
    private val SAFE = Regex("^[A-Za-z0-9_.]+$")

    class Res(val ok: Boolean, val msg: String)

    /** [probe] 的结果：文件里写着「已授予」 */
    const val ST_GRANTED = 1

    /** [probe] 的结果：文件里写着「未授予」 */
    const val ST_REVOKED = 0

    /** [probe] 的结果：这个包的 `<perms>` 里根本没有这条记录，翻不了 */
    const val ST_MISSING = -1

    /** [probe] 的结果：读不到文件 */
    const val ST_ERROR = -2

    fun backupPath(): String = BAK

    /**
     * 这条记录在 packages.xml 里长什么样。
     *
     * 必须先探再给按钮：这个包的 `<perms>` 里有的权限有记录、有的没有
     * （系统按包属性/共享 uid 直接给的常常不落记录），没记录就没得翻 ——
     * 不探就直接给「写入撤销」，用户点下去只会收到一句「找不到记录」。
     */
    fun probe(pkg: String, perm: String): Int {
        if (!SAFE.matches(pkg) || !SAFE.matches(perm)) return ST_ERROR
        val r = RootShell.run("cat $FILE")
        if (!r.ok || r.out.isEmpty()) return ST_ERROR
        val text = String(r.out, Charsets.ISO_8859_1)
        val span = itemSpan(text, pkg, perm) ?: return ST_MISSING
        return when (attr(text.substring(span[0], span[1]), "granted")) {
            "true" -> ST_GRANTED
            "false" -> ST_REVOKED
            else -> ST_MISSING
        }
    }

    /**
     * 把 [pkg] 的 [perm] 记录改成「授予 / 未授予」。
     *
     * 返回 ok=true 只代表**文件写进去了**，不代表已经生效 —— 生效要等系统重读。
     */
    fun setGranted(ctx: Context, pkg: String, perm: String, want: Boolean): Res {
        if (!SAFE.matches(pkg) || !SAFE.matches(perm)) return Res(false, "包名或权限名不合法")

        val r = RootShell.run("cat $FILE")
        if (!r.ok || r.out.isEmpty()) {
            val why = r.err.ifEmpty { "输出为空" }
            return Res(false, "读不到 $FILE（$why）")
        }
        val old = r.out
        val text = String(old, Charsets.ISO_8859_1)

        val short = perm.removePrefix("android.permission.")
        val flipped = flip(text, pkg, perm, want)
        if (flipped == null) {
            return Res(false, "packages.xml 里没有「$short」在 $pkg 名下的授予记录")
        }
        if (flipped == text) {
            return Res(false, "本来就是「${if (want) "授予" else "未授予"}」，不用改")
        }

        val bytes = flipped.toByteArray(Charsets.ISO_8859_1)
        // 长度只该差 1：true→false +1，false→true -1。差得更多说明动到了别处，直接放弃
        val delta = bytes.size - old.size
        if (delta != 1 && delta != -1) {
            return Res(false, "校验失败：文件长度变化 $delta 字节（应为 ±1），已放弃写入")
        }
        if (countPackages(bytes) != countPackages(old)) {
            return Res(false, "校验失败：<package> 数量对不上，已放弃写入")
        }
        if (parses(old) && !parses(bytes)) {
            return Res(false, "校验失败：改完的 XML 解析不过，已放弃写入")
        }

        val tmp = File(ctx.cacheDir, "packages.xml.new")
        try {
            tmp.writeBytes(bytes)
        } catch (e: Throwable) {
            return Res(false, "写临时文件失败：${e.message}")
        }

        // cp 到同目录 → 对齐 owner/mode/SELinux 标签 → mv 原子替换。
        // restorecon 按 file_contexts 还原标签；个别 ROM 没这个命令就退回 chcon。
        val q = "'" + tmp.absolutePath.replace("'", "'\\''") + "'"
        val cmd = "mkdir -p $DIR && cp -f $FILE $BAK && " +
            "cp -f $q $FILE.pmctl && chown system:system $FILE.pmctl && chmod 660 $FILE.pmctl && " +
            "(restorecon $FILE.pmctl >/dev/null 2>&1 || chcon u:object_r:system_data_file:s0 $FILE.pmctl) && " +
            "mv -f $FILE.pmctl $FILE"
        val w = RootShell.run(cmd)
        if (!w.ok) {
            RootShell.run("rm -f $FILE.pmctl")
            val why = (w.err.ifEmpty { w.text() }).trim().take(200)
            return Res(false, "写入失败，系统文件未改动：$why")
        }

        // 回读确认。系统有可能在这一瞬间刚好把文件整体重写过
        val back = RootShell.run("cat $FILE")
        if (!back.ok || back.out.isEmpty()) return Res(true, "已写入（回读失败，重启后看实际状态）")
        val now = String(back.out, Charsets.ISO_8859_1)
        val after = flip(now, pkg, perm, want)
        if (after == null) return Res(true, "已写入（回读没找到这条记录，重启后看实际状态）")
        if (after != now) return Res(true, "已写入，但回读到还是旧值（可能被系统改写回去了）")
        return Res(true, "已写入")
    }

    // ---------------- 纯文本处理 ----------------

    /**
     * 只翻这一个属性。找不到包 / 找不到这条 item / 属性缺失都返回 null。
     *
     * 三个容易出错的地方，都在这里挡掉了：
     *  - `<updated-package>` 里也有同名包、同名 item，但它不是权威记录，不能改；
     *  - `com.example.app` 是 `com.example.app2` 的前缀，必须按引号闭合精确匹配；
     *  - `<perms>` 可能写成单行（`<perms><item …/></perms>`），所以不能按行扫。
     */
    private fun flip(text: String, pkg: String, perm: String, want: Boolean): String? {
        val span = itemSpan(text, pkg, perm) ?: return null
        val tag = text.substring(span[0], span[1])
        val g = attr(tag, "granted") ?: return null
        val v = if (want) "true" else "false"
        if (g == v) return text
        val newTag = tag.replaceFirst(Regex("granted=\"(true|false)\""), "granted=\"$v\"")
        if (newTag == tag) return null
        return text.substring(0, span[0]) + newTag + text.substring(span[1])
    }

    /** 定位 `<item name="perm" …>` 这一个标签在全文里的 [起, 止) 区间 */
    private fun itemSpan(text: String, pkg: String, perm: String): IntArray? {
        val ps = packageStart(text, pkg) ?: return null
        val pe = text.indexOf("</package>", ps)
        if (pe < 0) return null
        val a = text.indexOf("<perms>", ps)
        if (a < 0 || a > pe) return null
        val b = text.indexOf("</perms>", a)
        if (b < 0 || b > pe) return null

        var i = a
        while (true) {
            val s = text.indexOf("<item", i)
            if (s < 0 || s >= b) return null
            val e = text.indexOf('>', s)
            if (e < 0 || e > b) return null
            if (attr(text.substring(s, e + 1), "name") == perm) return intArrayOf(s, e + 1)
            i = e + 1
        }
    }

    /** `<package name="xxx"` 这条开始标签的下标。跳过 `<updated-package>` */
    private fun packageStart(text: String, pkg: String): Int? {
        var i = 0
        while (true) {
            val s = text.indexOf("<package ", i)
            if (s < 0) return null
            val e = text.indexOf('>', s)
            if (e < 0) return null
            val tag = text.substring(s, e + 1)
            if (attr(tag, "name") == pkg) {
                // `<package … />` 是自闭合的空记录（没有 <perms> 子块）。这时往下找
                // `<perms>` 会落到**后一个包**的块里，把别人的记录改了 —— 宁可不改。
                return if (tag.trimEnd().endsWith("/>")) null else s
            }
            i = e + 1
        }
    }

    /** 从一个开始标签里取属性值。要求属性名前面是空白，免得匹配到值里的 `name=` */
    private fun attr(tag: String, name: String): String? {
        val m = Regex("(?:^|\\s)" + name + "\\s*=\\s*\"([^\"]*)\"").find(tag) ?: return null
        return m.groupValues[1]
    }

    /** 结构校验用：数一数有几个包 */
    private fun countPackages(b: ByteArray): Int {
        val needle = "<package ".toByteArray(Charsets.ISO_8859_1)
        var n = 0
        var i = 0
        while (i <= b.size - needle.size) {
            var j = 0
            while (j < needle.size && b[i + j] == needle[j]) j++
            if (j == needle.size) {
                n++
                i += needle.size
            } else {
                i++
            }
        }
        return n
    }

    /** XML 本身能不能解析。解析不过的文件写进去 = 整份权限记录丢失 */
    private fun parses(b: ByteArray): Boolean = try {
        val p: XmlPullParser = Xml.newPullParser()
        p.setInput(ByteArrayInputStream(b), "UTF-8")
        var guard = 0
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (++guard > 4_000_000) break
        }
        true
    } catch (_: Throwable) {
        false
    }
}
