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
其他系统权限|KILL_ALL_BACKGROUND_PROCESSES|结束后台进程
其他系统权限|RUN_IN_BACKGROUND|后台运行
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
隐私读取|READ_SKIN_TEMPERATURE|读取皮肤温度
隐私读取|READ_OXYGEN_SATURATION|读取血氧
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

    fun isKnownPerm(name: String): Boolean = permMap.containsKey(name)

    fun isKnownOp(op: String): Boolean = opMap.containsKey(op)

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

    fun permLabel(name: String): String =
        permMap[name]?.label ?: name.removePrefix(PREFIX)

    fun permGroup(name: String): String = permMap[name]?.group ?: "其他"

    /**
     * AppOp 的中文名。
     *
     * 表里没有的（厂商自己加的 op、将来系统新加的）先按同名权限找一个中文名 ——
     * 绝大多数 op 就是「权限 + op 双闸门」里的那半边，名字一样；
     * 实在找不到就退回 op 名本身，至少别显示成空白。
     */
    fun opLabel(op: String): String = opMap[op]?.label
        ?: permMap[PREFIX + op]?.label
        ?: op.removePrefix("android:")

    fun opGroup(op: String): String = opMap[op]?.group
        ?: permMap[PREFIX + op]?.group
        ?: "其他"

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
