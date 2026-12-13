"""
Сбор характеристик и бенчмарков со страниц NanoReview (https://nanoreview.net).

Правила: перед обходом читается robots.txt, запрещённые пути пропускаются; запрос раз в NANO_DELAY секунд;
при трёх подряд ответах 403/429 сбор останавливается (обход защиты не делается). Копируются только факты
(характеристики, числа бенчмарков). Отдельные оценки разделов Review (Display, Camera, Performance, Gaming, Battery, Connectivity) сохраняются как оценки источника 0–100 с пометкой приблизительности. Итоговый Overall не используется.

Парсер работает по тексту страницы, а не по вёрстке: ищет подписи вроде «Refresh rate», «mAh», «Weight».
Если характеристика или год не найдены, они остаются неизвестными; неполная запись сохраняется.

Переменные окружения:
  NANO_BRANDS     бренды через запятую (по умолчанию список основных)
  NANO_PER_BRAND  сколько страниц брать у бренда (по умолчанию 100)
  NANO_EXTRA_SLUGS дополнительные страницы в формате brand:slug, через запятую
  NANO_DELAY      пауза между запросами, секунд (по умолчанию 1.5)
"""
import html
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request
import urllib.robotparser

BASE = "https://nanoreview.net"
UA = {"User-Agent": "CezarDevices-catalog-builder (+https://t.me/cezarurod)"}
DELAY = float(os.environ.get("NANO_DELAY", "1.5"))
PER_BRAND = int(os.environ.get("NANO_PER_BRAND", "100"))
BRANDS = [b.strip() for b in os.environ.get(
    "NANO_BRANDS",
    "apple,samsung,google,xiaomi,redmi,poco,oneplus,vivo,iqoo,oppo,realme,honor,huawei,motorola,nothing,"
    "sony,asus,zte,nubia,tecno,infinix,itel,hmd,nokia,lenovo,meizu,fairphone,cat,blackview,ulefone,doogee"
).split(",") if b.strip()]
BRAND_NAMES = {"oneplus": "OnePlus", "poco": "POCO", "hmd": "HMD", "zte": "ZTE", "oppo": "OPPO", "vivo": "vivo",
               "iqoo": "iQOO", "realme": "realme", "honor": "HONOR", "asus": "ASUS", "tcl": "TCL", "sharp": "SHARP", "cubot": "CUBOT", "oukitel": "OUKITEL", "tecno": "TECNO",
               "nubia": "nubia", "cat": "CAT", "itel": "itel"}


MISSING = {}
SAMPLE = []


class Blocked(Exception):
    pass


def _get(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read().decode("utf-8", "replace")


def to_text(page):
    page = re.sub(r"(?is)<(script|style|noscript).*?</\1>", " ", page)
    page = re.sub(r"(?i)<br\s*/?>|</(p|div|li|tr|h\d|td|th|dd|dt|span)>", "\n", page)
    page = re.sub(r"(?s)<[^>]+>", " ", page)
    page = html.unescape(page)
    lines = [re.sub(r"[ \t ]+", " ", ln).strip() for ln in page.split("\n")]
    return "\n".join(ln for ln in lines if ln)


def first(pattern, text, flags=re.I):
    m = re.search(pattern, text, flags)
    return m if m else None


def parse_phone(text, brand_slug, slug):
    """Текст страницы -> словарь устройства в формате приложения или None."""
    def f(pattern, group=1):
        m = first(pattern, text)
        return m.group(group) if m else None

    size = f(r"(\d(?:\.\d{1,2})?)\s*(?:[\"”″]|inches|inch)(?![A-Za-z])")
    res = first(r"(\d{3,4})\s*[x×]\s*(\d{3,4})", text)
    hz = f(r"refresh rate[^0-9]{0,25}(\d{2,3})\s*Hz")
    mah = f(r"(\d{4,5})\s*mAh")
    weight = f(r"weight[^0-9]{0,15}(\d{2,3}(?:\.\d+)?)\s*(?:g|grams)\b")
    dims = first(r"(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{1,2}(?:\.\d+)?)\s*mm", text)
    year = f(r"(?:announced|released?|release date|launch date)[^\n]{0,100}?(20\d{2})")
    # Keep the device even if NanoReview omits individual specifications.
    if not year:
        MISSING["year"] = MISSING.get("year", 0) + 1
        year = "0"
    for label, value in (("size", size), ("resolution", res), ("battery", mah), ("weight", weight)):
        if not value:
            MISSING[label] = MISSING.get(label, 0) + 1
    height = width = t = None
    if dims:
        h, w, t = (float(dims.group(i)) for i in (1, 2, 3))
        height, width = max(h, w), min(h, w)
    a, b = (int(res.group(1)), int(res.group(2))) if res else (0, 0)

    title = first(r"^(.{2,60}?)(?::?\s+(?:specs|specifications|review)\b.*)?$", text.split("\n", 1)[0])
    name = (title.group(1) if title else slug.replace("-", " ").title()).strip()
    name = re.sub(r"\s*[:|–-]\s*(?:specs|specifications|review).*?$", "", name, flags=re.I).strip()
    brand = BRAND_NAMES.get(brand_slug) or brand_slug.capitalize()
    name = re.sub(r"^" + re.escape(brand) + r"\s+", "", name, flags=re.I).strip()
    if brand_slug == "iqoo" and name.lower().startswith("vivo "):
        brand, name = "iQOO", name[5:].strip()

    rams, stores = set(), set()
    for r, s in re.findall(r"\b(\d{1,2})\s*/\s*(\d{2,4})\s*GB\b", text):
        rams.add(int(r)); stores.add(int(s))
    for r in re.findall(r"RAM size\s*[:|]?\s*(\d{1,2})\s*GB", text, re.I):
        rams.add(int(r))
    for s in re.findall(r"Storage size\s*[:|]?\s*(\d{2,4})\s*GB", text, re.I):
        stores.add(int(s))
    for s in re.findall(r"\b(\d)\s*TB\b", text):
        stores.add(int(s) * 1024)

    cams = []
    labels = [("Основная", r"(?:standard|main|wide)"), ("Ультраширокая", r"ultra-?\s?wide"), ("Телефото", r"(?:telephoto|periscope)")]
    for label, pat in labels:
        m = first(pat + r"[\s\S]{0,100}?(\d{2,3})\s*MP", text)
        if m:
            cams.append(f"{label} {int(m.group(1))} МП")
    main_match = first(r"(?:standard|main|wide)[\s\S]{0,100}?(\d{2,3})\s*MP", text)
    main_mp = int(main_match.group(1)) if main_match else None

    soc = f(r"(?:Chipset|SoC)\s*(?:[:|]\s*)?((?:Qualcomm|Apple|MediaTek|Samsung|Google|HiSilicon|UNISOC|Spreadtrum|Kirin)[^\n]{2,70})")
    # NanoReview publishes separate 0–100 review scores. Preserve the source and its
    # approximate marker instead of trying to infer image quality from camera megapixels.
    review = re.search(r"\bReview\b([\s\S]*?)\bFull specifications\b", text, re.I)
    review_text = review.group(1) if review else ""
    review_scores = {}
    for label, key in (("Display", "nanoReviewDisplay"), ("Camera", "cameraScore"),
                       ("Performance", "nanoReviewPerformance"), ("Gaming", "nanoReviewGaming"),
                       ("Battery", "nanoReviewBattery"), ("Connectivity", "nanoReviewConnectivity")):
        score = first(rf"\b{label}\b\s+(\d{{1,3}})(\*)?", review_text)
        if score and int(score.group(1)) <= 100:
            review_scores[key] = score.group(1)
            review_scores[key + "Source"] = "NanoReview"
            if score.group(2):
                review_scores[key + "Approximate"] = "true"

    dev = {
        "id": (slug.removeprefix("vivo-") if brand_slug == "iqoo" and slug.startswith("vivo-iqoo-") else slug) if (slug.startswith(brand_slug + "-") or (brand_slug == "iqoo" and slug.startswith("vivo-iqoo-"))) else f"{brand_slug}-{slug}",
        "brand": brand, "name": name, "series": brand, "year": int(year), "status": "AVAILABLE",
        "soc": soc.strip() if soc else "Нет данных",
        "displayInches": float(size) if size else 0.0,
        "resolution": f"{max(a, b)}x{min(a, b)}" if res else "Нет данных",
        "panel": (f(r"(?:Type|Panel type)\s*[:|]?\s*((?:LTPO\s+)?(?:AMOLED|OLED|IPS LCD|LCD|IPS)(?:[^\n,]{0,20})?)") or "Нет данных"),
        "ramGb": sorted(rams), "storageGb": sorted(stores),
        "batteryMah": int(mah) if mah else 0, "cameras": cams,
        "weightG": int(round(float(weight))) if weight else 0,
        "os": "Нет данных", "sources": ["NanoReview"], "updatedAt": time.strftime("%Y-%m-%d"),
        "benchmarks": review_scores,
    }
    if main_mp:
        dev["mainCameraMp"] = main_mp
    if hz:
        dev["refreshHz"] = int(hz)
    if t:
        dev["thicknessMm"], dev["heightMm"], dev["widthMm"] = t, height, width
    for key, pat in (
        ("heightMm", r"height[^0-9\n]{0,20}(\d{2,3}(?:\.\d+)?)\s*mm"),
        ("widthMm", r"width[^0-9\n]{0,20}(\d{2,3}(?:\.\d+)?)\s*mm"),
        ("thicknessMm", r"thickness[^0-9\n]{0,20}(\d{1,2}(?:\.\d+)?)\s*mm"),
    ):
        value = f(pat)
        if value and key not in dev:
            dev[key] = float(value)
    for key, pat, conv in (
        ("wiredW", r"(?:wired|charging|charge power|max charge power)[^0-9\n]{0,30}(\d{2,3})\s*W", float),
        ("wirelessW", r"wireless[^0-9\n]{0,20}(\d{1,3})\s*W", float),
        ("peakNits", r"(?:max rated brightness|peak brightness)[^0-9\n]{0,25}(\d{3,5})\s*nits|(\d{3,5})\s*nits\s*(?:HDR|peak)", None),
        ("launchPriceUsd", r"(?:launch price|msrp)[^$\n]{0,30}\$\s*([\d,]{3,5})", None),
        ("antutu", r"AnTuTu Benchmark\s*1[01]\s*([\d,]{6,12})", int),
        ("geekbenchSingle", r"Geekbench\s*6\s*\(Single-Core\)\s*([\d,]{3,6})", int),
        ("geekbenchMulti", r"Geekbench\s*6\s*\(Multi-Core\)\s*([\d,]{4,7})", int),
    ):
        m = first(pat, text)
        if not m:
            continue
        raw = next((g for g in m.groups() if g), None)
        if raw is None:
            continue
        val = float(raw.replace(",", ""))
        dev[key] = val if conv is float else int(val)
    ip = f(r"\b(IP\d{2}(?:/IP\d{2})?)\b")
    if ip:
        dev["ip"] = ip
    os_name = f(r"\b(Android \d{1,2}|iOS \d{1,2}|iPadOS \d{1,2})\b")
    if os_name:
        dev["os"] = os_name
    update_years = first(r"OS updates\s*(\d)\s*years?", text)
    if update_years:
        dev["updateYears"] = int(update_years.group(1))
    usb = f(r"(USB Type-C[^\n,;]{0,12})")
    if usb:
        dev["usb"] = usb.strip()
    if first(r"\b5G\b", text):
        dev["has5g"] = True
    return dev



def _phone_slugs(page):
    """Extract every phone detail URL from a listing or sitemap page."""
    return list(dict.fromkeys(re.findall(r"/en/phone/([a-z0-9][a-z0-9-]+)", page, re.I)))


def _sitemap_locations(xml):
    return re.findall(r"<loc>\s*(.*?)\s*</loc>", xml, re.I | re.S)


def _brand_from_slug(slug):
    if slug.startswith("vivo-iqoo-"):
        return "iqoo"
    first_part = slug.split("-", 1)[0].lower()
    # Keep the actual manufacturer prefix for models from the catch-all listing.
    return first_part


def _category_pages(start_url, allowed, log):
    """Walk every pagination page belonging to one phone listing."""
    queue, seen, slugs = [start_url], set(), []
    host = urllib.parse.urlsplit(BASE).netloc
    base_path = urllib.parse.urlsplit(start_url).path.rstrip("/")
    while queue:
        page_url = queue.pop(0)
        if page_url in seen or not allowed(page_url):
            continue
        seen.add(page_url)
        try:
            page = _get(page_url)
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                raise Blocked(e.code)
            log(f"NanoReview: каталог {page_url}: HTTP {e.code}")
            continue
        except Exception as e:
            log(f"NanoReview: ошибка каталога {page_url}: {e}")
            continue
        slugs.extend(_phone_slugs(page))
        for href in re.findall(r"""href\s*=\s*["']([^"'#]+)["']""", page, re.I):
            absolute = urllib.parse.urljoin(BASE, html.unescape(href))
            parsed = urllib.parse.urlsplit(absolute)
            path = parsed.path.rstrip("/")
            is_page = path == base_path and bool(re.search(r"(?:^|&)page=\d+", parsed.query))
            is_page = is_page or path.startswith(base_path + "/page/")
            if parsed.netloc == host and is_page and absolute not in seen:
                queue.append(absolute)
        time.sleep(DELAY)
    return list(dict.fromkeys(slugs)), len(seen)


def _discover_sitemap_phone_slugs(robots_text, allowed, log):
    """Read sitemap index files and collect only canonical /en/phone/{slug} URLs."""
    roots = re.findall(r"(?im)^\s*Sitemap:\s*(https?://\S+)", robots_text)
    roots.extend([BASE + "/sitemap.xml", BASE + "/sitemap_index.xml", BASE + "/sitemap-index.xml"])
    queue, seen, slugs = list(dict.fromkeys(roots)), set(), []
    while queue:
        sitemap_url = queue.pop(0)
        if sitemap_url in seen or not allowed(sitemap_url):
            continue
        seen.add(sitemap_url)
        try:
            xml = _get(sitemap_url)
        except Exception:
            continue
        for loc in _sitemap_locations(xml):
            loc = html.unescape(loc.strip())
            match = re.search(r"/en/phone/([a-z0-9][a-z0-9-]+)/?$", loc, re.I)
            if match:
                slugs.append(match.group(1).lower())
            elif loc.lower().endswith(".xml") and len(seen) < 100:
                queue.append(loc)
        time.sleep(DELAY)
    log(f"NanoReview: sitemap-файлов проверено {len(seen)}, найдено страниц смартфонов {len(set(slugs))}")
    return list(dict.fromkeys(slugs))


def collect(log=print):
    rp = urllib.robotparser.RobotFileParser()
    try:
        robots_text = _get(BASE + "/robots.txt")
        rp.parse(robots_text.splitlines())
    except Exception as e:
        log(f"NanoReview: robots.txt не прочитан ({e}); сбор не выполняется.")
        return []

    def allowed(url):
        return rp.can_fetch(UA["User-Agent"], url) or rp.can_fetch("*", url)

    out, fail, tried = {}, 0, 0
    try:
        # Sitemap is the broadest discovery source. Brand catalogs + pagination
        # are a fallback and a cross-check; there is deliberately no per-brand cap.
        slugs = _discover_sitemap_phone_slugs(robots_text, allowed, log)
        category_pages = 0
        for brand in BRANDS + ["other"]:
            list_url = f"{BASE}/en/phone-list/all-{brand}"
            if not allowed(list_url):
                log(f"NanoReview: {list_url} запрещён robots.txt, пропускаю")
                continue
            found, pages = _category_pages(list_url, allowed, log)
            slugs.extend(found)
            category_pages += pages

        extra_slugs = [
            item.split(":", 1)[1].strip().lower()
            for item in os.environ.get("NANO_EXTRA_SLUGS", "").split(",")
            if ":" in item and item.split(":", 1)[0].strip().lower() in BRANDS + ["other"]
        ]
        slugs = list(dict.fromkeys(slugs + extra_slugs))
        log(f"NanoReview: страниц каталогов/пагинации {category_pages}, уникальных страниц устройств найдено {len(slugs)}")

        for slug in slugs:
            brand = _brand_from_slug(slug)
            url = f"{BASE}/en/phone/{slug}"
            if not allowed(url):
                continue
            tried += 1
            try:
                dev = parse_phone(to_text(_get(url)), brand, slug)
            except urllib.error.HTTPError as e:
                if e.code in (403, 429):
                    raise Blocked(e.code)
                dev = None
            except Exception:
                dev = None
            if dev:
                out.setdefault(dev["id"], dev)
            else:
                fail += 1
            time.sleep(DELAY)
    except Blocked as e:
        log(f"NanoReview отвечает {e}. Останавливаю сбор, чтобы не нагружать сайт.")
    if MISSING:
        log("NanoReview: отсутствующие характеристики (не причина удаления устройства): " + ", ".join(f"{k}: {v}" for k, v in MISSING.items()))
    if SAMPLE:
        log("NanoReview, пример непрошедшей страницы: " + SAMPLE[0])
    log(f"NanoReview: страниц обработано {tried}, устройств получено {len(out)}, не разобрано {fail}")
    return list(out.values())
