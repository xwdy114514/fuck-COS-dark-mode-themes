# MCTGA · ColorOS 主题增强

让第三方 `.theme` 主题在 ColorOS 上应用后不被「试用到期」恢复成默认主题。

> **0.6 起，深色适配（把主题插画/配色注入不读主题资源的应用）临时从主程序移除**，
> 当前版本只做「第三方主题常驻」：应用后不让试用到期把它恢复成默认。

- 包名：`xwdy.deepseek.test`
- 版本：`0.6.1`（versionCode 254）；云控配置带 ECDSA 签名，改完配置跑 `tools/sign-cloud.sh --upload`
- 系统门槛：ColorOS 11+ / realme UI 2.0+；跨版本兼容仍需对应设备验证，不能把本机测试等同全机型通过。

## 功能

| 功能 | 说明 | 依赖 |
|---|---|---|
| 交给主题商店 | 选 `.theme` 后复制到 `Download/MCTGA` 并打开商店详情页，由商店写入 | 无 |
| 试用不回收 | 详情页「应用」直接可用、不设试用闹钟、到期广播不恢复默认 | LSPosed（作用域：主题商店） |
| 主题锁定 / 解锁 | `Themes` 空文件 + `pm suspend`，作为额外保险 | Root / Shizuku |
| 诊断 | 一键收集状态与通道输出，可复制 / 分享 | 无 |
| 赞助 | 「更多选项 → 赞助支持」里内置微信 / 支付宝收款码，自愿扫码，不解锁任何功能 | 无 |

深色适配（背景注入、顶栏黑块清理、联系人/短信补齐、SystemUI 配色）已在 0.5.9-beta24 移除，改完再回来。

## 环境要求

- ColorOS 11+ / realme UI 2.0+，由 `OsVersion` 统一判定
- LSPosed（Zygisk）
- Root（KernelSU / Magisk）或已启动的 Shizuku

## 安装

1. 安装 `out/MCTGA-0.6.1.apk`（或在工程根目录执行 `sh install.sh`）
2. LSPosed 中启用模块，作用域勾选 **主题商店（`com.heytap.themestore`）**，按 `module/res/values/arrays.xml`
3. 给 MCTGA 授予 Root（KernelSU / Magisk）或 Shizuku 授权

> 0.5.9-beta24 起模块只为主题商店工作，其它包不再被注入；装完/改完要 `am force-stop com.heytap.themestore` 让新代码进进程。

## 使用

1. 在 MCTGA 选 `.theme` → 交给主题商店 → 商店里点「应用」（试用层的 hook 已内置）
2. 需要额外保险时可在「手动操作」里「锁定主题」；换主题前先「解锁」
3. 换主题后 `am force-stop` 目标应用，进程里 mmap 的旧素材才会换掉

## 构建

```sh
export TOOLCHAIN_PREFIX=/path/to/toolchain   # bin/aapt2、share/java/d8.jar、apksigner.jar、JDK
export ANDROID_JAR=/path/to/android-35/android.jar
export XPOSED_API=$PWD/tools/XposedBridgeAPI-82.jar
export KEYSTORE=$PWD/tools/eta.keystore       # 必须沿用，否则无法覆盖安装
sh build.sh
```

产物名取自 `module/AndroidManifest.xml` 的 `versionName`，输出到 `out/`。

## 已知限制

- 0.5.9-beta24 起没有深色适配：设置、SystemUI 等界面回到系统原生配色
- 主题商店更新可能清空 `Android/data/com.heytap.themestore/files`，此时「锁定目录」会显示读不了；重建成 0 字节 `files/Themes` 即恢复
- 主题商店的「默认主题」详情页没有对外入口，只能打开「我的资源」列表再点进去

## 许可

GPL-3.0 + Commons Clause，见 `LICENSE`。基于 **fuck COS dark mod theme** 继续开发；
修改 / 衍生作品必须继续开源，不得销售。

### 对齐（Android 11+ 安装必需）

`resources.arsc` 必须是 STORED 且 4 字节对齐。0.5.5 起主包 `build.sh` 自动编译并运行 `tools/Align.java`，不再依赖手工设置 `ALIGN_CLASSES`。

### 0.5.5 整理与验证

- 构建前统一校验 `tools/toolchain.env`；缺原密钥会停止，不会自动换证书。`D8_JAR` 可指向同哈希的 9.4.34 文件。
- `sh tests/run.sh`：24 项隔离逻辑回归；它使用最小 Android View 替身，不代表真机 UI 全面通过。
- 本轮不重写整体 UI、不迁移主题缓存协议、不改变云控签名格式。

### 0.5.6 无主题时停用注入

必须在 /data/theme 根目录找到真实有效的应用主题 ZIP 才允许注入；配置文件、残留 UUID、补齐缓存和下载的 .theme 不能单独激活。默认主题/状态无法确认时走原生界面。切换主题或更新模块后重新打开目标应用；已运行进程中的旧资源不会凭空还原。不主动重启 SystemUI。

## 版本记录（0.5.2 → 0.5.8）

| 版本 | versionCode | 时间 | 要点 |
|---|---|---|---|
| 0.5.2 | 222 | 2026-11-05 | 撤销深色适配的密码门：删除连点版本号入口、`DARK_SALT/DARK_HASH`、`dark_unlocked`；深色卡片改为 Root + LSPosed 就绪即可见（仅一个判据） |
| 0.5.3 | 223 | 2026-11-06 | 云控配置加 ECDSA P-256 验签 + `seq` 防重放；`tools/CloudSign.java`、`tools/sign-cloud.sh`。内部冒烟包，无独立发布 APK |
| 0.5.4 | 224 | 2026-11-06 | 验签正式生效；云控编辑器 1.1→1.3（「签名并发布」、su 多路径探测、无 root 时落文件 + 剪贴板兜底）；响应体限 64KiB |
| 0.5.5 | 225 | 2026-11-18 | 第一轮保守整理：`Texts` 弱引用状态、RootShell/quote 统一、生命周期与销毁保护、删三个自递归 Hook、`build-common.sh` 统一校验、24 项隔离回归 |
| 0.5.6 | 226 | 2026-11-18 | 新增 `AppliedTheme` 门槛：只有 `/data/theme` 根目录真实有效的 `com.*` ZIP 才允许注入；旧缓存、下载的 `.theme`、残留 UUID 都不算 |
| 0.5.7 | 227 | 2026-11-18 | 主应用文案统一：152 种/154 处字符串，默认文本表 163 项（`tools/CopyCatalog.java` 生成），旧覆盖备份迁移 |
| 0.5.8 | 228 | 2026-11-18 | 现有单页 UI 优化：设备/手动操作/更多选项/帮助改为可折叠区，按钮自适应高度 ≥48dp，窄屏 <380dp 与 fontScale >1.15 走纵向分支，辅助文字对比度提升；业务逻辑未改 |
| 0.5.9-beta24 | 252 | 2026-11-29 | **深色适配整体移除**（临时）：`Hook.java` 60 KB→5 KB 只留主题商店按钮层/试用层，删 `SettingsDark.java`，主界面深色整节 UI/开关/补齐弹窗/SystemUI 重启一并删除，`xposed_scope` 22→1|
| 0.6 | 253 | 2026-11-29 | 版本名从 `0.5.9-beta24` 转正式线 `0.6`（行为不变，仍是深色适配已移除的纯主题常驻版）；准备开源发布 |
| 0.6.1 | 254 | 2026-11-29 | 新增「赞助支持」界面（更多选项 → 赞助支持，内置微信/支付宝收款码，二维码压到 900 宽、白底 PNG，共约 440 KB）；关于页去掉"无有效主题时不注入背景"的深色残留句子 |

完整逐版本改动见 git 提交记录。
