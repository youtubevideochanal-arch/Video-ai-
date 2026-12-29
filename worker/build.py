"""python3 worker/build.py job model.glb : render each chunk, concatenate, add audio."""
import json, os, shutil, subprocess, sys
from schema import validate

job, model = sys.argv[1:]
chunks = validate(json.load(open(f"{job}/chunks.json")))
os.makedirs("out", exist_ok=True)

def run(*a):
    subprocess.run(a, check=True)

def frames(path):
    r = subprocess.run(["ffprobe", "-v", "error", "-count_frames", "-select_streams", "v:0",
        "-show_entries", "stream=nb_read_frames", "-of", "csv=p=0", path], capture_output=True, text=True)
    return int(r.stdout.strip() or 0) if r.returncode == 0 else 0

start, names = 0.0, []
for c in chunks:
    end = start + c["duration_sec"]
    want, start = round(end * 12) - round(start * 12), end
    if want == 0:
        continue
    name = f"chunk_{c['id']:03d}.mp4"
    for attempt in range(3):
        shutil.rmtree("frames", ignore_errors=True)
        try:
            run("blender", "-b", "--python-exit-code", "1", "-P", "worker/render.py", "--",
                job, model, os.path.abspath("frames"), str(c["id"]))
            run("ffmpeg", "-v", "error", "-y", "-framerate", "12", "-i", "frames/%04d.png",
                "-c:v", "libx264", "-pix_fmt", "yuv420p", f"out/{name}")
            if frames(f"out/{name}") == want:
                break
        except subprocess.CalledProcessError as e:
            print(f"{name} attempt {attempt + 1} failed: {e}")
    else:
        sys.exit(f"{name} failed 3 times")
    names.append(name)

with open("out/list.txt", "w") as f:
    f.writelines(f"file '{n}'\n" for n in names)
run("ffmpeg", "-v", "error", "-y", "-f", "concat", "-i", "out/list.txt", "-i", f"{job}/media.bin",
    "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac", "-shortest", "out/output.mp4")
