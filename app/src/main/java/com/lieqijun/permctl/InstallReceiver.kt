package com.lieqijun.permctl

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 新装 / 卸载应用。
 *
 * PACKAGE_ADDED 属于豁免隐式广播限制的那一批，manifest 注册就能收到，
 * 不用常驻服务、不用开机自启 —— 整个 app 零常驻、零通知。
 *
 * 三个必须处理的坑：
 *  - EXTRA_REPLACING = true 是「应用更新」，不是新装。这里必须直接返回，
 *    否则每次更新都把用户手动给的权限撤一遍，应用全废。卸载广播同理。
 *  - 卸载后要把包名从 known 里删掉。留着的话「卸载 → 重装」会被当成
 *    「这个包已经套过规则」直接跳过，新装规则一条都不生效 ——
 *    用户看到的就是「规则时灵时不灵」。
 *  - onReceive 返回后进程随时可能被回收，所以要 goAsync 把存活期延到规则跑完。
 */
class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return

        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg.isEmpty() || pkg == context.packageName) return

        val app = context.applicationContext
        when (intent.action) {
            Intent.ACTION_PACKAGE_ADDED -> {
                val pending = goAsync()
                Thread({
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

            // FULLY_REMOVED 之后还会来一个 REMOVED（顺序不一定），删两次无副作用
            Intent.ACTION_PACKAGE_FULLY_REMOVED, Intent.ACTION_PACKAGE_REMOVED -> {
                try {
                    Store.removeKnown(app, pkg)
                    // 卸干净了就别再留着「这条安装时权限被我撤过」的登记：
                    // 包名可能被别的应用复用，留着只会在新应用详情里弹无意义的提示
                    Store.clearXmlRevokedOf(app, pkg)
                } catch (_: Throwable) {
                }
            }
        }
    }
}
