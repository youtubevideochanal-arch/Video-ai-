"""blender -b --python-exit-code 1 -P worker/render.py -- job model.glb frames chunk_id"""
import bpy, json, math, random, sys
from mathutils import Vector

job, model, outdir, cid = sys.argv[sys.argv.index("--") + 1:]
sys.path.insert(0, sys.path[0] or "worker")
sys.path.append(__file__.rsplit("/", 1)[0])
from schema import validate

FPS = 12
chunks = validate(json.load(open(f"{job}/chunks.json")))
c = chunks[int(cid) - 1]
start = sum(x["duration_sec"] for x in chunks[:int(cid) - 1])
first, last = round(start * FPS), round((start + c["duration_sec"]) * FPS)

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=model)
sc = bpy.context.scene
meshes = [o for o in sc.objects if o.type == "MESH"]
pts = [o.matrix_world @ Vector(v) for o in meshes for v in o.bound_box]
lo = Vector([min(p[i] for p in pts) for i in range(3)])
hi = Vector([max(p[i] for p in pts) for i in range(3)])
h = hi.z - lo.z

shapes = [k for o in meshes if o.data.shape_keys for k in o.data.shape_keys.key_blocks
          if any(n in k.name.lower() for n in ("jawopen", "jaw_open", "mouthopen", "mouth_open", "viseme_aa"))]
jaws = [(o, b) for o in sc.objects if o.type == "ARMATURE" for b in o.pose.bones if "jaw" in b.name.lower()]
if not shapes and not jaws:
    raise SystemExit("Model has no jawOpen/mouthOpen shape key and no jaw bone")

root = bpy.data.objects.new("root", None)
sc.collection.objects.link(root)
for o in list(sc.objects):
    if o != root and o.parent is None:
        o.parent = root

target = Vector(((lo.x + hi.x) / 2, (lo.y + hi.y) / 2, hi.z - h * 0.18))
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
sc.collection.objects.link(cam)
cam.data.lens = 70
sc.camera = cam
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN"))
sun.data.energy = 3
sun.rotation_euler = (math.radians(50), 0, math.radians(25))
sc.collection.objects.link(sun)
sc.world = bpy.data.worlds.new("w")
sc.world.color = (0.12, 0.12, 0.15)

sc.render.engine = "CYCLES"
sc.cycles.samples = 8
sc.cycles.use_denoising = False
sc.render.resolution_x, sc.render.resolution_y = 640, 360
sc.render.image_settings.file_format = "PNG"

def jaw_at(t):
    keys = c["jaw"]
    for a, b in zip(keys, keys[1:]):
        if a["t"] <= t <= b["t"]:
            return a["v"] + (b["v"] - a["v"]) * (t - a["t"]) / max(b["t"] - a["t"], 1e-6)
    return keys[-1]["v"]

tilt = {"calm": 0, "talk": 2, "angry": 8, "sad": 12, "happy": -4}[c["emotion"]]
random.seed(int(cid))
for n in range(first, last):
    t = n / FPS - start
    v = jaw_at(max(t, 0))
    for k in shapes:
        k.value = v
    for _, b in jaws:
        b.rotation_mode = "XYZ"
        b.rotation_euler.x = v * 0.3
    ease = min(t / 0.5, 1)
    root.scale.z = 1 + 0.004 * math.sin(n / FPS * 1.8)
    root.rotation_euler.x = math.radians(tilt * ease * 0.5)
    k = t / c["duration_sec"]
    dist = h * 1.3 / (c["camera"]["zoom"] + 0.05 * k)
    s = c["camera"]["shake"] * h * 0.008 * max(1 - t * 2, 0)
    pos = target + Vector((c["camera"]["pan"] * h * k + random.uniform(-s, s), -dist, random.uniform(-s, s)))
    cam.location = pos
    cam.rotation_euler = (target - pos).to_track_quat("-Z", "Y").to_euler()
    sc.render.filepath = f"{outdir}/{n - first:04d}.png"
    bpy.ops.render.render(write_still=True)
