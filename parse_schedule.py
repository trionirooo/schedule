import json, re, requests
from pathlib import Path
from PIL import Image
import pytesseract
from datetime import datetime, timezone, timedelta

URLS = [
    "https://psksht.ru/rasp/rasp.jpg?no_cache=971388",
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
    headers = {
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "Accept": "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
        "Accept-Language": "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7",
        "Referer": "https://psksht.ru/rasp/"
    }
    try:
        r = requests.get(url, headers=headers, timeout=30, allow_redirects=True)
        r.raise_for_status()
        if "image" not in r.headers.get("Content-Type", "").lower() and not r.content[:3] in (b"\xff\xd8\xff", b"\x89PN"):
            return None
        Path("schedule_downloaded.jpg").write_bytes(r.content)
        return "schedule_downloaded.jpg"
    except Exception:
        return None

def fetch_image():
    for name in ["rasp.jpg", "schedule.png", "schedule_downloaded.jpg"]:
        if Path(name).exists():
            return name
    for url in URLS:
        path = try_download(url)
        if path: 
            return path
    raise SystemExit("Картинка не найдена ни в репозитории, ни по ссылкам")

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
            found = True
            group_x = line["x0"]
            continue
        if found:
            if "Гр." in text or "ПРАКТИКА" in text: 
                break
            if abs(line["x0"] - group_x) > 200: 
                continue
                
            m = re.match(r"^([1-5])[\.\s]*(.+)", text)
            if m:
                num = m.group(1)
                subj_raw = m.group(2).strip()
                
                # Обрезаем мусор от соседних групп
                subj_raw = re.split(r'\s+[1-5]\s*\.', subj_raw)[0].strip()
                
                subj_lower = subj_raw.lower()
                time_str = BELLS.get(num, "")
                
                if "разговор" in subj_lower and "важн" in subj_lower: 
                    subj = "Разговоры о важном"
                    time_str = "09:00-10:00"
                elif subj_raw in ["-", "/-", "/--", ".", "..", ","] or not subj_raw: 
                    subj = "Окно"
                elif "англ" in subj_lower or "немец" in subj_lower: 
                    subj = "Англ.яз."
                elif "информатика" in subj_lower:
                    subj = "Информатика 27"
                else: 
                    subj = re.sub(r"^[^а-яА-Яa-zA-Z]+", "", subj_raw)
                    
                pairs.append({"pair": num, "text": subj, "time": time_str})
    return pairs

def main():
    img_path = fetch_image()
    lines = ocr_lines(img_path)
    Path("ocr_dump.txt").write_text("\n".join(l["text"] for l in lines), encoding="utf-8")
    pairs = parse_schedule(lines)
    
    # --- НОВАЯ ЛОГИКА: Считаем время прямо здесь ---
    now = datetime.now(timezone(timedelta(hours=3)))
    current_minutes = now.hour * 60 + now.minute
    
    main_title = "СЕГОДНЯ"
    main_time = ""
    main_subject = "Пар нет"
    main_hint = ""
    upcoming_list = []
    
    if pairs:
        def time_to_min(t_str):
            p = t_str.split("-")
            h1, m1 = map(int, p[0].strip().split(":"))
            h2, m2 = map(int, p[1].strip().split(":"))
            return h1*60+m1, h2*60+m2

        current_pair = None
        next_pair = None
        
        for p in pairs:
            start, end = time_to_min(p["time"])
            if current_minutes >= start and current_minutes < end:
                current_pair = (p, end)
                break
            elif current_minutes < start and next_pair is None:
                next_pair = (p, start)
        
        if current_pair:
            p, end = current_pair
            main_title = "СЕЙЧАС ИДЁТ"
            main_time = p["time"].replace("-", " – ")
            main_subject = p["text"]
            main_hint = f"осталось {end - current_minutes} мин"
            upcoming = [x for x in pairs if time_to_min(x["time"])[0] > time_to_min(p["time"])[0]]
        elif next_pair:
            p, start = next_pair
            main_title = "СЛЕДУЮЩИЙ УРОК"
            main_time = p["time"].replace("-", " – ")
            main_subject = p["text"]
            diff = start - current_minutes
            main_hint = f"через {diff} мин" if diff < 60 else f"в {p['time'].split('-')[0]}"
            upcoming = [x for x in pairs if time_to_min(x["time"])[0] > start]
        else:
            main_title = "ПАРЫ ОКОНЧЕНЫ"
            main_subject = "На сегодня всё"
            upcoming = []
            
        # Формируем список следующих пар (до 3 штук)
        for u in upcoming[:3]:
            upcoming_list.append(f"{u['pair']}. {u['text']} ({u['time'].split('-')[0]})")

    # Сохраняем уже готовые к отображению данные
    result = {
        "group": MY_GROUP,
        "title": main_title,
        "time": main_time,
        "subject": main_subject,
        "hint": main_hint,
        "next1": upcoming_list[0] if len(upcoming_list) > 0 else "",
        "next2": upcoming_list[1] if len(upcoming_list) > 1 else "",
        "next3": upcoming_list[2] if len(upcoming_list) > 2 else "",
        "updated": datetime.now().isoformat()
    }
    
    Path("schedule.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"✅ JSON готов. Сейчас: {main_title}")

if __name__ == "__main__":
    main()
