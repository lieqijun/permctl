package com.lieqijun.permctl

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController

/**
 * 边到边（edge-to-edge）适配。
 *
 * targetSdk >= 35 之后系统强制边到边：窗口会画到状态栏和导航栏底下，
 * `setDecorFitsSystemWindows(true)` 被忽略，原来的 ActionBar 也会被状态栏压住。
 * 所以这个 app 改成 NoActionBar + 自绘顶栏（顺带把「重新读取」摆到明面上），
 * 由这里做两件事：
 *
 *  1. 状态栏的高度补到顶栏的 padding 上 —— 顶栏的底色照样铺到状态栏底下，
 *     文字不会被时间/信号图标压住；
 *  2. 底部补上导航栏（以及弹出键盘时输入法）的高度，最后一行不会被挡住。
 *
 * Android 10 及以下没有强制边到边，保持系统默认，什么都不做。
 */
object Edge {

    fun setup(a: Activity, root: View, topBar: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return

        val w = a.window
        w.setDecorFitsSystemWindows(false)

        // Android 15 起这两个属性由系统接管（一律透明）；30~34 上还得自己设，
        // 否则状态栏会盖一层主题色，顶栏和它接不上。
        @Suppress("DEPRECATION")
        run {
            w.statusBarColor = android.graphics.Color.TRANSPARENT
            w.navigationBarColor = android.graphics.Color.TRANSPARENT
        }

        // 浅色主题配深色图标，深色主题配浅色图标
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val night = (a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        w.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light)

        // 记下布局里写死的 padding，每次 insets 变化都从这份基准重新算，
        // 不然重复回调会把 padding 越加越大
        val rootL = root.paddingLeft
        val rootT = root.paddingTop
        val rootR = root.paddingRight
        val rootB = root.paddingBottom
        val barL = topBar.paddingLeft
        val barT = topBar.paddingTop
        val barR = topBar.paddingRight
        val barB = topBar.paddingBottom

        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsets.Type.ime()).bottom

            topBar.setPadding(barL, barT + bars.top, barR, barB)
            v.setPadding(
                rootL + bars.left,
                rootT,
                rootR + bars.right,
                rootB + maxOf(bars.bottom, ime)
            )
            insets
        }
        root.requestApplyInsets()
    }
}
