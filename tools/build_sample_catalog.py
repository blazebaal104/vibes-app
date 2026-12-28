"""
Builds the Vibes sample catalog from Freesound (runs in GitHub Actions with the FREESOUND_KEY secret).
Only musical, usable sounds: melodic loops, chords, vocal chops, pads, instruments.
No drum kits / 808 / one-hit percussion / screams / field recordings / noise.
Licences: CC0 and CC-BY only (free to use in your own tracks; CC-BY needs credit, shown in the app).
The app downloads this one JSON (fast, searchable offline); audio = Freesound CDN previews.
"""
import json, os, re, sys, time, urllib.parse, urllib.request

KEY = os.environ["FREESOUND_KEY"].strip()
OUT = sys.argv[1] if len(sys.argv) > 1 else "catalog.json"

CATS = {
    "Piano": ["piano loop", "piano chords", "rhodes", "electric piano", "piano melody"],
    "Chitarra": ["guitar loop", "acoustic guitar melody", "guitar riff", "guitar chords", "nylon guitar"],
    "Voci": ["vocal chop", "vocal sample", "vocal phrase", "choir", "humming"],
    "Pad": ["pad", "ambient pad", "synth pad", "atmosphere pad", "texture drone"],
    "Synth": ["synth melody", "synth loop", "arpeggio", "lead synth", "synthwave"],
    "Archi": ["strings loop", "violin melody", "cello", "string ensemble", "pizzicato"],
    "Fiati": ["trumpet", "saxophone", "flute melody", "brass section", "clarinet"],
    "Soul & Jazz": ["soul sample", "jazz chords", "jazz loop", "gospel organ", "funk guitar"],
    "Lo-fi": ["lofi loop", "lo-fi melody", "lofi chords", "dusty sample", "vinyl melody"],
    "Bassi": ["bass loop", "bassline", "synth bass", "upright bass", "bass guitar riff"],
    "Plucks & Bells": ["bells melody", "pluck", "kalimba", "marimba", "music box"],
    "Cinematic": ["orchestral loop", "orchestral melody", "epic strings", "piano ambient", "film score melody"],
    # melodies made for beats, so that genre + key + BPM searches find something (user report, Dec 2026)
    "Melodie per beat": ["trap melody", "drill melody", "hip hop melody", "rnb chords", "afrobeat loop",
                         "reggaeton melody", "house chords", "pop melody", "dark melody loop", "boom bap sample"],
}
BANNED = re.compile(r"(?i)\b(808|kick|snare|hi-?hat|hats|drum|drums|drumloop|percussion|clap|cymbal|tom|beatbox|scream|shout|yell|noise|glitch|fx|sfx|foley|field-recording|ambience|footstep|explosion|horror|creepy|speech|talking|voice-over|asmr|bird|rain|wind|traffic)\b")
# a sample is kept only if it is clearly MUSIC: an instrument, harmony, melody, tempo or key in its tags/name
MUSICAL = re.compile(r"(?i)\b(loop|loops|melody|melodic|chord|chords|progression|riff|arpeggio|arp|bpm|piano|rhodes|keys|organ|guitar|bass|bassline|synth|pad|strings|violin|viola|cello|orchestra|orchestral|trumpet|sax|saxophone|flute|clarinet|brass|horn|trombone|vocal|vocals|voice|choir|singing|sing|hum|humming|harp|bells|bell|kalimba|marimba|xylophone|vibraphone|pluck|music|musical|note|notes|key|major|minor|lofi|lo-fi|jazz|soul|funk|gospel|ambient|chillhop|hiphop|hip-hop|instrument|instrumental|sample)\b")
BANNED_EXTRA = re.compile(r"(?i)(crash|door|typing|keyboard typing|whoosh|swoosh|impact|hit|scratch|glass|car|engine|gun|shot|punch|swish|click|beep|alarm|siren|laugh|cough|breath|heartbeat|footsteps|water|thunder|fire|zombie|monster|game|ui|button|notification|ringtone|transition|riser|braam|boom)")
BASE_FIELDS = "id,name,username,license,tags,duration,previews,avg_rating,num_downloads,num_ratings"
# Freesound retired the "ac_analysis" block: the analysis now comes as plain fields (bpm, tonality).
# Because of that EVERY sample of the catalog had no key and most had no BPM, so the app's key/BPM
# filters found nothing. Ask for both; if Freesound refuses a field name, fall back to the old set.
FIELDS_NEW = BASE_FIELDS + ",bpm,tonality,ac_analysis"
FIELDS_OLD = BASE_FIELDS + ",ac_analysis"
fields = FIELDS_NEW

NOTES = {"c": "C", "c#": "C#", "db": "C#", "d": "D", "d#": "D#", "eb": "D#", "e": "E", "fb": "E", "e#": "F",
         "f": "F", "f#": "F#", "gb": "F#", "g": "G", "g#": "G#", "ab": "G#", "a": "A", "a#": "A#", "bb": "A#",
         "b": "B", "cb": "B", "b#": "C"}

def norm_key(root, minor):
    r = NOTES.get(root.lower().replace("♯", "#").replace("♭", "b"))
    return (r + ("m" if minor else "")) if r else None

def key_from_analysis(v):
    """ "C minor", "A# major", "Am", {"key": "C", "scale": "minor"} -> "Cm" / "A#" / "Am" """
    if isinstance(v, dict):
        v = f"{v.get('key') or v.get('tonic') or ''} {v.get('scale') or v.get('mode') or ''}"
    if not isinstance(v, str) or not v.strip(): return None
    m = re.match(r"^\s*([A-Ga-g][#b♯♭]?)\s*(m(?:in(?:or)?)?|maj(?:or)?)?\b", v.strip())
    if not m: return None
    return norm_key(m.group(1), bool(m.group(2)) and m.group(2).lower().startswith("m") and not m.group(2).lower().startswith("maj"))

# key written by the author in the name or the tags: "Piano Cmin 90bpm", "loop in F# minor", tag "a-minor"
# Upper-case note + mode ("Cmin", "F# minor", "Am") or any case with the full word ("a-minor"),
# never "I am" / "a m": a lower-case note needs "minor"/"major" spelled out.
KEY_SHORT = re.compile(r"(?:^|[\s(\[])(?:[Kk]ey\s*(?:of\s*)?)?([A-G][#b]?)\s?([Mm]in(?:or)?|[Mm]aj(?:or)?|m)(?=$|[\s)\].,])")
KEY_LONG = re.compile(r"(?i)(?:^|[\s(\[])([a-g][#b]?)\s?(minor|major)(?=$|[\s)\].,])")
def key_from_text(text):
    m = KEY_SHORT.search(text) or KEY_LONG.search(text)
    if not m: return None
    mode = m.group(2).lower()
    return norm_key(m.group(1), mode.startswith("m") and not mode.startswith("maj"))

BPM_TEXT = re.compile(r"(?i)(?:\b(\d{2,3})\s?-?bpm\b|\bbpm\s?-?(\d{2,3})\b)")
def bpm_from_text(text):
    m = BPM_TEXT.search(text)
    return int(m.group(1) or m.group(2)) if m else None

def api(path, params):
    global fields
    if "fields" in params: params = dict(params, fields=fields)
    params = dict(params, token=KEY)
    url = "https://freesound.org/apiv2/" + path + "?" + urllib.parse.urlencode(params)
    for attempt in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "VibesCatalog/1.0"}), timeout=40) as r:
                return json.loads(r.read())
        except urllib.error.HTTPError as e:
            if e.code == 429: time.sleep(20); continue
            if e.code == 400 and fields != FIELDS_OLD and "fields" in params:
                print("Freesound refused the new analysis fields, using the old ones", flush=True)
                fields = FIELDS_OLD
                return api(path, params)
            raise
        except Exception:
            time.sleep(5)
    return {"results": []}

def lic(l):
    l = l or ""
    if "/zero/" in l or "publicdomain" in l: return "CC0"
    if "/by/" in l: return "CC-BY"
    return None  # NC / sampling+ / others: excluded

items, seen = [], set()
for cat, queries in CATS.items():
    got = 0
    for q in queries:
        for page in (1, 2):
            res = api("search/text/", {
                "query": q, "page": page, "page_size": 80, "fields": fields, "sort": "downloads_desc",
                "filter": 'duration:[1.5 TO 45] license:("Creative Commons 0" OR "Attribution")',
            })
            time.sleep(1.1)
            for s in res.get("results", []):
                if s["id"] in seen: continue
                L = lic(s.get("license"))
                if not L: continue
                # "Loop_Noise_03.wav": underscores glue words together and hide them from \b, so split them
                raw_name = re.sub(r"[_\-.]+", " ", s.get("name", ""))
                text = raw_name + " " + " ".join(s.get("tags", []))
                if BANNED.search(text) or BANNED_EXTRA.search(raw_name): continue
                if not MUSICAL.search(text): continue
                if (s.get("num_ratings") or 0) >= 2 and (s.get("avg_rating") or 0) < 3: continue
                prev = (s.get("previews") or {}).get("preview-hq-mp3")
                if not prev: continue
                ac = s.get("ac_analysis") or {}
                tags_text = " ".join(t.replace("-", " ").replace("_", " ") for t in s.get("tags", []))
                # what the author wrote wins over the automatic analysis (it is usually exact)
                bpm = bpm_from_text(raw_name) or bpm_from_text(tags_text) or s.get("bpm") or ac.get("ac_tempo")
                bpm = int(round(bpm)) if isinstance(bpm, (int, float)) and 50 <= bpm <= 200 else None
                key = (key_from_text(raw_name) or key_from_text(tags_text)
                       or key_from_analysis(s.get("tonality")) or key_from_analysis(ac.get("ac_tonality")))
                tags = [t for t in s.get("tags", []) if len(t) < 18][:8]
                name = re.sub(r"\.(wav|mp3|aif+|flac|ogg)$", "", s.get("name", ""), flags=re.I).replace("_", " ").strip()
                seen.add(s["id"])
                items.append({
                    "id": f"fs:{s['id']}", "n": name[:80], "u": s.get("username", ""), "l": L, "c": cat,
                    "t": tags, "d": round(s.get("duration", 0), 1), "b": bpm, "k": key, "p": prev,
                    "r": round(s.get("avg_rating") or 0, 1), "dl": s.get("num_downloads") or 0,
                    "loop": any(t in ("loop", "loops", "loopable") for t in s.get("tags", [])),
                })
                got += 1
            if len(res.get("results", [])) < 80: break
    print(f"{cat}: {got}", flush=True)

items.sort(key=lambda x: -x["dl"])
json.dump({"version": int(time.time()), "source": "freesound.org", "items": items}, open(OUT, "w"), ensure_ascii=False, separators=(",", ":"))
print("total", len(items), "bytes", os.path.getsize(OUT), "with key", sum(1 for i in items if i["k"]),
      "with bpm", sum(1 for i in items if i["b"]), "fields", fields)
if len(items) < 300: sys.exit("too few samples, not publishing")
