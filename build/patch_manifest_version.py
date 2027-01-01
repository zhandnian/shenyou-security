#!/usr/bin/env python3
"""
patch_manifest_version.py —— 直接在二进制 AXML 的 AndroidManifest.xml 上改版本号
（不重编资源、不破坏 repack + apksigner 流水线）。

为什么能这么干：
  * AXML 是「chunk 树」：文件头 -> 字符串池(StringPool) -> 资源映射(ResourceMap) -> 元素/属性链。
    所有元素/属性的名字与字符串值都是**字符串池索引**，不是文件偏移；
  * `<manifest>` 的 `android:versionCode` 是内联 int（typedValue.dataType=0x10, data=16）；
    `android:versionName` 是字符串（dataType=0x03, data=字符串池索引，模板里指向 "4.12"）。
  * 因此：versionCode 改 4 字节 int；versionName 在新旧串**编码后等长**时原地覆盖字符串池
    对应条目的字节即可（"4.12"→"4.15" 都是 4 个字符/4 字节）。若不等长，则重建整个字符串池
    （追加新串，重算偏移；元素/属性里的索引不变或指向新索引），文件大小与布局安全更新。

用法（三种）：
  1) 输出 patched AndroidManifest.xml（供 repack_apk.py --manifest 使用）:
     patch_manifest_version.py --apk analysis/apk/v412.apk --out build/AndroidManifest.patched.xml \
                               --version-name 4.15 --version-code 17
  2) 直接输出「换好 manifest 的未签名 APK」（会去掉旧 META-INF 签名、并做 resources.arsc 对齐）:
     patch_manifest_version.py --apk in.apk --out out-unsigned.apk --version-name 4.15 --version-code 17
  3) 只查看当前 manifest 的版本信息:
     patch_manifest_version.py --apk analysis/apk/v412.apk --print

退出码: 0 成功；1 解析/定位失败；2 参数错误。
"""
import argparse
import os
import struct
import sys
import zipfile

# ---------------------------------------------------------------- chunk 常量
RES_XML_TYPE = 0x0003
RES_STRING_POOL_TYPE = 0x0001
RES_XML_RESOURCE_MAP_TYPE = 0x0180
RES_XML_START_NAMESPACE = 0x0100
RES_XML_END_NAMESPACE = 0x0101
RES_XML_START_ELEMENT = 0x0102
RES_XML_END_ELEMENT = 0x0103
RES_XML_CDATA = 0x0104

ATTR_VERSION_CODE = 0x0101021B
ATTR_VERSION_NAME = 0x0101021C

TYPE_STRING = 0x03
TYPE_INT_DEC = 0x10

NO_INDEX = 0xFFFFFFFF


# ---------------------------------------------------------------- 字符串池
class StringPool:
    def __init__(self, data, chunk_off):
        self.data = data
        self.chunk_off = chunk_off
        (self.type, self.header_size, self.chunk_size) = struct.unpack(
            "<HHI", data[chunk_off:chunk_off + 8])
        assert self.type == RES_STRING_POOL_TYPE, "不是字符串池 chunk"
        (self.string_count, self.style_count, self.flags,
         self.strings_start, self.styles_start) = struct.unpack(
            "<IIIII", data[chunk_off + 8:chunk_off + 28])
        self.utf8 = bool(self.flags & 0x100)
        self.offsets = list(struct.unpack(
            "<%dI" % self.string_count,
            data[chunk_off + self.header_size:chunk_off + self.header_size + 4 * self.string_count]))

    # ---- 解码 ----
    def string_bytes_off(self, idx):
        return self.chunk_off + self.strings_start + self.offsets[idx]

    def get(self, idx):
        if idx == NO_INDEX:
            return None
        if idx >= self.string_count:
            return None
        o = self.string_bytes_off(idx)
        d = self.data
        if self.utf8:
            n1 = d[o]; o += 1
            if n1 & 0x80:
                o += 1  # 高位长度用 2 字节，这里不需要长度值
            n2 = d[o]; o += 1
            if n2 & 0x80:
                n2 = ((n2 & 0x7F) << 8) | d[o]; o += 1
            return d[o:o + n2].decode("utf-8", "replace")
        n = struct.unpack("<H", d[o:o + 2])[0]; o += 2
        if n & 0x8000:
            n = ((n & 0x7FFF) << 16) | struct.unpack("<H", d[o:o + 2])[0]; o += 2
        return d[o:o + 2 * n].decode("utf-16-le", "replace")

    def entry_size(self, idx):
        """该字符串条目占用的总字节数（含长度前缀与结尾 0）。"""
        return self.string_bytes_off(idx + 1) - self.string_bytes_off(idx) if idx + 1 < self.string_count \
            else self._tail_size(idx)

    def _tail_size(self, idx):
        start = self.string_bytes_off(idx)
        end = self.chunk_off + self.chunk_size
        if self.style_count:
            end = self.chunk_off + self.styles_start
        return end - start

    # ---- 编码 ----
    @staticmethod
    def encode_entry(s, utf8):
        if utf8:
            raw = s.encode("utf-8")
            n = len(s.encode("utf-16-le")) // 2
            out = bytearray()
            if n > 0x7F:
                out += bytes([0x80 | ((n >> 8) & 0x7F), n & 0xFF])
            else:
                out += bytes([n])
            if len(raw) > 0x7F:
                out += bytes([0x80 | ((len(raw) >> 8) & 0x7F), len(raw) & 0xFF])
            else:
                out += bytes([len(raw)])
            out += raw
            out += b"\x00"
            return bytes(out)
        raw = s.encode("utf-16-le")
        n = len(raw) // 2
        out = bytearray()
        if n > 0x7FFF:
            out += struct.pack("<H", 0x8000 | ((n >> 16) & 0x7FFF))
            out += struct.pack("<H", n & 0xFFFF)
        else:
            out += struct.pack("<H", n)
        out += raw
        out += b"\x00\x00"
        return bytes(out)

    def rebuild_with_extra_many(self, new_strings):
        """返回 (新池字节, {str: 新索引})；仅支持 styleCount==0。"""
        if self.style_count:
            raise RuntimeError("字符串池带 styles，暂不支持追加重建")
        strings = [self.get(i) for i in range(self.string_count)]
        base = len(strings)
        index = {}
        for i, s in enumerate(new_strings):
            strings.append(s)
            index[s] = base + i
        encoded = [self.encode_entry(s, self.utf8) for s in strings]
        count = len(strings)
        header_size = 28
        strings_start = header_size + 4 * count
        offsets = []
        cur = 0
        for e in encoded:
            offsets.append(cur)
            cur += len(e)
        chunk_size = strings_start + cur
        pad = (-chunk_size) % 4
        chunk_size += pad
        out = bytearray()
        out += struct.pack("<HHI", RES_STRING_POOL_TYPE, header_size, chunk_size)
        out += struct.pack("<IIIII", count, 0, self.flags & ~0x100 if self.utf8 else self.flags,
                           strings_start, 0)
        out += struct.pack("<%dI" % count, *offsets)
        for e in encoded:
            out += e
        out += b"\x00" * pad
        return bytes(out), index

    def rebuild_with_extra(self, new_string):
        """返回 (新池字节, 新串索引)；UTF-8/UTF-16 均支持，styleCount 必须为 0。"""
        if self.style_count:
            raise RuntimeError("字符串池带 styles，暂不支持追加重建")
        strings = [self.get(i) for i in range(self.string_count)]
        strings.append(new_string)
        encoded = [self.encode_entry(s, self.utf8) for s in strings]
        count = len(strings)
        header_size = 28
        strings_start = header_size + 4 * count
        offsets = []
        cur = 0
        for e in encoded:
            offsets.append(cur)
            cur += len(e)
        chunk_size = strings_start + cur
        out = bytearray()
        out += struct.pack("<HHI", RES_STRING_POOL_TYPE, header_size, chunk_size)
        out += struct.pack("<IIIII", count, 0, self.flags & ~0x100 if self.utf8 else self.flags,
                           strings_start, 0)
        out += struct.pack("<%dI" % count, *offsets)
        for e in encoded:
            out += e
        return bytes(out), count - 1


# ---------------------------------------------------------------- AXML 解析
class Axml:
    def __init__(self, data):
        self.data = data
        if len(data) < 8:
            raise ValueError("文件太短")
        self.type, self.header_size, self.size = struct.unpack("<HHI", data[:8])
        if self.type != RES_XML_TYPE:
            raise ValueError("不是 AXML（type=0x%04x）" % self.type)
        self.pool = None
        self.resmap = []
        self.chunks = []      # (off, type, headerSize, size)
        self.elements = []    # dict: off, header_size, size, name_idx, ns_idx, attrs[]
        off = self.header_size
        while off + 8 <= self.size:
            t, hs, cs = struct.unpack("<HHI", data[off:off + 8])
            if cs < 8:
                raise ValueError("chunk 尺寸异常 @%d" % off)
            self.chunks.append((off, t, hs, cs))
            if t == RES_STRING_POOL_TYPE and self.pool is None:
                self.pool = StringPool(data, off)
            elif t == RES_XML_RESOURCE_MAP_TYPE:
                n = (cs - hs) // 4
                self.resmap = list(struct.unpack("<%dI" % n, data[off + hs:off + hs + 4 * n]))
            elif t == RES_XML_START_ELEMENT:
                self._parse_start_element(off, hs, cs)
            off += cs

    def _parse_start_element(self, off, hs, cs):
        base = off + hs
        ns_idx, name_idx = struct.unpack("<II", self.data[base:base + 8])
        attr_start, attr_size, attr_count, id_idx, cls_idx, sty_idx = struct.unpack(
            "<HHHHHH", self.data[base + 8:base + 20])
        attrs = []
        abase = base + attr_start
        for i in range(attr_count):
            a = abase + i * attr_size
            ans, aname, raw = struct.unpack("<III", self.data[a:a + 12])
            tsz, res0, dtype, dvalue = struct.unpack("<HBBI", self.data[a + 12:a + 20])
            attrs.append({
                "off": a, "ns": ans, "name_idx": aname, "raw": raw,
                "type": dtype, "data": dvalue, "data_off": a + 16,
                "name": self.pool.get(aname) if self.pool else None,
                "rid": self.resmap[aname] if aname < len(self.resmap) else 0,
            })
        self.elements.append({"off": off, "hs": hs, "size": cs,
                              "ns": ns_idx, "name_idx": name_idx,
                              "name": self.pool.get(name_idx) if self.pool else None,
                              "attrs": attrs})

    # ---- 便捷 ----
    def manifest_element(self):
        for e in self.elements:
            if e["name"] == "manifest":
                return e
        raise ValueError("没找到 <manifest> 元素")

    def find_attr(self, el, name, rid):
        for a in el["attrs"]:
            if a["name"] == name or (rid and a["rid"] == rid):
                return a
        return None

    def version_info(self):
        el = self.manifest_element()
        vc = self.find_attr(el, "versionCode", ATTR_VERSION_CODE)
        vn = self.find_attr(el, "versionName", ATTR_VERSION_NAME)
        pkg = self.find_attr(el, "package", 0)
        return {
            "package": self.pool.get(pkg["data"]) if pkg and pkg["type"] == TYPE_STRING else None,
            "version_code": vc["data"] if vc else None,
            "version_name": self.pool.get(vn["data"]) if vn and vn["type"] == TYPE_STRING else None,
            "version_code_attr": vc,
            "version_name_attr": vn,
            "package_attr": pkg,
        }


# ---------------------------------------------------------------- 追加 uses-permission
def add_uses_permission(data, permission):
    """在 <manifest> 下插入 <uses-permission android:name="..."/>。"""
    ax = Axml(data)
    pool = ax.pool
    if pool is None:
        raise ValueError("没有字符串池")
    need = []
    for s in ("uses-permission", permission):
        if not any(pool.get(i) == s for i in range(pool.string_count)):
            need.append(s)
    out = bytearray(data)
    if need:
        new_pool, _idx_map = pool.rebuild_with_extra_many(need)
        pool_off, _t, _hs, pool_size = next((c for c in ax.chunks if c[1] == RES_STRING_POOL_TYPE))
        new = bytearray()
        new += out[:pool_off]
        new += new_pool
        new += out[pool_off + pool_size:]
        struct.pack_into("<I", new, 4, len(new))
        out = new
        ax = Axml(bytes(out))
        pool = ax.pool

    def sidx(name):
        for i in range(pool.string_count):
            if pool.get(i) == name:
                return i
        raise ValueError("字符串不存在: " + name)
    name_idx = sidx("name")
    perm_idx = sidx(permission)
    elem_name_idx = sidx("uses-permission")
    if name_idx >= len(ax.resmap) or ax.resmap[name_idx] != 0x01010003:
        raise ValueError("android:name 的 resource id 异常")
    ns_uri_idx = None
    for off, t, hs, cs in ax.chunks:
        if t == RES_XML_START_NAMESPACE:
            base = off + hs
            _prefix, uri = struct.unpack("<II", bytes(out[base:base + 8]))
            if pool.get(uri) == "http://schemas.android.com/apk/res/android":
                ns_uri_idx = uri
                break
    if ns_uri_idx is None:
        raise ValueError("找不到 android 命名空间")
    manifest = ax.manifest_element()
    m_off, m_size = manifest["off"], manifest["size"]
    line = struct.unpack("<I", bytes(out[m_off + 8:m_off + 12]))[0]
    start = bytearray()
    start += struct.pack("<HHI", RES_XML_START_ELEMENT, 16, 56)
    start += struct.pack("<II", line, NO_INDEX)
    start += struct.pack("<II", NO_INDEX, elem_name_idx)
    start += struct.pack("<HHHHHH", 20, 20, 1, 0, 0, 0)
    start += struct.pack("<III", ns_uri_idx, name_idx, perm_idx)
    start += struct.pack("<HBBI", 8, 0, TYPE_STRING, perm_idx)
    end = bytearray()
    end += struct.pack("<HHI", RES_XML_END_ELEMENT, 16, 24)
    end += struct.pack("<II", line, NO_INDEX)
    end += struct.pack("<II", NO_INDEX, elem_name_idx)
    insert_at = m_off + m_size
    patched = bytearray()
    patched += out[:insert_at]
    patched += start
    patched += end
    patched += out[insert_at:]
    struct.pack_into("<I", patched, 4, len(patched))
    return bytes(patched), {"permission": permission, "inserted_at": insert_at}

# ---------------------------------------------------------------- 打补丁
def patch_provider_authority(data, old_package, new_package):
    """把 provider 的 authorities 从旧包前缀迁到新包，避免双包共存时冲突。"""
    ax = Axml(data)
    out = bytearray(data)
    for e in ax.elements:
        if e.get("name") != "provider":
            continue
        a = ax.find_attr(e, "authorities", 0)
        if a is None or a.get("type") != TYPE_STRING:
            continue
        oldv = ax.pool.get(a.get("data"))
        if oldv is None or not oldv.startswith(old_package):
            continue
        newv = new_package + oldv[len(old_package):]
        new_idx = None
        for i in range(ax.pool.string_count):
            if ax.pool.get(i) == newv:
                new_idx = i
                break
        if new_idx is not None:
            struct.pack_into("<I", out, a["data_off"], new_idx)
            if a["raw"] != NO_INDEX:
                struct.pack_into("<I", out, a["off"] + 8, new_idx)
        else:
            new_pool, new_idx = ax.pool.rebuild_with_extra(newv)
            pool_off, _t, _hs, pool_size = next(
                (c for c in ax.chunks if c[1] == RES_STRING_POOL_TYPE))
            new = bytearray()
            new += out[:pool_off]
            new += new_pool
            new += out[pool_off + pool_size:]
            struct.pack_into("<I", new, 4, len(new))
            new_ax = Axml(bytes(new))
            # 重新定位 provider authorities 属性
            for e2 in new_ax.elements:
                if e2.get("name") != "provider": continue
                a2 = new_ax.find_attr(e2, "authorities", 0)
                if a2 is None or a2.get("type") != TYPE_STRING: continue
                v2 = new_ax.pool.get(a2.get("data"))
                if v2 is None or v2 != oldv: continue
                struct.pack_into("<I", new, a2["data_off"], new_idx)
                if a2["raw"] != NO_INDEX:
                    struct.pack_into("<I", new, a2["off"] + 8, new_idx)
            out = new
            ax = Axml(bytes(out))
        break
    return bytes(out)

def patch_axml(data, new_version_name=None, new_version_code=None, new_package=None):
    ax = Axml(data)
    if ax.pool is None:
        raise ValueError("没有字符串池")
    info_before = ax.version_info()
    out = bytearray(data)
    applied = {}

    # 1) versionCode：内联 int，4 字节原地改
    if new_version_code is not None:
        vc = info_before["version_code_attr"]
        if vc is None:
            raise ValueError("manifest 里没有 android:versionCode 属性")
        struct.pack_into("<I", out, vc["data_off"], int(new_version_code) & 0xFFFFFFFF)
        applied["version_code"] = (info_before["version_code"], int(new_version_code))

    # 2) versionName：字符串池
    if new_version_name is not None:
        vn = info_before["version_name_attr"]
        if vn is None or vn["type"] != TYPE_STRING:
            raise ValueError("manifest 里没有 android:versionName 字符串属性")
        old_idx = vn["data"]
        old_str = ax.pool.get(old_idx)
        new_str = str(new_version_name)
        if old_str == new_str:
            applied["version_name"] = (old_str, new_str, "无需修改")
        else:
            # 2a) 池里已有新串 -> 只改索引
            new_idx = None
            for i in range(ax.pool.string_count):
                if ax.pool.get(i) == new_str:
                    new_idx = i
                    break
            if new_idx is not None:
                struct.pack_into("<I", out, vn["data_off"], new_idx)
                if vn["raw"] != NO_INDEX:
                    struct.pack_into("<I", out, vn["off"] + 8, new_idx)
                applied["version_name"] = (old_str, new_str, "复用已有池条目 idx=%d" % new_idx)
            else:
                old_entry = StringPool.encode_entry(old_str, ax.pool.utf8)
                new_entry = StringPool.encode_entry(new_str, ax.pool.utf8)
                if len(old_entry) == len(new_entry):
                    # 2b) 等长 -> 原地覆盖字符串池字节（推荐/本项目场景）
                    o = ax.pool.string_bytes_off(old_idx)
                    out[o:o + len(new_entry)] = new_entry
                    applied["version_name"] = (old_str, new_str,
                                               "池内原地替换（entry %d 字节）" % len(new_entry))
                else:
                    # 2c) 不等长 -> 重建字符串池（追加新串）
                    new_pool, new_idx = ax.pool.rebuild_with_extra(new_str)
                    pool_off, _t, _hs, pool_size = next(
                        (c for c in ax.chunks if c[1] == RES_STRING_POOL_TYPE))
                    new = bytearray()
                    new += out[:pool_off]
                    new += new_pool
                    new += out[pool_off + pool_size:]
                    struct.pack_into("<I", new, 4, len(new))
                    # 在新文件里重新定位 versionName 属性偏移（池变大后 chunk 整体后移）
                    delta = len(new_pool) - pool_size
                    new_ax = Axml(bytes(new))
                    new_vn = new_ax.version_info()["version_name_attr"]
                    struct.pack_into("<I", new, new_vn["data_off"], new_idx)
                    if new_vn["raw"] != NO_INDEX:
                        struct.pack_into("<I", new, new_vn["off"] + 8, new_idx)
                    out = new
                    applied["version_name"] = (old_str, new_str,
                                               "重建字符串池（桶 +%d 字节，新索引 %d）" % (delta, new_idx))

    # 3) package：只替换 <manifest package="..."> 的字符串属性
    if new_package is not None:
        axp = Axml(bytes(out))
        info_p = axp.version_info()
        pkg = info_p.get("package_attr")
        if pkg is None or pkg["type"] != TYPE_STRING:
            raise ValueError("manifest 里没有 package 字符串属性")
        old_pkg = axp.pool.get(pkg["data"])
        new_str = str(new_package)
        if old_pkg == new_str:
            applied["package"] = (old_pkg, new_str, "无需修改")
        else:
            new_idx = None
            for i in range(axp.pool.string_count):
                if axp.pool.get(i) == new_str:
                    new_idx = i
                    break
            if new_idx is not None:
                struct.pack_into("<I", out, pkg["data_off"], new_idx)
                if pkg["raw"] != NO_INDEX:
                    struct.pack_into("<I", out, pkg["off"] + 8, new_idx)
                applied["package"] = (old_pkg, new_str, "复用已有池条目 idx=%d" % new_idx)
            else:
                new_pool, new_idx = axp.pool.rebuild_with_extra(new_str)
                pool_off, _t, _hs, pool_size = next(
                    (c for c in axp.chunks if c[1] == RES_STRING_POOL_TYPE))
                new = bytearray()
                new += out[:pool_off]
                new += new_pool
                new += out[pool_off + pool_size:]
                struct.pack_into("<I", new, 4, len(new))
                new_ax = Axml(bytes(new))
                pkg2 = new_ax.version_info().get("package_attr")
                struct.pack_into("<I", new, pkg2["data_off"], new_idx)
                if pkg2["raw"] != NO_INDEX:
                    struct.pack_into("<I", new, pkg2["off"] + 8, new_idx)
                out = new
                applied["package"] = (old_pkg, new_str,
                                       "重建字符串池（新索引 %d）" % new_idx)

    # 4) provider authority 跟随新包名（例如 ShizukuProvider）
    # provider authority 暂不在此二进制补丁中重写（保留模板原值，需在旧包卸载后独立处理）

    patched = bytes(out)
    info_after = Axml(patched).version_info()
    return patched, {"before": info_before, "after": info_after, "applied": applied}


# ---------------------------------------------------------------- APK 读写
def read_manifest_from_apk(apk):
    with zipfile.ZipFile(apk, "r") as z:
        return z.read("AndroidManifest.xml")


def write_apk_with_manifest(src_apk, dst_apk, manifest_bytes):
    """把 src 里的 AndroidManifest.xml 换成 manifest_bytes，保留其它 entry 与压缩方式；
    去掉 META-INF/*（旧签名失效），最后用 zipalign.py 的 realign 保证 resources.arsc 对齐。"""
    zin = zipfile.ZipFile(src_apk, "r")
    entries = []
    for info in zin.infolist():
        name = info.filename
        if name.startswith("META-INF/"):
            continue
        entries.append((info, zin.read(name)))
    zin.close()

    tmp = dst_apk + ".rawzip"
    with zipfile.ZipFile(tmp, "w") as zout:
        placed_manifest = False
        for info, data in entries:
            name = info.filename
            zi = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            zi.external_attr = info.external_attr
            zi.create_system = info.create_system
            if name == "AndroidManifest.xml":
                data = manifest_bytes
                zi.compress_type = info.compress_type
                placed_manifest = True
            else:
                zi.compress_type = info.compress_type
            zout.writestr(zi, data)
        if not placed_manifest:
            zi = zipfile.ZipInfo("AndroidManifest.xml", date_time=(1980, 1, 1, 0, 0, 0))
            zi.compress_type = zipfile.ZIP_DEFLATED
            zout.writestr(zi, manifest_bytes)
    # 复用 zipalign 保证 resources.arsc STORED + 4 字节对齐
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    try:
        import zipalign
        zipalign.realign(tmp, dst_apk)
    except Exception as e:  # pragma: no cover
        print("[warn] 对齐失败（保留原 zip）: %s" % e)
        os.replace(tmp, dst_apk)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


# ---------------------------------------------------------------- CLI
def main():
    ap = argparse.ArgumentParser()
    src = ap.add_mutually_exclusive_group(required=True)
    src.add_argument("--apk", help="输入 APK（读其中的 AndroidManifest.xml）")
    src.add_argument("--axml", help="输入原始二进制 AndroidManifest.xml")
    ap.add_argument("--out", help="输出路径：*.xml -> patched AXML；*.apk -> 换好 manifest 的未签名 APK")
    ap.add_argument("--version-name")
    ap.add_argument("--version-code", type=int)
    ap.add_argument("--package", help="修改 manifest package（applicationId）")
    ap.add_argument("--add-permission", action="append", default=[], help="追加 uses-permission（可重复）")
    ap.add_argument("--print", action="store_true", help="只打印当前版本信息")
    args = ap.parse_args()

    if args.apk:
        data = read_manifest_from_apk(args.apk)
    else:
        data = open(args.axml, "rb").read()

    if args.print or (args.out is None and args.version_name is None and args.version_code is None
                      and not args.add_permission and not args.package):
        info = Axml(data).version_info()
        print("包名     :", info["package"])
        print("versionCode:", info["version_code"])
        print("versionName:", info["version_name"])
        return 0

    if args.version_name is None and args.version_code is None and not args.add_permission and not args.package:
        print("必须给 --version-name / --version-code / --add-permission / --package", file=sys.stderr)
        return 2

    patched, detail = patch_axml(data, args.version_name, args.version_code, args.package)
    for perm in args.add_permission:
        patched, p_info = add_uses_permission(patched, perm)
        print("[patch] 追加权限:", p_info["permission"])
    print("[patch] 补丁前: versionCode=%s versionName=%s"
          % (detail["before"]["version_code"], detail["before"]["version_name"]))
    print("[patch] 补丁后: versionCode=%s versionName=%s"
          % (detail["after"]["version_code"], detail["after"]["version_name"]))
    for k, v in detail["applied"].items():
        print("[patch] %-12s %s -> %s  (%s)" % (k, v[0], v[1], v[2] if len(v) > 2 else ""))

    if args.out is None:
        print("未给 --out，仅预览（未写文件）")
        return 0
    if args.out.lower().endswith(".apk"):
        write_apk_with_manifest(args.apk, args.out, patched)
        print("[patch] 已写出未签名 APK: %s（旧 META-INF 已移除，需重新 apksigner 签名）" % args.out)
    else:
        with open(args.out, "wb") as f:
            f.write(patched)
        print("[patch] 已写出 patched AXML: %s (%d bytes, 原 %d bytes)"
              % (args.out, len(patched), len(data)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
