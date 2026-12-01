#!/usr/bin/env python3
"""从 18 Pro Max ROM 解包目录提取规范化的增量背屏资源到 ksu-module/rom_assets/，
或校验现有 ksu-module/rom_assets/ 与 manifest.json 的逐文件哈希。

提取规则与 build_personalization_module.ps1 保持一致：
  - 模板：完整复制 normal/rearScreen.json、default/rearScreen.json、appcard/default/rearScreen.json；
  - 壁纸：以 device_popsicle_template/normal/rearScreen.json 为基准，只提取基准中不存在的新增条目
    以及 default 模板 ai-mate 分类所引用的 precust_theme 资源（content / meta / preview 目录 / rights）；
  - 应用卡：完整复制 product/media/rearscreen/appcard/ 下的 6 套应用卡资源；
  - 生成 manifest.json，记录源机型、ROM 版本、14 套壁纸与 6 套应用卡清单及逐文件 SHA-256。

用法（在仓库根目录）：
  python3 ksu-module/tools/sync_rom_assets.py --rom-root .tmp/rom31_root --rom-version OS4.0.31.0.XEOCNXM
  python3 ksu-module/tools/sync_rom_assets.py --verify
"""
import argparse
import hashlib
import json
import os
import shutil
import sys

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
KSU_DIR = os.path.dirname(TOOLS_DIR)
ASSETS_DIR = os.path.join(KSU_DIR, "rom_assets")
BASELINE_NORMAL = os.path.join(KSU_DIR, "device_popsicle_template", "normal", "rearScreen.json")

THEME_PREFIX = "/product/etc/precust_theme/theme/.data/"
THEME_PROPS = ("resPreviewPath", "resLocalPath", "rightPath", "metaPath")
APPCARD_PREFIXES = ("/system/media/rearscreen/appcard/", "/product/media/rearscreen/appcard/")
APPCARD_PROPS = ("mtzPath", "appIconPath", "previewLightPath", "previewDarkPath")


def fail(msg: str) -> None:
    sys.exit("FAIL: " + msg)


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest().upper()


def rel_posix(path: str, base: str) -> str:
    return os.path.relpath(path, base).replace("\\", "/")


def read_json(path: str):
    if not os.path.isfile(path):
        fail("missing required file: " + path)
    with open(path, "r", encoding="utf-8-sig") as f:
        return json.load(f)


def resolve_theme_files(rom_root: str, abs_path: str):
    """按 build_personalization_module.ps1 的规则，将单个主题路径解析为 ROM 内的文件列表。"""
    if not abs_path.startswith(THEME_PREFIX):
        fail("unsupported theme resource path: " + abs_path)
    rel_in_data = abs_path[len(THEME_PREFIX):]
    rom_data_root = os.path.join(rom_root, "product", "etc", "precust_theme", "theme", ".data")
    src = os.path.join(rom_data_root, *rel_in_data.split("/"))
    if "/preview/theme/" in abs_path:
        src_dir = os.path.dirname(src)
        if not os.path.isdir(src_dir):
            fail("missing preview directory: " + src_dir)
        files = []
        for root, _, names in os.walk(src_dir):
            for name in sorted(names):
                files.append(os.path.join(root, name))
        if not files:
            fail("empty preview directory: " + src_dir)
        return sorted(files)
    if not os.path.isfile(src):
        fail("missing theme resource file: " + src)
    return [src]


def resolve_appcard_file(rom_root: str, abs_path: str) -> str:
    for prefix in APPCARD_PREFIXES:
        if abs_path.startswith(prefix):
            rel = abs_path[len(prefix):]
            src = os.path.join(rom_root, "product", "media", "rearscreen", "appcard", *rel.split("/"))
            if not os.path.isfile(src):
                fail("missing appcard resource file: " + src)
            return src
    fail("unsupported appcard resource path: " + abs_path)


def extract_title_from_mrm(mrm_path: str, fallback: str) -> str:
    data = read_json(mrm_path)
    titles = data.get("titles") or {}
    return titles.get("zh_CN") or titles.get("en_US") or data.get("localId") or fallback


def file_record(dest_path: str, assets_dir: str) -> dict:
    return {
        "path": rel_posix(dest_path, assets_dir),
        "bytes": os.path.getsize(dest_path),
        "sha256": sha256_file(dest_path),
    }


def copy_into_assets(rom_root: str, src_path: str, assets_dir: str) -> str:
    rel = os.path.relpath(src_path, rom_root)
    dest = os.path.join(assets_dir, rel)
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    shutil.copy2(src_path, dest)
    return dest


def sync_from_rom(rom_root: str, rom_version: str, source_device: str, assets_dir: str) -> None:
    rom_root = os.path.abspath(rom_root)
    if not os.path.isdir(rom_root):
        fail("ROM root does not exist: " + rom_root)

    normal_tpl_path = os.path.join(rom_root, "product", "media", "rearscreen", "template", "normal", "rearScreen.json")
    default_tpl_path = os.path.join(rom_root, "product", "media", "rearscreen", "template", "default", "rearScreen.json")
    appcard_tpl_path = os.path.join(rom_root, "product", "media", "rearscreen", "appcard", "default", "rearScreen.json")
    appcard_dir = os.path.join(rom_root, "product", "media", "rearscreen", "appcard")

    baseline = read_json(BASELINE_NORMAL)
    baseline_ids = {
        str(item["resId"])
        for cat in baseline.get("products", [])
        for item in cat.get("items", [])
    }
    if not baseline_ids:
        fail("17 Pro Max baseline template has no items")

    source_normal = read_json(normal_tpl_path)
    source_default = read_json(default_tpl_path)
    source_appcards = read_json(appcard_tpl_path)

    # 先在临时目录组装完整资产树，全部校验通过后再原子替换目标目录
    staging_dir = assets_dir + ".staging"
    if os.path.exists(staging_dir):
        shutil.rmtree(staging_dir)
    os.makedirs(staging_dir, exist_ok=True)

    all_copied = {}

    def record_copy(src_path: str) -> dict:
        dest = copy_into_assets(rom_root, src_path, staging_dir)
        rec = file_record(dest, staging_dir)
        all_copied[rec["path"]] = rec
        return rec

    # 1. 复制三份模板 JSON
    templates = [
        record_copy(normal_tpl_path),
        record_copy(default_tpl_path),
        record_copy(appcard_tpl_path),
    ]

    # 2. 提取 18 Pro Max 相对 17 Pro Max 的增量壁纸资源
    wallpapers = []
    module_res_types = set()
    for cat in source_normal.get("products", []):
        cat_type = str(cat.get("type", ""))
        for item in cat.get("items", []):
            res_id = str(item.get("resId", "")).strip()
            if not res_id:
                fail("18 Pro Max normal template item missing resId in category " + cat_type)
            if res_id in baseline_ids:
                continue
            for req_prop in ("resLocalPath", "metaPath"):
                if not str(item.get(req_prop, "")).strip():
                    fail(f"module item {res_id} missing {req_prop}")
            item_files = {}
            mrm_src = None
            for prop in THEME_PROPS:
                val = str(item.get(prop, "")).strip()
                if not val:
                    continue
                resolved = resolve_theme_files(rom_root, val)
                if prop == "metaPath":
                    mrm_src = resolved[0]
                for fpath in resolved:
                    rec = record_copy(fpath)
                    item_files[rec["path"]] = rec
            title = extract_title_from_mrm(mrm_src, res_id) if mrm_src else res_id
            res_type = str(item.get("resType", ""))
            module_res_types.add(res_type)
            entry = {
                "category": cat_type,
                "resType": res_type,
                "resId": res_id,
                "title": title,
            }
            nfc_info = item.get("nfcInfo") or {}
            if nfc_info.get("nfcSerialNo"):
                entry["nfcSerialNo"] = str(nfc_info["nfcSerialNo"])
            entry["files"] = [item_files[k] for k in sorted(item_files)]
            wallpapers.append(entry)

    for required_type in ("ai-mate", "groupPhoto", "phoneCase"):
        if required_type not in module_res_types:
            fail("18 Pro Max template provides no " + required_type + " item")

    # 同时确保 default 模板 ai-mate 分类引用的文件也全部复制
    default_ai_mate = next(
        (c for c in source_default.get("products", []) if c.get("type") == "ai-mate"),
        None,
    )
    if default_ai_mate is None:
        fail("18 Pro Max default template has no ai-mate category")
    for item in default_ai_mate.get("items", []):
        for prop in THEME_PROPS:
            val = str(item.get(prop, "")).strip()
            if val:
                for fpath in resolve_theme_files(rom_root, val):
                    record_copy(fpath)

    # 3. 完整复制 6 套应用卡资源（同时记录清单）
    appcards = []
    referenced_appcard_paths = set()
    for cat in source_appcards.get("products", []):
        cat_type = str(cat.get("type", ""))
        for item in cat.get("items", []):
            res_id = str(item.get("resId", "")).strip()
            app_name = item.get("appName") or {}
            title = str(app_name.get("zh_CN") or app_name.get("en_US") or res_id)
            item_files = {}
            for prop in APPCARD_PROPS:
                val = str(item.get(prop, "")).strip()
                if not val:
                    fail(f"appcard {res_id} missing {prop}")
                src = resolve_appcard_file(rom_root, val)
                rec = record_copy(src)
                item_files[rec["path"]] = rec
                referenced_appcard_paths.add(rec["path"])
            appcards.append({
                "category": cat_type,
                "resId": res_id,
                "title": title,
                "bindApp": str(item.get("bindApp", "")),
                "isPreset": bool(item.get("isPreset", False)),
                "files": [item_files[k] for k in sorted(item_files)],
            })
    if len(appcards) != 6:
        fail(f"expected 6 app cards, found {len(appcards)}")

    # 核实 appcard 目录下没有漏拷的额外文件
    for root, _, names in os.walk(appcard_dir):
        for name in sorted(names):
            src = os.path.join(root, name)
            record_copy(src)

    manifest = {
        "schemaVersion": 1,
        "sourceDevice": source_device,
        "sourceRom": rom_version,
        "baselineDevice": "Xiaomi 17 Pro Max (popsicle)",
        "summary": {
            "wallpapers": len(wallpapers),
            "appCards": len(appcards),
            "totalFiles": len(all_copied),
            "totalBytes": sum(rec["bytes"] for rec in all_copied.values()),
        },
        "templates": templates,
        "wallpapers": wallpapers,
        "appCards": appcards,
        "files": [all_copied[k] for k in sorted(all_copied)],
    }

    manifest_path = os.path.join(staging_dir, "manifest.json")
    with open(manifest_path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
        f.write("\n")

    if os.path.exists(assets_dir):
        shutil.rmtree(assets_dir)
    os.rename(staging_dir, assets_dir)

    print(f"assets   {assets_dir}")
    print(f"rom      {source_device} / {rom_version}")
    print(f"items    wallpapers={len(wallpapers)} appCards={len(appcards)}")
    print(f"files    {manifest['summary']['totalFiles']} ({manifest['summary']['totalBytes']} bytes)")


def verify_assets(assets_dir: str) -> None:
    manifest_path = os.path.join(assets_dir, "manifest.json")
    manifest = read_json(manifest_path)
    expected = {rec["path"]: rec for rec in manifest.get("files", [])}
    if not expected:
        fail("manifest.json has no file records")

    actual = set()
    product_dir = os.path.join(assets_dir, "product")
    if not os.path.isdir(product_dir):
        fail("missing product directory under " + assets_dir)
    for root, _, names in os.walk(product_dir):
        for name in sorted(names):
            full = os.path.join(root, name)
            actual.add(rel_posix(full, assets_dir))

    missing = sorted(set(expected) - actual)
    extra = sorted(actual - set(expected))
    if missing:
        fail("missing files in rom_assets: " + ", ".join(missing[:5]))
    if extra:
        fail("unexpected untracked files in rom_assets: " + ", ".join(extra[:5]))

    total_bytes = 0
    max_file = ("", 0)
    for rel, rec in sorted(expected.items()):
        full = os.path.join(assets_dir, *rel.split("/"))
        size = os.path.getsize(full)
        if size != rec["bytes"]:
            fail(f"size mismatch for {rel}: expected {rec['bytes']}, got {size}")
        digest = sha256_file(full)
        if digest != rec["sha256"]:
            fail(f"sha256 mismatch for {rel}: expected {rec['sha256']}, got {digest}")
        total_bytes += size
        if size > max_file[1]:
            max_file = (rel, size)

    if total_bytes != manifest["summary"]["totalBytes"]:
        fail("summary.totalBytes mismatch")
    print(f"verify   OK ({len(expected)} files, {total_bytes} bytes)")
    print(f"largest  {max_file[0]} ({max_file[1]} bytes)")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--rom-root", help="18 Pro Max ROM 解包根目录（包含 product/）")
    ap.add_argument("--rom-version", default="OS4.0.31.0.XEOCNXM", help="源 ROM 版本号")
    ap.add_argument("--source-device", default="Xiaomi 18 Pro Max (madrid)", help="源机型名称")
    ap.add_argument("--assets-dir", default=ASSETS_DIR, help="输出资产目录，默认 ksu-module/rom_assets")
    ap.add_argument("--verify", action="store_true", help="仅校验现有 rom_assets 与 manifest.json")
    args = ap.parse_args()

    if args.verify:
        verify_assets(args.assets_dir)
        return
    if not args.rom_root:
        fail("either --rom-root or --verify is required")
    sync_from_rom(args.rom_root, args.rom_version, args.source_device, args.assets_dir)
    verify_assets(args.assets_dir)


if __name__ == "__main__":
    main()
