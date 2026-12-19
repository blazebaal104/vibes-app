"""Generate a human-readable snapshot and check regression budgets against the pinned values."""
import json
import math
import os
import statistics
from pathlib import Path

SCROLL = ("home", "library", "search", "chat")
LIMITS = ["cold.initial", "cold.full"] + [s + ".p90" for s in SCROLL]
PREFIX = "<!-- api34-v1 "


def positive(value):
    value = float(value)
    if not math.isfinite(value) or value <= 0:
        raise ValueError(f"Bad measurement {value}")
    return value


def collect(directory):
    data = json.loads((directory / "metrics.json").read_text())
    context = data["context"]
    if context["build"]["version"]["sdk"] != 34:
        raise ValueError("Expected Android API 34")
    tests = {t["name"].split("[")[0]: t for t in data["benchmarks"]}
    stats = {}
    for test in ("cold", "warm"):
        for field in ("Initial", "Full"):
            runs = tests[test]["metrics"][f"timeTo{field}DisplayMs"]["runs"]
            if len(runs) != 5:
                raise ValueError(f"Incomplete startup test {test}")
            stats[test + "." + field.lower()] = statistics.median(map(positive, runs))
    for test in SCROLL:
        metrics = tests[test]["sampledMetrics"]
        cpu = metrics["frameDurationCpuMs"]["runs"]
        late = metrics["frameOverrunMs"]["runs"]
        if len(cpu) != 3 or len(late) != 3 or min(map(len, cpu + late)) < 10:
            raise ValueError(f"Incomplete scroll {test}")
        frames = sorted(positive(f) for run in cpu for f in run)
        overruns = [float(f) for run in late for f in run]
        if not all(map(math.isfinite, overruns)):
            raise ValueError("Invalid frame overrun")
        for p in (50, 90, 99):
            stats[f"{test}.p{p}"] = frames[math.ceil(p * len(frames) / 100) - 1]
        stats[test + ".max"] = frames[-1]
        stats[test + ".late"] = sum(f > 0 for f in overruns)
        stats[test + ".total"] = len(overruns)
        stats[test + ".frozen"] = sum(f > 700 for f in frames)
    for screen in ("artist", "album", "player"):
        for mode in ("", "-http"):
            key = screen + mode
            runs = [positive(line.split()[2]) for line in (directory / "open").read_text().splitlines()
                    if line.startswith(f"READY {key} ")]
            if len(runs) != 3:
                raise ValueError(f"Incomplete screen test {key}")
            stats[key] = statistics.median(runs)
    stats["pssMiB"] = positive((directory / "pss").read_text()) / 1024
    return stats


def markdown(stats, sha):
    lines = ["# Vibes · API 34", "", f"Commit `{sha}` · emulatore x86_64 Pixel 6, 720×1600, 300 dpi, "
             "SwiftShader, 60 Hz richiesti. Variante benchmark con firma di debug, non debuggabile, senza R8. "
             "CompilationMode.None per avvio e scroll.", "",
             "Dati sintetici senza account. Home di 20 sezioni, playlist, ricerca e chat di 600 elementi. "
             "Mediane di 5 avvii e 3 aperture. Warm ricrea l’attività con processo presente. "
             "Le aperture misurano il primo frame con dati in memoria, anche con una richiesta HTTP "
             "locale da 100 ms aggiunta prima della navigazione. Non misurano i servizi di produzione.", "",
             "Percentili di frameDurationCpuMs su tre scroll, rango più vicino per eccesso. "
             "Late conta i frame oltre la scadenza (frameOverrunMs positivo), non i refresh persi. "
             "Frozen conta i frame CPU oltre 700 ms. PSS dopo due minuti di interazione e 5 s di pausa.", "",
             "| Metrica | Valore (ms salvo conteggi e MiB) |", "|---|---:|"]
    lines.extend(f"| {k} | {v:.3f} |" for k, v in stats.items())
    lines.extend(["", PREFIX + json.dumps(stats, sort_keys=True) + " -->", ""])
    return "\n".join(lines)


def check(stats, baseline):
    old, = [json.loads(line[len(PREFIX):-4]) for line in baseline.splitlines() if line.startswith(PREFIX)]
    regressions = [key for key in LIMITS if positive(stats[key]) > positive(old[key]) * 1.10]
    if regressions:
        raise SystemExit("Regressione oltre il 10% per " + ", ".join(regressions))


if __name__ == "__main__":
    directory = Path("perf-results")
    stats = collect(directory)
    report = markdown(stats, os.environ["GITHUB_SHA"])
    (directory / "perf-current.md").write_text(report)
    print("VIBES_RESULT", json.dumps(stats))
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        summary.write(report)
    baseline = Path("perf-baseline.md")
    if baseline.exists():
        check(stats, baseline.read_text())
    elif os.getenv("GITHUB_REF_NAME") == "main":
        raise SystemExit("Manca perf-baseline.md")
