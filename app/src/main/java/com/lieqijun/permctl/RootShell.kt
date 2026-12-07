package com.lieqijun.permctl

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * root 命令执行器（从 GcmWatch 移植，去掉了 mount namespace 那层包装）。
 *
 * 这里跑的都是 `pm` / `cmd appops` 这类 binder 调用，跟文件系统命名空间无关，
 * 所以不需要 nsenter —— 少一次探测、少一层 shell 嵌套，命令更短、出错面更小。
 *
 * 两条路：
 *  1) 常驻会话（首选）：开一个常驻 root shell，命令写进 stdin，用哨兵行取回退出码。
 *     批量改几十个应用的权限时，单条命令的成本从「一次进程创建」降到「一次管道写入」。
 *  2) 一次性 su（兜底）：会话建不起来或中途废掉时，fork `su -c` 跑完即走。
 *
 * 会话一旦异常（su 被收回、shell 退出、命令超时）立刻作废，后续全部退回一次性 su，
 * 不会因为优化把功能搞坏。
 */
object RootShell {

    /** su 二进制不存在 */
    const val EXIT_NO_BINARY = -2

    /** 命令超时 */
    const val EXIT_TIMEOUT = -1

    /** su 的常见位置；Magisk / KernelSU / APatch / 系统自带 */
    private val SU_CANDIDATES = arrayOf(
        "su",
        "/system/bin/su",
        "/debug_ramdisk/su",
        "/system/xbin/su",
        "/sbin/su",
        "/data/adb/magisk/su",
        "/data/adb/ap/bin/su",
        "/data/adb/ksu/bin/su"
    )

    /** 首次授权要等用户在弹窗里点「允许」，所以不能太短 */
    private const val TIMEOUT_SEC = 40L

    /** 会话里跑的都是毫秒到秒级命令，超时说明 shell 已经废了 */
    private const val SESSION_TIMEOUT_SEC = 25L

    private val LF = byteArrayOf('\n'.code.toByte())

    /** 哨兵前缀：带随机量，命令输出几乎不可能撞上 */
    private val MARK = "@@PMCTL" + System.nanoTime().toString(16) + "@@"

    class Result(code: Int, out: ByteArray?, err: String?) {
        val code: Int = code
        val out: ByteArray = out ?: ByteArray(0)
        val err: String = err ?: ""
        val ok: Boolean get() = code == 0
        fun text(): String = String(out, StandardCharsets.UTF_8)
    }

    // ---------------- 对外入口 ----------------

    /** 执行一条 root 命令。会话可用走会话，否则走一次性 su。 */
    fun run(cmd: String): Result {
        val s = session()
        if (s != null) {
            val r = s.exec(cmd)
            if (r != null) return r
            // 会话在这一刻废了：作废它，下面用一次性 su 把这条命令重跑一遍
            dropSession()
        }
        return execRaw(cmd)
    }

    /** 快速判断 root 是否可用 */
    fun available(): Boolean {
        val r = run("id")
        return r.ok && r.text().contains("uid=0")
    }

    /** 诊断用：当前走的是常驻会话还是一次性 su */
    fun mode(): String = if (session() != null) "常驻 shell" else "一次性 su"

    // ---------------- 一次性 su ----------------

    private fun execRaw(cmd: String): Result {
        var last: Result? = null
        for (bin in SU_CANDIDATES) {
            val r = runOnce(bin, cmd)
            if (r.code != EXIT_NO_BINARY) return r
            last = r
        }
        // 所有绝对路径都 exec 失败：可能是本进程的 PATH 里看不到 su（Magisk 的 DenyList 会这样）。
        // 再借 sh 找一次，sh 有自己的 PATH。
        val viaSh = runOnce("/system/bin/sh", "su -c " + sq(cmd))
        if (viaSh.code != EXIT_NO_BINARY && viaSh.code != 127) return viaSh
        return last ?: Result(EXIT_NO_BINARY, ByteArray(0), "su not found")
    }

    /** 单引号包裹，内部单引号按 shell 规则转义 */
    private fun sq(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun runOnce(binary: String, cmd: String): Result {
        var proc: Process? = null
        try {
            val pb = ProcessBuilder(binary, "-c", cmd)
            pb.redirectErrorStream(false)
            val p = pb.start()
            proc = p

            // 两个流都必须各自起线程抽干：
            // 如果在调用线程里 drain stdout，进程一旦卡住这里就永远阻塞，
            // 下面的 waitFor(TIMEOUT) 根本没机会执行 —— 超时形同虚设。
            val errBuf = ByteArrayOutputStream()
            val outBuf = ByteArrayOutputStream()
            val errThread = Thread { drain(p.errorStream, errBuf) }
            errThread.isDaemon = true
            errThread.start()
            val outThread = Thread { drain(p.inputStream, outBuf) }
            outThread.isDaemon = true
            outThread.start()

            if (!p.waitFor(TIMEOUT_SEC, TimeUnit.SECONDS)) {
                try { p.destroy() } catch (_: Throwable) { }
                return Result(EXIT_TIMEOUT, outBuf.toByteArray(), "timeout")
            }
            joinQuietly(outThread, 1500)
            joinQuietly(errThread, 1500)
            return Result(
                p.exitValue(),
                outBuf.toByteArray(),
                String(errBuf.toByteArray(), StandardCharsets.UTF_8)
            )
        } catch (e: IOException) {
            return Result(EXIT_NO_BINARY, ByteArray(0), e.toString())
        } catch (t: Throwable) {
            return Result(-1, ByteArray(0), t.toString())
        } finally {
            try { proc?.destroy() } catch (_: Throwable) { }
        }
    }

    private fun joinQuietly(t: Thread, ms: Long) {
        try {
            t.join(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun drain(input: InputStream, out: ByteArrayOutputStream) {
        val buf = ByteArray(8192)
        try {
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        } catch (_: Throwable) {
        }
    }

    // ---------------- 常驻会话 ----------------

    /** 会话建不起来过就不再重试，避免每条命令都白等一次授权超时 */
    @Volatile
    private var sessionBroken = false

    @Volatile
    private var session: Session? = null

    private val SESSION_LOCK = Any()

    private fun session(): Session? {
        if (sessionBroken) return null
        val cur = session
        if (cur != null && !cur.dead) return cur
        synchronized(SESSION_LOCK) {
            if (sessionBroken) return null
            val again = session
            if (again != null && !again.dead) return again
            val fresh = openSession()
            if (fresh == null) {
                sessionBroken = true
                return null
            }
            session = fresh
            return fresh
        }
    }

    private fun dropSession() {
        synchronized(SESSION_LOCK) {
            session?.kill()
            session = null
        }
    }

    /**
     * 允许重新尝试建立常驻会话。
     *
     * [sessionBroken] 一旦置位就再也不会自己清掉 —— 这是有意的（否则每条命令都要
     * 白等一次授权超时），但漏了一条：**第一次启动时用户还没在 su 弹窗里点允许**，
     * 会话建不起来、标记被置位；之后用户点「重试」并真的授权了，`available()` 靠
     * 一次性 su 也能返回 true，可所有命令从此都走一次性 su —— 每条命令一次进程创建，
     * 顶栏还一直显示「一次性 su」。这里给一个显式复位入口，重试时调一次。
     */
    fun reset() {
        synchronized(SESSION_LOCK) {
            sessionBroken = false
            session?.kill()
            session = null
        }
    }

    /** 建会话：用 `id` 探一次，既验证 su 真的给了 uid=0，也验证 shell 读不读 stdin */
    private fun openSession(): Session? {
        for (bin in SU_CANDIDATES) {
            val s = startSession(bin) ?: continue
            val probe = s.exec("id")
            if (probe != null && probe.ok && probe.text().contains("uid=0")) return s
            s.kill()
            // 进程能起来说明这个路径上**确实有 su**，只是这次没给 root（用户点了拒绝、
            // 或者授权还没生效）。剩下的候选路径指向的是同一个 su，再试一遍只会
            // 再弹一次授权框 —— 首次启动就变成连着弹八次，还会拖住启动。
            // 直接停在这里，让上层退回一次性 su（那条路遇到「有 su 但被拒」会立刻返回）。
            return null
        }
        return null
    }

    private fun startSession(bin: String): Session? {
        return try {
            val pb = ProcessBuilder(bin, "-c", "/system/bin/sh")
            // stderr 并进 stdout：会话是按「命令 + 哨兵行」切分的，另开一路 stderr
            // 就没法把它算到哪条命令头上 —— 以前的写法干脆整路丢掉，于是
            // `appops set` 的 "Unknown operation"、`cp`/`mv` 的失败原因全部消失，
            // 上层只能看到「退出码 0」，把失败当成成功。合并之后这些字都在
            // Result.text() 里，判据才立得住。
            pb.redirectErrorStream(true)
            val s = Session(pb.start())
            s.start()
            s
        } catch (_: IOException) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 会话输出缓冲。
     *
     * 以前这里是 ByteArrayOutputStream + 每轮 `toByteArray()` 全量复制：
     * 读线程每凑够 8KB 就唤醒一次等待方，等待方每次把已有内容整份复制一遍、
     * 再从第 0 字节开始找哨兵 —— 一次 `dumpsys package` 有四五 MB，
     * 光拷贝量就是 GB 级（640 轮 × 平均 2.5MB），查找又是 O(n²)。
     * 现在改成原地查找 + 只切出命令输出那一段，复制量降到 O(输出长度)。
     */
    private class Buf {

        var data = ByteArray(16 * 1024)
            private set
        var size = 0
            private set

        fun append(src: ByteArray, off: Int, len: Int) {
            ensure(size + len)
            System.arraycopy(src, off, data, size, len)
            size += len
        }

        private fun ensure(cap: Int) {
            if (cap <= data.size) return
            // 翻倍扩容：一次全量 dumpsys 只会扩容十来次，总拷贝量是 2n 量级
            var n = data.size
            while (n < cap) n = n shl 1
            data = data.copyOf(n)
        }

        fun indexOf(needle: ByteArray, from: Int): Int {
            if (needle.isEmpty()) return -1
            val last = size - needle.size
            var i = if (from < 0) 0 else from
            while (i <= last) {
                if (data[i] == needle[0]) {
                    var j = 1
                    while (j < needle.size && data[i + j] == needle[j]) j++
                    if (j == needle.size) return i
                }
                i++
            }
            return -1
        }

        /** 切出 [from, to) 的副本 */
        fun slice(from: Int, to: Int): ByteArray {
            if (to <= from || from < 0) return ByteArray(0)
            return data.copyOfRange(from, minOf(to, size))
        }

        /** 丢掉前 n 字节（原地左移，不重新分配） */
        fun drop(n: Int) {
            if (n <= 0) return
            if (n >= size) {
                size = 0
                return
            }
            System.arraycopy(data, n, data, 0, size - n)
            size -= n
        }
    }

    /** 常驻 root shell：一条命令 = 往 stdin 写一行 + 等哨兵行 */
    private class Session(private val process: Process) {

        private val lock = ReentrantLock()
        private val cond = lock.newCondition()
        private val out = Buf()

        @Volatile
        var dead = false
            private set

        private var seq = 0L

        fun start() {
            val reader = Thread({
                val buf = ByteArray(8192)
                try {
                    val input = process.inputStream
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        lock.withLock {
                            out.append(buf, 0, n)
                            cond.signalAll()
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    lock.withLock {
                        dead = true
                        cond.signalAll()
                    }
                }
            }, "permctl-root-reader")
            reader.isDaemon = true
            reader.start()

            // stderr 已经在 startSession 里并进 stdout，这里不再单开一路：
            // 留着一个「永远读不到东西」的线程只会让人以为错误信息是被丢在这一层
        }

        /** 返回 null 表示会话已废，调用方应退回一次性 su */
        fun exec(cmd: String): Result? = lock.withLock {
            if (dead) return null
            val mark = MARK + (++seq) + "@@"

            try {
                val os: OutputStream = process.outputStream
                // 命令 + 一行哨兵。printf 前的 \n 保证哨兵独占一行，
                // 即使上一条命令的输出没有换行结尾也不会粘在一起。
                os.write(
                    (cmd + "\nprintf '\\n" + mark + " %s\\n' \"$?\"\n")
                        .toByteArray(StandardCharsets.UTF_8)
                )
                os.flush()
            } catch (_: Throwable) {
                kill()
                return null
            }

            val head = ("\n" + mark).toByteArray(StandardCharsets.UTF_8)
            val deadline = System.currentTimeMillis() + SESSION_TIMEOUT_SEC * 1000L
            // 已经确认过没有完整匹配的位置不用重扫。几 MB 输出时，「每轮都从 0 开始」
            // 是平方级的浪费，而缓冲区每次只长 8KB，绝大多数轮次其实一秒都不用重看。
            var scanFrom = 0
            while (true) {
                if (dead) return null
                val at = out.indexOf(head, scanFrom)
                if (at >= 0) {
                    val tail = out.indexOf(LF, at + head.size)
                    if (tail >= 0) {
                        val code = parseInt(
                            String(out.slice(at + head.size, tail), StandardCharsets.UTF_8)
                        )
                        val data = out.slice(0, at)
                        out.drop(tail + 1)
                        return Result(code, data, "")
                    }
                }
                // 一个完整匹配至少还要 head.size 字节，从这之后开始才有意义
                val resume = out.size - head.size + 1
                if (resume > scanFrom) scanFrom = resume
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) {
                    // 命令卡住了：会话已经被污染，直接作废
                    kill()
                    return Result(EXIT_TIMEOUT, ByteArray(0), "timeout")
                }
                try {
                    cond.await(minOf(left, 250L), TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    kill()
                    return null
                }
            }
            null
        }

        fun kill() {
            dead = true
            try { process.destroy() } catch (_: Throwable) { }
            lock.withLock { cond.signalAll() }
        }
    }

    // ---------------- 工具 ----------------

    private fun parseInt(s: String?): Int {
        val t = s?.trim() ?: return 0
        if (t.isEmpty()) return 0
        return try { t.toInt() } catch (_: NumberFormatException) { -1 }
    }
}
