# NOTICE / 开源许可与借鉴声明

神游安全（Shenyou Security）v17.92 应用层源码包
日期：2026-12-31

本文件说明本源码包中包含的第三方组件、借鉴/参考过的开源项目以及边界。
本项目原创代码采用 MIT 许可证（见 `LICENSE`）；第三方组件保持其各自许可证（见 `THIRD_PARTY_LICENSES/`）。**MIT 不覆盖第三方组件。**

---

## 一、直接包含或编译时依赖的第三方组件

| 组件 | 作者 / 来源 | 许可证 | 在本项目中的位置 / 用途 |
|---|---|---|---|
| Shizuku API | RikkaApps / https://github.com/RikkaApps/Shizuku | Apache-2.0 | `app/rikka/shizuku/`、`app/moe/shizuku/`；无线 ADB/Shizuku 兼容。源码来自反编译/适配的 Shizuku API，部分接口为适配本应用有修改；原版权归 RikkaApps 及贡献者。 |
| Sui | RikkaApps / https://github.com/RikkaApps/Sui | GPL-3.0 | `app/rikka/sui/Sui.java`；由 `ShizukuProvider` 引入，用于 Sui 环境兼容。**该文件按 GPL-3.0 分发，不属于 MIT 授权范围**；再分发包含它的组合作品时请遵守 GPL-3.0。 |
| libadb-android | Muntashir Al-Islam / https://github.com/MuntashirAkon/libadb-android | GPL-3.0-or-later 或 Apache-2.0（本项目按 **Apache-2.0** 选项使用） | 编译依赖（未把 jar 放入本源码包）；`NativeAdbBridge` 用于连接无线 ADB。版权归 Muntashir Al-Islam。 |
| SPAKE2-Java | Muntashir Al-Islam / https://github.com/MuntashirAkon/spake2-java | LGPL-3.0 | libadb-android 的配对依赖；编译时以未修改的 jar 形式带入 APK。 |
| Conscrypt | Google / Conscrypt contributors / https://github.com/google/conscrypt | Apache-2.0 | 编译时带入 APK，供无线 ADB TLS 使用。 |
| Bouncy Castle (bcprov 1.81) | Legion of the Bouncy Castle Inc. / https://www.bouncycastle.org | Bouncy Castle Licence（MIT 风格，全文见 `THIRD_PARTY_LICENSES/BouncyCastle-License.txt`） | 编译时带入 APK，用于证书/加密相关操作。 |
| Android / AOSP API | Android Open Source Project | Apache-2.0 | 使用公开 Android SDK/框架 API；`ProtectedPackages` 等平台行为作为设计参考，本包未包含 AOSP 源码。 |

说明：
- 本包不包含这 4 个编译依赖的 jar（libadb/spake2/conscrypt/bouncycastle），也不包含模板 APK、签名密钥或构建产物；要重建 APK 需自行按上游许可证取得对应版本。
- 若分发包含 Sui(GPL-3.0)、SPAKE2(LGPL-3.0) 等组件的 APK，请按各自许可证履行义务（保留声明、提供对应源码/替换方式等）；本文件不构成法律意见。

---

## 二、明确借鉴过的项目（设计/思路）

### 2.1 代码中明确标注借鉴
- **MioLockKill** — https://github.com/MiniDrunKeer/MioLockKill
  - 许可：项目原创代码 Apache-2.0；仓库中游龙安全护盾/策略模块为 AGPL-3.0（见其 `NOTICE.md`）。
  - 借鉴内容：`SelfGuard`（`app/defense/SelfGuard.java`）注释明确写明借鉴其 `assets/keep_alive_daemon.sh` 的“关键 settings 基线/哈希对比 + 心跳自检 + 被强杀证据”思路。
  - 使用方式：仅借鉴思路，由本项目用 Java 重新实现；**不包含 MioLockKill 的 AGPL-3.0 模块代码**。

### 2.2 设计调研参考（未直接复制代码）
以下项目出现在本项目内部调研记录中，部分设计思路影响了防锁机/防格机/防卸载/保活功能的取舍；除上文注明外，没有复制其代码：

| 项目 | 许可证 | 参考点 |
|---|---|---|
| qetuo518/dcl_tools | MIT | 四层保活、无障碍真实状态、事件节流、Alarm 兜底 |
| xiaote-XT/xtsafe | GPL-3.0 | 应急触发、强制置顶、扫描/权限组合、应急页设计 |
| lilining308-prog/tiedun | MulanPSL-2.0 | 应急控制台触发与人工确认、目标包名二次校验、卸载回执 |
| fenghua91/antiwipe | MIT | 防格机脚本预检、proc connector/进程树、维护放行与自测思路 |
| mhjssg54188/FJGuard | MIT | `/data/system` 基线备份与回滚、开机修复、`chattr +i` |
| perfantmw/fengxue-guard | MITNC-1.0（历史版本 AGPL-3.0） | DEX/调用图/门控评分、应用基线差分、抢屏行为检测、应急页顺序 |
| shiyidzyk/Device-Owner-App | MIT | Device Owner/Shizuku 双路线、解锁/恢复码、能力矩阵 |
| taoxio/owner-toolbox | MIT | Device Owner 权限审计、高权限组合画像、只读清单 |
| Goldbachai/AppKept | MIT | Shizuku ADB 模式卸载锁、保护健康检查、PIN/恢复码 |
| iamr0s/Dhizuku | GPL-3.0 | Device Owner 委托思路（仅调研） |
| RizkiRdm/deadlock | 未标许可证 | 防篡改/卸载拦截/恢复设计（仅产品参考） |
| Yashborse4/Brahmastra-launcher | 未标许可证 | 锁屏/防恢复出厂/Lock Task（仅产品参考） |
| ripplefocus/ripplefocus.github.io | 未标许可证 | 无线调试 shell 守护与重连思路（仅调研） |

### 2.3 预拦截 / 防冻结 / 系统框架 Hook 方向调研（尚未编入 v17.92 代码）
目标：不启用 Device Owner，在 Shizuku/ADB 或 Root 冻结工具执行 `am force-stop`、`pm disable-user`、`pm suspend` 等命令前，由系统保护门拒绝/忽略。以下为 2026-12-31 补充调研，**尚未把相关代码/模块并入本源码包**：

| 项目 | 许可证 | 参考点 / 使用建议 |
|---|---|---|
| [TinyHai/BanUninstall](https://github.com/TinyHai/BanUninstall) | Apache-2.0 | Xposed 禁止卸载/清数据；源码可参考；与 MIT 兼容，复用需保留 Apache-2.0 声明 |
| [h3110w0r1d-y/Phoenix](https://github.com/h3110w0r1d-y/Phoenix) | GPL-3.0 | 进程保活/禁止冻结的 hook 点；仅借鉴思路 |
| [793354162/hypergreeze](https://github.com/793354162/hypergreeze) | MIT | HyperOS GreeZe 逐 App 冻结控制（libxposed API 102）；MIT 代码可参考复用 |
| [Xposed-Modules-Repo/io.github.guys222.processkeepalive](https://github.com/Xposed-Modules-Repo/io.github.guys222.processkeepalive) | 源码未公开 / 个人使用条款（非 OSI 开源） | README 公开了 forceStopPackage、app freezer 等 hook 点；仅参考思路，不可复制代码 |
| [ReChronoRain/HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) | AGPL-3.0 | 记录 HyperOS 的 `ProtectedPackages#isPackageStateProtected` 保护门；仅参考定位，不复制代码 |
| [aistra0528/Hail](https://github.com/aistra0528/Hail) | GPL-3.0 | 冻结工具行为/威胁建模参考；不复制代码 |
| [LSPosed/LSPosed](https://github.com/LSPosed/LSPosed) / [libxposed/api](https://github.com/libxposed/api) | GPL-3.0 / Apache-2.0 | Root Hook 运行环境与编译 API；尚未安装/引入 |
| [Lumince/Quest-Services-Patcher](https://github.com/Lumince/Quest-Services-Patcher) | 未核实 | 反向案例，说明 ProtectedPackages 保护门生效；不做绕过 |

---

## 三、原始 APK 模板与资源

- 应用使用“模板 APK 作为资源壳”的构建方式；模板与部分资源来自原始 APK 模板，**版权归原作者所有**。本源码包不包含模板 APK，重建时使用者需自行合法取得模板。
- 本项目只对自身原创代码及自行修改部分主张权利；不主张原始模板/第三方素材的版权。

---

## 四、本包不包含的内容

- 门禁 / lite / 哨兵 / 外部模块 / 防格机 watcher 的 shell 脚本与模块打包脚本（有意不公开，避免公开绕过方法；仅保留应用层对它们的调用逻辑）
- 模板 APK、资源壳、病毒样本二进制
- 签名私钥/keystore、Cloudflare/站点部署 token、任何账号密钥
- 用户数据、应用日志、APK 成品

---

## 五、许可证全文

- 本项目原创代码：`LICENSE`（MIT）
- Apache-2.0：`THIRD_PARTY_LICENSES/Apache-2.0.txt`
- GPL-3.0（Sui）：`THIRD_PARTY_LICENSES/GPL-3.0.txt`
- LGPL-3.0（SPAKE2）：`THIRD_PARTY_LICENSES/LGPL-3.0.txt`
- Bouncy Castle Licence：`THIRD_PARTY_LICENSES/BouncyCastle-License.txt`
- libadb-android 双许可说明：`THIRD_PARTY_LICENSES/libadb-android-NOTICE.txt`
