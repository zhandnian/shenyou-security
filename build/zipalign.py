#!/usr/bin/env python3
"""
zipalign.py —— 纯 Python 的 zip 对齐工具（Termux 上没有 zipalign 二进制）。

Android 安装/运行要求:
  * resources.arsc 必须 STORED(不压缩) 且 4 字节对齐 (Android 11+ 强制)
  * 其它未压缩条目(通常 .so) 按其类型对齐: .so 常见 4096 (16KB page 设备需 16384)
  * 未压缩条目用 local-header extra field 填充到对齐边界（与 Google zipalign 同款做法）

用法:
  zipalign.py [-f] [-a ALIGN] [--align-so SO_ALIGN] in.apk out.apk
  zipalign.py -c [-a ALIGN] [--align-so SO_ALIGN] apk      # 仅检查并打印

实现:
  - 保留原有条目顺序；压缩方式：原有 STORED 的保持 STORED，原有 DEFLATED 的保持 DEFLATED；
    但 `resources.arsc` 强制 STORED + ALIGN 对齐，`.so` 强制 STORED + SO_ALIGN 对齐。
  - extra field 使用 Android 官方 zip alignment 记录 id=0xD935（不足 4 字节时补一圈 4 字节保持对齐）。
"""
import sys
import struct
import zipfile
import os

EXTRA_ID = 0xD935


def _alignment_extra(base_offset, align):
    """base_offset = 当前输出位置 + 30 + len(name)；返回使 data 偏移对齐的 extra 字节。"""
    if not align:
        return b""
    pad = (-base_offset) % align
    if pad == 0:
        return b""
    if pad < 4:
        pad += 4  # 至少容纳一个合法 extra 记录头
    body = pad - 4
    if body > 0xFFFF:
        raise ValueError("padding too large")
    extra = struct.pack("<HH", EXTRA_ID, body) + b"\x00" * body
    assert len(extra) == pad
    return extra


def realign(src, dst, align=4, so_align=4096):
    zin = zipfile.ZipFile(src, "r")
    entries = [(info, zin.read(info.filename)) for info in zin.infolist()]
    zin.close()

    tmp = dst + ".part"
    if os.path.exists(tmp):
        os.unlink(tmp)
    with zipfile.ZipFile(tmp, "w") as zout:
        for info, data in entries:
            name = info.filename
            zi = zipfile.ZipInfo(name, date_time=info.date_time)
            zi.external_attr = info.external_attr
            zi.create_system = info.create_system
            if name.endswith("/"):
                zi.compress_type = zipfile.ZIP_STORED
                zout.writestr(zi, b"")
                continue
            force_store = (name == "resources.arsc") or name.endswith(".so")
            zi.compress_type = (
                zipfile.ZIP_STORED
                if (force_store or info.compress_type == zipfile.ZIP_STORED)
                else zipfile.ZIP_DEFLATED
            )
            if zi.compress_type == zipfile.ZIP_STORED:
                need = so_align if name.endswith(".so") else align
                pos = zout.fp.tell()
                baselen = 30 + len(name.encode("utf-8"))
                zi.extra = _alignment_extra(pos + baselen, need)
            zout.writestr(zi, data)
    os.replace(tmp, dst)


def check(apk, align=4, so_align=4096):
    """直接从 zip 字节里解析 local file header，验证每个 STORED 条目的数据偏移对齐。"""
    ok = True
    with open(apk, "rb") as f:
        data = f.read()
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0:
        print("不是 zip 文件")
        return False
    cd_off = struct.unpack("<I", data[eocd + 16:eocd + 20])[0]
    cd_size = struct.unpack("<I", data[eocd + 12:eocd + 16])[0]
    total = struct.unpack("<H", data[eocd + 10:eocd + 12])[0]
    p = cd_off
    rows = []
    n = 0
    while p + 46 <= cd_off + cd_size and n < total:
        if data[p:p + 4] != b"PK\x01\x02":
            break
        comp = struct.unpack("<H", data[p + 10:p + 12])[0]
        nlen = struct.unpack("<H", data[p + 28:p + 30])[0]
        elen = struct.unpack("<H", data[p + 30:p + 32])[0]
        clen = struct.unpack("<H", data[p + 32:p + 34])[0]
        lho = struct.unpack("<I", data[p + 42:p + 46])[0]
        name = data[p + 46:p + 46 + nlen].decode("utf-8", "replace")
        p = p + 46 + nlen + elen + clen
        n += 1
        if comp != 0:
            continue
        l_nlen, l_elen = struct.unpack("<HH", data[lho + 26:lho + 30])
        data_off = lho + 30 + l_nlen + l_elen
        need = so_align if name.endswith(".so") else align
        aligned = data_off % need == 0
        rows.append((name, data_off, need, aligned))
        if not aligned:
            ok = False
    for name, off, need, aligned in rows:
        print(f"  [{'OK ' if aligned else 'BAD'}] {name:40s} offset={off:<9d} need={need}")
    print("  对齐检查:", "通过" if ok else "失败")
    if not any(r[0] == "resources.arsc" for r in rows):
        print("  警告: 没有未压缩的 resources.arsc 条目")
    return ok


if __name__ == "__main__":
    force = False
    check_only = False
    align = 4
    so_align = 4096
    pos = []
    args = sys.argv[1:]
    i = 0
    while i < len(args):
        a = args[i]
        if a == "-f":
            force = True; i += 1
        elif a == "-c":
            check_only = True; i += 1
        elif a in ("-a", "--align"):
            align = int(args[i + 1]); i += 2
        elif a == "--align-so":
            so_align = int(args[i + 1]); i += 2
        elif a in ("-h", "--help"):
            print(__doc__); sys.exit(0)
        else:
            pos.append(a); i += 1
    if check_only:
        sys.exit(0 if check(pos[0], align, so_align) else 1)
    if len(pos) != 2:
        print(__doc__); sys.exit(2)
    src, dst = pos
    if os.path.abspath(src) == os.path.abspath(dst):
        print("输入输出不能是同一个文件"); sys.exit(2)
    if os.path.exists(dst) and not force:
        print(f"输出已存在: {dst} (用 -f 覆盖)"); sys.exit(2)
    realign(src, dst, align, so_align)
    sys.exit(0 if check(dst, align, so_align) else 1)
