# 权限台 permctl

自用 Android 权限管理工具。LineageOS 自带的权限管理器只覆盖「运行时权限」，
管不到 AppOps（剪贴板读取、后台运行、开机自启、悬浮窗…），也没有「新装应用按默认规则收紧」。
这个 app 补这两块。

- **只走 root**，不需要 Shizuku / ADB
- **零常驻、零通知**：没有前台服务、没有定时任务、没有开机自启
- **全中文**：权限名和 AppOps 名都按中文目录显示
- 不上架任何应用商店

## 三个页签

**按应用** — 列出全部已装应用，右侧徽标是「几项敏感权限」。点进去看该应用申请过的**全部**权限 +
AppOp，逐项改。长按应用可加入白名单（白名单里的应用永远不被新装规则处理）。
AppOps 段默认只显示和这个应用申请过的权限有关的那些（`cmd appops get` 会把系统给这个
uid 记过的一切都吐出来，其中大半是它没申请过的），要看全部勾「显示全部」。

**按权限** — 按分组列出权限，显示「几个应用持有」。默认只列有应用被允许的权限，
勾上「显示未授予权限」连「有人申请但没授予」的一起列。顶部可搜索（中文名或英文常量都行）。
点进去看申请者，可单个改或长按多选批量改；应用按「允许 / 仅前台允许 / 每次询问 /
忽略·拒绝」四档分开排。

末尾单独一组「没有对应权限的 AppOp」：剪贴板读写、后台运行这些系统里没有对应的
`android.permission.*`，只有 AppOp 开关 —— 以前在「按权限」页怎么翻都找不到，不是漏了，
是它压根不叫权限。

**新装应用权限** — 和「按权限」同一份清单、同一个顺序，每行显示新装应用时的动作，默认全是
「不修改」。点一行可改成撤销 / 忽略 / 拒绝 / 仅前台允许，之后新装的应用会自动按规则收紧。
安装时授予的普通权限照样列出，但标「改不动」—— 规则对它没有作用，假装能管比不显示更糟。
只有 AppOps、没有对应权限的那几项（剪贴板、后台运行）单独列在最后。顶部同样可搜索。

> 名词：**AppOp** 是系统里的一条独立开关（`CAMERA`、`WAKE_LOCK`、`CLIPBOARD`…），
> **`appops`** 是读写这些开关的命令（`cmd appops set <包名> <AppOp> allow`）。
> 界面上单条一律叫 AppOp，列表标题写「AppOp 开关（命令行里叫 appops）」。

## 新装规则怎么生效

两条路，互为兜底：

1. `PACKAGE_ADDED` 广播（豁免隐式广播限制，manifest 注册就能收到）
2. 每次打开 app 时回补扫描，补上被强制停止期间漏掉的

五条必须守住的约束，代码里都实现了：

- **只收紧，不授权**。规则动作只有 revoke / ignore / deny / foreground，没有 grant。
  规则写错最坏是某个应用缺权限，而不是一批应用被静默授权。
- **跳过更新**。`EXTRA_REPLACING=true` 直接返回，否则每次应用更新都会把用户手动给的权限撤一遍。
- **每个包只自动套一次**。记在 `known` 里，之后用户手动改的不再被覆盖。
- **卸载时清掉 `known`**。不清的话「卸载 → 重装」会被当成已经处理过，规则一条都不生效。
- **首次启动不套用**。第一次运行只把当时的包名记成基线，规则从下一个新装开始生效。


「应用到已装应用」是手动触发的，会先试算并列出将改动的项，确认后才执行。

## 实现要点

- **取数只走三条命令**：`dumpsys package`（全量一次，解析后缓存）、
  `cmd appops get <pkg>`（单应用）、`pm list` / PackageManager（应用清单）。
  绝不「每个应用跑一次 su」—— 200 个包就是 200 次进程创建，界面直接废掉。
- **写后重读**。`pm` 命令失败时经常仍返回 0，所以每次改完都重新 `dumpsys` / `appops get`
  读一遍真相再刷新界面，不靠返回码判断。
- **常驻 root shell**（移植自 GcmWatch）：命令写进 shell 的 stdin，用哨兵行取回退出码。
  批量改几十项时，单条成本从「一次进程创建」降到「一次管道写入」。会话异常自动退回一次性 su。
  输出缓冲是原地查找的：只从上次扫到的位置往后找哨兵，只切出命令输出那一段 ——
  `dumpsys package` 有四五 MB，以前每轮都整份复制再从 0 扫，是 O(n²)。
- **界面线程不做 binder**：权限清单、每个权限「能不能改」、应用名和图标，全部在
  后台线程算好放进缓存，主线程只做渲染。
- **纯 framework，无 AndroidX**，APK 几百 KB。

## 已知边界

- **权限全列，不再按目录过滤**。目录（`Catalog.kt`）只管中文名和分组；
  目录里没有的权限照样显示，名字依次回落到「系统自带的中文翻译 → 按词直译 → 常量名」。
  直译是逐词查表（`READ_NETWORK_STATUS` → 读取网络状态），有一个词不认识就整条放弃，
  不留半中半英。AppOp 同理。
- **AppOp 与权限的配对取自 AOSP**（`AppOpsManager` 里 `setPermission(...)` 的声明，73 条），
  所以「悬浮窗 / 使用情况 / 修改系统设置 / 管理全部文件 / 未知来源安装」这些
  普通权限也能在本应用里直接改 —— 它们真正的开关是 appop，`pm` 本来就改不动。
  只有三类不在里面：`ACCESS_LOCAL_NETWORK`（系统没给它 appop）、无障碍、通知使用权
  （这两个真正生效的状态存在 secure settings 里，改 appop 不起作用）。
- **安装时权限默认改不动，但可以「硬改」。** `INTERNET`、`MODIFY_AUDIO_SETTINGS`、
  `HIGH_SAMPLING_RATE_SENSORS`、`ACCESS_NETWORK_STATE`、`FOREGROUND_SERVICE_*` 这些是普通权限，
  装的时候系统就给了，没有运行时开关，也没有对应 appop —— `pm` 和 `appops` 都不认。
  界面会直说原因，并在有「真正的闸门」时指出来（例如前台服务·相机受 `CAMERA` 控制）。
- **要真改，只能动授予记录**：「按应用」→ 点开应用 → 点那条权限 → 「写入撤销」，
  会把 `/data/system/packages.xml` 里这个包的 `<item name="…" granted="true"/>` 改成 `false`。
  代价写在按钮旁边：**必须重启（或软重启框架）才生效**，而且**应用升级/重装后系统会按
  权限等级重新授予**，得再写一次。改过的条目会登记下来，下次打开这个应用时对照真实状态，
  发现又变回授予了就摆一条「重写」入口。
- **写系统文件的四条护栏**：原文件先备份到 `/data/local/tmp/permctl/packages.xml.bak`；
  只改一个属性值（文件长度只允许差 1 字节），不动结构；写盘前用 XML 解析 + `<package>`
  数量核对校验，不过就一个字都不写；写临时文件 → 对齐 owner/mode/SELinux 标签 →
  `mv` 原子替换。文件解析失败会让系统认为整份包信息损坏、所有应用的权限记录一起丢，
  所以这四条一条都不能省。
- `targetSdk 37`（Android 17）。从 35 起窗口强制边到边，所以界面改成
- **op 存在性要探，但探测失败不算不存在**。op 名字随系统版本增删，所以用之前先
  `query-op` 探一次；只有输出里明确写了 `unknown operation` 才判定这台机器没有，
  命令本身报错（ROM 差异、SELinux）按「有」处理 —— 否则一堆本来能改的 op 会被误判成
  「改不动」。
- **改了不生效会说**。运行时权限的 AppOp 很多系统在权限检查里根本不看（蓝牙广播、
  附近设备是典型），所以「忽略 / 拒绝 / 仅前台允许」会同时撤销运行时权限；
  写完还会 `query-op` 回读，模式没变的会报出来，而不是假装成功。
- `dumpsys` / `appops` 都是文本输出，跨版本格式可能变。解析失败时显示「未知」而不是猜。
- 快照有 5 分钟 TTL；在别处改过想立刻看到真相，点顶栏的「重新读取」。
- **按权限页默认只列「有应用被允许」的权限**（计数受「显示系统应用」开关影响）。
  系统里上千个权限条目，绝大多数在任何机器上都没人申请，全列出来只会把
  真正在用的挤到看不见的地方。想看「申请了但没给」的，勾上「显示未授予权限」。
  搜索时不受这两个过滤限制：明确找一个权限，就算没人用也列出来。
- **安装时授予的普通权限怎么才能改**：这类权限没有运行时开关，`pm` 和 `appops`
  都不认。想拦行为可以先改它背后的那道闸（如果它还有对应 AppOp 或依赖别的运行时权限），
  想真的撤掉这条权限就只有写 `/data/system/packages.xml`（本应用内可一键做，见上），
  或者停用/卸载应用、改 APK 的 manifest 重新签名安装。
- **软重启 = 杀 system_server**（`kill -9 $(pidof system_server)`）。不用
  `setprop ctl.restart zygote` 是因为 `ctl.*` 只允许 init 自己写，多数 ROM 连 root
  也被 SELinux 挡住。软重启会结束所有应用进程，没保存的东西会丢，所以不强制、只在
  写完记录后问一次。
- `targetSdk 37`（Android 17）。从 35 起窗口强制边到边，所以界面改成
  NoActionBar + 自绘顶栏，状态栏 / 导航栏 / 输入法的高度由 `Edge.kt` 补 padding，
  不再依赖 ActionBar 自己处理 insets。
- 撤销运行时权限会立刻杀掉目标应用进程，这是系统行为，不是这个 app 干的。

## 构建

CI 全自动（`.github/workflows/build.yml`）：

- AGP 9.5.0 + Gradle 9.6.0 + JDK 17 + compileSdk 37（Android 17）
- 签名库从私有仓库 `lieqijun/keystore` 拉 `app.p12`，别名用 `keytool` 自动探测
- 密码优先取 `KEYSTORE_PASSWORD` secret，没有就读 keystore 仓库里的 `KEYSTORE_PASSWORD` 文件
- 签名后 `apksigner verify --print-certs` 校验，再删掉签名库
- push 到 `main` 出测试包（artifact），打 `v*` tag 出 Release

`versionCode` 只负责「能覆盖安装」，与版本名分开算：

| | 版本名 | versionCode |
|---|---|---|
| 测试包（push main） | `0.0.<n>-dev`，n 从 1 开始每次 +1 | `1000000 + CI 运行序号` |
| 正式版（打 `v*` tag） | tag 上的版本，从 `1.0.0` 开始 | `2000000 + 语义版本` |

测试包的 versionCode 用运行序号（只增不减）而不是 n，是因为机器上已经装过的
老测试包是 `1000000`，降级会被系统拒绝安装。

## 目录

```
app/src/main/java/com/lieqijun/permctl/
    MainActivity.kt          三个页签：按应用 / 按权限 / 新装应用权限
    AppDetailActivity.kt     单个应用的权限与 AppOp
    PermDetailActivity.kt    单个权限的申请者
    PermActions.kt           动作清单与执行（三个页面共用，文案只定义一次）
    RootShell.kt             常驻 root shell + 一次性 su 兜底
    Shell.kt                 pm grant/revoke、cmd appops set
    PkgRepo.kt               dumpsys / appops 解析
    Policy.kt                新装规则引擎
    Store.kt                 规则、日志、已知包名、白名单
    Catalog.kt               权限与 AppOps 的中文目录
    InstallReceiver.kt       PACKAGE_ADDED / PACKAGE_REMOVED
    RowAdapter.kt            所有列表共用的适配器
```
