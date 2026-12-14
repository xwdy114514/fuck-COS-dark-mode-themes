# MCTGA · ColorOS 主题增强

让第三方 `.theme` 主题在 ColorOS 上应用后不被「试用到期」恢复成默认主题，并把主题里的插画／配色注入到不读主题资源的系统应用里。

- 包名：`xwdy.deepseek.test`
- 版本：`0.6.17`（versionCode 274）；云控配置带 ECDSA 签名，改完配置跑 `tools/sign-cloud.sh --upload`
- 系统门槛：ColorOS 11+ / realme UI 2.0+；跨版本兼容仍需对应设备验证，不能把本机测试等同全机型通过。

## 功能

| 功能 | 说明 | 依赖 |
|---|---|---|
| 交给主题商店 | 选 `.theme` 后复制到 `Download/MCTGA` 并打开商店详情页，由商店写入 | 无 |
| 主题直装 | 商店详情页的按钮层／试用层 hook：本地 `.theme` 直接「应用」、不设试用闹钟、到期广播不恢复默认 | LSPosed（作用域：主题商店） |
| 深色 / 浅色适配 | 从主题包里取窗口背景（`window_bg_dark_<包名>` / `window_bg_light_<包名>`）注入各系统应用窗口底层；SystemUI 控制中心日间半透明、夜间用主题配色 | LSPosed（须勾满 `module/res/values/arrays.xml` 的 43 项作用域） |
| 主题混搭 | 从商店缓存或 `Download` 里的 `.theme` 按区块混搭，导出 `ColorOS17-混搭-<时间>.theme` | Root / Shizuku |
| 主题锁定 / 解锁 | `Themes` 空文件 + `pm suspend`，作为额外保险 | Root / Shizuku |
| 诊断 | 一键收集状态与通道输出，可复制 / 分享 | 无 |
| 赞助 | 「更多选项 → 赞助支持」里内置微信 / 支付宝收款码，自愿扫码，不解锁任何功能 | 无 |

深色／浅色适配最初是独立模块（`com.eta.darkinject`），0.6.4 起并入主程序 `DarkInject.java`（原来的独立模块请停用，不要两个同时开）。所有插画素材都从主题包里读取，**APK 不内置主题素材**（只有应用图标与赞助二维码）。

## 环境要求

- ColorOS 11+ / realme UI 2.0+，由 `OsVersion` 统一判定
- LSPosed（Zygisk）
- Root（KernelSU / Magisk）或已启动的 Shizuku

## 安装

1. 安装 `out/MCTGA-0.6.17.apk`（或在工程根目录执行 `sh install.sh`）
2. LSPosed 中启用模块，作用域勾满 `module/res/values/arrays.xml` 里的 **43 项**：40 个适配包 + `com.coloros.calculator` + `com.android.systemui` + `com.heytap.themestore`
3. 给 MCTGA 授予 Root（KernelSU / Magisk）或 Shizuku 授权
4. 之前装过独立深色模块 `com.eta.darkinject` 的话请停用它（功能已并入主程序）

> 装完／改完模块要 `am force-stop` 目标应用（含 `com.heytap.themestore`）才会加载新代码。

## 使用

1. 在 MCTGA 选 `.theme` → 交给主题商店 → 商店里点「应用」（按钮层／试用层 hook 已内置）
2. 需要额外保险时可在「手动操作」里「锁定主题」；换主题前先「解锁」
3. 换主题后把目标应用 `am force-stop` 一次，进程里旧的素材才会换掉
4. 主题混搭在「工具」卡里进入

## 赞助

项目完全免费、没有任何付费功能；赞助是自愿的，**不解锁任何东西，也不影响任何功能**。扫码请核对收款方。

<table>
  <tr>
    <th align="center">微信</th>
    <th align="center">支付宝</th>
  </tr>
  <tr>
    <td align="center"><img src="module/res/drawable-nodpi/sponsor_wechat.png" width="220" alt="微信赞助码"></td>
    <td align="center"><img src="module/res/drawable-nodpi/sponsor_alipay.png" width="220" alt="支付宝赞助码"></td>
  </tr>
</table>

## 构建

```sh
export TOOLCHAIN_PREFIX=/path/to/toolchain   # bin/aapt2、share/java/d8.jar、apksigner.jar、JDK
export ANDROID_JAR=/path/to/android-35/android.jar
export XPOSED_API=$PWD/tools/XposedBridgeAPI-82.jar
export KEYSTORE=$PWD/tools/eta.keystore       # 必须沿用，否则无法覆盖安装
sh build.sh
```

产物名取自 `module/AndroidManifest.xml` 的 `versionName`，输出到 `out/`。构建前会按 `tools/toolchain.env` 校验工具链（JDK 21 / R8 9.4.34 / android.jar API 35）。

## 已知限制

- 主题商店主界面的背景被商店自身的不透明层挡住（清 COUI 图层会导致商店闪退，目前保留详情页背景、主界面不显示）
- 主题商店更新可能清空 `Android/data/com.heytap.themestore/files`，此时「锁定目录」会显示读不了；重建成 0 字节 `files/Themes` 即恢复
- 主题商店的「默认主题」详情页没有对外入口，只能打开「我的资源」列表再点进去
- 主题素材要点进应用后才会被读取，换主题后需要重新打开目标应用

## 许可

GPL-3.0 + Commons Clause，见 `LICENSE`。基于 **fuck COS dark mod theme** 继续开发；
修改 / 衍生作品必须继续开源，不得销售。

### 对齐（Android 11+ 安装必需）

`resources.arsc` 必须是 STORED 且 4 字节对齐。0.5.5 起主包 `build.sh` 自动编译并运行 `tools/Align.java`，不再依赖手工设置 `ALIGN_CLASSES`。

### 0.5.5 整理与验证

- 构建前统一校验 `tools/toolchain.env`；缺原密钥会停止，不会自动换证书。`D8_JAR` 可指向同哈希的 9.4.34 文件。
- `sh tests/run.sh`：24 项隔离逻辑回归；它使用最小 Android View 替身，不代表真机 UI 全面通过。

### 0.5.6 无主题时停用注入

必须在 /data/theme 根目录找到真实有效的应用主题 ZIP 才允许注入；配置文件、残留 UUID、补齐缓存和下载的 .theme 不能单独激活。默认主题/状态无法确认时走原生界面。切换主题或更新模块后重新打开目标应用；已运行进程中的旧资源不会凭空还原。不主动重启 SystemUI。

## 版本记录（0.5.2 → 0.6.17）

| 版本 | versionCode | 时间 | 要点 |
|---|---|---|---|
| 0.5.2 | 222 | 2026-11-05 | 撤销深色适配的密码门：删除连点版本号入口、`DARK_SALT/DARK_HASH`、`dark_unlocked`；深色卡片改为 Root + LSPosed 就绪即可见（仅一个判据） |
| 0.5.3 | 223 | 2026-11-06 | 云控配置加 ECDSA P-256 验签 + `seq` 防重放；`tools/CloudSign.java`、`tools/sign-cloud.sh`。内部冒烟包，无独立发布 APK |
| 0.5.4 | 224 | 2026-11-06 | 验签正式生效；云控编辑器 1.1→1.3（「签名并发布」、su 多路径探测、无 root 时落文件 + 剪贴板兜底）；响应体限 64KiB |
| 0.5.5 | 225 | 2026-11-18 | 第一轮保守整理：`Texts` 弱引用状态、RootShell/quote 统一、生命周期与销毁保护、删三个自递归 Hook、`build-common.sh` 统一校验、24 项隔离回归 |
| 0.5.6 | 226 | 2026-11-18 | 新增 `AppliedTheme` 门槛：只有 `/data/theme` 根目录真实有效的 `com.*` ZIP 才允许注入；旧缓存、下载的 `.theme`、残留 UUID 都不算 |
| 0.5.7 | 227 | 2026-11-18 | 主应用文案统一：152 种/154 处字符串，默认文本表 163 项（`tools/CopyCatalog.java` 生成），旧覆盖备份迁移 |
| 0.5.8 | 228 | 2026-11-18 | 现有单页 UI 优化：设备/手动操作/更多选项/帮助改为可折叠区，按钮自适应高度 ≥48dp，窄屏 <380dp 与 fontScale >1.15 走纵向分支，辅助文字对比度提升；业务逻辑未改 |
| 0.5.9-beta24 | 252 | 2026-11-29 | **深色适配整体移除**（临时）：`Hook.java` 60 KB→5 KB 只留主题商店按钮层/试用层，删 `SettingsDark.java`，主界面深色整节 UI/开关/补齐弹窗/SystemUI 重启一并删除，`xposed_scope` 22→1 |
| 0.6 | 253 | 2026-11-29 | 版本名从 `0.5.9-beta24` 转正式线 `0.6`（行为不变，仍是深色适配已移除的纯主题常驻版）；准备开源发布 |
| 0.6.1 | 254 | 2026-11-29 | 新增「赞助支持」界面（更多选项 → 赞助支持，内置微信/支付宝收款码，二维码压到 900 宽、白底 PNG，共约 440 KB）；关于页去掉"无有效主题时不注入背景"的深色残留句子 |
| 0.6.2 | 255 | 2026-12-04 | 签名自校验（`Integrity.java`）：读取本 APK 签名证书指纹与内置官方指纹比对，非官方重打包包弹提示但不阻断 |
| 0.6.3 | 258–260 | 2026-12-13/14 | ColorOS 化 UI + 主界面布局重排；主题混搭（`MixActivity` / `MixHistory`）并入主程序：按区块混搭、导出 `ColorOS17-混搭-<时间>.theme`、带进度条与历史记录；`.theme` 也可当区块来源 |
| 0.6.4–0.6.5 | 261–262 | 2026-12-14 | DarkInject 并入主程序 `DarkInject.java`（`xposed_init` 两行，作用域 40 + 主题商店）；随后用 DarkInject 0.77 重写并补日夜窗口素材，主题包 v10 → v11 |
| 0.6.6–0.6.7 | 263–264 | 2026-12-14 | 混搭区块中文名 32 → 56 条；计算器 `com.coloros.calculator` 加入适配（作用域 42 → 43），主题包 v11 → v12 |
| 0.6.8–0.6.11 | 265–268 | 2026-12-14 | 主题商店闪退的取舍：`clearPlainBg` 只清 `android.*`/`androidx.*` 容器，厂商自绘控件（`com.coui.*`）不清；完成页背景不崩，主界面背景被商店自身层挡住 |
| 0.6.12–0.6.17 | 269–274 | 2026-12-14 | MCTGA 自身与混搭页加主题背景；卡片半透明、模板行勾选框、区块 COUI 小菜单；计算器/SystemUI 配色完善；「更多 → 重启 SystemUI」手动按钮、「所有文件访问」自动请求、赞助码存相册并跳转；0.6.17 收尾递增版本号 |

完整逐版本改动见 git 提交记录。
