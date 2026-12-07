package com.lieqijun.permctl

import java.text.Collator
import java.util.Locale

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
网络与 Wi-Fi|ACCESS_LOCAL_NETWORK|访问本地网络设备
网络与 Wi-Fi|ACCESS_WIFI_STATE|读取 Wi-Fi 状态
网络与 Wi-Fi|CHANGE_WIFI_STATE|修改 Wi-Fi 状态
网络与 Wi-Fi|CHANGE_WIFI_MULTICAST_STATE|接收 Wi-Fi 组播
网络与 Wi-Fi|CHANGE_NETWORK_STATE|修改网络状态
网络与 Wi-Fi|ACCESS_NETWORK_CONDITIONS|读取网络状况
网络与 Wi-Fi|READ_NETWORK_USAGE_HISTORY|读取网络用量历史
网络与 Wi-Fi|MODIFY_NETWORK_ACCOUNTING|修改网络统计
网络与 Wi-Fi|READ_WIFI_CREDENTIAL|读取 Wi-Fi 凭据
网络与 Wi-Fi|RECEIVE_WIFI_CREDENTIAL_CHANGE|Wi-Fi 凭据变更广播
网络与 Wi-Fi|BROADCAST_STICKY|发送粘性广播
前台服务|FOREGROUND_SERVICE_CAMERA|前台服务·相机
前台服务|FOREGROUND_SERVICE_MICROPHONE|前台服务·麦克风
前台服务|FOREGROUND_SERVICE_LOCATION|前台服务·位置
前台服务|FOREGROUND_SERVICE_DATA_SYNC|前台服务·数据同步
前台服务|FOREGROUND_SERVICE_MEDIA_PLAYBACK|前台服务·媒体播放
前台服务|FOREGROUND_SERVICE_MEDIA_PROJECTION|前台服务·屏幕投射
前台服务|FOREGROUND_SERVICE_MEDIA_PROCESSING|前台服务·媒体处理
前台服务|FOREGROUND_SERVICE_CONNECTED_DEVICE|前台服务·连接设备
前台服务|FOREGROUND_SERVICE_HEALTH|前台服务·健康
前台服务|FOREGROUND_SERVICE_REMOTE_MESSAGING|前台服务·远程消息
前台服务|FOREGROUND_SERVICE_SYSTEM_EXEMPTED|前台服务·系统豁免
前台服务|FOREGROUND_SERVICE_PHONE_CALL|前台服务·通话
前台服务|FOREGROUND_SERVICE_SPECIAL_USE|前台服务·特殊用途
前台服务|FOREGROUND_SERVICE_SHORT_SERVICE|前台服务·短时任务
账户与同步|READ_SYNC_SETTINGS|读取同步设置
账户与同步|WRITE_SYNC_SETTINGS|修改同步设置
账户与同步|READ_SYNC_STATS|读取同步统计
账户与同步|AUTHENTICATE_ACCOUNTS|账户认证
账户与同步|MANAGE_ACCOUNTS|管理账户
账户与同步|USE_CREDENTIALS|使用账户凭证
账户与同步|READ_PROFILE|读取个人资料
账户与同步|WRITE_PROFILE|修改个人资料
系统界面服务|EXPAND_STATUS_BAR|展开状态栏
系统界面服务|DISABLE_KEYGUARD|禁用锁屏
系统界面服务|SET_WALLPAPER|设置壁纸
系统界面服务|SET_WALLPAPER_HINTS|壁纸尺寸提示
系统界面服务|READ_WALLPAPER_INTERNAL|读取内置壁纸
系统界面服务|SET_ANIMATION_SCALE|修改动画缩放
系统界面服务|SET_DEBUG_APP|设置调试应用
系统界面服务|SET_PROCESS_LIMIT|设置进程上限
系统界面服务|SET_ALWAYS_FINISH|活动立即结束
系统界面服务|SET_ACTIVITY_WATCHER|监视活动
系统界面服务|SET_SCREEN_COMPATIBILITY|设置屏幕兼容
系统界面服务|SET_PREFERRED_APPLICATIONS|设置首选应用
系统界面服务|STATUS_BAR|状态栏
系统界面服务|STATUS_BAR_SERVICE|状态栏服务
系统界面服务|BIND_APPWIDGET|添加桌面小部件
系统界面服务|BIND_QUICK_SETTINGS_TILE|快捷设置磁贴
系统界面服务|BIND_DEVICE_ADMIN|设备管理器
系统界面服务|BIND_DREAM_SERVICE|屏保服务
系统界面服务|BIND_WALLPAPER|壁纸服务
系统界面服务|BIND_REMOTEVIEWS|远程视图
系统界面服务|BIND_INPUT_METHOD|输入法服务
系统界面服务|BIND_TEXT_SERVICE|文本服务
系统界面服务|BIND_VPN_SERVICE|VPN 服务
系统界面服务|BIND_NFC_SERVICE|NFC 服务
系统界面服务|BIND_PRINT_SERVICE|打印服务
系统界面服务|BIND_JOB_SERVICE|作业调度服务
系统界面服务|BIND_CHOOSER_TARGET_SERVICE|分享目标
系统界面服务|BIND_CARRIER_SERVICES|运营商服务
系统界面服务|BIND_AUTOFILL_SERVICE|自动填充服务
系统界面服务|BIND_COMPANION_DEVICE_SERVICE|伴侣设备服务
系统界面服务|BIND_CONTROLS|设备控制
系统界面服务|BIND_CREDENTIAL_PROVIDER_SERVICE|凭据提供者
系统界面服务|BIND_MIDI_DEVICE_SERVICE|MIDI 服务
系统界面服务|BIND_SCREENING_SERVICE|来电筛选服务
系统界面服务|BIND_CALL_REDIRECTION_SERVICE|呼叫转接服务
系统界面服务|BIND_CONDITION_PROVIDER_SERVICE|条件提供者
系统界面服务|BIND_VOICE_INTERACTION|语音交互服务
系统界面服务|BIND_TELECOM_CONNECTION_SERVICE|通话连接服务
系统界面服务|TRANSMIT_IR|红外发射
系统界面服务|READ_DREAM_STATE|读取屏保状态
系统界面服务|WRITE_DREAM_STATE|修改屏保状态
系统界面服务|START_VIEW_PERMISSION_USAGE|查看权限使用情况
其他系统权限|ACCESS_LOCATION_EXTRA_COMMANDS|位置额外命令
其他系统权限|ACCESS_MOCK_LOCATION|模拟位置（旧）
其他系统权限|INSTALL_LOCATION_PROVIDER|安装位置提供者
其他系统权限|ACCESS_SURFACE_FLINGER|SurfaceFlinger 访问
其他系统权限|ACCESS_CHECKIN_PROPERTIES|checkin 属性
其他系统权限|ACCESS_DRM_CERTIFICATES|DRM 证书
其他系统权限|ACCESS_KEYGUARD_SECURE_STORAGE|锁屏安全存储
其他系统权限|ACCESS_LOCK_TASK_MODE|锁定任务模式
其他系统权限|ACCESS_INSTANT_APPS|免安装应用
其他系统权限|ACCESS_FM_RADIO|FM 收音机
其他系统权限|ACCESS_VR_MANAGER|VR 管理
其他系统权限|ACCESS_VR_STATE|VR 状态
其他系统权限|ACCESS_AMBIENT_LIGHT_STATS|环境光统计
其他系统权限|ACCESS_BLOBS_ACROSS_USERS|跨用户共享数据
其他系统权限|ACCESS_HIDDEN_PROFILES|隐藏资料
其他系统权限|ACCESS_CONTENT_PROVIDERS_EXTERNALLY|外部内容提供者
其他系统权限|ACCESS_MTP|MTP 访问
其他系统权限|ACCESS_CACHE_FILESYSTEM|缓存文件系统
其他系统权限|MANAGE_USB|管理 USB
其他系统权限|MANAGE_USERS|管理用户
其他系统权限|MANAGE_DEVICE_ADMINS|管理设备管理器
其他系统权限|MANAGE_PROFILE_AND_DEVICE_OWNERS|管理资料与设备所有者
其他系统权限|MANAGE_SCOPED_ACCESS_DIRECTORY_PERMISSIONS|管理目录范围访问
其他系统权限|MANAGE_SUBSCRIPTION_PLANS|管理套餐
其他系统权限|MANAGE_APP_TOKENS|管理应用令牌
其他系统权限|MANAGE_MEDIA_PROJECTION|管理屏幕投射
其他系统权限|MASTER_CLEAR|恢复出厂设置
其他系统权限|MOVE_PACKAGE|移动应用
其他系统权限|READ_FRAME_BUFFER|读取帧缓冲
其他系统权限|READ_INPUT_STATE|读取输入状态
其他系统权限|READ_OEM_UNLOCK_STATE|读取 OEM 解锁状态
其他系统权限|READ_INSTALL_SESSIONS|读取安装会话
其他系统权限|READ_PRIVILEGED_PHONE_STATE|读取特权电话状态
其他系统权限|RECEIVE_STK_COMMANDS|接收 STK 命令
其他系统权限|RECEIVE_MEDIA_RESOURCE_USAGE|媒体资源使用
其他系统权限|RECOVERY|进入恢复模式
其他系统权限|SHUTDOWN|关机
其他系统权限|SIGNAL_PERSISTENT_PROCESSES|常驻进程信号
其他系统权限|START_ANY_ACTIVITY|启动任意界面
其他系统权限|STOP_APP_SWITCHES|停止应用切换
其他系统权限|SUSPEND_APPS|挂起应用
其他系统权限|UPDATE_APP_OPS_STATS|更新 AppOps 统计
其他系统权限|UPDATE_DEVICE_STATS|更新设备统计
其他系统权限|UPDATE_LOCK|更新锁屏
其他系统权限|UPDATE_LOCK_TASK_PACKAGES|更新锁定任务
其他系统权限|WRITE_APN_SETTINGS|修改 APN 设置
其他系统权限|WRITE_GSERVICES|修改 Google 服务配置
其他系统权限|WRITE_MEDIA_STORAGE|写媒体存储
其他系统权限|SET_TIME|设置时间
其他系统权限|SET_TIME_ZONE|设置时区
其他系统权限|KILL_BACKGROUND_PROCESSES|结束后台进程
其他系统权限|REORDER_TASKS|任务重排
其他系统权限|GET_TASKS|读取任务（旧）
其他系统权限|PERSISTENT_ACTIVITY|常驻活动（旧）
其他系统权限|INSTALL_SHORTCUT|创建快捷方式（旧）
其他系统权限|UNINSTALL_SHORTCUT|删除快捷方式（旧）
其他系统权限|READ_SOCIAL_STREAM|读取社交流（旧）
其他系统权限|WRITE_SOCIAL_STREAM|写社交流（旧）
其他系统权限|READ_USER_DICTIONARY|读取用户词典（旧）
其他系统权限|WRITE_USER_DICTIONARY|修改用户词典（旧）
其他系统权限|SUBSCRIBED_FEEDS_READ|读取订阅源（旧）
其他系统权限|SUBSCRIBED_FEEDS_WRITE|修改订阅源（旧）
其他系统权限|REQUEST_PASSWORD_COMPLEXITY|要求密码复杂度
其他系统权限|REQUEST_IGNORE_BATTERY_OPTIMIZATIONS|忽略电池优化
其他系统权限|REQUEST_COMPANION_RUN_IN_BACKGROUND|伴侣设备后台运行
其他系统权限|REQUEST_COMPANION_USE_DATA_IN_BACKGROUND|伴侣设备后台流量
其他系统权限|REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND|伴侣设备后台启动服务
其他系统权限|REQUEST_COMPANION_PROFILE_WATCH|伴侣设备·手表
其他系统权限|REQUEST_COMPANION_SELF_MANAGED|伴侣设备·自管理
其他系统权限|REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE|伴侣设备在场检测
其他系统权限|USE_DATA_IN_BACKGROUND|后台使用流量
其他系统权限|USE_RESERVED_DISK|使用预留磁盘
其他系统权限|USE_COLORIZED_NOTIFICATIONS|彩色通知
其他系统权限|USE_FULL_SCREEN_INTENT|全屏通知
其他系统权限|MEDIA_CONTENT_CONTROL|媒体内容控制
其他系统权限|ACCESS_NOTIFICATION_POLICY|勿扰模式访问
其他系统权限|ACCESS_UCE_OPTIONS_SERVICE|UCE 选项服务
其他系统权限|ACCESS_UCE_PRESENCE_SERVICE|UCE 状态服务
其他系统权限|SEND_EMBMS_INTENTS|发送 eMBMS 意图
其他系统权限|SEND_CATEGORY_CAR_NOTIFICATIONS|发送车载分类通知
其他系统权限|SEND_SHOW_SUSPENDED_APP_DETAILS|显示挂起应用详情
其他系统权限|SUBSTITUTE_NOTIFICATION_APP_NAME|替换通知应用名
其他系统权限|DETECT_SCREEN_CAPTURE|检测屏幕截图
其他系统权限|DETECT_SCREEN_RECORDING|检测屏幕录制
其他系统权限|READ_HEALTH_DATA_IN_BACKGROUND|后台读取健康数据
其他系统权限|READ_HEALTH_DATA_HISTORY|读取历史健康数据
其他系统权限|RESET_SHORTCUT_MANAGER_THROTTLING|重置快捷方式限制
其他系统权限|SERVICE_STATUS|服务状态
其他系统权限|READ_BASIC_PHONE_STATE|读取基础电话状态
其他系统权限|READ_VOICEMAIL|读取语音信箱
其他系统权限|WRITE_VOICEMAIL|修改语音信箱
其他系统权限|MODIFY_PHONE_STATE|修改电话状态
其他系统权限|CALL_PRIVILEGED|特权拨号
其他系统权限|SEND_RESPOND_VIA_MESSAGE|通过消息回复来电
其他系统权限|SEND_SMS_NO_CONFIRMATION|免确认发送短信
其他系统权限|BROADCAST_SMS|广播短信
其他系统权限|RECEIVE_EMERGENCY_BROADCAST|接收紧急广播
其他系统权限|MANAGE_OWN_CALLS|管理自己的通话
其他系统权限|MANAGE_ONGOING_CALLS|管理进行中的通话
其他系统权限|REGISTER_SIM_PHONE_STATE|注册 SIM 电话状态
其他系统权限|REGISTER_TELEPHONY_SERVICE|注册电话服务
其他系统权限|REGISTER_CALL_PROVIDER|注册通话提供者
其他系统权限|ACCESS_IMS_CALL_SERVICE|IMS 通话服务
其他系统权限|USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER|用 ICC 认证设备标识
其他系统权限|BLUETOOTH|使用蓝牙（旧）
其他系统权限|BLUETOOTH_ADMIN|管理蓝牙（旧）
其他系统权限|RECEIVE_BLUETOOTH_MAP|接收蓝牙 MAP
其他系统权限|BIND_CARRIER_MESSAGING_SERVICE|运营商消息服务

相机与麦克风|BACKGROUND_CAMERA|后台拍照
相机与麦克风|SYSTEM_CAMERA|系统相机
相机与麦克风|CAMERA_OPEN_CLOSE_LISTENER|监听相机开关
相机与麦克风|CAMERA_HEADLESS_SYSTEM_USER|无头系统用户相机
相机与麦克风|RECORD_BACKGROUND_AUDIO|后台录音
相机与麦克风|EXEMPT_FROM_AUDIO_RECORD_RESTRICTIONS|不受录音限制
位置|RANGING|设备测距
通讯录与通话|CALL_COMPANION_APP|由系统代打电话
通知|READ_CELL_BROADCASTS|读取小区广播
通知|BIND_CELL_BROADCAST_SERVICE|小区广播服务
蓝牙与近场|NFC_TRANSACTION_EVENT|安全元件事务
蓝牙与近场|NFC_PREFERRED_PAYMENT_INFO|首选 NFC 支付服务
其他系统权限|WRITE_VERIFICATION_STATE_E2EE_CONTACT_KEYS|更新端到端联系人密钥验证
其他系统权限|ACCESS_VIBRATOR_STATE|读取振动器状态
其他系统权限|TURN_SCREEN_ON|唤醒屏幕
其他系统权限|ACCESS_LAST_KNOWN_CELL_ID|读取最近小区标识
其他系统权限|RESTART_PACKAGES|重启其他应用
其他系统权限|KILL_ALL_BACKGROUND_PROCESSES|结束后台进程（全部）
其他系统权限|HIDE_OVERLAY_WINDOWS|隐藏其他应用悬浮层
其他系统权限|GET_PACKAGE_SIZE|计算应用占用空间
其他系统权限|DELIVER_COMPANION_MESSAGES|发送伴侣消息
其他系统权限|START_REVIEW_PERMISSION_DECISIONS|查看权限决策
其他系统权限|START_VIEW_APP_FEATURES|查看应用功能
其他系统权限|FOREGROUND_SERVICE_FILE_MANAGEMENT|文件管理前台服务
其他系统权限|UPDATE_PACKAGES_WITHOUT_USER_ACTION|无需确认更新应用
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
隐私读取|GET_INSTALLED_APPS|读取已安装应用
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

位置|GPS|仅 GPS 定位
位置|FINE_LOCATION_SOURCE|精确位置来源
位置|COARSE_LOCATION_SOURCE|大致位置来源
位置|RANGING|设备测距
位置|EMERGENCY_LOCATION|紧急位置
相机与麦克风|CAMERA_SANDBOXED|沙盒相机
相机与麦克风|RECORD_AUDIO_SANDBOXED|沙盒录音
相机与麦克风|RECORD_AUDIO_OUTPUT|录制音频输出
相机与麦克风|RECORD_AUDIO_HOTWORD|热词唤醒录音
相机与麦克风|RECORD_INCOMING_PHONE_AUDIO|录制来电音频
相机与麦克风|RECEIVE_SANDBOX_TRIGGER_AUDIO|沙盒触发录音
相机与麦克风|RECEIVE_SOUNDTRIGGER_AUDIO|声音触发录音
相机与麦克风|RECEIVE_EXPLICIT_USER_INTERACTION_AUDIO|用户操作后录音
隐私读取|ACCESS_ACCESSIBILITY|读取无障碍信息
隐私读取|READ_HEART_RATE|读取心率
隐私读取|READ_HEART_RATE_VARIABILITY|读取心率变异性
隐私读取|READ_SKIN_TEMPERATURE|读取皮肤温度
隐私读取|READ_OXYGEN_SATURATION|读取血氧
隐私读取|READ_BLOOD_PRESSURE|读取血压
隐私读取|READ_RESPIRATORY_RATE|读取呼吸速率
隐私读取|READ_VO2_MAX|读取最大摄氧量
隐私读取|READ_WRITE_HEALTH_DATA|读写健康数据
隐私读取|READ_SYSTEM_GRAMMATICAL_GENDER|读取语法性别
隐私读取|READ_CELL_BROADCASTS|读取小区广播
隐私读取|NEIGHBORING_CELLS|邻近基站信息
隐私读取|WRITE_SMS|写入短信
隐私读取|ACTIVITY_RECOGNITION_SOURCE|活动识别来源
存储|WRITE_MEDIA_AUDIO|修改音频文件
存储|WRITE_MEDIA_VIDEO|修改视频文件
存储|WRITE_MEDIA_IMAGES|修改图片文件
存储|NO_ISOLATED_STORAGE|禁用隔离存储
后台运行|RUN_USER_INITIATED_JOBS|用户触发的后台任务
后台运行|INSTANT_APP_START_FOREGROUND|免安装应用前台服务
后台运行|FOREGROUND_SERVICE_SPECIAL_USE|特殊用途前台服务
后台运行|AUTO_REVOKE_PERMISSIONS_IF_UNUSED|闲置自动撤销权限
后台运行|AUTO_REVOKE_MANAGED_BY_INSTALLER|安装器管理自动撤销
后台运行|SYSTEM_EXEMPT_FROM_SUSPENSION|免挂起
后台运行|SYSTEM_EXEMPT_FROM_HIBERNATION|免休眠
后台运行|SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS|免省电限制
后台运行|SYSTEM_EXEMPT_FROM_DISMISSIBLE_NOTIFICATIONS|通知不可被清除
后台运行|SYSTEM_EXEMPT_FROM_ACTIVITY_BG_START_RESTRICTION|免后台启动限制
通知与提醒|ACCESS_NOTIFICATIONS|通知使用权
通知与提醒|RECEIVE_SENSITIVE_NOTIFICATIONS|接收敏感通知
通知与提醒|RECEIVE_EMERGENCY_BROADCAST|接收紧急广播
通知与提醒|RAPID_CLEAR_NOTIFICATIONS_BY_LISTENER|通知监听器快速清除
音频与音量|AUDIO_MASTER_VOLUME|主音量
音频与音量|AUDIO_VOICE_VOLUME|通话音量
音频与音量|AUDIO_RING_VOLUME|铃声音量
音频与音量|AUDIO_MEDIA_VOLUME|媒体音量
音频与音量|AUDIO_ALARM_VOLUME|闹钟音量
音频与音量|AUDIO_NOTIFICATION_VOLUME|通知音量
音频与音量|AUDIO_BLUETOOTH_VOLUME|蓝牙音量
音频与音量|AUDIO_ACCESSIBILITY_VOLUME|无障碍音量
音频与音量|CONTROL_AUDIO|控制音频
音频与音量|CONTROL_AUDIO_PARTIAL|部分控制音频
系统界面|ASSIST_STRUCTURE|辅助结构
系统界面|ASSIST_SCREENSHOT|辅助截图
系统界面|PICTURE_IN_PICTURE|画中画
系统界面|CREATE_ACCESSIBILITY_OVERLAY|无障碍悬浮层
系统界面|BIND_ACCESSIBILITY_SERVICE|无障碍服务
系统界面|ARCHIVE_ICON_OVERLAY|归档图标
系统界面|UNARCHIVAL_CONFIRMATION|解除归档确认
系统界面|WRITE_WALLPAPER|设置壁纸
系统界面|USE_FINGERPRINT|指纹识别
系统界面|WRITE_SYSTEM_PREFERENCES|写入系统偏好
网络与 Wi-Fi|ACTIVATE_PLATFORM_VPN|激活平台 VPN
网络与 Wi-Fi|MANAGE_IPSEC_TUNNELS|管理 IPsec 隧道
网络与 Wi-Fi|ENABLE_MOBILE_DATA_BY_USER|用户启用移动数据
安装与包管理|REQUEST_DELETE_PACKAGES|请求卸载应用
安装与包管理|INTERACT_ACROSS_PROFILES|跨资料访问
安装与包管理|MANAGE_MEDIA|管理媒体
安装与包管理|LOADER_USAGE_STATS|加载器使用统计
安装与包管理|MEDIA_ROUTING_CONTROL|媒体路由控制
安装与包管理|UWB_RANGING|超宽带测距
安装与包管理|ACCESS_RESTRICTED_SETTINGS|访问受限制设置
安装与包管理|MANAGE_CREDENTIALS|管理凭据
其他系统权限|USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER|用 ICC 认证设备标识
其他系统权限|MANAGE_ONGOING_CALLS|管理进行中的通话
其他系统权限|DEPRECATED_2|已废弃的开关（2）
其他系统权限|DEPRECATED_3|已废弃的开关（3）
其他系统权限|DEPRECATED_4|已废弃的开关（4）
其他系统权限|OP_RESERVED_FOR_TESTING|保留（测试用）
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

    /**
     * 没有对应权限、只能靠 AppOp 管的开关。
     *
     * 剪贴板是最典型的：Android 从来就没有 `READ_CLIPBOARD` 权限，
     * 只有 `READ_CLIPBOARD` / `WRITE_CLIPBOARD` 两条 AppOp。所以「按权限」页
     * 无论怎么翻都看不到「剪贴板」—— 不是漏了，是它压根不叫权限。
     * 这几条单独成一组列出来，点进去能看哪些应用被设过、也能改。
     */
    val opOnly: List<String> = listOf(
        "READ_CLIPBOARD", "WRITE_CLIPBOARD", "GET_INSTALLED_APPS",
        "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND",
        "MONITOR_LOCATION", "PLAY_AUDIO", "TAKE_AUDIO_FOCUS",
        "MUTE_MICROPHONE", "PROJECT_MEDIA", "TOAST_WINDOW"
    )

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
     * AppOp ↔ 权限的对应关系，抄的是 AOSP `AppOpsManager.sAppOpInfo` 里
     * `setPermission(...)` 的声明 —— 这是系统自己认定的配对，不是猜的。
     *
     * 以前这张表是手挑的二十几条，其余权限（悬浮窗、使用情况、修改系统设置、
     * 管理全部文件、未知来源安装…）在界面上全成了「只能去系统设置里改」。
     * 实际上这些权限是「普通/签名权限 + appop 双闸门」，`pm grant` 改不动，
     * 但 `cmd appops set` 才是真正生效的那道闸 —— 现在它们都能在本应用里改。
     *
     * 刻意**没有**收进来的三个，收了就是给一个点了没反应的按钮：
     *  - ACCESS_LOCAL_NETWORK：Android 17 新权限，系统里没有对应的 appop，
     *    只能 `pm grant/revoke`（曾经映射成同名 op，结果改完毫无反应）
     *  - BIND_ACCESSIBILITY_SERVICE：要写 secure settings 才会真正启用服务
     *  - ACCESS_NOTIFICATIONS：同上，通知使用权存在 secure settings 里
     * 这三个仍然只提供 pm 能做的动作，或者在界面上直说要去系统设置。
     */
    private val OP_PERM_TABLE = """
FINE_LOCATION|ACCESS_FINE_LOCATION
COARSE_LOCATION|ACCESS_COARSE_LOCATION
VIBRATE|VIBRATE
READ_CONTACTS|READ_CONTACTS
WRITE_CONTACTS|WRITE_CONTACTS
READ_CALL_LOG|READ_CALL_LOG
WRITE_CALL_LOG|WRITE_CALL_LOG
READ_CALENDAR|READ_CALENDAR
WRITE_CALENDAR|WRITE_CALENDAR
WIFI_SCAN|ACCESS_WIFI_STATE
POST_NOTIFICATION|POST_NOTIFICATIONS
CALL_PHONE|CALL_PHONE
READ_SMS|READ_SMS
RECEIVE_SMS|RECEIVE_SMS
SEND_SMS|SEND_SMS
RECEIVE_MMS|RECEIVE_MMS
RECEIVE_WAP_PUSH|RECEIVE_WAP_PUSH
RECEIVE_EMERGENCY_BROADCAST|RECEIVE_EMERGENCY_BROADCAST
READ_CELL_BROADCASTS|READ_CELL_BROADCASTS
WRITE_SETTINGS|WRITE_SETTINGS
SYSTEM_ALERT_WINDOW|SYSTEM_ALERT_WINDOW
CAMERA|CAMERA
RECORD_AUDIO|RECORD_AUDIO
WAKE_LOCK|WAKE_LOCK
GET_USAGE_STATS|PACKAGE_USAGE_STATS
READ_PHONE_STATE|READ_PHONE_STATE
READ_PHONE_NUMBERS|READ_PHONE_NUMBERS
ADD_VOICEMAIL|ADD_VOICEMAIL
USE_SIP|USE_SIP
PROCESS_OUTGOING_CALLS|PROCESS_OUTGOING_CALLS
ANSWER_PHONE_CALLS|ANSWER_PHONE_CALLS
ACCEPT_HANDOVER|ACCEPT_HANDOVER
USE_FINGERPRINT|USE_FINGERPRINT
USE_BIOMETRIC|USE_BIOMETRIC
BODY_SENSORS|BODY_SENSORS
ACTIVITY_RECOGNITION|ACTIVITY_RECOGNITION
READ_EXTERNAL_STORAGE|READ_EXTERNAL_STORAGE
WRITE_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE
MANAGE_EXTERNAL_STORAGE|MANAGE_EXTERNAL_STORAGE
READ_MEDIA_IMAGES|READ_MEDIA_IMAGES
READ_MEDIA_VIDEO|READ_MEDIA_VIDEO
READ_MEDIA_AUDIO|READ_MEDIA_AUDIO
READ_MEDIA_VISUAL_USER_SELECTED|READ_MEDIA_VISUAL_USER_SELECTED
ACCESS_MEDIA_LOCATION|ACCESS_MEDIA_LOCATION
TURN_SCREEN_ON|TURN_SCREEN_ON
GET_ACCOUNTS|GET_ACCOUNTS
REQUEST_INSTALL_PACKAGES|REQUEST_INSTALL_PACKAGES
REQUEST_DELETE_PACKAGES|REQUEST_DELETE_PACKAGES
QUERY_ALL_PACKAGES|QUERY_ALL_PACKAGES
INTERACT_ACROSS_PROFILES|INTERACT_ACROSS_PROFILES
START_FOREGROUND|FOREGROUND_SERVICE
FOREGROUND_SERVICE_SPECIAL_USE|FOREGROUND_SERVICE_SPECIAL_USE
INSTANT_APP_START_FOREGROUND|INSTANT_APP_FOREGROUND_SERVICE
BLUETOOTH_SCAN|BLUETOOTH_SCAN
BLUETOOTH_CONNECT|BLUETOOTH_CONNECT
BLUETOOTH_ADVERTISE|BLUETOOTH_ADVERTISE
NEARBY_WIFI_DEVICES|NEARBY_WIFI_DEVICES
UWB_RANGING|UWB_RANGING
CHANGE_WIFI_STATE|CHANGE_WIFI_STATE
MANAGE_IPSEC_TUNNELS|MANAGE_IPSEC_TUNNELS
SCHEDULE_EXACT_ALARM|SCHEDULE_EXACT_ALARM
MANAGE_MEDIA|MANAGE_MEDIA
MANAGE_ONGOING_CALLS|MANAGE_ONGOING_CALLS
USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER|USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER
SMS_FINANCIAL_TRANSACTIONS|SMS_FINANCIAL_TRANSACTIONS
USE_FULL_SCREEN_INTENT|USE_FULL_SCREEN_INTENT
MEDIA_ROUTING_CONTROL|MEDIA_ROUTING_CONTROL
RECEIVE_SANDBOX_TRIGGER_AUDIO|RECEIVE_SANDBOX_TRIGGER_AUDIO
READ_SYSTEM_GRAMMATICAL_GENDER|READ_SYSTEM_GRAMMATICAL_GENDER
LOADER_USAGE_STATS|LOADER_USAGE_STATS
BOOT_COMPLETED|RECEIVE_BOOT_COMPLETED
""".trimIndent()

    /**
     * op → 权限。用来判断「这个应用到底用不用得上这条 op」。
     * 表里没有的（剪贴板、后台运行等）本来就没有权限门槛，
     * 只能靠 appop 管，所以对任何新装应用都直接生效。
     */
    val opPermHint: Map<String, String> = run {
        val out = HashMap<String, String>()
        for (line in OP_PERM_TABLE.lines()) {
            if (!line.contains('|')) continue
            val a = line.split('|')
            if (a.size < 2 || a[0].isEmpty() || a[1].isEmpty()) continue
            out[a[0]] = PREFIX + a[1]
        }
        out
    }

    /**
     * 反向：权限 → 对应的 appop。
     *
     * 「按权限」页里要能像「按应用」页那样设忽略 / 仅前台 / 拒绝，
     * 那些模式只能通过 appop 设，所以得知道这个权限对应哪个 op。
     * 一个权限对上多个 op 时，优先取「op 名 = 权限短名」的那条。
     */
    val permToOp: Map<String, String> = run {
        val out = HashMap<String, String>()
        for ((op, perm) in opPermHint) {
            val cur = out[perm]
            if (cur == null || op == perm.removePrefix(PREFIX)) out[perm] = op
        }
        out
    }

    /**
     * 直译词典：权限名 / AppOp 名是由大写英文单词用下划线拼的，
     * 表里查不到中文时按词逐个翻，拼成「读取网络状态」这种。宁可生硬也不留英文 ——
     * 界面上出现 `READ_NETWORK_STATUS` 这种串，等于没做汉化。
     *
     * 一个词都不认识就整条放弃（返回空串），半中半英比全英文更难读。
     */
    private val WORD_ZH: Map<String, String> = """
ACCESS 访问 ACCOUNT 账户 ACCOUNTS 账户 ACCEPT 接受 ACCESSIBILITY 无障碍 ACTION 操作 ACTIVATE 激活
ACTIVITY 活动 AD 广告 ADD 添加 ADJUST 调整 ADMIN 管理员 ADVERTISE 广播 AGENT 代理 AIRPLANE 飞行模式
ALARM 闹钟 ALERT 提醒 ALERTS 提醒 ALL 全部 ALLOW 允许 APPLICATION 应用 APPLICATIONS 应用 APPLY 应用
APPS 应用 ASSIST 辅助 ASSISTANT 助手 AUDIO 音频 AUTH 认证 AUTHENTICATE 认证 AUTO 自动 AUTOFILL 自动填充
BACKGROUND 后台 BACKUP 备份 BATTERY 电池 BIND 绑定 BIOMETRIC 生物识别 BLOCK 阻止 BLUETOOTH 蓝牙
BODY 身体 BOOT 开机 BROADCAST 广播 BROADCASTS 广播 BYPASS 绕过 CACHE 缓存 CALENDAR 日历 CALL 呼叫
CALLS 通话 CAMERA 相机 CAPABILITY 能力 CAPTION 字幕 CAPTURE 捕获 CARRIER 运营商 CELL 蜂窝
CERTIFICATE 证书 CHANGE 修改 CHANNEL 频道 CHECK 检查 CHOOSE 选择 CLEAR 清除 CLIPBOARD 剪贴板
CLOSE 关闭 COARSE 大致 COMMANDS 命令 COMPANION 配套设备 CONDITION 状况 CONFIG 配置 CONFIGURE 配置
CONNECT 连接 CONNECTED 已连接 CONNECTION 连接 CONNECTIONS 连接 CONTROL 控制 COPY 复制 CREATE 创建
CREDENTIAL 凭据 CREDENTIALS 凭据 CURRENT 当前 CUSTOM 自定义 DATA 数据 DATABASE 数据库 DATE 日期
DEBUG 调试 DEFAULT 默认 DELETE 删除 DELIVER 投递 DETECT 检测 DEVICE 设备 DEVICES 设备 DISABLE 停用
DISMISS 关闭 DISPLAY 显示 DNS DNS DOCUMENTS 文档 DOWNLOADS 下载 DREAM 屏保 EMERGENCY 紧急
ENABLE 启用 ENFORCE 强制执行 ENROLL 注册 ENTER 进入 ETHERNET 以太网 EVENT 事件 EVENTS 事件
EXACT 精确 EXECUTE 执行 EXEMPT 豁免 EXEMPTED 已豁免 EXPAND 展开 EXPLICIT 显式 EXTERNAL 外部
FACTORY 出厂 FEATURE 功能 FEATURES 功能 FILE 文件 FILES 文件 FINE 精确 FINGERPRINT 指纹
FLASHLIGHT 手电筒 FOLDER 文件夹 FONT 字体 FONTS 字体 FOREGROUND 前台 FULL 完整 GAME 游戏
GENDER 性别 GET 获取 GLOBAL 全局 GPS GPS GRANT 授予 GROUP 分组 HANDLE 处理 HANDOVER 交接
HARDWARE 硬件 HEADLESS 无界面 HEALTH 健康 HIBERNATION 休眠 HIDE 隐藏 HIDDEN 隐藏 HIGH 高
HISTORY 历史 HOLD 保持 HOME 主屏幕 HOTWORD 热词 ICC 智能卡 ICON 图标 ID 标识 IDENTIFIER 标识符
IDENTIFIERS 标识符 IDENTITY 身份 IGNORE 忽略 IMAGES 图片 IMPLICIT 隐式 IMPORT 导入 INFO 信息
INJECT 注入 INPUT 输入 INSTALL 安装 INSTALLER 安装器 INSTANT 即时 INTERACT 交互 INTERACTION 交互
INTERNAL 内部 INTERNET 网络 IPSEC IPsec JOB 任务 JOBS 任务 KEEP 保持 KEY 密钥 KEYBOARD 键盘
KEYGUARD 锁屏 KEYS 密钥 KEYSTORE 密钥库 KILL 结束 KNOWN 已知 LANGUAGE 语言 LAST 上次
LAUNCH 启动 LAYOUT 布局 LEGACY 旧版 LIBRARY 媒体库 LIGHT 灯 LIGHTS 灯 LIMIT 限制 LIMITING 限制
LISTEN 监听 LISTENER 监听器 LOAD 加载 LOADER 加载器 LOCAL 本地 LOCALE 语言区域 LOCATION 位置
LOCK 锁定 LOCKED 已锁定 LOG 日志 LOGS 日志 LOW 低 MANAGEMENT 管理 MANAGE 管理 MANAGED 受管理
MANAGER 管理器 MARK 标记 MEDIA 媒体 MEDIA_PROJECTION 屏幕投射 MESSAGE 消息 MESSAGES 消息
MESSAGING 消息 MICROPHONE 麦克风 MOBILE 移动网络 MOCK 模拟 MODE 模式 MODES 模式 MODIFY 修改
MONITOR 监视 MOTION 动作 MOUNT 挂载 MOVE 移动 MMS 彩信 MULTICAST 组播 MUSIC 音乐 MUTE 静音
NAME 名称 NEARBY 附近 NETWORK 网络 NETWORKS 网络 NFC 近场通信 NOTIFICATION 通知 NOTIFICATIONS 通知
NOTIFY 通知 NUMBERS 号码 OBB OBB OBSERVE 观察 ONGOING 进行中 ONLY 仅 OPEN 打开 OPERATION 操作
OPS 操作 OPTIMIZATIONS 优化 OPTION 选项 OPTIONS 选项 OUTPUT 输出 OUTGOING 呼出 OVERLAY 悬浮层
OVERRIDE 覆盖 OWN 自有 OWNERS 所有者 PACKAGE 应用包 PACKAGES 应用包 PASSWORD 密码 PAYMENT 支付
PEOPLE 联系人 PERFORM 执行 PERMISSION 权限 PERMISSIONS 权限 PERSISTENT 持久 PHONE 电话 PHOTOS 照片
PICTURE 画中画 PIP 画中画 PLAY 播放 PLAYBACK 播放 POLICY 策略 POST 发送 POWER 电源 PRECISE 精确
PREFERENCE 偏好 PREFERENCES 偏好 PREFERRED 首选 PREPARE 准备 PRESENCE 在线状态 PREVENT 阻止
PRINT 打印 PRIVATE 私有 PRIVILEGED 特权 PROCESS 处理 PROCESSES 进程 PROCESSING 处理 PROFILE 资料
PROFILES 资料 PROJECT 投射 PROJECTION 投射 PROVIDE 提供 PROVIDER 提供方 PROVIDERS 提供方
PROVISION 配置 PUBLIC 公开 PUBLISH 发布 PUSH 推送 QUERY 查询 QUICK 快速 QUIET 静音 RADIO 无线电
RANGING 测距 RATE 速率 READ 读取 REBOOT 重启 RECEIVE 接收 RECENTS 最近任务 RECOGNITION 识别
RECORD 录制 RECORDING 录制 RELEASE 释放 REMOTE 远程 REMOVE 移除 RENAME 重命名 REORDER 重排
REPORT 上报 REQUEST 请求 RESERVED 保留 RESET 重置 RESPOND 响应 RESTART 重启 RESTORE 恢复
RESTRICT 限制 RESTRICTED 受限 RESTRICTIONS 限制 RESUME 恢复 RETRIEVE 获取 REVIEW 审核 REVOKE 撤销
ROLE 角色 ROLES 角色 ROTATE 旋转 ROUTE 路由 ROUTING 路由 RULES 规则 RUN 运行 SAMPLING 采样
SANDBOX 沙箱 SATELLITE 卫星 SATURATION 饱和度 SAFE 安全 SCAN 扫描 SCHEDULE 定时 SCREEN 屏幕
SDK SDK SEARCH 搜索 SECURE 安全 SECURITY 安全 SELECTED 已选择 SEND 发送 SENSITIVE 敏感 SENSOR 传感器
SENSORS 传感器 SERIAL 序列号 SERVICE 服务 SERVICES 服务 SESSION 会话 SESSIONS 会话 SET 设置
SETTINGS 设置 SETUP 设置 SHARE 共享 SHORTCUT 快捷方式 SHORTCUTS 快捷方式 SHOW 显示 SHUTDOWN 关机
SIGNAL 发送信号 SIM SIM卡 SIP 网络电话 SMS 短信 SOUND 声音 SOURCES 来源 SPEAKER 扬声器 SPEECH 语音
SPLIT 拆分 START 启动 STATE 状态 STATES 状态 STATS 统计 STATUS 状态 STICKY 粘性 STOP 停止
STORAGE 存储 SUBMIT 提交 SUBSCRIBE 订阅 SUBSCRIPTION 订阅 SUGGEST 建议 SUPPRESS 抑制 SUSPEND 挂起
SWITCH 切换 SYNC 同步 SYSTEM 系统 SYSTEMS 系统 TAKE 获取 TASK 任务 TASKS 任务 TELECOM 电信
TELEPHONY 电话 TEMPORARY 临时 TEST 测试 TEXT 文本 THEME 主题 TIME 时间 TOAST 悬浮提示 TOGGLE 切换
TOKEN 令牌 TOKENS 令牌 TRACK 跟踪 TRANSACTION 交易 TRANSACTIONS 交易 TRANSFER 传输 TRANSMIT 发送
TRIGGER 触发 TRUSTED 受信任 TUNNELS 隧道 TURN 转换 TV 电视 TYPE 类型 UI 界面 UID UID
UNINSTALL 卸载 UNKNOWN 未知 UNLOCK 解锁 UNMOUNT 卸载 UNSAFE 不安全 UNTRUSTED 不受信任 UPDATE 更新
USAGE 使用情况 USB USB USE 使用 USER 用户 USERS 用户 UWB 超宽带 VERIFICATION 验证 VERIFY 验证
VIBRATE 振动 VIDEO 视频 VIEW 视图 VISIBLE 可见 VISUAL 视觉 VOICE 语音 VOICEMAIL 语音信箱
VOLUME 音量 VPN VPN VR VR WAKE 唤醒 WALLPAPER 壁纸 WAP WAP WATCH 手表 WEARABLE 穿戴设备
WHITELIST 白名单 WIDGET 小部件 WIFI Wi-Fi WINDOW 窗口 WINDOWS 窗口 WIRELESS 无线 WITHOUT 不写入
WRITE 写入 ZONE 区域 ZONES 区域

ACCOUNTING 统计 ACROSS 跨 ACTIVITIES 活动 ADMINS 管理员 ALWAYS 始终 AMBIENT 环境
AND 与 ANIMATION 动画 ANSWER 接听 ANY 任意 APN APN APP 应用 APPWIDGET 桌面小部件
ARCHIVE 归档 BAR 栏 BASIC 基础 BG 后台 BLOBS 数据 BUFFER 缓冲 BUTTONS 按键 BY 由
CAR 车载 CATEGORY 分类 CELLS 小区 CERTIFICATES 证书 CHECKIN checkin CHOOSER 选择器
COLORIZED 彩色 COMPATIBILITY 兼容 COMPLETED 完成 COMPLEXITY 复杂度 CONDITIONS 状况
CONFIRMATION 确认 CONTACT 联系人 CONTACTS 联系人 CONTENT 内容 CONTROLS 控件
DECISIONS 决策 DEPRECATED 已废弃 DETAILS 详情 DICTIONARY 词典 DIRECTORY 目录
DISMISSIBLE 可关闭 DISK 磁盘 DRM DRM DUMP 转储 E2EE 端到端 EMBMS eMBMS ESTABLISH 建立
EXTERNALLY 外部 EXTRA 额外 FEEDS 订阅源 FILESYSTEM 文件系统 FINANCIAL 金融
FINISH 结束 FLINGER SurfaceFlinger FM FM FOCUS 焦点 FOR 用于 FRAME 帧 FROM 来自
GRAMMATICAL 语法 GSERVICES 谷歌服务 HEART 心率 HINTS 提示 IF 如果 IMS IMS IN 在
INCOMING 呼入 INITIATED 发起 INTENT 意图 INTENTS 意图 IR 红外 ISOLATED 隔离 MAP MAP
MASTER 主 METHOD 方法 MIDI MIDI MTP MTP NEIGHBORING 邻近 NO 无 OEM OEM ON 于
OP 操作 OXYGEN 血氧 PARTIAL 部分 PLANS 套餐 PLATFORM 平台 PROPERTIES 属性 RAPID 快速
RECOVERY 恢复 REDIRECTION 转接 REGISTER 注册 REMOTEVIEWS 远程视图 RESOURCE 资源
RESTRICTION 限制 RING 铃声 SANDBOXED 沙箱 SCALE 缩放 SCOPED 范围 SCREENING 筛选
SCREENSHOT 截图 SELF 自身 SHORT 短 SIZE 大小 SKIN 皮肤 SOCIAL 社交
SOUNDTRIGGER 声音触发 SOURCE 来源 SPECIAL 特殊 STK STK STREAM 流 STRUCTURE 结构
SUBSCRIBED 已订阅 SUBSTITUTE 替换 SURFACE Surface SUSPENDED 已挂起 SUSPENSION 挂起
SWITCHES 切换 TARGET 目标 TEMPERATURE 温度 TESTING 测试 THROTTLING 限制 TILE 磁贴
UCE UCE UNARCHIVAL 解除归档 UNUSED 未使用 VIA 通过 VIBRATOR 振动器 WATCHER 监视器
WITH 与
CONTEXT 上下文
ADSERVICES 广告服务
RUNTIME 运行时
PERSONAL 个人
COMPAT 兼容
DETECTION 检测
PROTECTION 保护
VIRTUAL 虚拟
SAFETY 安全
TO 到
DOMAIN 域
EFFECTS 特效
TRUST 信任
SELECTION 选择
FILTER 过滤器
BUGREPORT 错误报告
ALLOWLIST 允许列表
UPDATES 更新
RESOLVER 解析器
ADVANCED 高级
COMPONENT 组件
FORCE 强制
MACHINE 机
DOWNLOAD 下载
STREAMING 流媒体
FUNCTIONS 功能
ATTESTATION 认证
PROVISIONING 配置
LOWPAN 低功耗局域网
SUGGESTIONS 建议
ASEC 加密容器
DYNAMIC 动态
LOCKSCREEN 锁屏
COLOR 颜色
TUNER 调谐器
NON 非
THREAD 线程
PRIVACY 隐私
SHARED 共享
HANDOFF 接力
DEVELOPER 开发者
COMMUNICATION 通信
STACK 栈
UPLOAD 上传
INTRUSION 入侵
SCORE 评分
AS 作为
ENABLED 已启用
HOLDERS 持有者
CONTROLLER 控制器
INSIGHT 洞察
AUTOMOTIVE 车载
LOGGING 记录
READY 就绪
SPECIFIC 特定
BRIGHTNESS 亮度
API 接口
CENTER 中心
URI 地址
BADGE 角标
MAC MAC
ADDRESS 地址
VARIABILITY 变异性
RESPIRATORY 呼吸
BLOOD 血
PRESSURE 压
VO2 摄氧量
MAX 最大
CLASSIFICATION 分类
DIAGNOSTIC 诊断
CALIBRATION 校准
CONSENT 同意
CONSENTLESS 无感
DELEGATED 委托
DISCOVER 发现
ASSOCIATE 关联
DISPATCH 派发
RANKER 排序器
""".trimIndent().split(Regex("\\s+")).chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] }

    /**
     * 按词直译一个长长的英文常量名（`READ_NETWORK_STATUS` → 读取网络状态）。
     *
     * 以前只要有一个词不认识就整条放弃，结果是系统新加的权限、厂商自定义的权限
     * 全片显示英文常量名 —— 用户看到的就是「还有没汉化的权限」。
     * 现在认识的词照翻、不认识的词原样留着（`READ_FOO_BAR` → 读取FOO BAR），
     * 只有整条一个词都不认识才返回空串（那种情况译出来也只有英文，不如直接给常量名）。
     * 纯数字段（`DEPRECATED_2`）原样拼上。
     */
    fun literalLabel(short: String): String {
        if (short.isEmpty()) return ""
        val sb = StringBuilder()
        var hit = false
        for (w in short.split('_')) {
            if (w.isEmpty()) continue
            val zh = WORD_ZH[w]
            if (zh != null) {
                sb.append(zh)
                hit = true
            } else if (w.all { it.isDigit() }) {
                sb.append(w)
            } else {
                sb.append(w).append(' ')
            }
        }
        return if (hit) sb.toString().trim() else ""
    }

    /** 字符串里有没有汉字。系统翻译缺失时 `loadLabel` 会给回英文常量名，用它区分 */
    fun hasCjk(s: String): Boolean = s.any { it.code in 0x4E00..0x9FFF }

    fun isKnownPerm(name: String): Boolean = permMap.containsKey(name)

    fun isKnownOp(op: String): Boolean = opMap.containsKey(op)

    /**
     * 「安装时权限」背后真正的闸门。
     *
     * 这类权限（前台服务·相机、高频传感器…）是普通权限，装的时候就定了，
     * `pm` 和 `appops` 都动不了它。但它们的实际能力往往还挂在另一个运行时权限上：
     * 前台服务里开相机要 CAMERA，高频采样身体传感器要 BODY_SENSORS。
     * 想拦住行为，去关那一个才有用 —— 界面上直接写出来，别让人对着
     * 「改不动」三个字干瞪眼。
     */
    val gatedBy: Map<String, List<String>> = mapOf(
        "FOREGROUND_SERVICE_CAMERA" to listOf("CAMERA"),
        "FOREGROUND_SERVICE_MICROPHONE" to listOf("RECORD_AUDIO"),
        "FOREGROUND_SERVICE_LOCATION" to listOf("ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION"),
        "FOREGROUND_SERVICE_CONNECTED_DEVICE" to listOf("BLUETOOTH_CONNECT"),
        "FOREGROUND_SERVICE_MEDIA_PROJECTION" to listOf("FOREGROUND_SERVICE"),
        "FOREGROUND_SERVICE_DATA_SYNC" to listOf("FOREGROUND_SERVICE"),
        "FOREGROUND_SERVICE_MEDIA_PROCESSING" to listOf("FOREGROUND_SERVICE"),
        "FOREGROUND_SERVICE_SHORT_SERVICE" to listOf("FOREGROUND_SERVICE"),
        "HIGH_SAMPLING_RATE_SENSORS" to listOf("BODY_SENSORS"),
        "BODY_SENSORS_BACKGROUND" to listOf("BODY_SENSORS"),
        "ACCESS_BACKGROUND_LOCATION" to listOf("ACCESS_COARSE_LOCATION"),
        "READ_MEDIA_VISUAL_USER_SELECTED" to listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO")
    )

    /**
     * 中文排序用的比较器。
     *
     * 直接比较字符串比的是 UTF-16 码位，汉字的顺序基本是乱的 ——
     * 用户看到的就是「没排序」。Collator 按拼音排，才符合直觉。
     * Collator 不是线程安全的，所以统一走 [zhCompare]。
     */
    private val zh: Collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE).apply {
        strength = Collator.PRIMARY
    }

    @Synchronized
    fun zhCompare(a: String, b: String): Int = zh.compare(a, b)

    /** 表里的原始顺序，界面按这个排，分组才不会乱 */
    val permOrder: Map<String, Int> = perms.withIndex().associate { it.value.name to it.index }
    val opOrder: Map<String, Int> = ops.withIndex().associate { it.value.name to it.index }

    fun isSensitive(name: String): Boolean =
        permMap.containsKey(name) && !HARMLESS.contains(name.removePrefix(PREFIX))

    /**
     * 权限中文名。表里没有就按词直译，直译不出来才留英文常量名。
     * （带 Context 的版本在 PkgRepo 里，会先问系统要自带的中文翻译。）
     */
    fun permLabel(name: String): String {
        permMap[name]?.let { return it.label }
        val short = name.removePrefix(PREFIX)
        return literalLabel(short).ifEmpty { short }
    }

    fun permGroup(name: String): String = permMap[name]?.group ?: "其他"

    /**
     * AppOp 的中文名。
     *
     * 表里没有的（厂商自己加的 op、将来系统新加的）先按同名权限找一个中文名 ——
     * 绝大多数 op 就是「权限 + op 双闸门」里的那半边，名字一样；
     * 再不行按词直译；实在找不到才退回 op 名。
     */
    fun opLabel(op: String): String = opMap[op]?.label
        ?: permMap[PREFIX + op]?.label
        ?: literalLabel(op).ifEmpty { op.removePrefix("android:") }

    fun opGroup(op: String): String = opMap[op]?.group
        ?: permMap[PREFIX + op]?.group
        ?: "其他"

    /**
     * 权限状态 → 中文。
     *
     * 注意「拒绝」和「每次询问」是两回事：前者用户明确关掉了，应用再请求也不弹窗；
     * 后者用户还没做过选择，应用下次用到时会弹窗问一次。
     *
     * 文案一律取自 [PermActions]，和菜单里的选项逐字一致 ——
     * 这里曾经写「已允许」「已拒绝」，菜单里写「允许」「拒绝」，
     * 同一件事两个说法，用户对不上。
     */
    fun permStateText(s: PermState?): String = when {
        s == null -> PermActions.T_UNSET
        s.granted && s.oneTime -> PermActions.T_ONCE
        s.granted -> PermActions.T_ALLOW
        s.decided -> PermActions.T_DENY
        else -> PermActions.T_ASK
    }

    /**
     * 把五花八门的写法归一到五个规范模式。
     *
     * 来源实在太杂：多数 ROM 的 `cmd appops get` 打 `allow` / `foreground`，
     * 定制 ROM 会打中文（「使用时允许」）、数字（0–4），或者带后缀（`allow; time=+1h`）。
     * 以前直接拿原字符串去 `when`,这些全落进 else 被原样显示，
     * 界面上就出现「使用时允许」这种和菜单里的「仅前台允许」对不上的词。
     *
     * 中文的判断顺序有讲究：先认「不允许 / 禁止 / 拒绝」，再认「仅前台 / 使用」，
     * 最后才认「允许」。反过来的话「不允许使用」里含「使用」，会被当成前台允许。
     */
    fun normalizeOpMode(raw: String): String {
        var t = raw.trim()
        // `allow; time=+1h2m` 只取分号/逗号前那一段
        val cut = t.indexOfFirst { it == ';' || it == ',' }
        if (cut >= 0) t = t.substring(0, cut).trim()
        t = t.lowercase(Locale.ROOT)
        if (t.isEmpty()) return ""
        return when {
            t == "0" || t.startsWith("allow") -> "allow"
            t == "1" || t.startsWith("ignore") -> "ignore"
            t == "2" || t.startsWith("deny") -> "deny"
            t == "4" || t.startsWith("foreground") -> "foreground"
            t == "3" || t.startsWith("default") -> "default"
            // 中文这一段的顺序不能动：必须先认「不允许 / 禁止 / 拒绝」，再认「前台 / 使用」。
            // 反过来的话「不允许使用」里含「使用」，会被当成「仅前台允许」——
            // 明明是拒绝，界面上却显示成前台允许，是最难自己发现的那种错。
            t.contains("不允许") || t.contains("禁止") || t.contains("拒绝") || t.contains("禁用") -> "deny"
            t.contains("仅前台") || t.contains("前台") || t.contains("使用") -> "foreground"
            t.contains("忽略") -> "ignore"
            t.contains("允许") -> "allow"
            t.contains("默认") || t.contains("未设置") -> "default"
            else -> ""
        }
    }

    /**
     * 归一 op 名字。
     *
     * `appops get` 不同版本打的写法不一样：
     *  - `READ_CLIPBOARD`（内部名，大写）
     *  - `android:read_clipboard`（公共名，带包前缀 + 小写）
     *  - `com.example:some_op`
     * 目录里存的是全大写、不带前缀的那种，所以这里统一成它，否则界面上
     * 一条 op 会被算成两条（一条有状态、一条「未设置」）。
     */
    fun normalizeOpName(raw: String): String {
        var t = raw.trim()
        val i = t.lastIndexOf(':')
        if (i >= 0) t = t.substring(i + 1).trim()
        t = t.removePrefix("OP_").removePrefix("op_")
        return t.uppercase(Locale.ROOT)
    }

    /** appop 模式 → 中文。文字与 [PermActions.list] 里的选项逐字一致 */
    fun opStateText(mode: String): String = when (normalizeOpMode(mode)) {
        "allow" -> PermActions.T_ALLOW
        "foreground" -> PermActions.T_FOREGROUND
        "ignore" -> PermActions.T_IGNORE
        "deny" -> PermActions.T_DENY
        "default" -> PermActions.T_DEFAULT
        else -> if (mode.isEmpty()) PermActions.T_UNSET else mode
    }

    val OP_MODES: List<String> = listOf("allow", "foreground", "ignore", "deny", "default")
    val OP_MODE_LABELS: List<String> = listOf(
        PermActions.T_ALLOW,
        PermActions.T_FOREGROUND,
        PermActions.T_IGNORE,
        PermActions.T_DENY,
        PermActions.T_DEFAULT
    )
}
