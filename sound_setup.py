#!/usr/bin/env python3
"""
Blind Hub sound setup.

Usage:
  python sound_setup.py <folder_with_sound_files> <path_to_app/src/main/res/raw>

What it does (no API key needed):
  - reads every .ogg / .wav / .mp3 / .m4a file in the folder
  - lowercases names and turns spaces and dashes into underscores
  - converts to mono 22050 Hz OGG with ffmpeg
  - trims silence at start and end of one-shot sounds (loops are never trimmed)
  - peak-normalises to -1 dB so no sound is too quiet
  - skips silent or broken files and reports them
  - copies the result into the res/raw folder, replacing files with the same name
  - lists required names that are still missing, and extra names the app does not use

Optional download step: put a file named sources.csv next to this script (see
sources_example.csv). Each row is: name,url,license. The script downloads only the
links YOU wrote there, into a temporary folder, and then runs the same steps above.
Each download needs a license you have checked. The script never runs git, never
pushes anything, and never uploads your files.

Optional: set the environment variable OPENROUTER_API_KEY. Then the script asks an
AI model to suggest which of your files fits each missing name. It only PRINTS the
suggestions. It never copies anything on its own. Your key is read from the
environment and is never written to any file.
"""
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.request

# Every sound name the app uses. Loops are listed in LOOPS and are never trimmed.
REQUIRED = """
app_open_door beep boom brass_bell cash_register coin_hit coin_return coin_toss crash ding
empty eng_fast_loop eng_fast_off eng_fast_on eng_heavy_loop eng_heavy_off eng_heavy_on
eng_super_loop eng_super_off eng_super_on engine_rev_success engine_sputter fuel fuel_pump gem
granite_blast groan gun hammer hammer_strike heal heavy_bike_crash horn khatpat loud_engine_blast
mine net_connected net_wait pickup pin ping pneumatic_drill drill pocket queen_cover queen_pocket
reload road_bridge_break road_bridge_creak slap_sound slice soul spinner splash startup step
stone_mine striker_hit swish thud tick turn_change tyre_squeal wall_hit wall_tak win wood_place
wrench wrench_turning veh_bike_cruiser veh_bike_nimble veh_bike_sprint veh_car_heavy veh_car_sedan
veh_car_sport veh_vip_super_bike
ui_ai ui_aim_left ui_aim_right ui_apply ui_back ui_center ui_coach ui_demo ui_exit ui_fine ui_fx
ui_hint ui_info ui_local ui_next_coin ui_power_down ui_power_up ui_rules ui_score ui_settings
ui_shoot ui_skip ui_start ui_straight ui_striker_left ui_striker_right ui_support ui_tutorial
train_ac_off train_ac_on train_accel train_approach train_arrive train_bell train_brake_clunk
train_brake_hiss train_brake_loop train_crowd train_cruise train_cruise_hi train_decel
train_door_close train_door_open train_engine_off train_engine_on train_fan_off train_fan_on
train_horn train_hum train_jerk1 train_jerk2 train_jerk3 train_jerk4 train_jerk5 train_motor
train_pa train_pass train_penalty train_phone train_points train_rush train_signal_green
train_signal_red train_start train_whistle
route_central_ghatkopar_en route_central_ghatkopar_hi route_harbour_goregaon_en
route_harbour_goregaon_hi route_harbour_panvel_en route_harbour_panvel_hi route_rajdhani_en
route_rajdhani_hi route_transharbour_panvel_en route_transharbour_panvel_hi
route_transharbour_vashi_en route_transharbour_vashi_hi
""".split()

LOOPS = {n for n in REQUIRED if "loop" in n} | {
    "train_motor", "train_hum", "train_cruise", "train_cruise_hi", "train_crowd",
    "train_rush", "train_fan_on", "train_fan_off", "train_brake_loop",
}
EXTS = (".ogg", ".wav", ".mp3", ".m4a")


def run(cmd):
    return subprocess.run(cmd, capture_output=True, text=True)


def check_ffmpeg():
    for tool in ("ffmpeg", "ffprobe"):
        if shutil.which(tool) is None:
            sys.exit(f"'{tool}' not found. Install ffmpeg and add it to PATH, then run again.")


def normalise_name(filename):
    base = os.path.splitext(filename)[0].lower()
    return re.sub(r"[^a-z0-9_]+", "_", base).strip("_")


def duration(path):
    r = run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", path])
    try:
        return float(r.stdout.strip())
    except ValueError:
        return 0.0


def peak_db(path):
    r = run(["ffmpeg", "-hide_banner", "-i", path, "-af", "volumedetect", "-f", "null", "-"])
    m = re.search(r"max_volume: (-?[\d.]+) dB", r.stderr)
    return float(m.group(1)) if m else None


def convert(src, dst, name):
    filt = []
    if name not in LOOPS and duration(src) >= 0.5:  # very short sounds are never trimmed
        trim = "silenceremove=start_periods=1:start_threshold=-45dB:start_silence=0.02"
        filt = [trim, "areverse", trim, "areverse"]
    gain = peak_db(src)
    if gain is not None and gain < -1.0:
        filt.append(f"volume={-1.0 - gain:.2f}dB")
    cmd = ["ffmpeg", "-v", "error", "-y", "-i", src]
    if filt:
        cmd += ["-af", ",".join(filt)]
    cmd += ["-ac", "1", "-ar", "22050", "-c:a", "libvorbis", "-q:a", "4", dst]
    r = run(cmd)
    return r.returncode == 0 and os.path.exists(dst) and os.path.getsize(dst) > 200


def download_sources(folder):
    """Download links listed in sources.csv (name,url,license). Returns the folder with files."""
    csv_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "sources.csv")
    if not os.path.exists(csv_path):
        return None
    import csv
    os.makedirs(folder, exist_ok=True)
    ok = 0
    with open(csv_path, encoding="utf-8") as fh:
        for row in csv.reader(fh):
            if not row or row[0].startswith("#") or len(row) < 3:
                continue
            name, url, lic = row[0].strip(), row[1].strip(), row[2].strip()
            if not url.startswith(("https://", "http://", "file://")) or not lic:
                print(f"Skipped row (needs an http/https link and a license): {name}")
                continue
            ext = os.path.splitext(url.split("?")[0])[1].lower() or ".ogg"
            dst = os.path.join(folder, normalise_name(name) + ext)
            try:
                with urllib.request.urlopen(url, timeout=60) as resp, open(dst, "wb") as out:
                    shutil.copyfileobj(resp, out)
                ok += 1
                print(f"Downloaded {name} (license: {lic})")
            except Exception as e:
                print(f"Download failed for {name}: {e}")
    print(f"Downloaded {ok} files from sources.csv")
    return folder


def ai_suggest(missing, extra):
    key = os.environ.get("OPENROUTER_API_KEY", "").strip()
    if not key or not missing or not extra:
        return
    prompt = (
        "These sound names are missing from an app. Other files exist with these names. "
        "For each missing name, suggest the single best matching file name from the extra list, "
        "or 'none'. Reply as JSON: {\"missing name\": \"file name or none\"}.\n"
        f"Missing: {json.dumps(sorted(missing))}\nExtra: {json.dumps(sorted(extra))}"
    )
    body = json.dumps({
        "model": os.environ.get("OPENROUTER_MODEL", "openai/gpt-4o-mini"),
        "messages": [{"role": "user", "content": prompt}],
    }).encode()
    req = urllib.request.Request(
        "https://openrouter.ai/api/v1/chat/completions", data=body,
        headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            text = json.load(resp)["choices"][0]["message"]["content"]
        print("\nAI suggestions (not applied automatically):")
        print(text)
    except Exception as e:  # network or key problems must not break the setup
        print(f"\nAI suggestions skipped: {e}")


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    src_dir, raw_dir = sys.argv[1], sys.argv[2]
    if not os.path.isdir(src_dir) or not os.path.isdir(raw_dir):
        sys.exit("Both arguments must be existing folders.")
    check_ffmpeg()

    work = os.path.join(os.path.dirname(os.path.abspath(__file__)), "_work")
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)

    done, skipped = [], []
    extra_dir = download_sources(os.path.join(work, "downloads"))
    pool = [(src_dir, f) for f in sorted(os.listdir(src_dir))]
    if extra_dir:
        pool += [(extra_dir, f) for f in sorted(os.listdir(extra_dir))]
    for base, f in pool:
        src_path = os.path.join(base, f)
        if not f.lower().endswith(EXTS):
            continue
        name = normalise_name(f)
        out = os.path.join(work, name + ".ogg")
        if convert(src_path, out, name) and duration(out) >= 0.05:
            done.append(name)
        else:
            skipped.append(f)

    for name in done:
        shutil.copy(os.path.join(work, name + ".ogg"), os.path.join(raw_dir, name + ".ogg"))
    # train_motor.wav is replaced by train_motor.ogg
    old_wav = os.path.join(raw_dir, "train_motor.wav")
    if "train_motor" in done and os.path.exists(old_wav):
        os.remove(old_wav)

    missing = sorted(set(REQUIRED) - set(done))
    extra = sorted(set(done) - set(REQUIRED))
    print(f"Installed {len(done)} files into {raw_dir}")
    if skipped:
        print("Skipped (silent, broken or too short):", ", ".join(skipped))
    if missing:
        print("Still missing (" + str(len(missing)) + "):", ", ".join(missing))
    if extra:
        print("Not used by the app (" + str(len(extra)) + "):", ", ".join(extra))
    ai_suggest(missing, extra)


if __name__ == "__main__":
    main()
