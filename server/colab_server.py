# Google Colab (GPU runtime). First run:
#   Needs a GPU and plenty of RAM; the free Colab tier is probably too small.
#   !pip install -q diffusers transformers accelerate sentencepiece imageio-ffmpeg flask
#   !API_KEY=choose-a-secret python colab_server.py
# To keep the cell free: !API_KEY=choose-a-secret nohup python colab_server.py > log.txt &
# Tunnel: !wget -q https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64 -O cf && chmod +x cf
#         !./cf tunnel --url http://localhost:8000     -> put the https link + /generate in the app.
import base64, hashlib, io, os, tempfile, torch
from flask import Flask, request, send_file, abort
from PIL import Image
from diffusers import AutoPipelineForText2Image, LTXConditionPipeline
from transformers import CLIPVisionModelWithProjection
from diffusers.pipelines.ltx.pipeline_ltx_condition import LTXVideoCondition
from diffusers.utils import export_to_video

KEY = os.environ["API_KEY"]
pipe = LTXConditionPipeline.from_pretrained("Lightricks/LTX-Video-0.9.5", torch_dtype=torch.bfloat16)
pipe.enable_model_cpu_offload()

# Pictures for scenes that have no photo. The face adapter keeps a character looking alike.
encoder = CLIPVisionModelWithProjection.from_pretrained("h94/IP-Adapter", subfolder="models/image_encoder",
                                                        torch_dtype=torch.float16)
painter = AutoPipelineForText2Image.from_pretrained("stabilityai/stable-diffusion-xl-base-1.0",
                                                    image_encoder=encoder, torch_dtype=torch.float16)
painter.load_ip_adapter("h94/IP-Adapter", subfolder="sdxl_models",
                        weight_name="ip-adapter-plus-face_sdxl_vit-h.safetensors")
painter.enable_model_cpu_offload()
# One portrait per character. Replace a file here to change that character's face.
os.makedirs("cast", exist_ok=True)
app = Flask(__name__)

def paint(prompt, seed, face=None, width=1344, height=768):
    painter.set_ip_adapter_scale(0.6 if face else 0.0)
    return painter(prompt=prompt, negative_prompt="cartoon, anime, drawing, blurry, deformed, text, watermark",
                   ip_adapter_image=face or Image.new("RGB", (224, 224)), width=width, height=height,
                   num_inference_steps=30, generator=torch.Generator("cpu").manual_seed(seed)).images[0]

def portrait(who, look):
    key = hashlib.sha1(f"{who}|{look}".encode()).hexdigest()[:12]
    path = os.path.join("cast", f"{''.join(x for x in who if x.isalnum() or x == '_')}_{key}.png")
    if not os.path.exists(path):
        paint(f"photo portrait, face close up, {look}, soft light", int(key[:7], 16), width=1024, height=1024).save(path)
    return Image.open(path).convert("RGB")

def keyframe(d):
    who, look = d.get("who", ""), d.get("look", "")
    words = f"{look}, {d.get('mood', '')}, in a {d.get('place', 'room')}, {d.get('shot', 'medium')} shot, cinematic film still, realistic photo"
    return paint(words, int(d.get("seed", 0)), portrait(who, look) if who else None).resize((704, 416))

@app.post("/generate")
def generate():
    if request.headers.get("Authorization") != f"Bearer {KEY}":
        abort(401)
    d = request.get_json()
    # Two keyframes make a one second move from the first to the last picture (24 fps).
    frame_count = 25 if d.get("last_image") else 49
    conditions = []
    for field, index in (("image", 0), ("last_image", frame_count - 1)):
        if d.get(field):
            picture = Image.open(io.BytesIO(base64.b64decode(d[field]))).convert("RGB")
            conditions.append(LTXVideoCondition(image=picture, frame_index=index))
    if not conditions and "place" in d:
        conditions.append(LTXVideoCondition(image=keyframe(d), frame_index=0))
    args = dict(prompt=d["prompt"], negative_prompt="cartoon, anime, blurry, distorted",
                width=704, height=416, num_frames=frame_count, num_inference_steps=30)
    if conditions:
        args["conditions"] = conditions
    frames = pipe(**args).frames[0]
    path = tempfile.mktemp(suffix=".mp4")
    export_to_video(frames, path, fps=24)
    return send_file(path, mimetype="video/mp4")

app.run(port=8000, threaded=False)
