# 构建说明（v17.92）

`repack.sh` 是“只替换 classes.dex”的重打包脚本：模板 APK 提供已编译的 AndroidManifest/resources，javac 编译 `../app`，d8 生成 classes.dex，再以模板为壳重打包并签名。

## 依赖
- JDK 17+（默认从 `$JAVA_HOME` 或 `$PREFIX/lib/jvm/...` 查找）
- Android SDK 平台 jar（`ANDROID_JAR`，如 android-35.jar）
- d8/R8 jar（`D8_JAR`）、apksigner jar（`APKSIGNER_JAR`）、aapt2（`AAPT2`）、Python 3
- 第三方编译依赖（如启用 NativeAdbBridge/无线 ADB）：libadb-android、SPAKE2、Conscrypt、BouncyCastle 的 jar；本包不含
- 模板 APK、签名 keystore：自行提供
- v17.92 完整运行还依赖未公开的 gate/lite/sentinel 脚本、assets 与 native 目录；本包不含

## 本包脚本默认路径
`repack.sh` 的 `TOOLCHAIN_DIR` 为本 `build/` 目录：
- `ZIPALIGN_PY` / `REPACK_PY` / `PATCH_MANIFEST_PY` 默认取同目录脚本（已包含）
- `ANDROID_JAR` 默认取 `build/sdk/android-35.jar`（未包含，需设置环境变量）
- 签名默认取 `build/keystore/lk.jks`（未包含，请用 `--ks` 等参数指定）
- 可通过环境变量 `EXTRA_ASSETS_DIR`、`EXTRA_CP`、`EXTRA_D8`、`EXTRA_NATIVE_DIR` 传入额外 assets/类路径/native 目录

## 命令
```sh
cd build
./repack.sh --src ../app --template /path/template.apk \
  --out /path/shenyou-built.apk --build-dir /path/build-work \
  --version-name 17.92 --version-code 1792 \
  --ks /path/your.jks --ks-pass yourpass --ks-key-alias youralias
```
`./repack.sh --help` 可查看全部参数。
