#!/usr/bin/env python3
"""
Собирает каталог смартфонов для приложения CezarDevices из открытого набора данных TechAPI
(https://github.com/GetTechAPI/TechAPI, лицензия данных CC-BY-SA 4.0, источники записей —
Wikipedia и официальные страницы производителей).

Скрипт только читает публичный архив репозитория: один запрос, без обхода сайтов, без обхода защиты.
Результат — site/catalog.json в формате приложения. Запускается в GitHub Actions по расписанию.

Переменные окружения:
  MIN_YEAR      самый ранний год выпуска (по умолчанию 2018)
  MAX_DEVICES   максимум устройств в каталоге, новейшие первыми (по умолчанию 15000)
  TECHAPI_ZIP   путь к уже скачанному архиву (для тестов)
  OUT           куда писать результат (по умолчанию site/catalog.json)
Ничего не выдумывает: запись без обязательных данных пропускается, а не достраивается.
"""
import json
import os
import re
import sys
import tempfile
import urllib.request
import zipfile
from datetime import date

ZIP_URL = "https://github.com/GetTechAPI/TechAPI/archive/HEAD.zip"
MIN_YEAR = int(os.environ.get("MIN_YEAR", "2018"))
MAX_DEVICES = int(os.environ.get("MAX_DEVICES", "15000"))
OUT = os.environ.get("OUT", "site/catalog.json")
PATH_RE = re.compile(r"data/smartphone/([^/]+)/(\d{4})/([^/]+)\.json$")

BRAND_NAMES = {
    "oneplus": "OnePlus", "poco": "POCO", "hmd": "HMD", "zte": "ZTE", "lg": "LG", "htc": "HTC",
    "tcl": "TCL", "oppo": "OPPO", "vivo": "vivo", "realme": "realme", "iqoo": "iQOO",
    "honor": "HONOR", "asus": "ASUS", "tecno": "TECNO", "infinix": "Infinix", "itel": "itel",
    "xiaomi": "Xiaomi", "redmi": "Redmi", "samsung": "Samsung", "apple": "Apple", "google": "Google",
    "nothing": "Nothing", "motorola": "Motorola", "sony": "Sony", "huawei": "Huawei", "nokia": "Nokia",
}


def get(d, *path):
    cur = d
    for p in path:
        if not isinstance(cur, dict) or p not in cur:
            return None
        cur = cur[p]
    return cur


def num(v):
    if isinstance(v, bool):
        return None
    if isinstance(v, (int, float)):
        return float(v)
    if isinstance(v, str):
        m = re.search(r"\d+(?:[.,]\d+)?", v)
        if m:
            return float(m.group(0).replace(",", "."))
    return None


def pretty(slug):
    return BRAND_NAMES.get(slug.lower()) or " ".join(w.capitalize() for w in slug.split("-"))


def name_of(v):
    if isinstance(v, dict):
        return v.get("name") or pretty(v.get("slug", "")) or None
    if isinstance(v, str) and v.strip():
        return v.strip()
    return None


def int_list(v):
    if isinstance(v, (int, float)) and not isinstance(v, bool):
        return [int(v)]
    if isinstance(v, list):
        return sorted({int(x) for x in v if isinstance(x, (int, float)) and not isinstance(x, bool) and x > 0})
    return []


CAM_LABEL = {"main": "Основная", "wide": "Основная", "ultrawide": "Ультраширокая", "ultra_wide": "Ультраширокая",
             "telephoto": "Телефото", "periscope": "Перископ", "macro": "Макро"}


def cameras(rec):
    out, main_mp = [], None
    for c in rec.get("cameras") or []:
        if not isinstance(c, dict):
            continue
        kind = str(c.get("type", "")).lower()
        mp = num(c.get("mp"))
        label = CAM_LABEL.get(kind)
        if label is None or not mp:
            continue
        text = f"{label} {int(mp)} МП"
        zoom = num(c.get("optical_zoom"))
        if zoom:
            text += f" ({zoom:g}×)"
        out.append(text)
        if kind in ("main", "wide") and main_mp is None:
            main_mp = int(mp)
    return out, main_mp


def convert(rec, brand_slug, year, file_slug):
    """Возвращает словарь устройства в формате приложения или None, если данных недостаточно."""
    disp = rec.get("display") or {}
    dims = rec.get("dimensions") or {}
    size = num(disp.get("size_inch"))
    res = disp.get("resolution")
    hz = num(disp.get("refresh_hz"))
    mah = num(rec.get("battery_mah"))
    weight = num(rec.get("weight_g"))
    thick = num(dims.get("depth_mm"))
    if not (size and isinstance(res, str) and hz and mah and weight and thick):
        return None
    m = re.search(r"(\d{3,5})\s*[x×]\s*(\d{3,5})", res)
    if not m:
        return None

    brand = name_of(rec.get("brand")) or pretty(brand_slug)
    name = (rec.get("name") or "").strip()
    if not name:
        return None
    slug = str(rec.get("slug") or file_slug)
    if not slug.startswith(brand_slug + "-"):
        slug = f"{brand_slug}-{slug}"

    cams, main_mp = cameras(rec)
    soc = name_of(rec.get("soc"))
    os_name = rec.get("os")
    os_full = f"{os_name} {rec.get('os_version')}".strip() if os_name and rec.get("os_version") else (os_name or "Нет данных")
    conn = rec.get("connectivity") or {}
    five_g = conn.get("5g") if isinstance(conn.get("5g"), bool) else None
    refs = [u for u in (rec.get("source_urls") or []) if isinstance(u, str)][:2]
    release = str(rec.get("release_date") or "")
    y = int(release[:4]) if re.match(r"\d{4}", release) else year

    dev = {
        "id": slug,
        "brand": brand,
        "name": name,
        "series": brand,
        "year": y,
        "status": "AVAILABLE",
        "soc": soc or "Нет данных",
        "displayInches": size,
        "resolution": f"{max(int(m.group(1)), int(m.group(2)))}x{min(int(m.group(1)), int(m.group(2)))}",
        "refreshHz": int(hz),
        "panel": disp.get("type") or "Нет данных",
        "ramGb": int_list(rec.get("ram_gb")),
        "storageGb": int_list(rec.get("storage_options_gb")),
        "batteryMah": int(mah),
        "cameras": cams,
        "thicknessMm": thick,
        "weightG": int(round(weight)),
        "os": os_full,
        "sources": ["TechAPI (CC-BY-SA 4.0)"] + refs,
        "updatedAt": str(rec.get("updated_at") or "")[:10] or date.today().isoformat(),
    }
    dev["has5g"] = five_g
    for key, val in (
        ("launchPriceUsd", num(rec.get("msrp_usd"))),
        ("peakNits", num(disp.get("brightness_nits"))),
        ("wiredW", num(rec.get("charging_wired_w"))),
        ("wirelessW", num(rec.get("charging_wireless_w"))),
        ("mainCameraMp", main_mp),
        ("heightMm", num(dims.get("height_mm"))),
        ("widthMm", num(dims.get("width_mm"))),
    ):
        if val:
            dev[key] = int(val) if key in ("launchPriceUsd", "peakNits", "mainCameraMp") else val
    if rec.get("ip_rating"):
        dev["ip"] = rec["ip_rating"]
    if conn.get("usb"):
        dev["usb"] = conn["usb"]
    return dev


def main():
    path = os.environ.get("TECHAPI_ZIP")
    if not path:
        path = os.path.join(tempfile.mkdtemp(), "techapi.zip")
        print(f"Скачиваю {ZIP_URL} ...", flush=True)
        req = urllib.request.Request(ZIP_URL, headers={"User-Agent": "CezarDevices-catalog-builder (+https://t.me/cezarurod)"})
        with urllib.request.urlopen(req, timeout=300) as r, open(path, "wb") as f:
            while chunk := r.read(1 << 20):
                f.write(chunk)

    seen, skipped, total = {}, 0, 0
    with zipfile.ZipFile(path) as z:
        for info in z.infolist():
            m = PATH_RE.search(info.filename)
            if not m:
                continue
            brand_slug, year, file_slug = m.group(1), int(m.group(2)), m.group(3)
            if year < MIN_YEAR:
                continue
            total += 1
            try:
                rec = json.loads(z.read(info))
            except Exception:
                skipped += 1
                continue
            dev = convert(rec, brand_slug, year, file_slug) if isinstance(rec, dict) else None
            if dev is None:
                skipped += 1
                continue
            seen.setdefault(dev["id"], dev)

    devices = sorted(seen.values(), key=lambda d: (-d["year"], d["brand"], d["name"]))[:MAX_DEVICES]
    print(f"Записей с {MIN_YEAR} года: {total}; пропущено из-за нехватки данных: {skipped}; в каталоге: {len(devices)}")
    if not devices:
        print("ОШИБКА: ни одной подходящей записи. Формат данных источника мог измениться.", file=sys.stderr)
        sys.exit(1)

    payload = {
        "version": int(date.today().strftime("%Y%m%d")),
        "sourceId": "techapi",
        "sourceName": "TechAPI (CC-BY-SA 4.0)",
        "sourceKind": "AGGREGATOR",
        "updatedAt": date.today().isoformat(),
        "source": "Data from TechAPI (https://github.com/GetTechAPI/TechAPI), CC-BY-SA 4.0. "
                  "Записи собраны из Wikipedia и официальных страниц производителей. Поля без данных оставлены пустыми.",
        "devices": devices,
        "socs": [],
    }
    os.makedirs(os.path.dirname(OUT) or ".", exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Записано {OUT} ({os.path.getsize(OUT) // 1024} КБ)")


if __name__ == "__main__":
    main()
