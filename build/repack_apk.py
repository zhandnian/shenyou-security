#!/usr/bin/env python3
"""
repack_apk.py —— 以已有 APK 为「资源壳」，只替换 classes.dex 后重新打包（并对齐）。

场景：manifest / resources.arsc / res/* 都是模板 APK 里已编译好的（v4.12 的无线调试页面、
权限、device_admin 等都在里面），改代码只需换 dex，不需要 aapt2 重新编译资源。

规则:
  * 模板里除 `classes*.dex` 与 `META-INF/*`（旧签名）之外的所有 entry 原样保留，
    顺序不变，压缩方式不变（原来 STORED 仍 STORED，原来 DEFLATED 仍 DEFLATED）。
  * STORED 条目写入时用 extra field 补齐到对齐边界：
      resources.arsc -> 4 字节（Android 11+ 强制且必须未压缩）
      *.so           -> 4096 字节（16KB page 设备可用 --align-so 16384）
      其它 STORED    -> 4 字节（aapt2/zipalign 惯例）
  * 新 classes.dex 默认 DEFLATED（与原 v4.12 一致），也可 --store-dex 改未压缩+对齐。
  * 固定 zip 时间戳 1980-01-01，配合确定性签名可复现。

用法:
  repack_apk.py --template in.apk --dex classes.dex --out out.apk
  repack_apk.py --template in.apk --dex classes.dex --out out.apk --store-dex
  repack_apk.py --template in.apk --dex classes.dex --out out.apk \
                 --manifest <patched 二进制 AndroidManifest.xml>   # 版本号补丁用
  repack_apk.py --template in.apk --dex classes.dex --out out.apk --align-so 16384
"""
import argparse
import os
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
try:
    from zipalign import _alignment_extra  # 复用 zipalign.py 的对齐逻辑
except Exception:  # pragma: no cover

    def _alignment_extra(base_offset, align):
        if not align:
            return b""
        pad = (-base_offset) % align
        if pad == 0:
            return b""
        if pad < 4:
            pad += 4
        import struct
        return struct.pack("<HH", 0xD935, pad - 4) + b"\x00" * (pad - 4)


DEX_NAMES = {"classes.dex", "classes2.dex", "classes3.dex", "classes4.dex",
             "classes5.dex", "classes6.dex", "classes7.dex", "classes8.dex",
             "classes9.dex", "classes10.dex"}


def is_old_signature(name, info):
    if name.startswith("META-INF/"):
        return True
    if name.endswith(".version"):  # 某些签名工具产物
        return True
    return False


def build(template, dex_path, out_path, store_dex=False, align=4, so_align=4096, verbose=True,
          manifest_override=None):
    manifest_bytes = None
    if manifest_override:
        manifest_bytes = open(manifest_override, "rb").read()
        assert manifest_bytes[:4] == b"\x03\x00\x08\x00", \
            "manifest override 不是 AXML: %s" % manifest_override
    zin = zipfile.ZipFile(template, "r")
    infos = zin.infolist()
    entries = []
    skipped = []
    for info in infos:
        name = info.filename
        if name in DEX_NAMES or (name.startswith("classes") and name.endswith(".dex")):
            skipped.append(name)
            continue
        if is_old_signature(name, info):
            skipped.append(name)
            continue
        entries.append((info, zin.read(name)))
    zin.close()

    dex_data = open(dex_path, "rb").read()
    assert dex_data[:4] == b"dex\n", "不是合法 dex 文件: %s" % dex_path

    if os.path.exists(out_path):
        os.unlink(out_path)
    tmp = out_path + ".part"
    if os.path.exists(tmp):
        os.unlink(tmp)

    with zipfile.ZipFile(tmp, "w") as zout:
        for info, data in entries:
            name = info.filename
            zi = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            zi.external_attr = info.external_attr
            zi.create_system = info.create_system
            if name.endswith("/"):
                zi.compress_type = zipfile.ZIP_STORED
                zout.writestr(zi, b"")
                continue
            if name == "AndroidManifest.xml" and manifest_bytes is not None:
                data = manifest_bytes
            if info.compress_type == zipfile.ZIP_STORED:
                zi.compress_type = zipfile.ZIP_STORED
                need = so_align if name.endswith(".so") else align
                pos = zout.fp.tell()
                baselen = 30 + len(name.encode("utf-8"))
                zi.extra = _alignment_extra(pos + baselen, need)
            else:
                zi.compress_type = zipfile.ZIP_DEFLATED
            zout.writestr(zi, data)
        # 新 classes.dex
        zi = zipfile.ZipInfo("classes.dex", date_time=(1980, 1, 1, 0, 0, 0))
        zi.external_attr = 0o644 << 16
        zi.create_system = 0
        if store_dex:
            zi.compress_type = zipfile.ZIP_STORED
            pos = zout.fp.tell()
            baselen = 30 + len("classes.dex")
            zi.extra = _alignment_extra(pos + baselen, align)
        else:
            zi.compress_type = zipfile.ZIP_DEFLATED
        zout.writestr(zi, dex_data)
    os.replace(tmp, out_path)

    if verbose:
        print("  模板 entry: %d 个（保留 %d，跳过 %d: %s）"
              % (len(infos), len(entries), len(skipped), ",".join(skipped)))
        print("  classes.dex: %d bytes -> %s" % (len(dex_data), "STORED" if store_dex else "DEFLATED"))
        if manifest_bytes is not None:
            print("  AndroidManifest.xml: 使用外部补丁版本 (%d bytes)" % len(manifest_bytes))
        print("  输出: %s (%d bytes)" % (out_path, os.path.getsize(out_path)))
    return len(entries)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--template", required=True)
    ap.add_argument("--dex", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--store-dex", action="store_true")
    ap.add_argument("--manifest", default=None, help="用外部补丁过的二进制 AndroidManifest.xml 覆盖模板中的 manifest")
    ap.add_argument("--align", type=int, default=4)
    ap.add_argument("--align-so", type=int, default=4096)
    args = ap.parse_args()
    build(args.template, args.dex, args.out, args.store_dex, args.align, args.align_so,
          manifest_override=args.manifest)
    return 0


if __name__ == "__main__":
    sys.exit(main())
