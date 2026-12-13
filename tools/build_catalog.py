#!/usr/bin/env python3
"""
Собирает каталог смартфонов для приложения CezarDevices из открытого набора данных TechAPI
(https://github.com/GetTechAPI/TechAPI, лицензия данных CC-BY-SA 4.0, источники записей —
Wikipedia и официальные страницы производителей).

Скрипт только читает публичный архив репозитория: один запрос, без обхода сайтов, без обхода защиты.
Результат — site/catalog.json в формате приложения. Запускается в GitHub Actions по расписанию.

Переменные окружения:
  MIN_YEAR      самый ранний год выпуска (по умолчанию 2018)
  MAX_DEVICES   максимум устройств (0 по умолчанию — без ограничения)
  TECHAPI_ZIP   путь к уже скачанному архиву (для тестов)
  OUT           куда писать результат (по умолчанию site/catalog.json)
  KIMOVIL_MAX   сколько новейших устройств опрашивать на Kimovil за один запуск (по умолчанию 1500, 0 — не опрашивать)
  KIMOVIL_DELAY пауза между запросами к Kimovil, секунд (по умолчанию 1.0)
  PREV_CATALOG_URL  адрес прошлой версии каталога: из неё переносится история цен
Ничего не выдумывает: отсутствующие характеристики остаются неизвестными, но сама запись устройства сохраняется.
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
MIN_YEAR = int(os.environ.get("MIN_YEAR", "2018"))
MAX_DEVICES = int(os.environ.get("MAX_DEVICES", "0"))  # 0 = unlimited
KIMOVIL_MAX = int(os.environ.get("KIMOVIL_MAX", "1500"))
KIMOVIL_DELAY = float(os.environ.get("KIMOVIL_DELAY", "1.0"))
PREV_URL = os.environ.get("PREV_CATALOG_URL", "https://mannevral.github.io/Cezar/catalog.json")
UA = {"User-Agent": "CezarDevices-catalog-builder (+https://t.me/cezarurod)"}
OUT = os.environ.get("OUT", "site/catalog.json")
APP_OUT = os.environ.get("APP_OUT", "app/src/main/assets/catalog.json")
MISSING = {}
SAMPLES = []
# TechAPI stores some variants directly under year/, others under year/base_model/.
# The old 3-level regex silently discarded roughly two thirds of smartphone records.
PATH_RE = re.compile(r"data/smartphone/([^/]+)/(\d{4}|unknown)/(?:([^/]+)/)?([^/]+)\.json$")
SOC_PATH_RE = re.compile(r"data/soc/([^/]+)/(\d{4}|unknown)/([^/]+)\.json$")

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


SOC_VENDOR_NAMES = {
    "qualcomm": "Qualcomm", "mediatek": "MediaTek", "samsung": "Samsung",
    "apple": "Apple", "google": "Google", "huawei": "Huawei", "hisilicon": "HiSilicon",
    "unisoc": "UNISOC", "arm": "ARM", "nvidia": "NVIDIA", "amd": "AMD",
    "intel": "Intel", "broadcom": "Broadcom", "allwinner": "Allwinner",
    "rockchip": "Rockchip", "amlogic": "Amlogic", "spreadtrum": "Spreadtrum",
}


def normalize_soc_key(name):
    value = str(name or "").strip().lower()
    value = re.sub(r"^(qualcomm|mediatek|samsung|apple|google|huawei|hisilicon|unisoc)\s+", "", value)
    return re.sub(r"[^a-z0-9]+", " ", value).strip()


def convert_soc(rec, vendor_slug, year_text, file_slug):
    """TechAPI SoC record -> app model; unknown measurements stay null/zero."""
    name = str(rec.get("name") or pretty_soc(file_slug)).strip()
    if not name:
        return None
    vendor = SOC_VENDOR_NAMES.get(vendor_slug.lower(), pretty(vendor_slug))
    release = str(rec.get("release_date") or "")
    release_year = int(release[:4]) if re.match(r"\d{4}", release) else 0
    year = int(year_text) if str(year_text).isdigit() else release_year
    cfg = rec.get("cpu_config") if isinstance(rec.get("cpu_config"), dict) else {}
    performance = int(num(cfg.get("performance")) or 0)
    efficiency = int(num(cfg.get("efficiency")) or 0)
    cores = int(num(cfg.get("core_count")) or 0) or performance + efficiency
    architecture = str(cfg.get("architecture") or "").strip()
    clocks = [num(v) for v in (cfg.get("clocks_ghz") or [])]
    clocks = [v for v in clocks if v and v > 0]
    cpu = architecture or "Нет данных"
    if performance or efficiency:
        cpu += f" ({performance}+{efficiency} ядер)"
    if clocks:
        cpu += f" · до {max(clocks):g} ГГц"
    gpu = str(rec.get("gpu_name") or "Нет данных")
    gpu_clock = int(num(rec.get("gpu_clock_mhz")) or 0)
    if gpu_clock and gpu != "Нет данных":
        gpu += f" · {gpu_clock} МГц"
    def positive_int(key):
        value = num(rec.get(key))
        return int(value) if value and value > 0 else None
    source_urls = [u for u in (rec.get("source_urls") or []) if isinstance(u, str)]
    return {
        "name": name,
        "vendor": vendor,
        "nm": int(round(num(rec.get("process_nm")) or 0)),
        "cores": cores,
        "cpu": cpu,
        "gpu": gpu,
        "year": year,
        "classIndex": 0,
        "antutuScore": positive_int("antutu_score"),
        "geekbenchSingle": positive_int("geekbench_single"),
        "geekbenchMulti": positive_int("geekbench_multi"),
        "gpuClockMhz": gpu_clock or None,
        "gpuCores": positive_int("gpu_cores"),
        "npuTops": num(rec.get("npu_tops")),
        "modem": str(rec.get("modem") or ""),
        "sourceUrls": source_urls,
        "note": "Проверено TechAPI" if rec.get("verified") is True else "Данные TechAPI; статус проверки не подтверждён",
    }


def merge_soc(existing, incoming):
    """Prefer explicitly curated manual fields, fill gaps from TechAPI, and union citations."""
    merged = dict(existing)
    for key, value in incoming.items():
        if key == "sourceUrls":
            merged[key] = list(dict.fromkeys((merged.get(key) or []) + (value or [])))
            continue
        current = merged.get(key)
        missing = current in (None, "", 0, "Нет данных", [])
        if missing and value not in (None, "", 0, "Нет данных", []):
            merged[key] = value
    return merged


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


NON_PHONE_TERMS = re.compile(
    r"\b(?:tablet|ipad|watch|smartwatch|camera|camcorder|action\s*cam|"
    r"mirrorless|dslr|lens|laptop|notebook|monitor|tv|television|earbuds|headphones)\b",
    re.I,
)


def is_phone_record(rec):
    """Reject non-phone products even if a source list accidentally mixes categories."""
    if not isinstance(rec, dict):
        return False
    for key in ("device_type", "product_type", "category", "form_factor", "type"):
        value = rec.get(key)
        if isinstance(value, str) and NON_PHONE_TERMS.search(value):
            return False
    identity = " ".join(str(rec.get(k) or "") for k in ("name", "slug", "model", "title"))
    return not NON_PHONE_TERMS.search(identity)


def convert(rec, brand_slug, year, file_slug, base_model=None):
    """Возвращает словарь устройства в формате приложения или None, если данных недостаточно."""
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
    # Обязательно только то, без чего устройство не имеет смысла. Частота экрана и толщина могут быть неизвестны.
    # Missing specifications must not remove a phone from the catalog.
    for label, value in (("размер экрана", size), ("разрешение", res), ("аккумулятор", mah), ("вес", weight)):
        if not value:
            MISSING[label] = MISSING.get(label, 0) + 1
    if not hz:
        MISSING["(не обязательно) частота экрана"] = MISSING.get("(не обязательно) частота экрана", 0) + 1
    if not thick:
        MISSING["(не обязательно) толщина"] = MISSING.get("(не обязательно) толщина", 0) + 1
        if len(SAMPLES) < 2:
            SAMPLES.append(sorted(flat.keys())[:60])
    m = re.search(r"(\d{3,5})\s*[x×]\s*(\d{3,5})", res or "")

    brand_raw = name_of(rec.get("brand")) or brand_slug
    brand = BRAND_NAMES.get(brand_raw.lower()) or BRAND_NAMES.get(brand_slug.lower()) or brand_raw.strip().title()
    series = name_of(rec.get("series") or rec.get("family")) or ""
    name = (rec.get("name") or "").strip()
    if not name:
        return None
    slug = str(rec.get("slug") or file_slug)
    # Keep one canonical record per base model; memory/storage variants are merged below.
    model_slug = str(base_model or rec.get("base_model_slug") or slug)
    if not model_slug.startswith(brand_slug + "-"):
        model_slug = f"{brand_slug}-{model_slug}"
    slug = model_slug

    cams, main_mp = cameras(rec)
    soc_raw = rec.get("soc")
    soc_slug = str(soc_raw.get("slug") or "") if isinstance(soc_raw, dict) else (str(soc_raw) if isinstance(soc_raw, str) and re.fullmatch(r"[a-z0-9\-]+", soc_raw) else "")
    soc = name_of(soc_raw)
    if soc and re.fullmatch(r"[a-z0-9\-]+", soc):
        soc = pretty_soc(soc)
    os_name = rec.get("os")
    os_full = f"{os_name} {rec.get('os_version')}".strip() if os_name and rec.get("os_version") else (os_name or "Нет данных")
    conn = rec.get("connectivity") or {}
    five_g = conn.get("5g") if isinstance(conn.get("5g"), bool) else None
    refs = [u for u in (rec.get("source_urls") or []) if isinstance(u, str)][:2]
    release = str(rec.get("release_date") or "")
    release_year = int(release[:4]) if re.match(r"\d{4}", release) else 0
    # TechAPI documents the year directory as the canonical release year. Do not let
    # an unrelated/incorrect release_date overwrite that curated directory value.
    if year and release_year and year != release_year:
        MISSING["release_date/path year mismatch"] = MISSING.get("release_date/path year mismatch", 0) + 1
    y = year or release_year

    dev = {
        "id": slug,
        "brand": brand,
        "name": name,
        "series": series,
        "year": y,
        "status": "AVAILABLE",
        "soc": soc or "Нет данных",
        "_socSlug": soc_slug,
        "displayInches": size or 0,
        "resolution": f"{max(int(m.group(1)), int(m.group(2)))}x{min(int(m.group(1)), int(m.group(2)))}" if m else "Нет данных",
        "panel": disp.get("type") or "Нет данных",
        "ramGb": int_list(rec.get("ram_gb")),
        "storageGb": int_list(rec.get("storage_options_gb")),
        "batteryMah": int(mah or 0),
        "cameras": cams,
        "weightG": int(round(weight or 0)),
        "os": os_full,
        "sources": ["TechAPI (CC-BY-SA 4.0)"] + refs,
        "notes": None if rec.get("verified") is True else "Запись TechAPI не прошла полную проверку источников; сверяйте ссылки.",
        "updatedAt": str(rec.get("updated_at") or "")[:10] or date.today().isoformat(),
    }
    dev["has5g"] = five_g
    if hz:
        dev["refreshHz"] = int(hz)
    if thick:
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
        if val:
            dev[key] = int(val) if key in ("launchPriceUsd", "peakNits", "mainCameraMp") else val
    if rec.get("ip_rating"):
        dev["ip"] = rec["ip_rating"]
    if conn.get("usb"):
        dev["usb"] = conn["usb"]
    return dev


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


def merge_variants(existing, incoming):
    """Collapse RAM/storage/region SKUs into one phone model without losing known options."""
    merged = dict(existing)
    for key in ("ramGb", "storageGb"):
        merged[key] = sorted(set(existing.get(key) or []) | set(incoming.get(key) or []))
    # Camera modules are complementary facts, not mutually exclusive values.
    merged["cameras"] = list(dict.fromkeys((existing.get("cameras") or []) + (incoming.get("cameras") or [])))
    for key, value in incoming.items():
        if key in ("id", "ramGb", "storageGb", "cameras"):
            continue
        current = merged.get(key)
        if current in (None, "", [], 0, "Нет данных") and value not in (None, "", [], 0, "Нет данных"):
            merged[key] = value
        elif key == "sources":
            merged[key] = list(dict.fromkeys((existing.get(key) or []) + (incoming.get(key) or [])))
        elif key == "benchmarks":
            merged[key] = {**(existing.get(key) or {}), **(incoming.get(key) or {})}
    merged["sources"] = list(dict.fromkeys((existing.get("sources") or []) + (incoming.get("sources") or [])))
    return merged


def merge_nanoreview_device(existing, incoming):
    """NanoReview is authoritative for populated phone specs; TechAPI fills gaps.

    Memory variants and camera modules are complementary and are unioned.
    Confirmed benchmark values are never replaced by approximate ones.
    """
    merged = dict(existing)
    for key, value in incoming.items():
        if key in ("id", "sources", "updatedAt"):
            continue
        if key in ("ramGb", "storageGb") and isinstance(value, list):
            merged[key] = sorted(set(merged.get(key) or []) | set(value))
            continue
        if key == "cameras" and isinstance(value, list):
            # Keep all modules; NanoReview modules are appended first to make its
            # representation authoritative where both sources describe the same lens.
            merged[key] = list(dict.fromkeys(value + (merged.get(key) or [])))
            continue
        if key == "benchmarks" and isinstance(value, dict):
            scores = dict(merged.get(key) or {})
            for score_key, score_value in value.items():
                if score_key.endswith("Approximate"):
                    base_key = score_key.removesuffix("Approximate")
                    if base_key not in scores or scores.get(base_key + "Approximate") == "true":
                        scores[score_key] = score_value
                    continue
                approximate_key = score_key + "Approximate"
                incoming_approximate = value.get(approximate_key) == "true"
                existing_approximate = scores.get(approximate_key) == "true"
                if not incoming_approximate or existing_approximate or score_key not in scores:
                    scores[score_key] = score_value
                    if not incoming_approximate:
                        scores.pop(approximate_key, None)
            merged[key] = scores
            continue
        # TechAPI's year-directory is the curated release year. Do not silently
        # replace it with a conflicting year scraped from prose on a NanoReview page.
        if key == "year":
            old_year = int(merged.get("year") or 0)
            new_year = int(value or 0)
            if old_year and new_year and old_year != new_year:
                note = f"Год выпуска: TechAPI — {old_year}, NanoReview — {new_year}; оставлен год каталога TechAPI."
                notes = [x for x in (merged.get("notes"), note) if x]
                merged["notes"] = " ".join(dict.fromkeys(notes))
                continue
            if old_year and not new_year:
                continue
        # Do not let missing/placeholder NanoReview values erase valid TechAPI data.
        if value not in (None, "", [], 0, "Нет данных"):
            merged[key] = value
    merged["sources"] = list(dict.fromkeys(
        (existing.get("sources") or []) + (incoming.get("sources") or ["NanoReview"])
    ))
    return merged


def main():
    path = os.environ.get("TECHAPI_ZIP")
    if not path:
        path = os.path.join(tempfile.mkdtemp(), "techapi.zip")
        print(f"Скачиваю {ZIP_URL} ...", flush=True)
        req = urllib.request.Request(ZIP_URL, headers={"User-Agent": "CezarDevices-catalog-builder (+https://t.me/cezarurod)"})
        with urllib.request.urlopen(req, timeout=300) as r, open(path, "wb") as f:
            while chunk := r.read(1 << 20):
                f.write(chunk)

    seen, soc_seen, soc_names_by_slug, skipped, total = {}, {}, {}, 0, 0
    with zipfile.ZipFile(path) as z:
        for info in z.infolist():
            sm = SOC_PATH_RE.search(info.filename)
            if sm:
                vendor_slug, soc_year, soc_slug = sm.groups()
                try:
                    soc_record = json.loads(z.read(info))
                    converted_soc = convert_soc(soc_record, vendor_slug, soc_year, soc_slug)
                except Exception:
                    converted_soc = None
                if converted_soc:
                    key = normalize_soc_key(converted_soc["name"])
                    soc_seen[key] = merge_soc(soc_seen.get(key, {}), converted_soc)
                    soc_names_by_slug[str(soc_record.get("slug") or soc_slug)] = converted_soc["name"]
                continue
            m = PATH_RE.search(info.filename)
            if not m:
                continue
            brand_slug, year_text, base_model, file_slug = m.groups()
            year = int(year_text) if year_text.isdigit() else 0
            if year and year < MIN_YEAR:
                continue
            total += 1
            try:
                rec = json.loads(z.read(info))
            except Exception:
                skipped += 1
                continue
            if not is_phone_record(rec):
                skipped += 1
                continue
            dev = convert(rec, brand_slug, year, file_slug, base_model)
            if dev is None or (dev["year"] and dev["year"] < MIN_YEAR):
                skipped += 1
                continue
            if dev["id"] in seen:
                seen[dev["id"]] = merge_variants(seen[dev["id"]], dev)
            else:
                seen[dev["id"]] = dev

    # Resolve smartphone SoC slugs to canonical names from TechAPI SoC records.
    for device in seen.values():
        soc_slug = device.pop("_socSlug", "")
        if soc_slug in soc_names_by_slug:
            device["soc"] = soc_names_by_slug[soc_slug]

    if SAMPLES:
        print("Образец названий полей у записей без толщины (для отладки): " + "; ".join(", ".join(x) for x in SAMPLES))
    if MISSING:
        print("Отсутствующие характеристики (не являются причиной удаления устройства): "
              + ", ".join(f"{k}: {v}" for k, v in sorted(MISSING.items(), key=lambda kv: -kv[1])))
    devices = sorted(seen.values(), key=lambda d: (-d["year"], d["brand"], d["name"]))
    if MAX_DEVICES > 0:
        devices = devices[:MAX_DEVICES]
    print(f"Записей с {MIN_YEAR} года: {total}; пропущено из-за нехватки данных: {skipped}; в каталоге: {len(devices)}")
    if not devices:
        print("ОШИБКА: ни одной подходящей записи. Формат данных источника мог измениться.", file=sys.stderr)
        sys.exit(1)

    # NanoReview is the primary source for populated specifications and review scores.
    # TechAPI remains a fallback for fields NanoReview does not provide.
    if os.environ.get("NANO_ENABLED", "1") == "1":
        try:
            sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
            import nanoreview
            by_id = {d["id"]: d for d in devices}
            added = 0
            for nd in nanoreview.collect():
                cur = by_id.get(nd["id"])
                if cur is None:
                    devices.append(nd)
                    by_id[nd["id"]] = nd
                    added += 1
                    continue
                merged = merge_nanoreview_device(cur, nd)
                cur.clear()
                cur.update(merged)
            print(f"NanoReview: добавлено новых устройств {added}; характеристики NanoReview имеют приоритет")
            devices.sort(key=lambda d: (-d["year"], d["brand"], d["name"]))
            if MAX_DEVICES > 0:
                devices = devices[:MAX_DEVICES]
        except Exception as e:  # сбор данных NanoReview не должен ронять всю сборку
            print(f"NanoReview пропущен из-за ошибки: {e}")

    # Ручные дополнения: новинки, которых ещё нет в TechAPI. Файл tools/manual_devices.json — список устройств в формате приложения.
    manual_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "manual_devices.json")
    if os.path.exists(manual_path):
        with open(manual_path, encoding="utf-8") as f:
            have = {d["id"] for d in devices}
            extra = [d for d in json.load(f) if d.get("id") not in have and is_phone_record(d)]
        devices = extra + devices
        print(f"Ручных дополнений: {len(extra)}")
    kimovil_prices(devices)

    socs_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "socs.json")
    try:
        with open(socs_path, encoding="utf-8") as f:
            manual_socs = json.load(f)
    except (OSError, ValueError) as e:
        print(f"Ручные дополнения SoC не загружены ({e}); продолжаю с TechAPI.")
        manual_socs = []
    merged_socs = {}
    for item in manual_socs:
        if isinstance(item, dict) and item.get("name"):
            key = normalize_soc_key(item["name"])
            merged_socs[key] = merge_soc(merged_socs.get(key, {}), item)
    for key, item in soc_seen.items():
        merged_socs[key] = merge_soc(merged_socs.get(key, {}), item)
    socs = sorted(merged_socs.values(), key=lambda s: (-int(s.get("year") or 0), s.get("vendor", ""), s.get("name", "")))
    print(f"SoC: загружено из TechAPI {len(soc_seen)}, всего в справочнике {len(socs)}")

    payload = {
        "version": int(time.time() // 60),
        "sourceId": "techapi",
        "sourceName": "TechAPI (CC-BY-SA 4.0)",
        "sourceKind": "AGGREGATOR",
        "updatedAt": date.today().isoformat(),
        "source": "Data from TechAPI (https://github.com/GetTechAPI/TechAPI), CC-BY-SA 4.0. "
                  "Записи собраны из Wikipedia и официальных страниц производителей. Цены: Kimovil. Поля без данных оставлены пустыми.",
        "devices": devices,
        "socs": socs,
    }
    os.makedirs(os.path.dirname(OUT) or ".", exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Записано {OUT} ({os.path.getsize(OUT) // 1024} КБ)")
    if APP_OUT and os.path.abspath(APP_OUT) != os.path.abspath(OUT):
        os.makedirs(os.path.dirname(APP_OUT) or ".", exist_ok=True)
        with open(APP_OUT, "w", encoding="utf-8") as f:
            json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))
        print(f"Встроенный каталог обновлён: {APP_OUT} ({os.path.getsize(APP_OUT) // 1024} КБ)")


if __name__ == "__main__":
    main()
