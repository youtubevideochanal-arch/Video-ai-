TAGS = {"calm", "talk", "angry", "sad", "happy"}

def num(v, lo, hi, name):
    if isinstance(v, bool) or not isinstance(v, (int, float)) or not lo <= v <= hi:
        raise ValueError(f"{name} must be a number from {lo} to {hi}, got {v!r}")

def validate(spec):
    if not isinstance(spec, dict) or spec.get("version") != 1:
        raise ValueError("version must be 1")
    chunks = spec.get("chunks")
    if not isinstance(chunks, list) or not chunks:
        raise ValueError("chunks must be a non-empty list")
    for i, c in enumerate(chunks, 1):
        if not isinstance(c, dict) or c.get("id") != i:
            raise ValueError(f"chunk {i}: ids must run 1, 2, 3...")
        num(c.get("duration_sec"), 0.1, 2.0, f"chunk {i} duration_sec")
        if c.get("emotion") not in TAGS:
            raise ValueError(f"chunk {i}: unknown emotion")
        cam = c.get("camera")
        if not isinstance(cam, dict):
            raise ValueError(f"chunk {i}: camera missing")
        num(cam.get("zoom"), 0.8, 2.0, "zoom")
        num(cam.get("pan"), -0.5, 0.5, "pan")
        num(cam.get("shake"), 0.0, 1.0, "shake")
        jaw = c.get("jaw")
        if not isinstance(jaw, list) or not jaw:
            raise ValueError(f"chunk {i}: jaw keys missing")
        for k in jaw:
            if not isinstance(k, dict):
                raise ValueError(f"chunk {i}: bad jaw key")
            num(k.get("t"), 0.0, 2.0, "jaw t")
            num(k.get("v"), 0.0, 1.0, "jaw v")
    return chunks
