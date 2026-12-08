"""
Builds app/src/main/assets/exercises.json and exercise_images/ from the curated list.

Usage: python3 -I tools/build_seed.py <free-exercise-db dist/exercises.json> <wger videos.json>
"""
import json, os, sys, urllib.request, importlib.util

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
IMG_BASE = "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/"

spec = importlib.util.spec_from_file_location("cur", os.path.join(ROOT, "tools", "exercise_curation.py"))
cur = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cur)

source = {x["id"]: x for x in json.load(open(sys.argv[1]))}
videos = {}
for v in json.load(open(sys.argv[2])):
    # Prefer the main video for an exercise.
    if v["exercise"] not in videos or v.get("is_main"):
        videos[v["exercise"]] = v

out = []
for e in cur.E:
    row = {k: e[k] for k in ("id", "name", "pattern", "primary", "secondary", "equipment", "loadType",
                             "isCompound", "jointFriendly", "setup", "execution", "breathing",
                             "mistake1", "mistake2", "repRangeLow", "repRangeHigh", "startWeightKg")}
    row["primaryMuscles"] = row.pop("primary")
    row["secondaryMuscles"] = row.pop("secondary")
    row["equipment"] = sorted(row["equipment"])
    row["instructions"] = []
    row["imagePaths"] = []
    row["sourceId"] = e["src"]
    if e["src"]:
        s = source.get(e["src"])
        if s is None:
            sys.exit(f"unknown free-exercise-db id {e['src']}")
        row["instructions"] = s["instructions"]
        d = os.path.join(ASSETS, "exercise_images", e["id"])
        os.makedirs(d, exist_ok=True)
        for i, img in enumerate(s["images"][:2]):
            path = os.path.join(d, f"{i}.jpg")
            if not os.path.exists(path):
                urllib.request.urlretrieve(IMG_BASE + img, path)
            row["imagePaths"].append(f"exercise_images/{e['id']}/{i}.jpg")
    if e["wger"] is not None:
        v = videos.get(e["wger"])
        if v is None:
            sys.exit(f"no wger video for exercise {e['wger']}")
        row["videoUrl"] = v["video"]
        row["videoAuthor"] = v["license_author"]
        row["videoLicense"] = "CC-BY-SA 4.0"
    out.append(row)

ids = [r["id"] for r in out]
assert len(ids) == len(set(ids)), "duplicate exercise ids"
json.dump(out, open(os.path.join(ASSETS, "exercises.json"), "w"), indent=1, ensure_ascii=False)
print(f"{len(out)} exercises, {sum(len(r['imagePaths']) for r in out)} images, "
      f"{sum(1 for r in out if r.get('videoUrl'))} videos")
