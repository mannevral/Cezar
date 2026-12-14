#!/usr/bin/env python3
"""
Собирает каталог смартфонов для приложения CezarDevices из открытого набора данных TechAPI
(https://github.com/GetTechAPI/TechAPI, лицензия данных CC-BY-SA 4.0, источники записей —
Wikipedia и официальные страницы производителей).

Скрипт только читает публичный архив репозитория: один запрос, без обхода сайтов, без обхода защиты.
Результат — site/catalog.json в формате приложения. Запускается в GitHub Actions по расписанию.

Переменные окружения:
  MIN_YEAR      самый ранний год выпуска (по умолчанию 2005)
  MAX_DEVICES   максимум устройств; 0 — без искусственного лимита (по умолчанию 0)
  TECHAPI_ZIP   путь к уже скачанному архиву (для тестов)
  OUT           куда писать результат (по умолчанию site/catalog.json)
  KIMOVIL_MAX   сколько новейших устройств опрашивать на Kimovil за один запуск (по умолчанию 1500, 0 — не опрашивать)
  KIMOVIL_DELAY пауза между запросами к Kimovil, секунд (по умолчанию 1.0)
  PREV_CATALOG_URL  адрес прошлой версии каталога: из неё переносится история цен
Неизвестные характеристики остаются пустыми; смартфон не отбрасывается из-за неполной карточки.
"""
import json
import os
import re
import sys
import statistics
import tempfile
import time
import urllib.error
import urllib.request
import zipfile
from datetime import date

ZIP_URL = "https://github.com/GetTechAPI/TechAPI/archive/HEAD.zip"
MIN_YEAR = int(os.environ.get("MIN_YEAR", "2005"))
SUPPORTED_BRAND_SLUGS = {
    "apple", "samsung", "google", "oneplus", "xiaomi", "redmi", "poco",
    "nothing", "oppo", "vivo", "realme", "iqoo", "motorola", "sony", "asus",
    "huawei", "honor", "zte", "nubia", "tecno", "infinix", "meizu",
    "fairphone", "sharp", "tcl", "lenovo",
}
SUPPORTED_BRANDS = SUPPORTED_BRAND_SLUGS
MAX_DEVICES = int(os.environ.get("MAX_DEVICES", "0"))
KIMOVIL_MAX = int(os.environ.get("KIMOVIL_MAX", "1500"))
KIMOVIL_DELAY = float(os.environ.get("KIMOVIL_DELAY", "1.0"))
PREV_URL = os.environ.get("PREV_CATALOG_URL", "https://mannevral.github.io/Cezar/catalog.json")
UA = {"User-Agent": "CezarDevices-catalog-builder (+https://t.me/cezarurod)"}
OUT = os.environ.get("OUT", "site/catalog.json")
MISSING = {}
SAMPLES = []
PATH_RE = re.compile(r"data/smartphone/([^/]+)/(\d{4})/(?:[^/]+/)*([^/]+)\.json$")

BRAND_NAMES = {
    "oneplus": "OnePlus", "poco": "POCO", "hmd": "HMD", "zte": "ZTE", "lg": "LG", "htc": "HTC",
    "tcl": "TCL", "oppo": "OPPO", "vivo": "Vivo", "realme": "Realme", "iqoo": "iQOO",
    "honor": "Honor", "asus": "ASUS", "tecno": "Tecno", "infinix": "Infinix", "itel": "itel",
    "xiaomi": "Xiaomi", "redmi": "Redmi", "samsung": "Samsung", "apple": "Apple", "google": "Google",
    "nothing": "Nothing", "motorola": "Motorola", "sony": "Sony", "huawei": "Huawei", "nokia": "Nokia",
    "meizu": "Meizu", "fairphone": "Fairphone", "sharp": "Sharp", "tcl": "TCL", "lenovo": "Lenovo",
}


# Конфигурации одного телефона не должны становиться отдельными моделями.
# Убираем из имени только SKU-метаданные; маркетинговые отличия (Pro/Ultra/FE,
# поколения, 4G/5G и т. п.) сохраняем.
MODEL_CODE_PATTERNS = (
    r"\bSM-[A-Z0-9/]{4,}\b", r"\bA\d{4}\b", r"\bXT\d{3,}[A-Z0-9/-]*\b",
    r"\bCPH\d{3,}[A-Z0-9/-]*\b", r"\bRMX\d{3,}[A-Z0-9/-]*\b",
    r"\bAI\d{3,}[A-Z0-9/-]*\b", r"\bI\d{4,}[A-Z0-9/-]*\b",
    r"\bV\d{4,}[A-Z0-9/-]*\b", r"\b\d{4,}[A-Z0-9/-]*\b",
)
REGION_WORDS = (
    "global", "international", "europe", "european", "india", "indian",
    "china", "chinese", "us", "usa", "canada", "canadian", "mea",
    "latin america", "north america", "south america", "japan", "korea",
    "uk", "eu", "td-lte", "fdd-lte", "wcdma", "gsm",
)
COLOR_WORDS = (
    "phantom black", "phantom silver", "desert titanium", "natural titanium",
    "blue titanium", "black titanium", "white titanium", "cosmic orange",
    "midnight", "starlight", "space gray", "space grey", "space black",
    "graphite", "titanium", "obsidian", "porcelain", "alpine blue",
    "sapphire", "emerald", "lavender", "purple", "violet", "black",
    "white", "gray", "grey", "silver", "gold", "blue", "green", "pink",
    "red", "orange", "yellow", "brown", "beige", "mint",
)


def canonical_model_name(raw_name, brand):
    """Название семейства без памяти, цвета, SIM, регионального SKU и номера модели."""
    name = re.sub(r"\s+", " ", str(raw_name or "")).strip()
    if not name:
        return ""
    # Удаляем скобки только если в них SKU/память/идентификатор, а не маркетинговую часть имени.
    def strip_parenthetical(match):
        part = match.group(1)
        if re.search(r"\b(?:\d+\s*(?:GB|TB)|A\d{4}|SM-|XT\d|CPH\d|RMX\d|AI\d|iPhone\s+\d+,\d+)\b", part, re.I):
            return " "
        if re.search(r"\b(?:RAM|ROM|storage|memory|dual\s*sim|single\s*sim)\b", part, re.I):
            return " "
        return match.group(0)
    name = re.sub(r"\(([^()]*)\)", strip_parenthetical, name)

    # Конфигурации памяти и тип SIM.
    name = re.sub(r"\b\d{1,2}\s*GB\s*RAM\b", " ", name, flags=re.I)
    name = re.sub(r"\b\d{1,2}\s*/\s*\d{2,4}\s*GB\b", " ", name, flags=re.I)
    name = re.sub(r"\b\d{2,4}\s*GB\b|\b\d+\s*TB\b", " ", name, flags=re.I)
    name = re.sub(r"\b(?:dual|single|triple)\s*[- ]?SIM\b|\b(?:nano[- ]?SIM|eSIM)\b", " ", name, flags=re.I)
    name = re.sub(r"\b(?:TD|FDD|TDD)[- ]?LTE\b|\bLTE[- ]?A\b", " ", name, flags=re.I)

    # Аппаратные коды производителя и региональные обозначения.
    for pattern in MODEL_CODE_PATTERNS:
        name = re.sub(pattern, " ", name, flags=re.I)
    for word in sorted(REGION_WORDS, key=len, reverse=True):
        name = re.sub(r"(?<![A-Za-z0-9])" + re.escape(word) + r"(?![A-Za-z0-9])", " ", name, flags=re.I)

    # Вариант цвета убирается только с конца строки, чтобы не затронуть название линейки.
    changed = True
    while changed:
        changed = False
        for color in sorted(COLOR_WORDS, key=len, reverse=True):
            cleaned = re.sub(r"(?:\s+|[-,])" + re.escape(color) + r"\s*$", "", name, flags=re.I).strip()
            if cleaned != name:
                name, changed = cleaned, True
                break

    name = re.sub(r"\b(?:standard|premium)\s+edition\b|\bedition\b", " ", name, flags=re.I)
    name = re.sub(r"[\s,;/|_-]+$", "", name).strip()
    name = re.sub(r"\s+", " ", name)
    # У Apple 5G — характеристика связи, а не часть маркетингового имени iPhone.
    if brand.lower() == "apple":
        name = re.sub(r"\s+5g$", "", name, flags=re.I)
    # Название в приложении хранится без повторения бренда.
    brand_name = pretty(brand)
    if name.lower().startswith(brand_name.lower() + " "):
        name = name[len(brand_name):].strip()
    return name


def canonical_device_id(brand_slug, name):
    suffix = re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")
    return f"{brand_slug.lower()}-{suffix}" if suffix else f"{brand_slug.lower()}-unknown"


def merge_techapi_variants(base, other):
    """Склеивает SKU одной модели, сохраняя все доступные конфигурации памяти."""
    merged = dict(base)
    for key in ("ramGb", "storageGb", "cameras"):
        merged[key] = sorted(set((base.get(key) or []) + (other.get(key) or [])))
    merged["sources"] = list(dict.fromkeys((base.get("sources") or []) + (other.get("sources") or [])))
    for key, value in other.items():
        if key in ("id", "name", "brand", "series", "ramGb", "storageGb", "cameras", "sources"):
            continue
        old = merged.get(key)
        if old in (None, "", [], "Нет данных", 0, False) and value not in (None, "", [], "Нет данных", 0, False):
            merged[key] = value
    return merged


def compatible_model_variants(a, b):
    """Сверяет физический формат одноимённых SKU, но не разделяет их по SoC/разрешению."""
    # Один и тот же маркетинговый телефон может иметь разные SoC по регионам.
    # Разрешение также не является надёжным ID: источники иногда дают разные
    # форматы/округления для одной панели. Сохраняем только проверку диагонали,
    # чтобы не склеить обычную и Plus/Max-модель при ошибочном одинаковом имени.
    x, y = a.get("displayInches"), b.get("displayInches")
    if x not in (None, 0) and y not in (None, 0) and abs(float(x) - float(y)) > 0.20:
        return False
    return True


def canonicalize_external_device(device):
    """Одинаковая идентичность для записей NanoReview и TechAPI."""
    item = dict(device)
    brand = str(item.get("brand") or "").strip()
    brand_slug = re.sub(r"[^a-z0-9]+", "-", brand.lower()).strip("-")
    name = canonical_model_name(item.get("name"), brand_slug)
    if name:
        item["name"] = name
        item["id"] = canonical_device_id(brand_slug, name)
    return item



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


SOC_WORDS = {"mediatek": "MediaTek", "qualcomm": "Qualcomm", "snapdragon": "Snapdragon", "dimensity": "Dimensity",
             "exynos": "Exynos", "kirin": "Kirin", "unisoc": "UNISOC", "helio": "Helio", "tensor": "Tensor",
             "apple": "Apple", "google": "Google", "samsung": "Samsung", "huawei": "Huawei", "xring": "XRING",
             "elite": "Elite", "gen": "Gen", "pro": "Pro", "ultra": "Ultra", "plus": "Plus", "max": "Max"}


def pretty_soc(slug):
    """snapdragon-8-elite-gen-5 -> Snapdragon 8 Elite Gen 5"""
    out = []
    for w in slug.split("-"):
        if w in SOC_WORDS:
            out.append(SOC_WORDS[w])
        elif re.fullmatch(r"[a-z]\d+[a-z]?", w):
            out.append(w.upper() if len(w) <= 4 else w)
        elif w[:1].isdigit():
            out.append(w)
        else:
            out.append(w.capitalize())
    return " ".join(out)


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


def flatten(d, prefix=""):
    """Вложенный словарь -> {'a.b.c': значение} (ключи в нижнем регистре). Не зависит от точной схемы источника."""
    out = {}
    if isinstance(d, dict):
        for k, v in d.items():
            key = f"{prefix}.{k}".lower() if prefix else str(k).lower()
            if isinstance(v, dict):
                out.update(flatten(v, key))
            else:
                out[key] = v
    return out


def find_num(flat, pattern):
    rx = re.compile(pattern)
    for k, v in flat.items():
        if rx.search(k):
            if isinstance(v, list):
                nums = [x for x in (num(i) for i in v) if x]
                if nums:
                    return max(nums)
            n = num(v)
            if n:
                return n
    return None


def find_str(flat, pattern):
    rx = re.compile(pattern)
    for k, v in flat.items():
        if rx.search(k) and isinstance(v, str) and v.strip():
            return v
    return None


def convert(rec, brand_slug, year, file_slug):
    """TechAPI record -> app device. Only identity is mandatory; unknown specs stay empty."""
    flat = flatten(rec)
    disp = rec.get("display") if isinstance(rec.get("display"), dict) else {}
    dims = rec.get("dimensions") if isinstance(rec.get("dimensions"), dict) else {}
    size = num(disp.get("size_inch")) or find_num(flat, r"(display|screen).*(size|inch|diagonal)|^(size_inch|screen_size)")
    res = disp.get("resolution") if isinstance(disp.get("resolution"), str) else find_str(flat, r"resolution")
    hz = num(disp.get("refresh_hz")) or find_num(flat, r"refresh")
    mah = num(rec.get("battery_mah")) or find_num(flat, r"battery.*(mah|capacity)|^(mah|capacity_mah)")
    weight = num(rec.get("weight_g")) or find_num(flat, r"weight")
    thick = num(dims.get("depth_mm")) or find_num(flat, r"(depth|thick)")
    h_mm = num(dims.get("height_mm")) or find_num(flat, r"height")
    w_mm = num(dims.get("width_mm")) or find_num(flat, r"(^|\.)width")
    if not thick or not h_mm:
        text_dims = find_str(flat, r"dimension")
        m3 = re.search(r"(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{1,2}(?:\.\d+)?)", text_dims or "")
        if m3:
            h_mm = h_mm or float(m3.group(1)); w_mm = w_mm or float(m3.group(2)); thick = thick or float(m3.group(3))

    brand_raw = name_of(rec.get("brand")) or pretty(brand_slug)
    brand = BRAND_NAMES.get(str(brand_raw).strip().lower(), str(brand_raw).strip())
    raw_name = str(rec.get("name") or "").strip()
    name = canonical_model_name(raw_name, brand_slug)
    if not name or not brand:
        return None

    slug = canonical_device_id(brand_slug, name)

    cams, main_mp = cameras(rec)
    soc = name_of(rec.get("soc"))
    if soc and re.fullmatch(r"[a-z0-9\-]+", soc):
        soc = pretty_soc(soc)
    os_name = rec.get("os")
    os_full = f"{os_name} {rec.get('os_version')}".strip() if os_name and rec.get("os_version") else (os_name or "Нет данных")
    conn = rec.get("connectivity") or {}
    five_g = conn.get("5g") if isinstance(conn.get("5g"), bool) else None
    refs = [u for u in (rec.get("source_urls") or []) if isinstance(u, str)][:4]

    # The year-directory is the dataset's curated release-year field. A malformed
    # release_date must never silently turn a 2019 phone (e.g. iPhone 11) into 2026.
    folder_year = int(year) if 2005 <= int(year) <= date.today().year + 1 else 0
    release = str(rec.get("release_date") or "")
    release_year = int(release[:4]) if re.match(r"^20\d{2}", release) else 0
    notes = None
    if folder_year and release_year and folder_year != release_year:
        notes = f"Год в каталоге TechAPI: {folder_year}; release_date источника: {release_year}. Использован год каталога."

    m = re.search(r"(\d{3,5})\s*[x×хХ*]\s*(\d{3,5})", str(res or ""))
    resolution = f"{max(int(m.group(1)), int(m.group(2)))}x{min(int(m.group(1)), int(m.group(2)))}" if m else "Нет данных"
    size = size if size and 3.0 <= size <= 11.5 else None
    mah = mah if mah and 1000 <= mah <= 12000 else None
    weight = weight if weight and 70 <= weight <= 800 else None
    hz = hz if hz and 30 <= hz <= 250 else None

    dev = {
        "id": slug, "brand": brand, "name": name, "series": brand,
        "year": folder_year, "status": "AVAILABLE",
        "soc": soc or "Нет данных",
        "displayInches": float(size) if size else 0.0,
        "resolution": resolution,
        "panel": disp.get("type") or "Нет данных",
        "ramGb": int_list(rec.get("ram_gb")),
        "storageGb": int_list(rec.get("storage_options_gb")),
        "batteryMah": int(mah) if mah else 0,
        "cameras": cams,
        "weightG": int(round(weight)) if weight else 0,
        "os": os_full,
        "sources": ["TechAPI (CC-BY-SA 4.0)"] + refs,
        "updatedAt": str(rec.get("updated_at") or "")[:10] or date.today().isoformat(),
    }
    if notes:
        dev["notes"] = notes
    dev["has5g"] = five_g
    if hz:
        dev["refreshHz"] = int(hz)
    if thick and 1 <= thick <= 25:
        dev["thicknessMm"] = thick
    for key, val in (
        ("launchPriceUsd", num(rec.get("msrp_usd"))),
        ("peakNits", num(disp.get("brightness_nits"))),
        ("wiredW", num(rec.get("charging_wired_w"))),
        ("wirelessW", num(rec.get("charging_wireless_w"))),
        ("mainCameraMp", main_mp),
        ("heightMm", h_mm),
        ("widthMm", w_mm),
    ):
        if val and val > 0:
            dev[key] = int(val) if key in ("launchPriceUsd", "peakNits", "mainCameraMp") else val
    if rec.get("ip_rating"):
        dev["ip"] = rec["ip_rating"]
    if conn.get("usb"):
        dev["usb"] = conn["usb"]
    return dev


def merge_nanoreview_device(base, nano):
    """NanoReview is authoritative for device specs; TechAPI year-directory remains the release-year anchor."""
    merged = dict(base)
    primary = {
        "year", "soc", "displayInches", "resolution", "refreshHz", "panel", "peakNits",
        "ramGb", "storageGb", "batteryMah", "wiredW", "wirelessW", "cameras",
        "mainCameraMp", "weightG", "heightMm", "widthMm", "thicknessMm", "ip",
        "has5g", "usb", "os", "updateYears", "antutu", "geekbenchSingle",
        "geekbenchMulti", "nrDisplay", "nrCamera", "nrPerformance", "nrGaming",
        "nrBattery", "nrConnectivity", "nrScore"
    }
    notes = [x for x in (merged.get("notes"), nano.get("notes")) if x]
    for key, value in nano.items():
        if key in ("id", "brand", "name", "series", "sources", "updatedAt", "status"):
            continue
        if value in (None, "", [], "Нет данных", 0):
            continue
        old = merged.get(key)
        if key in ("ramGb", "storageGb"):
            merged[key] = sorted(set((merged.get(key) or []) + (value or [])))
        elif key in primary:
            if old not in (None, "", [], "Нет данных", 0) and old != value:
                notes.append(f"{key}: TechAPI={old}; NanoReview={value}; использован NanoReview.")
            merged[key] = value
        elif old in (None, "", [], "Нет данных", 0):
            merged[key] = value
    # NanoReview's explicitly labelled release year is primary; TechAPI folder year is fallback.
    if nano.get("year") and 2005 <= int(nano["year"]) <= date.today().year + 1:
        merged["year"] = int(nano["year"])
    merged["sources"] = list(dict.fromkeys((base.get("sources") or []) + (nano.get("sources") or []) + ["NanoReview"]))
    if notes:
        merged["notes"] = " ".join(dict.fromkeys(notes))
    return merged


def next_catalog_version(path):
    """Monotonic Int version so a same-day catalog rebuild is imported by installed apps."""
    version = int(date.today().strftime("%Y%m%d")) * 100
    try:
        if path and os.path.exists(path):
            with open(path, encoding="utf-8") as previous_file:
                previous_version = int(json.load(previous_file).get("version") or 0)
            version = max(version, previous_version + 1)
    except Exception as e:
        print(f"Не удалось прочитать версию предыдущего каталога: {e}")
    return version


def previous_history():
    """История цен из прошлого опубликованного каталога (если он есть)."""
    try:
        req = urllib.request.Request(PREV_URL, headers=UA)
        with urllib.request.urlopen(req, timeout=120) as r:
            prev = json.loads(r.read())
        return {d["id"]: d.get("priceHistory") or {} for d in prev.get("devices", []) if isinstance(d, dict) and "id" in d}
    except Exception as e:
        print(f"Прошлый каталог недоступен ({e}); история цен начнётся с нуля.")
        return {}


def kimovil_prices(devices):
    """
    Цены из открытых JSON-адресов Kimovil (https://www.kimovil.com/_json/<slug>_prices_deals_slim.json,
    описаны в их llms.txt). Один запрос в секунду, без обхода защиты: при 403/429 сбор цен останавливается.
    Слаг берём из id устройства; если у Kimovil такого слага нет (404), цена просто не добавляется.
    """
    history = previous_history()
    today = date.today().isoformat()
    for d in devices:  # история переносится для всех, даже если цену сегодня не обновляли
        if history.get(d["id"]):
            d["priceHistory"] = history[d["id"]]
    if KIMOVIL_MAX <= 0:
        return
    found = missing = blocked_in_row = 0
    for d in devices[:KIMOVIL_MAX]:
        url = f"https://www.kimovil.com/_json/{d['id']}_prices_deals_slim.json"
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                data = json.loads(r.read())
            blocked_in_row = 0
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                blocked_in_row += 1
                if blocked_in_row >= 3:
                    print(f"Kimovil отвечает {e.code}. Останавливаю сбор цен, чтобы не нагружать сайт.")
                    break
            else:
                missing += 1
            time.sleep(KIMOVIL_DELAY)
            continue
        except Exception:
            missing += 1
            time.sleep(KIMOVIL_DELAY)
            continue
        prices = data.get("prices") if isinstance(data, dict) else None
        rows = prices.values() if isinstance(prices, dict) else (prices or [])
        eur = [float(p["eurPrice"]) for p in rows if isinstance(p, dict) and isinstance(p.get("eurPrice"), (int, float)) and p["eurPrice"] > 0]
        if eur:
            median = int(round(statistics.median(eur)))
            d["priceEur"] = int(round(min(eur)))
            d["priceMedianEur"] = median
            d["priceOffers"] = len(eur)
            d["priceUpdatedAt"] = today
            hist = dict(d.get("priceHistory") or {})
            hist[today] = median
            d["priceHistory"] = dict(sorted(hist.items())[-52:])
            found += 1
        else:
            missing += 1
        time.sleep(KIMOVIL_DELAY)
    print(f"Kimovil: цены найдены для {found}, не найдены для {missing}")


def full_name(d):
    n, b = d.get("name", ""), d.get("brand", "")
    return n if n.lower().startswith(b.lower()) else f"{b} {n}"


def nkey(d):
    """Ключ базовой модели: не зависит от памяти, цвета, SIM и регионального SKU."""
    brand = str(d.get("brand") or "").strip()
    brand_slug = re.sub(r"[^a-z0-9]+", "-", brand.lower()).strip("-")
    name = canonical_model_name(d.get("name") or full_name(d), brand_slug)
    return re.sub(r"[^a-z0-9]", "", (brand + " " + name).lower())




# GSMArena/TechAPI may expose one marketed phone as many SKU records: storage,
# RAM, colour, SIM tray and carrier/model-code combinations. Collapse only
# records whose public identity AND core hardware agree. Different SoCs or
# materially different screens/batteries remain separate entries.
_VARIANT_MODEL_CODE = re.compile(
    r"\b(?:SM[-/]?[A-Z0-9]+(?:/[A-Z0-9]+)?|XT\d{3,5}(?:-\d+)?|A\d{4}|"
    r"CPH\d{4,5}|RMX\d{4,5}|V\d{4,5}|TA[-]?\d{3,5}|"
    r"[A-Z]{2,5}-\d{3,5}[A-Z0-9/-]*)\b",
    re.I,
)
_VARIANT_MEMORY = re.compile(
    r"\b(?:\d{1,2}\s*/\s*\d{2,4}\s*GB|\d{1,2}\s*GB\s*RAM|"
    r"\d{2,4}\s*GB|\d(?:\.\d)?\s*TB)\b",
    re.I,
)
_VARIANT_MARKET = re.compile(
    r"\b(?:global|dual\s*sim|single\s*sim|sim|e[\s-]?sim|"
    r"td[\s-]*lte|lte[\s-]*a|latam|mea|europe|european|india|indian|"
    r"china|chinese|cn|us|usa|jp|japan|hk|hong\s*kong|ca|mx|"
    r"unlocked|carrier|international|version|uw|cdma|gsm)\b",
    re.I,
)
_VARIANT_COLOURS = re.compile(
    r"(?:\s+)(?:black|white|blue|green|red|silver|gold|purple|pink|"
    r"gray|grey|orange|yellow|titanium|phantom|obsidian|hazel|"
    r"porcelain|jade|mint|lavender|cream|graphite|bronze|beige|"
    r"coral|teal|violet|copper|starlight|midnight|natural|"
    r"desert|arctic|cosmic|aura|ice\s*blue)(?:\s+(?:black|white|blue|"
    r"green|red|silver|gold|purple|pink|gray|grey|orange|yellow|"
    r"titanium|phantom|obsidian|hazel|porcelain|jade|mint|lavender|"
    r"cream|graphite|bronze|beige|coral|teal|violet|copper|"
    r"starlight|midnight|natural|desert|arctic|cosmic|aura|ice\s*blue))*$",
    re.I,
)


def variant_model_name(device):
    """Marketing model name with SKU-only details removed; '+' remains meaningful."""
    name = str(device.get("name") or "").strip()
    name = re.sub(r"\([^)]*\)", " ", name)
    name = name.replace("+", " plus ")
    name = _VARIANT_MEMORY.sub(" ", name)
    name = _VARIANT_MODEL_CODE.sub(" ", name)
    name = _VARIANT_MARKET.sub(" ", name)
    name = _VARIANT_COLOURS.sub(" ", name)
    brand = str(device.get("brand") or "").strip()
    if brand:
        if name.lower() == brand.lower():
            name = ""
        elif name.lower().startswith(brand.lower() + " "):
            name = name[len(brand):]
    # Apple does not sell a separate "5G" model; NanoReview titles sometimes append it.
    if brand.lower() == "apple":
        name = re.sub(r"\s+5g$", "", name, flags=re.I)
    return re.sub(r"\s+", " ", re.sub(r"[^a-zA-Z0-9]+", " ", name)).strip().lower()


def variant_group_key(device):
    model = variant_model_name(device)
    # Many real model names are a single alphanumeric token (Huawei P60/Y9a,
    # Xiaomi 14, Samsung Z4). Keep those; reject only empty/generic text names.
    if not model or (len(model.split()) < 2 and not re.search(r"\d", model)):
        return None
    # Release-year folder is not model identity: the same SKU can be mirrored
    # under multiple years by source datasets. Hardware checks below separate generations.
    return (
        str(device.get("brand") or "").strip().lower(),
        model,
    )


def _known_variant_value(value):
    if value is None or value == "" or value == [] or value == "Нет данных":
        return False
    return not (isinstance(value, (int, float)) and not isinstance(value, bool) and value == 0)


def compatible_variants(a, b):
    """Group regional/SKU editions under one marketed model, regardless of SoC."""
    # Chipset is deliberately NOT an identity boundary: the same marketed phone
    # may ship with Snapdragon in one region and Exynos/MediaTek in another.
    # Keep display, resolution, battery, weight and camera conflicts as safeguards.
    matches = 0

    def compare_number(key, tolerance):
        nonlocal matches
        x, y = a.get(key), b.get(key)
        if isinstance(x, (int, float)) and not isinstance(x, bool) and isinstance(y, (int, float)) and not isinstance(y, bool) and x > 0 and y > 0:
            if abs(x - y) > tolerance(x, y):
                return False
            matches += 1
        return True

    if not compare_number("displayInches", lambda x, y: 0.20):
        return False
    ra, rb = a.get("resolution"), b.get("resolution")
    if _known_variant_value(ra) and _known_variant_value(rb):
        if str(ra).lower() != str(rb).lower():
            return False
        matches += 1
    if not compare_number("batteryMah", lambda x, y: max(300, max(x, y) * 0.08)):
        return False
    if not compare_number("weightG", lambda x, y: 15):
        return False
    if not compare_number("mainCameraMp", lambda x, y: 8):
        return False
    # The normalized marketed name is already identical. Sparse source rows often
    # have only one or zero shared spec anchors; merge those unless known hardware conflicts above.
    return matches >= 1 or not any(
        _known_variant_value(a.get(key)) and _known_variant_value(b.get(key))
        for key in ("displayInches", "resolution", "batteryMah", "weightG", "mainCameraMp")
    )


def _variant_completeness(device):
    fields = (
        "soc", "displayInches", "resolution", "refreshHz", "panel", "ramGb",
        "storageGb", "batteryMah", "cameras", "weightG", "os", "nrScore",
        "nrCamera", "nrPerformance", "antutu", "geekbenchSingle",
    )
    score = sum(_known_variant_value(device.get(field)) for field in fields)
    if any("nanoreview" in str(source).lower() for source in device.get("sources", [])):
        score += 100
    return score


def merge_variant_group(group):
    """Merge SKU rows into one marketed model while retaining memory options and provenance."""
    ordered = sorted(group, key=_variant_completeness, reverse=True)
    merged = dict(ordered[0])
    for other in ordered[1:]:
        for key, value in other.items():
            if key in ("id", "brand", "name", "year", "ramGb", "storageGb", "sources", "fieldSources"):
                continue
            if not _known_variant_value(merged.get(key)) and _known_variant_value(value):
                merged[key] = value
        for key in ("ramGb", "storageGb"):
            merged[key] = sorted({
                int(value)
                for source in ordered
                for value in (source.get(key) or [])
                if isinstance(value, (int, float)) and not isinstance(value, bool) and value > 0
            })
        merged["sources"] = list(dict.fromkeys(
            source for item in ordered for source in (item.get("sources") or [])
        ))
        merged["fieldSources"] = {
            key: value
            for item in ordered
            for key, value in (item.get("fieldSources") or {}).items()
        }
        notes = list(dict.fromkeys(
            str(item.get("notes")).strip()
            for item in ordered if item.get("notes")
        ))
        if notes:
            merged["notes"] = " · ".join(notes)
    # Prefer the clean marketing name, not the carrier/SKU title.
    names = [(len(variant_model_name(item)), variant_model_name(item), item.get("name", "")) for item in ordered]
    clean_name = min((entry for entry in names if entry[1]), default=None)
    if clean_name:
        merged["name"] = clean_name[2] if clean_name[2] else clean_name[1]
        # If the selected source name still contains SKU decoration, use the cleaned form.
        if len(clean_name[1]) < len(str(merged["name"]).lower()):
            merged["name"] = clean_name[1].title()
    return merged


def merge_device_variants(devices):
    """Collapse storage/SIM/colour/region SKUs, but keep hardware-distinct editions separate."""
    buckets = {}
    untouched = []
    for device in devices:
        key = variant_group_key(device)
        if key is None:
            untouched.append(device)
        else:
            buckets.setdefault(key, []).append(device)

    result = list(untouched)
    collapsed = 0
    for group in buckets.values():
        if len(group) == 1:
            result.append(group[0])
            continue
        clusters = []
        for device in sorted(group, key=_variant_completeness, reverse=True):
            target = next(
                (cluster for cluster in clusters
                 if all(compatible_variants(device, existing) for existing in cluster)),
                None,
            )
            if target is None:
                clusters.append([device])
            else:
                target.append(device)
        for cluster in clusters:
            if len(cluster) > 1:
                result.append(merge_variant_group(cluster))
                collapsed += len(cluster) - 1
            else:
                result.append(cluster[0])
    return result, collapsed


def skey(name):
    n = re.sub(r"\(.*?\)", "", (name or "").lower()).replace("plus", "+")
    n = re.sub(r"\b(qualcomm|mediatek|samsung|apple|google|huawei|hisilicon|unisoc|xiaomi)\b", "", n)
    return re.sub(r"[^a-z0-9+]", "", n)


def cross_check(a, b):
    """Сверка ключевых параметров одного устройства по двум источникам. Возвращает (статус, пояснение) или (None, None)."""
    same, diff = 0, []

    def cmp(label, x, y, tol_abs, tol_rel, unit):
        nonlocal same
        if x in (None, 0) or y in (None, 0):
            return
        if abs(x - y) > tol_abs and abs(x - y) / max(x, y) > tol_rel:
            diff.append(f"{label}: {x} против {y} {unit}")
        else:
            same += 1

    cmp("аккумулятор", a.get("batteryMah"), b.get("batteryMah"), 150, 0.03, "мАч")
    cmp("экран", a.get("displayInches"), b.get("displayInches"), 0.15, 0.02, "″")
    cmp("вес", a.get("weightG"), b.get("weightG"), 8, 0.04, "г")
    if diff:
        return "conflict", "Расхождения между TechAPI и NanoReview (использованы значения NanoReview): " + "; ".join(diff)
    if same >= 2:
        return "confirmed", f"Совпали {same} параметров из двух независимых источников (TechAPI и NanoReview)."
    return None, None


def soc_vendor(n):
    n = n.lower()
    for key, v in (("snapdragon", "Qualcomm"), ("dimensity", "MediaTek"), ("helio", "MediaTek"), ("exynos", "Samsung"),
                   ("tensor", "Google"), ("kirin", "Huawei"), ("xring", "Xiaomi"), ("unisoc", "UNISOC"), ("tiger", "UNISOC")):
        if key in n:
            return v
    return "Apple" if re.match(r"(apple )?a\d{2}", n) else "Другой"


def apply_soc_benchmarks(devices, rows):
    """Бенчмарки чипов NanoReview -> устройства (если у телефона своих измерений нет) и список чипов для приложения."""
    if not rows:
        return []
    by = {skey(r["name"]): r for r in rows}
    filled = 0
    for d in devices:
        r = by.get(skey(d.get("soc")))
        if not r:
            continue
        d["soc"] = r["name"]
        got = False
        for key, val in (("antutu", r["antutu"]), ("geekbenchSingle", r["gbSingle"]), ("geekbenchMulti", r["gbMulti"])):
            if val and val > 0 and d.get(key) in (None, 0):
                d[key] = val
                d.setdefault("fieldSources", {})[key] = "NanoReview (по чипу)"
                got = True
        filled += got
    print(f"Бенчмарки чипов проставлены {filled} устройствам из {len(devices)}")
    out = []
    for r in rows:
        metrics = []
        if r["antutu"]:
            metrics.append(f"AnTuTu: {r['antutu']:,}".replace(",", " "))
        if r["gbSingle"] or r["gbMulti"]:
            metrics.append(f"Geekbench 6: {r['gbSingle'] or '—'}/{r['gbMulti'] or '—'}")
        out.append({"name": r["name"], "vendor": soc_vendor(r["name"]), "cores": r["cores"],
                    "classIndex": r["rating"] if r["rating"] is not None else 0,
                    "note": " · ".join(metrics) + (" (NanoReview)" if metrics else "Данные NanoReview; бенчмарки не указаны")})
    return out


def merge_soc_catalog(base, extra):
    """Keep the curated CPU/GPU/process-node data while adding the complete NanoReview ranking."""
    by_key = {}
    for item in list(base or []) + list(extra or []):
        if not isinstance(item, dict) or not item.get("name"):
            continue
        key = skey(item["name"])
        if not key:
            continue
        old = by_key.get(key)
        if old is None:
            by_key[key] = dict(item)
            continue
        merged = dict(old)
        for field in ("vendor", "nm", "cores", "cpu", "gpu", "year", "classIndex"):
            value = item.get(field)
            if value in (None, 0, "", "Нет данных", "Другой"):
                continue
            merged[field] = value
        notes = [x for x in (old.get("note"), item.get("note")) if x]
        if notes:
            merged["note"] = " · ".join(dict.fromkeys(notes))
        by_key[key] = merged
    return sorted(by_key.values(), key=lambda s: (-int(s.get("classIndex") or 0), s.get("vendor", ""), s.get("name", "")))


def main():
    path = os.environ.get("TECHAPI_ZIP")
    if not path:
        path = os.path.join(tempfile.mkdtemp(), "techapi.zip")
        print(f"Скачиваю {ZIP_URL} ...", flush=True)
        req = urllib.request.Request(ZIP_URL, headers={"User-Agent": "CezarDevices-catalog-builder (+https://t.me/cezarurod)"})
        with urllib.request.urlopen(req, timeout=300) as r, open(path, "wb") as f:
            while chunk := r.read(1 << 20):
                f.write(chunk)

    seen, identity_groups, skipped, total = {}, {}, 0, 0
    with zipfile.ZipFile(path) as z:
        for info in z.infolist():
            m = PATH_RE.search(info.filename)
            if not m:
                continue
            brand_slug, year, file_slug = m.group(1), int(m.group(2)), m.group(3)
            if year < MIN_YEAR or brand_slug.lower() not in SUPPORTED_BRAND_SLUGS:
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
            base_id = dev["id"]
            group_ids = identity_groups.setdefault(base_id, [])
            match_id = next((candidate for candidate in group_ids
                             if compatible_model_variants(seen[candidate], dev)), None)
            if match_id:
                seen[match_id] = merge_techapi_variants(seen[match_id], dev)
            else:
                if group_ids:
                    # Одинаковое маркетинговое имя, но другое базовое железо — отдельная модельная версия.
                    hardware = re.sub(r"[^a-z0-9]+", "-", str(dev.get("soc") or "unknown").lower()).strip("-")
                    candidate = f"{base_id}-{hardware or 'variant'}"
                    suffix = 2
                    while candidate in seen:
                        candidate = f"{base_id}-{hardware or 'variant'}-{suffix}"
                        suffix += 1
                    dev["id"] = candidate
                seen[dev["id"]] = dev
                group_ids.append(dev["id"])

    if SAMPLES:
        print("Образец названий полей у записей без толщины (для отладки): " + "; ".join(", ".join(x) for x in SAMPLES))
    if MISSING:
        print("Чего не хватило пропущенным записям (одна запись может быть в нескольких строках): "
              + ", ".join(f"{k}: {v}" for k, v in sorted(MISSING.items(), key=lambda kv: -kv[1])))
    devices = sorted(seen.values(), key=lambda d: (-(d["year"] or 0), d["brand"], d["name"]))
    if MAX_DEVICES > 0:
        devices = devices[:MAX_DEVICES]
    print(f"Записей с {MIN_YEAR} года: {total}; пропущено из-за нехватки данных: {skipped}; в каталоге: {len(devices)}")
    if not devices:
        print("ОШИБКА: ни одной подходящей записи. Формат данных источника мог измениться.", file=sys.stderr)
        sys.exit(1)

    # NanoReview: новинки, которых нет в TechAPI, оценки, бенчмарки и сверка характеристик двух источников.
    socs_out = []
    if os.environ.get("NANO_ENABLED", "1") == "1":
        try:
            sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
            import nanoreview
            by_id = {d["id"]: d for d in devices}
            by_key = {}
            for d in devices:
                by_key.setdefault(nkey(d), d)
            added = confirmed = conflicts = 0
            nano_devices = nanoreview.collect()
            if not nano_devices and os.environ.get("NANO_REQUIRED", "1") == "1":
                raise RuntimeError("NanoReview не вернул ни одного смартфона; сборка остановлена, чтобы не выпустить каталог без основного источника.")
            for nd in nano_devices:
                if str(nd.get("brand", "")).strip().lower() not in SUPPORTED_BRANDS:
                    continue
                nd = canonicalize_external_device(nd)
                cur = by_id.get(nd["id"]) or by_key.get(nkey(nd))
                if cur is None:
                    devices.append(nd)
                    by_id[nd["id"]] = nd
                    by_key.setdefault(nkey(nd), nd)
                    added += 1
                    continue
                status, note = cross_check(cur, nd)
                if status:
                    cur["verification"], cur["verifyNote"] = status, note
                    confirmed += status == "confirmed"
                    conflicts += status == "conflict"
                merged = merge_nanoreview_device(cur, nd)
                cur.clear()
                cur.update(merged)
            print(f"NanoReview: добавлено новых устройств {added}; сверено совпало {confirmed}, расходится {conflicts}")
            socs_out = apply_soc_benchmarks(devices, nanoreview.collect_socs())
            app_out_for_socs = os.environ.get("APP_OUT", "app/src/main/assets/catalog.json")
            try:
                if os.path.exists(app_out_for_socs):
                    with open(app_out_for_socs, encoding="utf-8") as old_file:
                        old_catalog = json.load(old_file)
                    socs_out = merge_soc_catalog(old_catalog.get("socs", []), socs_out)
            except Exception as e:
                print(f"Не удалось сохранить прежние подробности SoC: {e}")
            devices.sort(key=lambda d: (-(d["year"] or 0), d["brand"], d["name"]))
            if MAX_DEVICES > 0:
                devices = devices[:MAX_DEVICES]
        except Exception as e:
            print(f"ОШИБКА NanoReview: {e}", file=sys.stderr)
            if os.environ.get("NANO_REQUIRED", "1") == "1":
                raise

    # Ручные дополнения: новинки, которых ещё нет в TechAPI. Файл tools/manual_devices.json — список устройств в формате приложения.
    manual_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "manual_devices.json")
    if os.path.exists(manual_path):
        with open(manual_path, encoding="utf-8") as f:
            have = {d["id"] for d in devices}
            extra = [canonicalize_external_device(d) for d in json.load(f) if str(d.get("brand", "")).strip().lower() in SUPPORTED_BRANDS]
            extra = [d for d in extra if d.get("id") not in have and nkey(d) not in {nkey(x) for x in devices}]
        devices = extra + devices
        print(f"Ручных дополнений: {len(extra)}")
    devices = [d for d in devices if str(d.get("brand", "")).strip().lower() in SUPPORTED_BRANDS]
    for device in devices:
        raw_brand = str(device.get("brand") or "").strip()
        device["brand"] = BRAND_NAMES.get(raw_brand.lower(), raw_brand)
        if str(device.get("series") or "").strip().lower() == raw_brand.lower():
            device["series"] = device["brand"]
    devices, collapsed_variants = merge_device_variants(devices)
    print(f"Объединено SKU-вариантов в общие модели: {collapsed_variants}; осталось моделей: {len(devices)}")
    from collections import Counter
    print("Топ брендов после дедупликации: " + ", ".join(f"{brand}: {count}" for brand, count in Counter(d["brand"] for d in devices).most_common(12)))
    kimovil_prices(devices)

    app_out = os.environ.get("APP_OUT", "app/src/main/assets/catalog.json")
    payload = {
        "version": next_catalog_version(app_out),
        "sourceId": "nanoreview-techapi",
        "sourceName": "NanoReview + TechAPI (CC-BY-SA 4.0)",
        "sourceKind": "AGGREGATOR",
        "updatedAt": date.today().isoformat(),
        "source": "NanoReview is the primary source for smartphone specifications, scores and SoC benchmarks. "
                  "TechAPI (https://github.com/GetTechAPI/TechAPI), CC-BY-SA 4.0, supplements missing fields and provides curated release-year folders. "
                  "Only smartphone records are included; unknown fields are left empty.",
        "devices": devices,
        "socs": socs_out,
    }
    os.makedirs(os.path.dirname(OUT) or ".", exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Записано {OUT} ({os.path.getsize(OUT) // 1024} КБ)")
    if app_out and os.path.abspath(app_out) != os.path.abspath(OUT):
        os.makedirs(os.path.dirname(app_out) or ".", exist_ok=True)
        with open(app_out, "w", encoding="utf-8") as f:
            json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))
        print(f"Встроенный каталог обновлён: {app_out} ({os.path.getsize(app_out) // 1024} КБ)")


if __name__ == "__main__":
    main()
