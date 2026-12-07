# 权限台 permctl

自用 Android 权限管理工具。LineageOS 自带的权限管理器只覆盖「运行时权限」，
管不到 AppOps（剪贴板读取、后台运行、开机自启、悬浮窗…），也没有「新装应用按默认规则收紧」。
这个 app 补这两块。

- **只走 root**，不需要 Shizuku / ADB
- **零常驻、零通知**：没有前台服务、没有定时任务、没有开机自启
- **全中文**：权限名和 AppOps 名都按中文目录显示
- 不上架任何应用商店

## 三个页签

**按应用** — 列出全部已装应用，右侧徽标是「几项敏感权限」。点进去看该应用的全部运行时权限 +
AppOps，逐项改。长按应用可加入白名单（白名单里的应用永远不被新装规则处理）。

**按权限** — 按分组列出权限目录里的每一项，显示「几个应用持有」。点进去看持有者，可单个撤或全部撤。

**新装权限** — 把所有「管得动」的权限摊成一张表，每行显示新装应用时的动作，默认全是
「不修改」。点一行可改成撤销 / 忽略 / 拒绝 / 仅前台，之后新装的应用会自动按规则收紧。
只有 AppOps、没有对应权限的那几项（剪贴板、后台运行）单独列在最后。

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
  目录里没有的权限照样显示，名字回落到系统自带的中文翻译，实在没有才退成常量名。
  AppOps 同理：`cmd appops get` 报出来的全列，目录外的显示原始 op 名。
- **AppOp 与权限的配对取自 AOSP**（`AppOpsManager` 里 `setPermission(...)` 的声明，73 条），
  所以「悬浮窗 / 使用情况 / 修改系统设置 / 管理全部文件 / 未知来源安装」这些
  普通权限也能在本应用里直接改 —— 它们真正的开关是 appop，`pm` 本来就改不动。
  只有三类不在里面：`ACCESS_LOCAL_NETWORK`（系统没给它 appop）、无障碍、通知使用权
  （这两个真正生效的状态存在 secure settings 里，改 appop 不起作用）。
- **op 存在性要探**。op 名字随系统版本增删，所以每次要用之前先 `query-op` 探一次，
  不存在就直说，不弹一堆点了没反应的选项。
- `dumpsys` / `appops` 都是文本输出，跨版本格式可能变。解析失败时显示「未知」而不是猜。
- 快照有 5 分钟 TTL；在别处改过想立刻看到真相，点顶栏的「重新读取」。
- **按权限页只列「有应用申请」的权限**（计数受「显示系统应用」开关影响）。
  系统里上千个权限条目，绝大多数在任何机器上都没人申请，全列出来只会把
  真正在用的挤到看不见的地方。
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

`versionCode` 用 `major*1000000 + minor*1000 + patch`，不用 `GITHUB_RUN_NUMBER`
（那个会随仓库重建归零，导致无法覆盖升级）。非 tag 构建固定 `1.0.0-dev / 1000000`。

## 目录

```
app/src/main/java/com/lieqijun/permctl/
    MainActivity.kt          三个页签：按应用 / 按权限 / 新装权限
    AppDetailActivity.kt     单个应用的权限与 AppOps
    PermDetailActivity.kt    单个权限的持有者
    RootShell.kt             常驻 root shell + 一次性 su 兜底
    Shell.kt                 pm grant/revoke、cmd appops set
    PkgRepo.kt               dumpsys / appops 解析
    Policy.kt                新装规则引擎
    Store.kt                 规则、日志、已知包名、白名单
    Catalog.kt               权限与 AppOps 的中文目录
    InstallReceiver.kt       PACKAGE_ADDED / PACKAGE_REMOVED
    RowAdapter.kt            所有列表共用的适配器
```
