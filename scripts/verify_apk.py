#!/usr/bin/env python3
# ===================================================================
#  发行包验签：下载 Release 的 universal APK → 校签名证书 → 校包内版本串
#
#  为什么要有这一层（第 ④ 步验证链，别省）：
#   · CI 缺 KEYSTORE_BASE64 时只打 ::warning:: 且 step 仍 success
#     ——「构建成功但装不上」就是这么来的，只看 workflow success 会被骗；
#   · 各版本 zipalign 对齐后**字节数可能完全相同**（1.1.52/53/54 三个 universal
#     都是 3414642B），光看大小判断「是不是新包」会误判成发了旧包。
#     所以要连包内 AndroidManifest 的版本串一起核。
#
#  本机没有 apksigner / Android SDK，故直接解析 APK Signing Block，
#  在其中暴力扫描 X.509 证书 DER（ASN.1 SEQUENCE 0x30 82 xx xx）。
#
#  用法：
#    python scripts/verify_apk.py v1.3.92                          # 默认仓库 LuckyLearning/WindTone，默认 arm64-v8a
#    python scripts/verify_apk.py v1.3.92 Owner/Repo
#    python scripts/verify_apk.py v1.3.92 Owner/Repo v1.3.92-arm64-v8a
#    python scripts/verify_apk.py v1.3.92 LuckyLearning/WindTone byd-iot-arm64-v8a com.netease.cloudmusic.iot
#    python scripts/verify_apk.py anylyric-v0.2.8    # AnyLyric 同样适用（自动剥离 anylyric-v 前缀取版本串）
#
#  第 3 个参数是资产文件名关键字，第 4 个可选参数是期望包名（如在清单 AndroidManifest 里
#  核对伪装包名 com.netease.cloudmusic.iot），不给则只校签名与版本串。
#
#  退出码：0 = 全通过；1 = 验签失败 / 版本串不符 / 下载失败
# ===================================================================
import sys, os, re, io, json, zipfile, hashlib, tempfile, subprocess, base64

GOLDEN = "75eaeccd7cab0db4e30170f52091b3bf80ac0f1d6f89235433ebe2b5876e7398".lower()
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def read_token():
    """token 放在仓库根的 .github-token（不入库，脚本只读）。"""
    p = os.path.join(ROOT, ".github-token")
    if not os.path.exists(p):
        sys.exit(f"找不到 token 文件：{p}")
    m = re.search(r"(ghp_|github_pat_)[A-Za-z0-9_]+", open(p, encoding="utf-8").read())
    if not m:
        sys.exit(".github-token 里没找到合法 Token")
    return m.group()


def u32(b, off):
    return int.from_bytes(b[off:off + 4], "little")


def u64(b, off):
    return int.from_bytes(b[off:off + 8], "little")


def curl_get(url, token=None, accept=None):
    """走 curl 用系统 CA 池：本机 Python 自带 CA 可能过期（2026-12-30 实测 SSL 失败）。"""
    cmd = ["curl", "-fsSL", "--connect-timeout", "20", "--max-time", "180",
           "--retry", "3", "--retry-all-errors", "--retry-delay", "2"]
    if token:
        cmd += ["-H", f"Authorization: Bearer {token}"]
    if accept:
        cmd += ["-H", f"Accept: {accept}"]
    cmd.append(url)
    try:
        return subprocess.check_output(cmd, stderr=subprocess.PIPE)
    except subprocess.CalledProcessError as e:
        # 不把 cmd 带进异常文本：里面含 Authorization Bearer token
        lines = e.stderr.decode("utf-8", "replace").strip().splitlines()
        raise RuntimeError(f"curl 下载失败：{lines[-1] if lines else e.returncode}") from None


def download(tag, token, repo, target, expect=None):
    url = f"https://api.github.com/repos/{repo}/releases/tags/{tag}"
    d = json.loads(curl_get(url, token))
    assets = [x for x in d["assets"] if target in x["name"]]
    if not assets:
        sys.exit(f"Release {tag} 里没有名字含 {target} 的资产")
    asset = assets[0]
    errors = []
    # 应用内更新读的是公共分发仓 LuckyLearning/Release，优先验证用户实际会拿到的包；
    # 也避开 github.com/releases/download 与 assets API 偶发 502/超时。
    if repo == "LuckyLearning/WindTone" and expect:
        path = f"WindTone/v{expect}/{asset['name']}"
        try:
            return asset["name"], curl_get(
                f"https://raw.githubusercontent.com/LuckyLearning/Release/main/{path}")
        except RuntimeError as e:
            errors.append(f"raw: {e}")
        # 兜底：raw CDN 抖动时走 contents → git/blobs base64（实测同样可拿到整包）
        try:
            meta = json.loads(curl_get(
                f"https://api.github.com/repos/{repo.replace('WindTone', 'Release')}/contents/{path}",
                token))
            blob = json.loads(curl_get(
                f"https://api.github.com/repos/{repo.replace('WindTone', 'Release')}/git/blobs/{meta['sha']}",
                token))
            return asset["name"], base64.b64decode(blob["content"])
        except (RuntimeError, KeyError, ValueError) as e:
            errors.append(f"blobs: {e}")
    # 私有仓库不能用 browser_download_url（404），要走 assets API + octet-stream
    try:
        data = curl_get(
            f"https://api.github.com/repos/{repo}/releases/assets/{asset['id']}",
            token, accept="application/octet-stream")
        return asset["name"], data
    except RuntimeError as e:
        errors.append(f"assets: {e}")
    sys.exit("下载失败：" + "；".join(errors))


def find_eocd(data):
    i = len(data) - 22
    while i >= 0:
        if data[i:i + 4] == b"PK\x05\x06":
            clen = int.from_bytes(data[i + 20:i + 22], "little")
            if i + 22 + clen == len(data):
                return i
        i -= 1
    return None


def find_sig_block(data):
    eocd = find_eocd(data)
    assert eocd is not None, "找不到 EOCD"
    cd_offset = u32(data, eocd + 16)
    magic = data[cd_offset - 16: cd_offset]
    assert magic == b"APK Sig Block 42", f"magic 不匹配: {magic}"
    size = u64(data, cd_offset - 24)
    return data[cd_offset - 8 - size: cd_offset]


def find_cert_in_block(block):
    i = 0
    while True:
        i = block.find(b"\x30\x82", i)
        if i < 0:
            return None
        total = 4 + int.from_bytes(block[i + 2:i + 4], "big")
        if 400 <= total <= len(block) - i:
            cand = block[i: i + total]
            if hashlib.sha256(cand).hexdigest().lower() == GOLDEN:
                return True
            i += total
        else:
            i += 2


def manifest_version(data, expect):
    """在解压后的 AndroidManifest.xml 里找版本串（二进制 XML 用 UTF-16LE 存字符串）。"""
    # ⚠️ ZipFile 只吃路径或 file-like，直接喂 bytes 会抛 AttributeError
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        if "AndroidManifest.xml" not in z.namelist():
            return None
        b = z.read("AndroidManifest.xml")
    return expect.encode("utf-16-le") in b


def manifest_package(data, expect):
    """在解压后的 AndroidManifest.xml 里找包名（同为 UTF-16LE 字符串池）。"""
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        if "AndroidManifest.xml" not in z.namelist():
            return None
        b = z.read("AndroidManifest.xml")
    return expect.encode("utf-16-le") in b


def main():
    if len(sys.argv) < 2:
        sys.exit("用法：python scripts/verify_apk.py <tag> [Owner/Repo] [asset 关键字] [期望包名]")
    tag = sys.argv[1]
    repo = sys.argv[2] if len(sys.argv) > 2 else "LuckyLearning/WindTone"
    target = sys.argv[3] if len(sys.argv) > 3 else "arm64-v8a"
    expect_pkg = sys.argv[4] if len(sys.argv) > 4 else None
    # tag 可能是 WindTone 的 v1.2.x，也可能是 AnyLyric 的 anylyric-v0.2.x
    if tag.startswith("anylyric-v"):
        expect = tag[len("anylyric-v"):]
    elif tag.startswith("v"):
        expect = tag[1:]
    else:
        expect = tag

    token = read_token()
    cache = os.path.join(tempfile.gettempdir(), f"wt_{tag}_{target}.apk")
    if os.path.exists(cache):
        data = open(cache, "rb").read()
        print(f"读取缓存 {cache}（{len(data)} 字节）")
    else:
        print(f"下载 {tag} 的 {target} 包 ...")
        name, data = download(tag, token, repo, target, expect)
        print(f"  {name}：{len(data)} 字节")
        open(cache, "wb").write(data)

    ok = True
    if find_cert_in_block(find_sig_block(data)):
        print(f"  签名证书 SHA-256 = {GOLDEN.upper()} ✅")
    else:
        print("  签名证书不匹配 golden ❌（可能是调试签名 / 未签名包）")
        ok = False

    if manifest_version(data, expect):
        print(f"  包内版本串 = {expect} ✅")
    else:
        print(f"  包内版本串不是 {expect} ❌（疑似发了旧包 / 版本号没写进去）")
        ok = False
    if expect_pkg:
        if manifest_package(data, expect_pkg):
            print(f"  包名 = {expect_pkg} ✅")
        else:
            print(f"  包名不是 {expect_pkg} ❌（伪装包名 / 构建参数 -PbydIot=true 没生效？）")
            ok = False

    print("结论：" + ("PASS ✅" if ok else "FAIL ❌"))
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
