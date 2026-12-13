"""
Сбор характеристик и бенчмарков со страниц NanoReview (https://nanoreview.net).

Правила: перед обходом читается robots.txt, запрещённые пути пропускаются; запрос раз в NANO_DELAY секунд;
при трёх подряд ответах 403/429 сбор останавливается (обход защиты не делается). Копируются только факты
(характеристики, числа бенчмарков) и оценки NanoReview (Display, Camera, Performance и т. д.): в приложении они
показываются отдельно и подписаны как чужие.

Парсер работает по тексту страницы, а не по вёрстке: ищет подписи вроде «Refresh rate», «mAh», «Weight».
Если поле не найдено, оно остаётся пустым, а устройство без обязательных полей пропускается.

Переменные окружения:
  NANO_BRANDS     бренды через запятую (по умолчанию список основных)
  NANO_PER_BRAND  сколько страниц брать у бренда (по умолчанию 40)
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
PER_BRAND = int(os.environ.get("NANO_PER_BRAND", "120"))
BRANDS = [b.strip() for b in os.environ.get(
    "NANO_BRANDS",
    "apple,samsung,google,xiaomi,redmi,poco,oneplus,vivo,iqoo,oppo,realme,honor,huawei,motorola,nothing,"
    "sony,asus,zte,nubia,tecno,infinix,itel,hmd,nokia,lenovo,meizu,fairphone,cat,blackview,ulefone,doogee"
).split(",") if b.strip()]
BRAND_NAMES = {"oneplus": "OnePlus", "poco": "POCO", "hmd": "HMD", "zte": "ZTE", "oppo": "OPPO", "vivo": "vivo",
               "iqoo": "iQOO", "realme": "realme", "honor": "HONOR", "asus": "ASUS", "tecno": "TECNO",
               "nubia": "nubia", "cat": "CAT", "itel": "itel"}


MISSING = {}
SAMPLE = []
NO_SCORES = [0]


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

    size = f(r"(\d\.\d{1,2})\s*[\"”″]")
    res = first(r"(\d{3,4})\s*[x×]\s*(\d{3,4})", text)
    hz = f(r"refresh rate[^0-9]{0,25}(\d{2,3})\s*Hz")
    mah = f(r"(\d{4,5})\s*mAh")
    weight = f(r"weight[^0-9]{0,15}(\d{2,3}(?:\.\d+)?)\s*(?:g|grams)\b")
    dims = first(r"(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{1,2}(?:\.\d+)?)\s*mm", text)
    missing = [n for n, v in (("size", size), ("resolution", res), ("battery", mah), ("weight", weight)) if not v]
    year = f(r"(?:announced|released?|release date)[^\n]{0,60}?(20[012]\d)") or f(r"\b(20[12]\d)\b")
    if not year:
        missing.append("year")
    if missing:
        for n in missing:
            MISSING[n] = MISSING.get(n, 0) + 1
        if not SAMPLE:
            SAMPLE.append(f"{slug}: не найдено {missing}; начало текста страницы: " + text[:700].replace("\n", " | "))
        return None
    height = width = t = None
    if dims:
        h, w, t = (float(dims.group(i)) for i in (1, 2, 3))
        height, width = max(h, w), min(h, w)
    a, b = int(res.group(1)), int(res.group(2))

    title = first(r"^(.{2,60}?)(?:\s+(?:specs|specifications|review)\b.*)?$", text.split("\n", 1)[0])
    name = (title.group(1) if title else slug.replace("-", " ").title()).strip()
    brand = BRAND_NAMES.get(brand_slug) or brand_slug.capitalize()

    rams, stores = set(), set()
    for r, s in re.findall(r"\b(\d{1,2})\s*/\s*(\d{2,4})\s*GB\b", text):
        rams.add(int(r)); stores.add(int(s))
    for s in re.findall(r"\b(\d)\s*TB\b", text):
        stores.add(int(s) * 1024)

    cams = []
    labels = [("Основная", r"(?:standard|main|wide)"), ("Ультраширокая", r"ultra-?\s?wide"), ("Телефото", r"(?:telephoto|periscope)")]
    for label, pat in labels:
        m = first(pat + r"[^\n]{0,30}?(\d{2,3})\s*MP", text)
        if m:
            cams.append(f"{label} {int(m.group(1))} МП")
    main_mp = int(first(r"(?:standard|main|wide)[^\n]{0,30}?(\d{2,3})\s*MP", text).group(1)) if first(r"(?:standard|main|wide)[^\n]{0,30}?(\d{2,3})\s*MP", text) else None

    soc = f(r"(?:SoC|chipset)\s*[:\n]\s*([^\n]{3,70})")
    dev = {
        "id": slug if slug.startswith(brand_slug + "-") else f"{brand_slug}-{slug}",
        "brand": brand, "name": name, "series": brand, "year": int(year), "status": "AVAILABLE",
        "soc": soc.strip() if soc else "Нет данных",
        "displayInches": float(size),
        "resolution": f"{max(a, b)}x{min(a, b)}",
        "panel": (f(r"\"\s*(AMOLED|OLED|LTPO[^\n,]{0,10}|Super AMOLED|IPS LCD|LCD|IPS)") or "Нет данных"),
        "ramGb": sorted(rams), "storageGb": sorted(stores),
        "batteryMah": int(mah), "cameras": cams,
        "weightG": int(round(float(weight))),
        "os": "Нет данных", "sources": ["NanoReview"], "updatedAt": time.strftime("%Y-%m-%d"),
    }
    if main_mp:
        dev["mainCameraMp"] = main_mp
    if hz:
        dev["refreshHz"] = int(hz)
    if t:
        dev["thicknessMm"], dev["heightMm"], dev["widthMm"] = t, height, width
    for key, pat, conv in (
        ("wiredW", r"wired[^0-9\n]{0,20}(\d{2,3})\s*W", float),
        ("wirelessW", r"wireless[^0-9\n]{0,20}(\d{1,3})\s*W", float),
        ("peakNits", r"(\d{3,4})\s*nits\s*(?:HDR|peak)|peak[^0-9\n]{0,25}(\d{3,4})\s*nits", None),
        ("launchPriceUsd", r"(?:launch price|msrp)[^$\n]{0,30}\$\s*([\d,]{3,5})", None),
        ("antutu", r"AnTuTu\s*1\d[^\n]{0,40}?total[^0-9]{0,10}(\d{6,7})", int),
        ("geekbenchSingle", r"single-?core[^0-9]{0,10}(\d{3,4})", int),
        ("geekbenchMulti", r"multi-?core[^0-9]{0,10}(\d{4,5})", int),
    ):
        m = first(pat, text)
        if not m:
            continue
        raw = next((g for g in m.groups() if g), None)
        if raw is None:
            continue
        val = float(raw.replace(",", ""))
        dev[key] = val if conv is float else int(val)
    sc = first(r"Display\s+(\d{1,3})\D{1,12}Camera\s+(\d{1,3})\D{1,12}Performance\s+(\d{1,3})\D{1,12}Gaming\s+(\d{1,3})"
               r"\D{1,12}Battery\s+(\d{1,3})\D{1,12}Connectivity\s+(\d{1,3})\D{1,12}NanoReview Score\s+(\d{1,3})", text)
    if sc:
        for key, g in zip(("nrDisplay", "nrCamera", "nrPerformance", "nrGaming", "nrBattery", "nrConnectivity", "nrScore"), sc.groups()):
            if 0 < int(g) <= 100:
                dev[key] = int(g)
    else:
        for key, label in (("nrDisplay", "Display"), ("nrCamera", "Camera"), ("nrPerformance", "Performance"),
                           ("nrGaming", "Gaming"), ("nrBattery", "Battery"), ("nrConnectivity", "Connectivity"),
                           ("nrScore", "NanoReview Score")):
            m = first(r"(?m)^" + label + r"[ \n]+(\d{1,3})$", text)
            if m and 0 < int(m.group(1)) <= 100:
                dev[key] = int(m.group(1))
    if "nrScore" not in dev:
        NO_SCORES[0] += 1
    ip = f(r"\b(IP\d{2}(?:/IP\d{2})?)\b")
    if ip:
        dev["ip"] = ip
    os_name = f(r"\b(Android \d{1,2}|iOS \d{1,2}|iPadOS \d{1,2})\b")
    if os_name:
        dev["os"] = os_name
    usb = f(r"(USB Type-C[^\n,;]{0,12})")
    if usb:
        dev["usb"] = usb.strip()
    if first(r"\b5G\b", text):
        dev["has5g"] = True
    return dev


def collect(log=print):
    rp = urllib.robotparser.RobotFileParser()
    try:
        rp.parse(_get(BASE + "/robots.txt").splitlines())
    except Exception as e:
        log(f"NanoReview: robots.txt не прочитан ({e}); сбор не выполняется.")
        return []

    def allowed(url):
        return rp.can_fetch(UA["User-Agent"], url) or rp.can_fetch("*", url)

    out, blocked, fail, tried = {}, 0, 0, 0
    try:
        for brand in BRANDS:
            list_url = f"{BASE}/en/phone-list/all-{brand}"
            if not allowed(list_url):
                log(f"NanoReview: {list_url} запрещён robots.txt, пропускаю")
                continue
            slugs = []
            for page_no in range(1, 6):
                try:
                    page = _get(list_url if page_no == 1 else f"{list_url}?page={page_no}")
                except urllib.error.HTTPError as e:
                    if e.code in (403, 429):
                        blocked += 1
                        if blocked >= 3:
                            raise Blocked(e.code)
                    time.sleep(DELAY)
                    break
                except Exception:
                    break
                blocked = 0
                found = [x for x in dict.fromkeys(re.findall(r"/en/phone/([a-z0-9][a-z0-9\-]+)", page)) if x not in slugs]
                time.sleep(DELAY)
                if not found:
                    break
                slugs += found
                if len(slugs) >= PER_BRAND:
                    break
            slugs = slugs[:PER_BRAND]
            for slug in slugs:
                url = f"{BASE}/en/phone/{slug}"
                if not allowed(url):
                    continue
                tried += 1
                try:
                    dev = parse_phone(to_text(_get(url)), brand, slug)
                    blocked = 0
                except urllib.error.HTTPError as e:
                    if e.code in (403, 429):
                        blocked += 1
                        if blocked >= 3:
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
        log("NanoReview: чего не нашлось на непрошедших страницах: " + ", ".join(f"{k}: {v}" for k, v in MISSING.items()))
    if SAMPLE:
        log("NanoReview, пример непрошедшей страницы: " + SAMPLE[0])
    if NO_SCORES[0]:
        log(f"NanoReview: у {NO_SCORES[0]} разобранных страниц не нашлись оценки (Display/Camera/...); проверьте формат страницы.")
    log(f"NanoReview: страниц обработано {tried}, устройств получено {len(out)}, не разобрано {fail}")
    if tried >= 20 and len(out) < tried * 0.2:
        log("ВНИМАНИЕ: разобрано меньше 20% страниц, формат страниц, вероятно, отличается от ожидаемого (tools/nanoreview.py).")
    return list(out.values())


def parse_soc_rows(page):
    """Таблица рейтинга процессоров NanoReview -> список словарей. Разбор по тексту строк, а не по вёрстке."""
    out = []
    for row in re.split(r"(?i)<tr\b", page)[1:]:
        m = re.search(r'(?is)href="[^"]*/soc/([a-z0-9\-]+)"[^>]*>(.*?)</a>', row)
        if not m:
            continue
        name_lines = [x for x in to_text(m.group(2)).split("\n") if x]
        if not name_lines:
            continue
        name = re.sub(r"\s*\((?:Gen\s*\d+)\)", "", name_lines[0]).strip()
        rest = to_text(row[m.end():])
        rest = re.sub(r"(?<=\d),(?=\d{3})", "", rest)
        flat = " ".join(rest.split("\n"))
        antutu = first(r"\b(\d{6,7})\b", flat)
        gb = first(r"\b(\d{3,4})\s*/\s*(\d{3,5})\b", flat)
        if not antutu or not gb:
            continue
        before = flat[:antutu.start()]
        rating = first(r"\b(\d{2,3})\b", before)
        cores = first(r"\b(\d{1,2})\s*\(([\d+]+)\)", flat)
        rec = {"slug": m.group(1), "name": name, "antutu": int(antutu.group(1)),
               "gbSingle": int(gb.group(1)), "gbMulti": int(gb.group(2)),
               "rating": int(rating.group(1)) if rating and int(rating.group(1)) <= 100 else None,
               "cores": int(cores.group(1)) if cores else 0}
        out.append(rec)
    return out


def collect_socs(log=print):
    """Рейтинг процессоров NanoReview: AnTuTu, Geekbench 6 и оценка для каждого чипа."""
    rp = urllib.robotparser.RobotFileParser()
    try:
        rp.parse(_get(BASE + "/robots.txt").splitlines())
    except Exception as e:
        log(f"NanoReview (процессоры): robots.txt не прочитан ({e}); пропускаю.")
        return []
    out = {}
    for page_no in range(1, 8):
        url = f"{BASE}/en/soc-list/rating" + ("" if page_no == 1 else f"?page={page_no}")
        if not (rp.can_fetch(UA["User-Agent"], url) or rp.can_fetch("*", url)):
            log(f"NanoReview: {url} запрещён robots.txt, пропускаю")
            break
        try:
            page = _get(url)
        except Exception as e:
            log(f"NanoReview (процессоры): {url}: {e}")
            break
        rows = parse_soc_rows(page)
        if not rows:
            if page_no == 1:
                log("ВНИМАНИЕ: таблица процессоров не разобрана. Начало текста: " + to_text(page)[:500].replace("\n", " | "))
            break
        for r in rows:
            out.setdefault(r["slug"], r)
        time.sleep(DELAY)
    log(f"NanoReview: процессоров получено {len(out)}")
    return list(out.values())
