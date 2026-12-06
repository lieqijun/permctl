package com.lieqijun.permctl

/**
 * 权限 / AppOps 的中文目录。
 *
 * Android 自己不带中文名（`android.permission.CAMERA` 就是它给的全部信息），
 * 所以这张表是这个 app 的主要「资产」—— 界面上一律显示中文，查不到才退回原始名。
 *
 * 用竖线分隔的文本表而不是几十个构造函数调用：加一行就多一个条目，不容易写错括号。
 */
object Catalog {

    class Perm(val name: String, val label: String, val group: String)
    class Op(val name: String, val label: String, val group: String)

    private const val PREFIX = "android.permission."

    private val PERM_TABLE = """
位置|ACCESS_FINE_LOCATION|精确位置
位置|ACCESS_COARSE_LOCATION|大致位置
位置|ACCESS_BACKGROUND_LOCATION|后台位置
位置|ACCESS_MEDIA_LOCATION|照片位置信息
相机与麦克风|CAMERA|相机
相机与麦克风|RECORD_AUDIO|麦克风
相机与麦克风|MODIFY_AUDIO_SETTINGS|修改音频设置
相机与麦克风|CAPTURE_AUDIO_OUTPUT|录制内部音频
通讯录与通话|READ_CONTACTS|读取联系人
通讯录与通话|WRITE_CONTACTS|修改联系人
通讯录与通话|GET_ACCOUNTS|读取账户
通讯录与通话|READ_CALL_LOG|读取通话记录
通讯录与通话|WRITE_CALL_LOG|修改通话记录
通讯录与通话|CALL_PHONE|拨打电话
通讯录与通话|ANSWER_PHONE_CALLS|接听电话
通讯录与通话|READ_PHONE_STATE|读取电话状态
通讯录与通话|READ_PHONE_NUMBERS|读取本机号码
通讯录与通话|PROCESS_OUTGOING_CALLS|监听拨出电话
通讯录与通话|ADD_VOICEMAIL|添加语音信箱
通讯录与通话|USE_SIP|使用网络电话
短信|READ_SMS|读取短信
短信|SEND_SMS|发送短信
短信|RECEIVE_SMS|接收短信
短信|RECEIVE_MMS|接收彩信
短信|RECEIVE_WAP_PUSH|接收 WAP 推送
存储与媒体|READ_EXTERNAL_STORAGE|读取存储
存储与媒体|WRITE_EXTERNAL_STORAGE|修改存储
存储与媒体|READ_MEDIA_IMAGES|读取图片
存储与媒体|READ_MEDIA_VIDEO|读取视频
存储与媒体|READ_MEDIA_AUDIO|读取音频
存储与媒体|READ_MEDIA_VISUAL_USER_SELECTED|读取选中的图片和视频
存储与媒体|MANAGE_EXTERNAL_STORAGE|管理全部文件
日历|READ_CALENDAR|读取日历
日历|WRITE_CALENDAR|修改日历
身体与活动|BODY_SENSORS|身体传感器
身体与活动|BODY_SENSORS_BACKGROUND|后台身体传感器
身体与活动|ACTIVITY_RECOGNITION|活动识别
身体与活动|HIGH_SAMPLING_RATE_SENSORS|高频传感器
通知|POST_NOTIFICATIONS|发送通知
蓝牙与近场|BLUETOOTH_CONNECT|连接蓝牙设备
蓝牙与近场|BLUETOOTH_SCAN|扫描蓝牙设备
蓝牙与近场|BLUETOOTH_ADVERTISE|蓝牙广播
蓝牙与近场|NEARBY_WIFI_DEVICES|附近 Wi-Fi 设备
蓝牙与近场|UWB_RANGING|超宽带测距
蓝牙与近场|NFC|近场通信
系统与特殊|SYSTEM_ALERT_WINDOW|悬浮窗
系统与特殊|WRITE_SETTINGS|修改系统设置
系统与特殊|PACKAGE_USAGE_STATS|使用情况访问
系统与特殊|REQUEST_INSTALL_PACKAGES|安装未知应用
系统与特殊|REQUEST_DELETE_PACKAGES|请求卸载应用
系统与特殊|QUERY_ALL_PACKAGES|查看已安装应用
系统与特殊|BIND_NOTIFICATION_LISTENER_SERVICE|通知使用权
系统与特殊|BIND_ACCESSIBILITY_SERVICE|无障碍服务
系统与特殊|READ_LOGS|读取系统日志
系统与特殊|DUMP|转储系统信息
系统与特殊|WRITE_SECURE_SETTINGS|修改安全设置
系统与特殊|USE_BIOMETRIC|生物识别
系统与特殊|USE_FINGERPRINT|指纹识别
系统与特殊|SCHEDULE_EXACT_ALARM|精确定时
系统与特殊|USE_EXACT_ALARM|精确定时（免申请）
系统与特殊|WAKE_LOCK|阻止休眠
系统与特殊|VIBRATE|振动
系统与特殊|FOREGROUND_SERVICE|前台服务
系统与特殊|RECEIVE_BOOT_COMPLETED|开机自启
系统与特殊|INTERNET|访问网络
系统与特殊|ACCESS_NETWORK_STATE|读取网络状态
""".trimIndent()

    private val OP_TABLE = """
位置|FINE_LOCATION|精确位置
位置|COARSE_LOCATION|大致位置
位置|MONITOR_LOCATION|监视位置
位置|MONITOR_HIGH_POWER_LOCATION|高耗电位置监视
位置|MOCK_LOCATION|模拟位置
相机与麦克风|CAMERA|相机
相机与麦克风|RECORD_AUDIO|麦克风
相机与麦克风|PLAY_AUDIO|播放音频
相机与麦克风|TAKE_AUDIO_FOCUS|获取音频焦点
相机与麦克风|TAKE_MEDIA_BUTTONS|接管媒体按键
相机与麦克风|MUTE_MICROPHONE|静音麦克风
相机与麦克风|PHONE_CALL_MICROPHONE|通话麦克风
相机与麦克风|PHONE_CALL_CAMERA|通话摄像头
隐私读取|READ_CLIPBOARD|读取剪贴板
隐私读取|WRITE_CLIPBOARD|写入剪贴板
隐私读取|READ_CONTACTS|读取联系人
隐私读取|WRITE_CONTACTS|修改联系人
隐私读取|READ_CALL_LOG|读取通话记录
隐私读取|WRITE_CALL_LOG|修改通话记录
隐私读取|READ_CALENDAR|读取日历
隐私读取|WRITE_CALENDAR|修改日历
隐私读取|READ_SMS|读取短信
隐私读取|SEND_SMS|发送短信
隐私读取|RECEIVE_SMS|接收短信
隐私读取|RECEIVE_MMS|接收彩信
隐私读取|RECEIVE_WAP_PUSH|接收 WAP 推送
隐私读取|READ_PHONE_STATE|读取电话状态
隐私读取|READ_PHONE_NUMBERS|读取本机号码
隐私读取|READ_ICC_SMS|读取 SIM 短信
隐私读取|WRITE_ICC_SMS|写入 SIM 短信
隐私读取|BODY_SENSORS|身体传感器
隐私读取|ACTIVITY_RECOGNITION|活动识别
隐私读取|READ_DEVICE_IDENTIFIERS|读取设备标识
隐私读取|ACCESS_MEDIA_LOCATION|照片位置信息
隐私读取|READ_MEDIA_VISUAL_USER_SELECTED|读取选中媒体
存储|READ_EXTERNAL_STORAGE|读取存储
存储|WRITE_EXTERNAL_STORAGE|修改存储
存储|MANAGE_EXTERNAL_STORAGE|管理全部文件
存储|LEGACY_STORAGE|旧版存储访问
存储|READ_MEDIA_AUDIO|读取音频
存储|READ_MEDIA_VIDEO|读取视频
存储|READ_MEDIA_IMAGES|读取图片
后台运行|RUN_IN_BACKGROUND|后台运行
后台运行|RUN_ANY_IN_BACKGROUND|任意后台运行
后台运行|START_FOREGROUND|启动前台服务
后台运行|WAKE_LOCK|阻止休眠
后台运行|BOOT_COMPLETED|开机自启
后台运行|SCHEDULE_EXACT_ALARM|精确定时
后台运行|START_ACTIVITIES_FROM_BACKGROUND|后台启动界面
通知与提醒|POST_NOTIFICATION|发送通知
通知与提醒|VIBRATE|振动
通知与提醒|TOAST_WINDOW|弹出提示
通知与提醒|TURN_SCREEN_ON|点亮屏幕
通知与提醒|PROJECT_MEDIA|投射媒体
通知与提醒|SYSTEM_EXEMPT_FROM_NOTIFICATION|免打扰例外
通知与提醒|USE_FULL_SCREEN_INTENT|全屏通知
系统界面|SYSTEM_ALERT_WINDOW|悬浮窗
系统界面|WRITE_SETTINGS|修改系统设置
系统界面|GET_USAGE_STATS|使用情况访问
系统界面|REQUEST_INSTALL_PACKAGES|安装未知应用
系统界面|QUERY_ALL_PACKAGES|查看已安装应用
系统界面|GET_ACCOUNTS|读取账户
系统界面|CHANGE_WIFI_STATE|修改 Wi-Fi 状态
系统界面|NFC_CHANGE|修改 NFC
系统界面|USE_BIOMETRIC|生物识别
系统界面|ESTABLISH_VPN_SERVICE|建立 VPN
系统界面|ESTABLISH_VPN_MANAGER|管理 VPN
电话与短信|CALL_PHONE|拨打电话
电话与短信|ANSWER_PHONE_CALLS|接听电话
电话与短信|PROCESS_OUTGOING_CALLS|监听拨出电话
电话与短信|ADD_VOICEMAIL|添加语音信箱
电话与短信|USE_SIP|使用网络电话
电话与短信|ACCEPT_HANDOVER|接续通话
电话与短信|SMS_FINANCIAL_TRANSACTIONS|读取金融短信
蓝牙与网络|BLUETOOTH_CONNECT|连接蓝牙设备
蓝牙与网络|BLUETOOTH_SCAN|扫描蓝牙设备
蓝牙与网络|BLUETOOTH_ADVERTISE|蓝牙广播
蓝牙与网络|NEARBY_WIFI_DEVICES|附近 Wi-Fi 设备
蓝牙与网络|WIFI_SCAN|Wi-Fi 扫描
蓝牙与网络|ACTIVATE_VPN|激活 VPN
其他|AUTO_REVOKE_PERMISSIONS|自动撤销权限
""".trimIndent()

    val perms: List<Perm> = PERM_TABLE.lines()
        .filter { it.contains('|') }
        .map { line ->
            val a = line.split('|')
            Perm(PREFIX + a[1], a[2], a[0])
        }

    val ops: List<Op> = OP_TABLE.lines()
        .filter { it.contains('|') }
        .map { line ->
            val a = line.split('|')
            Op(a[1], a[2], a[0])
        }

    private val permMap: Map<String, Perm> = perms.associateBy { it.name }
    private val opMap: Map<String, Op> = ops.associateBy { it.name }

    /** 应用详情里固定显示的常用项：`cmd appops get` 只列已经写过的 op，剩下的靠这张表兜住 */
    val commonOps: List<String> = listOf(
        "CAMERA", "RECORD_AUDIO", "FINE_LOCATION", "COARSE_LOCATION",
        "READ_CLIPBOARD", "WRITE_CLIPBOARD",
        "READ_CONTACTS", "READ_SMS", "READ_CALL_LOG",
        "POST_NOTIFICATION", "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND",
        "START_FOREGROUND", "BOOT_COMPLETED",
        "SYSTEM_ALERT_WINDOW", "GET_USAGE_STATS",
        "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE",
        "WAKE_LOCK", "VIBRATE",
        "REQUEST_INSTALL_PACKAGES", "QUERY_ALL_PACKAGES",
        "READ_PHONE_STATE", "BODY_SENSORS"
    )

    /** 分组顺序按表里第一次出现的顺序来，不额外维护 */
    val permGroups: List<String> = perms.map { it.group }.distinct()
    val opGroups: List<String> = ops.map { it.group }.distinct()

    /**
     * 这些权限本身不涉及隐私或提权，统计「几项权限」时不该算进去，
     * 否则每个应用都平白多出五六项，徽标就没意义了。
     */
    private val HARMLESS = setOf(
        "INTERNET",
        "ACCESS_NETWORK_STATE",
        "VIBRATE",
        "WAKE_LOCK",
        "FOREGROUND_SERVICE",
        "USE_EXACT_ALARM",
        "MODIFY_AUDIO_SETTINGS"
    )

    /**
     * 部分 appop 对应一个可以查到的运行时权限，用来判断「这个应用到底用不用得上」。
     * 表里没有的（剪贴板、后台运行等）本来就没有权限门槛，
     * 只能靠 appop 管，所以对任何新装应用都直接生效。
     *
     * 另外几个是「普通权限 + appop 双闸门」的：开机自启、前台服务、修改系统设置、
     * 管理全部文件、精确定时。这些权限本身 `pm revoke` 改不动，
     * 但对应的 appop 是真正生效的那道闸，所以也收进来 ——
     * 否则它们在界面上只剩一个点不动的「撤销」。
     */
    val opPermHint: Map<String, String> = mapOf(
        "CAMERA" to PREFIX + "CAMERA",
        "RECORD_AUDIO" to PREFIX + "RECORD_AUDIO",
        "FINE_LOCATION" to PREFIX + "ACCESS_FINE_LOCATION",
        "COARSE_LOCATION" to PREFIX + "ACCESS_COARSE_LOCATION",
        "READ_CONTACTS" to PREFIX + "READ_CONTACTS",
        "READ_SMS" to PREFIX + "READ_SMS",
        "READ_CALL_LOG" to PREFIX + "READ_CALL_LOG",
        "READ_PHONE_STATE" to PREFIX + "READ_PHONE_STATE",
        "POST_NOTIFICATION" to PREFIX + "POST_NOTIFICATIONS",
        "SYSTEM_ALERT_WINDOW" to PREFIX + "SYSTEM_ALERT_WINDOW",
        "GET_USAGE_STATS" to PREFIX + "PACKAGE_USAGE_STATS",
        "READ_EXTERNAL_STORAGE" to PREFIX + "READ_EXTERNAL_STORAGE",
        "WRITE_EXTERNAL_STORAGE" to PREFIX + "WRITE_EXTERNAL_STORAGE",
        "REQUEST_INSTALL_PACKAGES" to PREFIX + "REQUEST_INSTALL_PACKAGES",
        "QUERY_ALL_PACKAGES" to PREFIX + "QUERY_ALL_PACKAGES",
        "BODY_SENSORS" to PREFIX + "BODY_SENSORS",
        "ACTIVITY_RECOGNITION" to PREFIX + "ACTIVITY_RECOGNITION",
        "BOOT_COMPLETED" to PREFIX + "RECEIVE_BOOT_COMPLETED",
        "START_FOREGROUND" to PREFIX + "FOREGROUND_SERVICE",
        "WRITE_SETTINGS" to PREFIX + "WRITE_SETTINGS",
        "MANAGE_EXTERNAL_STORAGE" to PREFIX + "MANAGE_EXTERNAL_STORAGE",
        "SCHEDULE_EXACT_ALARM" to PREFIX + "SCHEDULE_EXACT_ALARM"
    )

    /**
     * 反向：权限 → 对应的 appop。
     *
     * 「按权限」页里要能像「按应用」页那样设忽略 / 仅前台 / 拒绝，
     * 那些模式只能通过 appop 设，所以得知道这个权限对应哪个 op。
     * 表里没有对应关系的（精确定时、无障碍等）就只提供允许 / 撤销。
     */
    val permToOp: Map<String, String> = opPermHint.entries.associate { (op, perm) -> perm to op }

    fun isKnownPerm(name: String): Boolean = permMap.containsKey(name)

    fun isKnownOp(op: String): Boolean = opMap.containsKey(op)

    /** 表里的原始顺序，界面按这个排，分组才不会乱 */
    val permOrder: Map<String, Int> = perms.withIndex().associate { it.value.name to it.index }
    val opOrder: Map<String, Int> = ops.withIndex().associate { it.value.name to it.index }

    fun isSensitive(name: String): Boolean =
        permMap.containsKey(name) && !HARMLESS.contains(name.removePrefix(PREFIX))

    fun permLabel(name: String): String =
        permMap[name]?.label ?: name.removePrefix(PREFIX)

    fun permGroup(name: String): String = permMap[name]?.group ?: "其他"

    fun opLabel(op: String): String = opMap[op]?.label ?: op

    fun opGroup(op: String): String = opMap[op]?.group ?: "其他"

    /**
     * 权限状态 → 中文。
     *
     * 注意「已拒绝」和「每次询问」是两回事：前者用户明确关掉了，应用再请求也不弹窗；
     * 后者用户还没做过选择，应用下次用到时会弹窗问一次。
     */
    fun permStateText(s: PermState?): String = when {
        s == null -> "未设置"
        s.granted && s.oneTime -> "仅本次"
        s.granted -> "已允许"
        s.decided -> "已拒绝"
        else -> "每次询问"
    }

    /** appop 模式 → 中文 */
    fun opStateText(mode: String): String = when (mode) {
        "allow" -> "允许"
        "ignore" -> "忽略"
        "deny" -> "拒绝"
        "foreground" -> "仅前台"
        "default" -> "默认"
        "" -> "未设置"
        else -> mode
    }

    val OP_MODES: List<String> = listOf("allow", "foreground", "ignore", "deny", "default")
    val OP_MODE_LABELS: List<String> = listOf(
        "允许",
        "仅前台允许",
        "忽略（拒绝但不报错）",
        "拒绝（报错给应用）",
        "恢复默认"
    )
}
