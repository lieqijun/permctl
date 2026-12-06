package com.lieqijun.permctl

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 新装应用。
 *
 * PACKAGE_ADDED 属于豁免隐式广播限制的那一批，manifest 注册就能收到，
 * 不用常驻服务、不用开机自启 —— 整个 app 零常驻、零通知。
 *
 * 两个必须处理的坑：
 *  - EXTRA_REPLACING = true 是「应用更新」，不是新装。这里必须直接返回，
 *    否则每次更新都把用户手动给的权限撤一遍，应用全废。
 *  - onReceive 返回后进程随时可能被回收，所以要 goAsync 把存活期延到规则跑完。
 */
class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_PACKAGE_ADDED) return
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return

        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg.isEmpty() || pkg == context.packageName) return

        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                Policy.applyNew(app, pkg)
            } catch (_: Throwable) {
            } finally {
                try {
                    pending.finish()
                } catch (_: Throwable) {
                }
            }
        }, "permctl-install").start()
    }
}
