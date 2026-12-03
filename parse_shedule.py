import json, re, requests
from pathlib import Path
from PIL import Image
import pytesseract
from datetime import datetime

URLS = ["https://psksht.ru/rasp/rasp.jpg?no_cache=971388", "https://share.google/l6aKcAvxw0fEyeztT"]
MY_GROUP = "11-11"
BELLS = {"1": "08:30-10:00", "2": "10:10-11:40", "3": "12:30-14:00", "4": "14:10-15:40", "5": "15:50-17:20"}

def try_download(url):
    headers = {"User-Agent": "Mozilla/5.0", "Referer": "https://psksht.ru/"}
    try:
        r = requests.get(url, headers=headers, timeout=30, allow_redirects=True)
        r.raise_for_status()
        if "image" not in r.headers.get("Content-Type", "").lower() and not r.content[:3] in (b"\xff\xd8\xff", b"\x89PN"): return None
        Path("schedule_downloaded.jpg").write_bytes(r.content)
        return "schedule_downloaded.jpg"
    except Exception: return None

def fetch_image():
    for url in URLS:
        path = try_download(url)
        if path: return path
    for name in ["rasp.jpg", "schedule.png", "schedule_downloaded.jpg"]:
        if Path(name).exists(): return name
    raise SystemExit("Картинка не найдена")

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
                num = m.group(1); subj_raw = m.group(2).strip(); subj_lower = subj_raw.lower(); time_str = BELLS.get(num, "")
                if "разговор" in subj_lower and "важн" in subj_lower: subj = "Разговоры о важном"; time_str = "09:00-10:00"
                elif subj_raw in ["-", "/-", "/--", ".", "..", ","] or not subj_raw: subj = "Окно"
                elif "англ" in subj_lower or "немец" in subj_lower: subj = "Англ.яз."
                elif "информатика" in subj_lower:
                    clean_check = re.sub(r"(л/з|д/з|1/3|л/3|д/3)", "", subj_lower)
                    if re.search(r"\d", clean_check): subj = subj_raw 
                    else: subj = "Окно (дистант)" 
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
