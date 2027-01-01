# 神游安全（Shenyou Security）· 应用层源码包 v18.6

> 应用层源码、构建脚本与归属说明。**本包不是一键可构建的完整发行版**；门禁/哨兵/模块脚本、模板 APK、第三方依赖 jar、签名密钥与站点 token 均不在包内（原因见下）。
> 公开说明页：https://maopai.pages.dev/source.html

## v18.6 变更摘要
- 模式/引擎命名：神游模式 → 神游引擎（只撤权/强停/冻结/隔离，不自动卸载）；神罚模式 → 神罚引擎（识别通过后通用卸载，带防误伤识别）。
- 自动更新：每次进入主页检查 `version.json` 并提示；“以后再说”仅关闭本次提示；支持包名/版本信息校验。
- 通用 Root/Android 7/厂商适配：补全 KernelSU/KSU Next/SukiSU/Magisk/APatch/SuperSU 的 su 路径与管理器包；模块管理强制直连 Root；Android 7 特权引擎关闭持续动画；设备管理员跳转兼容 Android 7 与厂商设置。
- 神罚引擎：无障碍+霸屏直接判定；管理员+霸屏等中等证据先观察、记住首击信号、二次确认后卸载；管理员移除、第三方看护脚本清理走通用高速卸载。
- v18.6 源码包日期：2027-01-01；对应 App 18.6 / versionCode 1906。

## 本包包含
- `app/`：应用层 Java 源码（约 5.9 万行，含 Shizuku/Sui 兼容源码；第三方组件按各自许可证分发）
- `build/AndroidManifest.xml`：当前 v18.6 APK 的已配置 Manifest（由模板 + 补丁生成，供审计参考）
- `build/repack.sh` + `repack_apk.py` / `zipalign.py` / `patch_manifest_version.py`：无 Gradle 的“替换 classes.dex”重打包脚本及辅助文件
- `LICENSE`：MIT（仅本项目原创代码）
- `NOTICE.md`：第三方组件、明确借鉴/调研过的开源项目与许可说明
- `THIRD_PARTY_LICENSES/`：Apache-2.0、GPL-3.0、LGPL-3.0、Bouncy Castle 等许可证全文
- `build/README.md`：构建环境与参数说明

## 本包不包含（有意为之）
- 门禁 / lite / 哨兵 / 外部模块 / 防格机 watcher 的 shell 脚本、模块打包脚本与 assets（公开等于交出绕过方法；应用层调用逻辑仍可见）
- 模板 APK 与原始 APK 资源（版权归原模板作者；请自行合法取得）
- libadb-android / SPAKE2 / Conscrypt / BouncyCastle 的编译 jar，以及 native 依赖
- 签名私钥/keystore、Cloudflare/站点部署 token、用户数据、APK 成品、病毒样本

因此**本包适合代码审计、漏洞复核与二次开发参考**；要完整复现线上 APK，还需要：
1. 自行合法取得的模板 APK；
2. 对应的第三方 jar 与 native 依赖（见 `NOTICE.md`）；
3. 未公开的 shell 脚本与 assets（自行提供/实现）；
4. 自己的签名密钥。

## 快速构建（审计/实验用，可能因缺少未公开 assets/依赖而不完整）
```sh
# 需要：JDK 17+、Android SDK build-tools（aapt2/d8/apksigner/zipalign）、R8、Python 3
export ANDROID_JAR=/path/to/android-35.jar
export D8_JAR=/path/to/r8.jar
export APKSIGNER_JAR=/path/to/apksigner.jar
export AAPT2=/path/to/aapt2
# 如需 NativeAdbBridge / 完整功能：
export EXTRA_CP="/path/libadb-classes.jar:/path/conscrypt-classes.jar:/path/bcprov.jar:/path/spake2-classes.jar"
export EXTRA_D8="$EXTRA_CP"
export EXTRA_ASSETS_DIR=/path/to/assets       # 未公开，需自备
export EXTRA_NATIVE_DIR=/path/to/native       # 未公开，需自备

cd build
./repack.sh --src ../app \
  --template /path/to/template.apk \
  --out /path/to/shenyou-built.apk \
  --version-name 18.6 --version-code 1906 \
  --build-dir /path/to/build-work \
  --ks /path/to/your.jks --ks-pass yourpass \
  --ks-key-alias youralias
```
构建失败时请先核对 `build/README.md` 中列出的依赖与参数；源码包不保证在缺少未公开 assets/脚本/依赖时复现完整 APK。

## 权限与数据
- 不把用户数据上传到境外服务器；病毒库默认本地，联网仅用于 Shizuku/无线 ADB 本地回环、用户手动触发的病毒库更新/查询。
- 日志保存在应用私有目录，可一键复制/清除。
- 请仅用于保护本人设备，勿用于未经授权的设备控制或锁死他人设备。

## 许可与归属
- 本项目原创代码：MIT（`LICENSE`）。
- 第三方组件、明确借鉴的项目、调研参考项目：见 `NOTICE.md` 与 `THIRD_PARTY_LICENSES/`。
- **MioLockKill**（Apache-2.0 原创部分；AGPL-3.0 部分未使用）是 `SelfGuard` 的明确思路来源；Shizuku/Sui 源码分别按 Apache-2.0/GPL-3.0 保留；libadb-android 按 Apache-2.0 选项使用；SPAKE2 为 LGPL-3.0。
- 模板 APK/部分资源版权归原作者所有，本包不包含。
- 许可证全文与边界见 `NOTICE.md`；本文件不构成法律意见。
