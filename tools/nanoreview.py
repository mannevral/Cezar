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
import gzip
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
PER_BRAND = int(os.environ.get("NANO_PER_BRAND", "0"))
MAX_DEVICES = int(os.environ.get("NANO_MAX_DEVICES", "0"))
MAX_SOC_PAGES = int(os.environ.get("NANO_SOC_MAX_PAGES", "0"))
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
        data = r.read()
        if url.lower().endswith(".gz") or r.headers.get("Content-Encoding", "").lower() == "gzip":
            try:
                data = gzip.decompress(data)
            except OSError:
                pass
        return data.decode("utf-8", "replace")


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
    """Parse a NanoReview smartphone page. Missing individual specs never reject a phone."""
    def f(pattern, group=1):
        m = first(pattern, text)
        return m.group(group) if m else None

    size = f(r"(\d{1,2}(?:\.\d{1,2})?)\s*(?:inches|inch|[\"”″])")
    if not size:
        size = f(r"(?:screen size|display size|diagonal)[^\d]{0,20}(\d{1,2}(?:\.\d{1,2})?)")
    res = first(r"(\d{3,4})\s*[x×]\s*(\d{3,4})", text)
    hz = f(r"(?:refresh rate|refresh)[^\d]{0,35}(\d{2,3})\s*Hz")
    mah = f(r"(\d{4,5})\s*mAh")
    weight = f(r"(?:weight|mass)[^\d]{0,25}(\d{2,3}(?:\.\d+)?)\s*(?:g|grams)\b")
    dims = first(r"(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{2,3}(?:\.\d+)?)\s*[x×]\s*(\d{1,2}(?:\.\d+)?)\s*mm", text)

    # Only use a year tied to a release/announcement label. Never grab an arbitrary
    # year mentioned in a review paragraph or page footer.
    year = f(r"(?:announced|release date|released|launch date|availability|first available|market release|on sale)[\s\S]{0,90}?(20\d{2})")
    year_num = int(year) if year else 0
    if year_num and year_num > time.gmtime().tm_year + 1:
        year_num = 0

    height = width = thickness = None
    if dims:
        h, w, thickness = (float(dims.group(i)) for i in (1, 2, 3))
        height, width = max(h, w), min(h, w)
    a, b = (int(res.group(1)), int(res.group(2))) if res else (0, 0)

    first_line = text.split("\n", 1)[0].strip() if text else ""
    title = re.sub(r"\s+(?:specs|specifications|review)\b.*$", "", first_line, flags=re.I)
    title = re.sub(r"^(?:specifications|review)\s+(?:of\s+)?", "", title, flags=re.I)
    name = title if 2 <= len(title) <= 80 and not re.search(r"NanoReview|Home|Smartphones", title, re.I) else slug.replace("-", " ").title()
    brand = BRAND_NAMES.get(brand_slug) or brand_slug.replace("-", " ").title()

    # RAM and storage are independent: do not require a complete "8/256 GB" pair.
    rams, stores = set(), set()
    for r, s in re.findall(r"\b(\d{1,2})\s*/\s*(\d{2,4})\s*GB\b", text, re.I):
        rams.add(int(r)); stores.add(int(s))
    for value in re.findall(r"\b(\d{1,2})\s*GB\s*(?:RAM|LPDDR\d)", text, re.I):
        rams.add(int(value))
    for value in re.findall(r"\b(?:RAM|Memory)\s*[:\-]?\s*(\d{1,2})\s*GB\b", text, re.I):
        rams.add(int(value))
    for match in re.finditer(r"\b(?:storage|ROM|internal storage)\s*[:\-]?\s*([^\n]{1,100})", text, re.I):
        for value in re.findall(r"\b(\d{2,4})\s*GB\b", match.group(1), re.I):
            stores.add(int(value))
    for value in re.findall(r"\b(?:storage|ROM|internal storage)\s*[:\-]?\s*(\d{2,4})\s*GB\b", text, re.I):
        stores.add(int(value))
    for value in re.findall(r"\b(\d)\s*TB\b", text, re.I):
        stores.add(int(value) * 1024)

    cams = []
    camera_patterns = [
        ("Основная", r"(?:main|primary|wide|standard) camera"),
        ("Ультраширокая", r"(?:ultra[\s-]?wide|ultrawide)"),
        ("Телефото", r"telephoto"),
        ("Перископ", r"periscope"),
        ("Макро", r"macro camera"),
    ]
    for label, pat in camera_patterns:
        m = first(pat + r"[^\n]{0,90}?(\d{2,3})\s*MP", text)
        if m:
            cams.append(f"{label} {int(m.group(1))} МП")
    main_match = first(r"(?:main|primary|wide|standard) camera[^\n]{0,90}?(\d{2,3})\s*MP", text)
    if not main_match:
        main_match = first(r"(?:rear camera|main camera)[^\n]{0,90}?(\d{2,3})\s*MP", text)
    main_mp = int(main_match.group(1)) if main_match else None

    soc = f(r"(?:SoC|chipset|processor)\s*[:\n]\s*([^\n]{3,80})")
    if soc:
        soc = re.sub(r"\s+(?:CPU|GPU|benchmark|AnTuTu).*$", "", soc, flags=re.I).strip(" :-")
    panel = f(r"\b(LTPO\s*(?:AMOLED|OLED)|Super AMOLED|Dynamic AMOLED(?:\s*2X)?|AMOLED|P-OLED|OLED|IPS LCD|IPS|LCD)\b")
    dev = {
        "id": slug if slug.startswith(brand_slug + "-") else f"{brand_slug}-{slug}",
        "brand": brand, "name": name, "series": brand, "year": year_num, "status": "AVAILABLE",
        "soc": soc or "Нет данных",
        "displayInches": float(size) if size and 3.0 <= float(size) <= 11.5 else 0.0,
        "resolution": f"{max(a, b)}x{min(a, b)}" if res else "Нет данных",
        "panel": panel or "Нет данных",
        "ramGb": sorted(x for x in rams if 1 <= x <= 64),
        "storageGb": sorted(x for x in stores if 16 <= x <= 4096),
        "batteryMah": int(mah) if mah and 1000 <= int(mah) <= 12000 else 0,
        "cameras": cams, "weightG": int(round(float(weight))) if weight and 70 <= float(weight) <= 800 else 0,
        "os": "Нет данных", "sources": ["NanoReview"], "updatedAt": time.strftime("%Y-%m-%d"),
    }
    if main_mp:
        dev["mainCameraMp"] = main_mp
    if hz and 30 <= int(hz) <= 250:
        dev["refreshHz"] = int(hz)
    if thickness and 1 <= thickness <= 25:
        dev["thicknessMm"], dev["heightMm"], dev["widthMm"] = thickness, height, width

    for key, patterns, cast in (
        ("wiredW", [r"wired charging[^\d]{0,25}(\d{2,3})\s*W", r"charging power[^\d]{0,25}(\d{2,3})\s*W"], float),
        ("wirelessW", [r"wireless charging[^\d]{0,25}(\d{1,3})\s*W"], float),
        ("peakNits", [r"(?:peak brightness|peak)[^\d]{0,30}(\d{3,4})\s*nits", r"(\d{3,4})\s*nits\s*(?:peak|HDR)"], int),
        ("launchPriceUsd", [r"(?:launch price|starting price|MSRP)[^\n$]{0,30}\$\s*([\d,]{2,6})"], int),
        ("antutu", [r"AnTuTu\s*(?:10|11)?[^\n]{0,50}?(\d{5,8})"], int),
        ("geekbenchSingle", [r"Geekbench\s*6[^\n]{0,40}single[^\n]{0,20}?(\d{3,4})", r"single[\s-]?core[^\d]{0,20}(\d{3,4})"], int),
        ("geekbenchMulti", [r"Geekbench\s*6[^\n]{0,40}multi[^\n]{0,20}?(\d{4,5})", r"multi[\s-]?core[^\d]{0,20}(\d{4,5})"], int),
    ):
        for pat in patterns:
            m = first(pat, text)
            if m:
                raw = m.group(1).replace(",", "")
                try:
                    value = cast(raw)
                    if value > 0:
                        dev[key] = value
                        break
                except ValueError:
                    pass

    # NanoReview's independent 0-100 category scores.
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

    ip = f(r"\b(IP\d{2}(?:/IP\d{2})?)\b")
    if ip:
        dev["ip"] = ip
    os_name = f(r"\b(Android\s+\d{1,2}(?:\.\d+)?|iOS\s+\d{1,2}(?:\.\d+)?|iPadOS\s+\d{1,2}(?:\.\d+)?)\b")
    if os_name:
        dev["os"] = os_name
    update_years = first(r"(?:OS updates|software updates|Android updates)[^\d]{0,25}(\d)\s*years?", text)
    if update_years:
        dev["updateYears"] = int(update_years.group(1))
    usb = f(r"(USB Type-C[^\n,;]{0,20}|USB-C\s*[\d.]+)")
    if usb:
        dev["usb"] = usb.strip()
    if first(r"\b5G\b", text):
        dev["has5g"] = True
    elif first(r"\b4G LTE\b|\bLTE only\b", text):
        dev["has5g"] = False
    return dev


def _phone_slugs(page):
    return list(dict.fromkeys(re.findall(r"/en/phone/([a-z0-9][a-z0-9-]+)", page, re.I)))


def _sitemap_locations(xml):
    return re.findall(r"<loc>\s*(.*?)\s*</loc>", xml, re.I | re.S)


def _brand_from_slug(slug):
    slug = slug.lower()
    if slug.startswith("vivo-iqoo-") or slug.startswith("iqoo-"):
        return "iqoo"
    if slug.startswith("xiaomi-poco-"):
        return "poco"
    if slug.startswith("xiaomi-redmi-"):
        return "redmi"
    for brand in sorted(BRANDS, key=len, reverse=True):
        if slug.startswith(brand.lower() + "-"):
            return brand.lower()
    return slug.split("-", 1)[0]


def _category_pages(start_url, allowed, log):
    """Follow all same-category pagination links; no arbitrary first-five-pages cutoff."""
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
            is_page = parsed.netloc == host and (
                (path == base_path and bool(re.search(r"(?:^|&)page=\d+", parsed.query)))
                or path.startswith(base_path + "/page/")
            )
            if is_page and absolute not in seen and absolute not in queue:
                queue.append(absolute)
        time.sleep(DELAY)
    return list(dict.fromkeys(slugs)), len(seen)


def _discover_sitemap_phone_slugs(robots_text, allowed, log):
    """Read public sitemap indexes and retain only NanoReview /en/phone/{slug} URLs."""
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
        except Exception as e:
            log(f"NanoReview: sitemap {sitemap_url} пропущен ({e})")
            continue
        for loc in _sitemap_locations(xml):
            loc = html.unescape(loc.strip())
            match = re.search(r"/en/phone/([a-z0-9][a-z0-9-]+)/?$", loc, re.I)
            if match:
                slugs.append(match.group(1).lower())
            elif re.search(r"\.xml(?:\.gz)?(?:\?|$)", loc, re.I) and len(seen) < 500:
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

    out, fail, tried, category_pages = {}, 0, 0, 0
    try:
        slugs = _discover_sitemap_phone_slugs(robots_text, allowed, log)
        # Category listings supplement the sitemap, but are still phone-only routes.
        # This also catches recently added pages not yet present in the sitemap.
        for brand in BRANDS + ["other"]:
            list_url = f"{BASE}/en/phone-list/all-{brand}"
            if not allowed(list_url):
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
        if PER_BRAND > 0:
            limited, counts = [], {}
            for slug in slugs:
                brand = _brand_from_slug(slug)
                if counts.get(brand, 0) >= PER_BRAND:
                    continue
                counts[brand] = counts.get(brand, 0) + 1
                limited.append(slug)
            slugs = limited
        if MAX_DEVICES > 0:
            slugs = slugs[:MAX_DEVICES]
        log(f"NanoReview: страниц каталогов/пагинации {category_pages}, уникальных страниц смартфонов найдено {len(slugs)}")

        for slug in slugs:
            brand = _brand_from_slug(slug)
            url = f"{BASE}/en/phone/{slug}"
            if not allowed(url):
                continue
            tried += 1
            try:
                page = _get(url)
                dev = parse_phone(to_text(page), brand, slug)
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
        log("NanoReview: чего не нашлось на непрошедших страницах: " + ", ".join(f"{k}: {v}" for k, v in MISSING.items()))
    if SAMPLE:
        log("NanoReview, пример непрошедшей страницы: " + SAMPLE[0])
    log(f"NanoReview: страниц обработано {tried}, устройств получено {len(out)}, не разобрано {fail}")
    if tried >= 20 and len(out) < tried * 0.2:
        log("ВНИМАНИЕ: разобрано меньше 20% страниц, проверьте формат NanoReview (tools/nanoreview.py).")
    return list(out.values())


def parse_soc_rows(page):
    """Parse every processor row, including chips whose benchmark columns are incomplete."""
    out = []
    for row in re.split(r"(?i)<tr\b", page)[1:]:
        m = re.search(r'(?is)href=["\'][^"\']*/soc/([a-z0-9\-]+)["\'][^>]*>(.*?)</a>', row)
        if not m:
            continue
        name_lines = [x for x in to_text(m.group(2)).split("\n") if x]
        if not name_lines:
            continue
        name = re.sub(r"\s*\((?:Gen\s*\d+)\)", "", name_lines[0]).strip()
        if len(name) < 3:
            continue
        rest = to_text(row[m.end():])
        rest = re.sub(r"(?<=\d),(?=\d{3})", "", rest)
        flat = " ".join(rest.split("\n"))
        antutu = first(r"\b(\d{5,8})\b", flat)
        gb = first(r"\b(\d{3,4})\s*/\s*(\d{3,5})\b", flat)
        rating = first(r"\b(\d{2,3})\b", flat[:antutu.start()]) if antutu else None
        cores = first(r"\b(\d{1,2})\s*\(([\d+]+)\)", flat)
        rec = {
            "slug": m.group(1), "name": name,
            "antutu": int(antutu.group(1)) if antutu else 0,
            "gbSingle": int(gb.group(1)) if gb else 0,
            "gbMulti": int(gb.group(2)) if gb else 0,
            "rating": int(rating.group(1)) if rating and int(rating.group(1)) <= 100 else None,
            "cores": int(cores.group(1)) if cores else 0,
        }
        out.append(rec)
    return out


def collect_socs(log=print):
    """Fetch the complete NanoReview processor ranking until pagination ends."""
    rp = urllib.robotparser.RobotFileParser()
    try:
        robots_text = _get(BASE + "/robots.txt")
        rp.parse(robots_text.splitlines())
    except Exception as e:
        log(f"NanoReview (процессоры): robots.txt не прочитан ({e}); пропускаю.")
        return []
    out, blocked = {}, 0
    page_no = 1
    while MAX_SOC_PAGES <= 0 or page_no <= MAX_SOC_PAGES:
        url = f"{BASE}/en/soc-list/rating" + ("" if page_no == 1 else f"?page={page_no}")
        if not (rp.can_fetch(UA["User-Agent"], url) or rp.can_fetch("*", url)):
            log(f"NanoReview: {url} запрещён robots.txt, останавливаю список процессоров")
            break
        try:
            page = _get(url)
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                blocked += 1
                if blocked >= 3:
                    log(f"NanoReview (процессоры): HTTP {e.code}, остановка без обхода ограничений")
                    break
            else:
                log(f"NanoReview (процессоры): {url}: HTTP {e.code}")
            break
        except Exception as e:
            log(f"NanoReview (процессоры): {url}: {e}")
            break
        rows = parse_soc_rows(page)
        new_count = 0
        for row in rows:
            if row["slug"] not in out:
                out[row["slug"]] = row
                new_count += 1
        if not rows or new_count == 0:
            break
        blocked = 0
        page_no += 1
        time.sleep(DELAY)
    log(f"NanoReview: процессоров получено {len(out)} (страниц рейтинга: {page_no - 1})")
    return list(out.values())
