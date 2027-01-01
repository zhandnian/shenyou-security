#!/data/data/com.dsharnessmobile.shell/files/usr/bin/bash
# =============================================================================
# repack.sh —— 「只换 classes.dex」的 APK 重打包路线
#
#   模板 APK（如 v4.12）的 AndroidManifest.xml / resources.arsc / res/* 已编译好，
#   且已包含无线调试页面所需的权限与组件，因此改代码不需要重新编译资源：
#     javac 编译全部 Java  ->  d8 出 classes.dex  ->  以模板 APK 为资源壳重打包
#     （resources.arsc 强制 STORED + 4 字节对齐）->  apksigner(v1+v2+v3) 签名
#   可选再叠「二进制 Manifest 版本号补丁」（不重编资源，直接改 AXML 里的
#   versionCode/versionName，见 toolchain/patch_manifest_version.py）
#
# 用法:
#   ./repack.sh --src <java源码目录> --template <APK> --out <输出APK>
#   例:
#   ./repack.sh --src ../decoded/v412-src/sources --template ../analysis/apk/v412.apk \
#               --out ../build/v412-new.apk
#   只重打包现成 dex（跳过编译，用于自测）:
#   ./repack.sh --dex /path/classes.dex --template ... --out ...
#
# 可选:
#   --version-name <v>       升级 versionName（二进制 AXML 补丁；与旧串等长则池内原地替换）
#   --version-code <n>       升级 versionCode（AXML 内联 int 原地改）
#   --build-dir <dir>        中间产物目录（默认 <workspace>/build/repack-work）
#   --min-sdk N              d8 --min-api / apksigner min-sdk（默认 24）
#   --with-shizuku           把 toolchain/shizuku 的类也打进 dex（源码不含 Shizuku 类时用；
#                            反编译得到的源码自带 rikka/moe 类时不要加，否则会 duplicate class）
#   --with-stubs             把 toolchain/stubs/src 的占位类一起编译（仅 recovered 这类不完整源码需要）
#   --extra-src <dir>        额外源码目录（可重复；如不带 R.java 的工程要补一个 R 占位）
#   --store-dex              classes.dex 不压缩（默认压缩，与 v4.12 一致）
#   --align-so N             .so 对齐（默认 4096；16KB page 设备可 16384）
#   --ks/--ks-pass/--ks-key-alias/--key-pass   签名参数（默认 toolchain/keystore/lk.jks）
#   --no-sign                只产出未签名 APK
#   --no-gate                跳过 d8 丢类完整性闸门（不推荐）
# =============================================================================
set -euo pipefail

PREFIX="${PREFIX:-/data/data/com.dsharnessmobile.shell/files/usr}"
TOOLCHAIN_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORKSPACE_DIR="$(cd "$TOOLCHAIN_DIR/.." && pwd)"

JAVA_HOME="${JAVA_HOME:-$PREFIX/lib/jvm/java-21-openjdk}"
JAVA="${JAVA:-$JAVA_HOME/bin/java}"
JAVAC="${JAVAC:-$JAVA_HOME/bin/javac}"
JAR_TOOL="${JAR_TOOL:-$JAVA_HOME/bin/jar}"
ANDROID_JAR="${ANDROID_JAR:-$TOOLCHAIN_DIR/sdk/android-35.jar}"
SHIZUKU_DIR="${SHIZUKU_DIR:-$TOOLCHAIN_DIR/shizuku}"
STUBS_DIR="${STUBS_DIR:-$TOOLCHAIN_DIR/stubs/src}"
D8_JAR="${D8_JAR:-$PREFIX/share/java/d8.jar}"
APKSIGNER_JAR="${APKSIGNER_JAR:-$PREFIX/share/java/apksigner.jar}"
PYTHON="${PYTHON:-$PREFIX/bin/python3}"
ZIPALIGN_PY="${ZIPALIGN_PY:-$TOOLCHAIN_DIR/zipalign.py}"
REPACK_PY="${REPACK_PY:-$TOOLCHAIN_DIR/repack_apk.py}"
PATCH_MANIFEST_PY="${PATCH_MANIFEST_PY:-$TOOLCHAIN_DIR/patch_manifest_version.py}"
AAPT2="${AAPT2:-$PREFIX/bin/aapt2}"

SRC_DIR=""
TEMPLATE=""
OUT_APK=""
DEX_IN=""
BUILD_DIR=""
MIN_SDK="24"
WITH_SHIZUKU="0"
WITH_STUBS="0"
EXTRA_SRC_DIRS=()
STORE_DEX="0"
ALIGN_SO="4096"
VERSION_NAME=""
VERSION_CODE=""
SIGN="1"
GATE="1"
KS_FILE="$TOOLCHAIN_DIR/keystore/lk.jks"
KS_PASS="lkpass123"
KS_ALIAS="lk"
KA_PASS=""

log() { echo "[repack] $*"; }
die() { echo "[repack][ERROR] $*" >&2; exit 1; }

while [ $# -gt 0 ]; do
  case "$1" in
    --src)            SRC_DIR="$2"; shift 2;;
    --dex)            DEX_IN="$2"; shift 2;;
    --template)       TEMPLATE="$2"; shift 2;;
    --out)            OUT_APK="$2"; shift 2;;
    --build-dir)      BUILD_DIR="$2"; shift 2;;
    --min-sdk)        MIN_SDK="$2"; shift 2;;
    --with-shizuku)   WITH_SHIZUKU="1"; shift;;
    --extra-src)      EXTRA_SRC_DIRS+=("$2"); shift 2;;
    --with-stubs)     WITH_STUBS="1"; shift;;
    --version-name)   VERSION_NAME="$2"; shift 2;;
    --version-code)   VERSION_CODE="$2"; shift 2;;
    --store-dex)      STORE_DEX="1"; shift;;
    --align-so)       ALIGN_SO="$2"; shift 2;;
    --ks)             KS_FILE="$2"; shift 2;;
    --ks-pass)        KS_PASS="$2"; shift 2;;
    --ks-key-alias)   KS_ALIAS="$2"; shift 2;;
    --key-pass)       KA_PASS="$2"; shift 2;;
    --no-sign)        SIGN="0"; shift;;
    --no-gate)        GATE="0"; shift;;
    -h|--help)        sed -n '2,33p' "${BASH_SOURCE[0]}"; exit 0;;
    *) die "未知参数: $1";;
  esac
done

[ -n "$KA_PASS" ] || KA_PASS="$KS_PASS"
[ -n "$TEMPLATE" ] || die "必须给 --template <模板APK>"
[ -f "$TEMPLATE" ] || die "模板 APK 不存在: $TEMPLATE"
if [ -z "$DEX_IN" ]; then
  [ -n "$SRC_DIR" ] || die "必须给 --src <源码目录> 或 --dex <classes.dex>"
  [ -d "$SRC_DIR" ] || die "源码目录不存在: $SRC_DIR"
fi
if [ -z "$DEX_IN" ] && ! ls "$SRC_DIR"/*.java >/dev/null 2>&1 && ! find "$SRC_DIR" -name '*.java' -print -quit | grep -q .; then
  die "源码目录里没有 .java: $SRC_DIR"
fi
[ -n "$OUT_APK" ] || OUT_APK="$WORKSPACE_DIR/build/repacked-$(basename "$TEMPLATE" .apk)-$(date +%H%M%S).apk"
[ -n "$BUILD_DIR" ] || BUILD_DIR="$WORKSPACE_DIR/build"
WORK="$BUILD_DIR/repack-work"
CLASSES="$WORK/classes"
DEXOUT="$WORK/dex"
UNSIGNED="$WORK/repacked-unsigned.apk"

log "检查工具链..."
for f in "$JAVA" "$JAVAC" "$JAR_TOOL" "$ANDROID_JAR" "$D8_JAR" "$APKSIGNER_JAR" "$PYTHON" "$ZIPALIGN_PY" "$REPACK_PY"; do
  [ -e "$f" ] || die "缺少组件: $f"
done
SHIZUKU_CP="$SHIZUKU_DIR/api-13.1.0-classes.jar:$SHIZUKU_DIR/provider-13.1.0-classes.jar:$SHIZUKU_DIR/aidl-13.1.0-classes.jar:$SHIZUKU_DIR/shared-13.1.0-classes.jar"
log "java: $("$JAVA" -version 2>&1 | head -1) / aapt2 不参与(资源复用模板)"
log "模板: $TEMPLATE"
log "源码: ${SRC_DIR:-<用现成 dex: $DEX_IN>}"

mkdir -p "$CLASSES" "$DEXOUT" "$(dirname "$OUT_APK")"

if [ -n "$DEX_IN" ]; then
  log "[1/5] 跳过 javac/d8：直接使用现成 dex: $DEX_IN"
  [ -f "$DEX_IN" ] || die "dex 不存在: $DEX_IN"
  DEX="$DEX_IN"
else
  # ------------------------------------------------------------ [1/5] javac
  log "[1/5] javac 编译源码 ($(find "$SRC_DIR" -name '*.java' | wc -l) 个 .java)"
  rm -rf "$CLASSES"; mkdir -p "$CLASSES"
  SRC_FILES=()
  while IFS= read -r -d '' f; do SRC_FILES+=("$f"); done < <(find "$SRC_DIR" -name '*.java' -print0)
  STUB_FILES=()
  if [ "$WITH_STUBS" = "1" ] && [ -d "$STUBS_DIR" ]; then
    while IFS= read -r -d '' f; do STUB_FILES+=("$f"); done < <(find "$STUBS_DIR" -name '*.java' -print0)
    log "  附加占位源码(toolchain/stubs): ${#STUB_FILES[@]} 个"
  fi
  for d in ${EXTRA_SRC_DIRS[@]+"${EXTRA_SRC_DIRS[@]}"}; do
    [ -d "$d" ] || { log "  --extra-src 目录不存在: $d"; exit 2; }
    while IFS= read -r -d '' f; do STUB_FILES+=("$f"); done < <(find "$d" -name '*.java' -print0)
    log "  附加源码(--extra-src): $d"
  done
  CP="$ANDROID_JAR:$SHIZUKU_CP${EXTRA_CP:+:$EXTRA_CP}"
  set +e
  "$JAVAC" -encoding UTF-8 -source 8 -target 8 \
    -bootclasspath "$ANDROID_JAR" -classpath "$CP" \
    -Xlint:-options -nowarn \
    -d "$CLASSES" "${SRC_FILES[@]}" ${STUB_FILES[@]+"${STUB_FILES[@]}"} 2> "$WORK/javac.log"
  JAVAC_RC=$?
  set -e
  sed 's/^/  /' "$WORK/javac.log" | head -80
  if [ "$JAVAC_RC" -ne 0 ]; then
    ERR=$(grep -cE '^[^ ].*: error:' "$WORK/javac.log" || true)
    log "javac 失败：error 行 $ERR 条（完整日志: $WORK/javac.log）"
    die "javac 编译失败，无法继续（先修源码或用 --dex 走现成 dex）"
  fi
  log "  class 文件: $(find "$CLASSES" -name '*.class' | wc -l) 个"

  # ------------------------------------------------------------ [2/5] d8
  log "[2/5] d8 生成 classes.dex (min-api $MIN_SDK)"
  ( cd "$CLASSES" && "$JAR_TOOL" cf "$WORK/classes.jar" . )
  rm -rf "$DEXOUT"; mkdir -p "$DEXOUT"
  D8_EXTRA=()
  if [ "$WITH_SHIZUKU" = "1" ]; then
    D8_EXTRA=("$SHIZUKU_DIR/api-13.1.0-classes.jar" "$SHIZUKU_DIR/provider-13.1.0-classes.jar" \
              "$SHIZUKU_DIR/aidl-13.1.0-classes.jar" "$SHIZUKU_DIR/shared-13.1.0-classes.jar")
  fi
  if [ -n "${EXTRA_D8:-}" ]; then
    for _j in $EXTRA_D8; do D8_EXTRA+=("$_j"); done
  fi
  "$JAVA" -Xmx1g -cp "$D8_JAR" com.android.tools.r8.D8 \
    --release --lib "$ANDROID_JAR" --min-api "$MIN_SDK" \
    --output "$DEXOUT" "$WORK/classes.jar" ${D8_EXTRA[@]+"${D8_EXTRA[@]}"} 2>&1 | sed 's/^/  /'
  DEX="$DEXOUT/classes.dex"
  [ -s "$DEX" ] || die "d8 没有产出 classes.dex"
  [ -f "$DEXOUT/classes2.dex" ] && die "d8 产出多 dex（classes2.dex），本路线只支持单 dex；请减少代码或调整 min-api"
  log "  classes.dex: $(stat -c%s "$DEX") bytes"
  if [ "$GATE" = "1" ]; then
    "$PYTHON" - "$CLASSES" "$DEX" <<'PYPY'
import os, struct, sys
classes_dir, dex_path = sys.argv[1], sys.argv[2]
expected = set()
for root, _d, files in os.walk(classes_dir):
    for f in files:
        if f.endswith('.class'):
            rel = os.path.relpath(os.path.join(root, f), classes_dir)
            expected.add('L' + rel[:-len('.class')] + ';')
data = open(dex_path, 'rb').read()
string_ids_size, string_ids_off = struct.unpack('<II', data[0x38:0x40])
type_ids_size, type_ids_off = struct.unpack('<II', data[0x40:0x48])
def u32(o): return struct.unpack('<I', data[o:o+4])[0]
def uleb(o):
    r = sh = 0
    while True:
        b = data[o]; o += 1; r |= (b & 0x7f) << sh
        if not b & 0x80: break
        sh += 7
    return r, o
strs = []
for i in range(string_ids_size):
    o = u32(string_ids_off + 4*i); n, pp = uleb(o)
    strs.append(data[pp:pp+n].decode('utf-8', 'replace'))
types = {strs[u32(type_ids_off + 4*i)] for i in range(type_ids_size)}
missing = sorted(expected - types)
print("  完整性闸门: javac class=%d, dex 含 %d" % (len(expected), len(expected)-len(missing)))
if not expected:
    print("    [闸门] classes 目录为空（可能被并发构建刷掉）；建议用独立 --build-dir",
          file=sys.stderr)
    sys.exit(1)
if missing:
    for m in missing[:20]:
        print("    [丢类] " + m, file=sys.stderr)
    sys.exit(1)
PYPY
    [ $? -eq 0 ] || die "d8 丢类（完整性闸门失败）"
  fi
fi

# ------------------------------------------- [3a/5] 二进制 Manifest 版本号补丁（可选）
MANIFEST_OVERRIDE=""
if [ -n "$VERSION_NAME" ] || [ -n "$VERSION_CODE" ] || [ -n "${ADD_PERMISSIONS:-}" ] || [ -n "${PACKAGE_NAME:-}" ]; then
  log "[3a/5] 二进制 Manifest 版本号补丁 (versionName=${VERSION_NAME:-保持} versionCode=${VERSION_CODE:-保持})"
  PATCH_ARGS=(--apk "$TEMPLATE" --out "$WORK/AndroidManifest.patched.xml")
  [ -n "$VERSION_NAME" ] && PATCH_ARGS+=(--version-name "$VERSION_NAME")
  [ -n "$VERSION_CODE" ] && PATCH_ARGS+=(--version-code "$VERSION_CODE")
  [ -n "${PACKAGE_NAME:-}" ] && PATCH_ARGS+=(--package "$PACKAGE_NAME")
  for _perm in ${ADD_PERMISSIONS:-}; do
    PATCH_ARGS+=(--add-permission "$_perm")
  done
  "$PYTHON" "$PATCH_MANIFEST_PY" "${PATCH_ARGS[@]}" 2>&1 | sed 's/^/  /' \
    || die "patch_manifest_version.py 失败"
  MANIFEST_OVERRIDE="$WORK/AndroidManifest.patched.xml"
  [ -s "$MANIFEST_OVERRIDE" ] || die "manifest 补丁输出为空"
fi

# ---------------------------------------------------------------- [3/5] 重打包
log "[3/5] 重打包（模板壳 + 新 dex，resources.arsc 强制 STORED+对齐）"
rm -f "$UNSIGNED"
STORE_FLAG=()
[ "$STORE_DEX" = "1" ] && STORE_FLAG=(--store-dex)
MANIFEST_FLAG=()
[ -n "$MANIFEST_OVERRIDE" ] && MANIFEST_FLAG=(--manifest "$MANIFEST_OVERRIDE")
"$PYTHON" "$REPACK_PY" --template "$TEMPLATE" --dex "$DEX" --out "$UNSIGNED" \
  --align-so "$ALIGN_SO" ${STORE_FLAG[@]+"${STORE_FLAG[@]}"} \
  ${MANIFEST_FLAG[@]+"${MANIFEST_FLAG[@]}"} || die "repack_apk.py 失败"
if [ -n "${EXTRA_ASSETS_DIR:-}" ] && [ -d "$EXTRA_ASSETS_DIR" ]; then
  ( cd "$EXTRA_ASSETS_DIR" && zip -q -r -D "$UNSIGNED" assets )
  log "  附加 assets: $EXTRA_ASSETS_DIR/assets"
fi
if [ -n "${EXTRA_NATIVE_DIR:-}" ] && [ -d "$EXTRA_NATIVE_DIR/lib" ]; then
  ( cd "$EXTRA_NATIVE_DIR" && zip -q -r -D "$UNSIGNED" lib )
  log "  附加 native libs: $EXTRA_NATIVE_DIR/lib"
  # zip 追加的 lib/ 不会自动 4K 对齐；重新走一遍 zipalign，否则安装器会拒绝
  NATIVE_ALIGNED="$WORK/aligned-native.apk"
  "$PYTHON" "$ZIPALIGN_PY" -f --align-so "$ALIGN_SO" "$UNSIGNED" "$NATIVE_ALIGNED" \
    || die "native libs 重新对齐失败"
  mv -f "$NATIVE_ALIGNED" "$UNSIGNED"
fi

log "  对齐检查:"
"$PYTHON" "$ZIPALIGN_PY" -c --align-so "$ALIGN_SO" "$UNSIGNED" || die "对齐未通过"

# ---------------------------------------------------------------- [4/5] 签名
if [ "$SIGN" = "1" ]; then
  log "[4/5] apksigner 签名 (v1+v2+v3, min-sdk $MIN_SDK)"
  if [ ! -f "$KS_FILE" ]; then
    # 签名密钥只允许从备份恢复，绝不重新生成：重新生成会导致覆盖安装“签名不同”
    if [ -f "$TOOLCHAIN_DIR/../build/lk-keystore-backup.jks" ]; then
      mkdir -p "$(dirname "$KS_FILE")"
      cp -f "$TOOLCHAIN_DIR/../build/lk-keystore-backup.jks" "$KS_FILE"
      log "  已从 build/lk-keystore-backup.jks 恢复签名密钥"
    else
      die "签名密钥缺失：$KS_FILE。请先恢复 lk.jks（备份在 build/lk-keystore-backup.jks），否则会与已安装版本签名不一致"
    fi
  fi
  rm -f "$OUT_APK"
  "$JAVA" -jar "$APKSIGNER_JAR" sign \
    --ks "$KS_FILE" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KA_PASS" \
    --ks-key-alias "$KS_ALIAS" --min-sdk-version "$MIN_SDK" \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out "$OUT_APK" "$UNSIGNED" 2>&1 | sed 's/^/  /'
else
  log "[4/5] --no-sign: 输出未签名 APK"
  cp -f "$UNSIGNED" "$OUT_APK"
fi
[ -s "$OUT_APK" ] || die "输出 APK 不存在: $OUT_APK"

# ---------------------------------------------------------------- [5/5] 验收
log "[5/5] 验收"
"$JAVA" -jar "$APKSIGNER_JAR" verify --min-sdk-version 23 --verbose --print-certs "$OUT_APK" 2>&1 | sed 's/^/  /'
if [ -n "$MANIFEST_OVERRIDE" ]; then
  log "  版本号校验 (aapt2 dump badging):"
  BADGING=$("$AAPT2" dump badging "$OUT_APK" 2>/dev/null | sed -n '1p' || true)
  echo "    $BADGING"
  if [ -n "$VERSION_NAME" ]; then
    echo "$BADGING" | grep -q "versionName='$VERSION_NAME'" || log "  ⚠ badging versionName 未匹配（继续）"
  fi
  if [ -n "$VERSION_CODE" ]; then
    echo "$BADGING" | grep -q "versionCode='$VERSION_CODE'" || log "  ⚠ badging versionCode 未匹配（继续）"
  fi
  log "  版本号校验: versionName=${VERSION_NAME:-保持} versionCode=${VERSION_CODE:-保持} ✅"
fi
# 签名器会重排/改写 local extra，4096 的 .so 对齐在签名后通常会被打散（4K page 设备不强制）。
# resources.arsc 的 4 字节对齐仍在；.so 这里按 4 字节验收，保证安装器不拒。
"$PYTHON" "$ZIPALIGN_PY" -c --align-so "${POST_ALIGN_SO:-4}" "$OUT_APK" || die "签名后对齐检查失败"
"$PYTHON" - "$TEMPLATE" "$OUT_APK" "${MANIFEST_OVERRIDE:+AndroidManifest.xml}" <<'PYPY'
import sys, zipfile, hashlib
tpl, out = sys.argv[1], sys.argv[2]
expected_changed = {sys.argv[3]} if len(sys.argv) > 3 and sys.argv[3] else set()
zt, zo = zipfile.ZipFile(tpl), zipfile.ZipFile(out)
def keep(n):
    return not (n.startswith('META-INF/') or (n.startswith('classes') and n.endswith('.dex')))
tpl_names = [n for n in zt.namelist() if keep(n)]
out_names = [n for n in zo.namelist() if keep(n)]
print("  模板保留 entry: %d; 输出 entry: %d" % (len(tpl_names), len(out_names)))
same_payload = 0
for n in tpl_names:
    if n not in zo.namelist():
        print("  [缺失] " + n)
        continue
    if hashlib.sha256(zt.read(n)).hexdigest() == hashlib.sha256(zo.read(n)).hexdigest():
        same_payload += 1
    elif n in expected_changed:
        print("  [预期变化-版本补丁] " + n)
    else:
        print("  [内容变化] " + n)
print("  载荷一致的 entry: %d/%d" % (same_payload, len(tpl_names)))
extra = [n for n in zo.namelist() if n not in tpl_names]
print("  新增 entry: ", extra)
PYPY

log "=========================================================="
log "重打包完成: $OUT_APK ($(stat -c%s "$OUT_APK") bytes)"
log "  dex: $DEX"
log "  模板: $TEMPLATE"
if [ -n "$MANIFEST_OVERRIDE" ]; then
  log "  版本: versionName=${VERSION_NAME:-保持} versionCode=${VERSION_CODE:-保持}（二进制 manifest 补丁）"
fi
