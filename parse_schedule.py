import json, re, requests
from pathlib import Path
from PIL import Image
import pytesseract
from datetime import datetime

URLS = [
    "https://psksht.ru/rasp/rasp.jpg?no_cache=971388",
    # Ссылки через прокси-сервера, которые обходят блокировку:
    "https://images.weserv.nl/?url=psksht.ru/rasp/rasp.jpg",
    "https://wsrv.nl/?url=psksht.ru/rasp/rasp.jpg",
    "https://share.google/l6aKcAvxw0fEyeztT"
]
MY_GROUP = "11-11"
BELLS = {
    "1": "08:30-10:00", "2": "10:10-11:40",
    "3": "12:30-14:00", "4": "14:10-15:40", "5": "15:50-17:20"
}

def try_download(url):
    # Прикидываемся реальным браузером Chrome на Windows
    headers = {
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "Accept": "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
        "Accept-Language": "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7",
        "Referer": "https://psksht.ru/rasp/"
    }
    try:
        r = requests.get(url, headers=headers, timeout=30, allow_redirects=True)
        r.raise_for_status()
        # Проверяем, что это действительно картинка, а не HTML-страница
        if "image" not in r.headers.get("Content-Type", "").lower() and not r.content[:3] in (b"\xff\xd8\xff", b"\x89PN"):
            return None
        Path("schedule_downloaded.jpg").write_bytes(r.content)
        return "schedule_downloaded.jpg"
    except Exception as e:
        print(f"Ошибка скачивания {url}: {e}")
        return None

def fetch_image():
    # 1. Сначала ищем картинку прямо в репозитории GitHub
    for name in ["rasp.jpg", "schedule.png", "schedule_downloaded.jpg"]:
        if Path(name).exists():
            print(f"✅ Использую картинку из репозитория: {name}")
            return name
            
    # 2. Если локальной нет, пробуем скачать из интернета
    for url in URLS:
        print(f"Пробую скачать: {url}")
        path = try_download(url)
        if path: 
            print(f"✅ Успешно скачано: {path}")
            return path
            
    raise SystemExit("❌ Картинка не найдена ни в репозитории, ни по ссылкам")

def ocr_lines(img_path):
    img = Image.open(img_path).convert("L")
    w, h = img.size
    img = img.resize((w * 2, h * 2), Image.LANCZOS)
    data = pytesseract.image_to_data(img, lang="rus+eng", config="--psm 6", output_type=pytesseract.Output.DICT)
    buckets = {}
    for i, txt in enumerate(data["text"]):
        txt = txt.strip()
        if not txt: continue
        key = (data["block_num"][i], data["par_num"][i], data["line_num"][i])
        buckets.setdefault(key, []).append({"t": txt, "x": data["left"][i], "y": data["top"][i]})
    lines = []
    for words in buckets.values():
        words.sort(key=lambda w: w["x"])
        lines.append({"text": " ".join(w["t"] for w in words), "x0": min(w["x"] for w in words), "y0": min(w["y"] for w in words)})
    lines.sort(key=lambda r: (r["y0"], r["x0"]))
    return lines

def parse_schedule(lines):
    pairs = []
    found = False
    group_x = 0
    for line in lines:
        text = line["text"]
        if not found and MY_GROUP in text:
            found = True; group_x = line["x0"]; continue
        if found:
            if "Гр." in text or "ПРАКТИКА" in text: break
            if abs(line["x0"] - group_x) > 200: continue
            m = re.match(r"^([1-5])[\.\s]*(.+)", text)
            if m:
                num = m.group(1); 
                subj_raw = m.group(2).strip(); 
                
                # ✂️ ОБРЕЗАЕМ ЛИШНЕЕ: как только видим пробел, цифру (1-5) и точку — отрезаем!
                subj_raw = re.split(r'\s+[1-5]\s*\.', subj_raw)[0].strip()
                
                subj_lower = subj_raw.lower(); time_str = BELLS.get(num, "")
                if "разговор" in subj_lower and "важн" in subj_lower: subj = "Разговоры о важном"; time_str = "09:00-10:00"
                elif subj_raw in ["-", "/-", "/--", ".", "..", ","] or not subj_raw: subj = "Окно"
                elif "англ" in subj_lower or "немец" in subj_lower: subj = "Англ.яз."
                               elif "информатика" in subj_lower:
                    # Ищем признаки дистанта: л/з, д/з, 1/3, 11/3, n/3 (с любыми слэшами)
                    # Регулярка ловит: (буква л, n, 1 или 11) + слэш + (буква з или 3)
                    is_distance = re.search(r'(л|n|1|11)\s*[\/\\]\s*(з|3)', subj_lower)
                    
                    if is_distance or subj_raw.strip() in ["-", ""]:
                        subj = "Окно (дистант)"
                    else:
                        # Во всех остальных случаях (там точно есть кабинет) ставим 27
                        subj = "Информатика 27"
                else: subj = re.sub(r"^[^а-яА-Яa-zA-Z]+", "", subj_raw)
                pairs.append({"pair": num, "text": subj, "time": time_str})
    return pairs

def main():
    img_path = fetch_image()
    lines = ocr_lines(img_path)
    Path("ocr_dump.txt").write_text("\n".join(l["text"] for l in lines), encoding="utf-8")
    pairs = parse_schedule(lines)
    result = {"group": MY_GROUP, "bells": BELLS, "pairs": pairs, "updated": datetime.now().isoformat()}
    Path("schedule.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"✅ Найдено пар: {len(pairs)}")

if __name__ == "__main__":
    main()
