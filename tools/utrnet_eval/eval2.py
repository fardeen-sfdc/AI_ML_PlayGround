"""Check the pieces the phone will run: our own line cutting vs YOLO, ONNX models, and a hand-written resize."""
import math, sys, time, os
import numpy as np, torch, onnxruntime as ort
from PIL import Image
from ultralytics import YOLO
from model import Model
from utils import CTCLabelConverter, NormalizePAD
from eval import fold, lev, cer, words, NoDrop  # reuses scoring (eval.py also runs its own checks on import)

PAGE, GT = sys.argv[1], sys.argv[2]
gt = open(GT, encoding='utf-8').read()
page = Image.open(PAGE).convert('RGB')
glyphs = ''.join(l.strip('\n') for l in open('UrduGlyphs.txt', encoding='utf-8')) + ' '
conv = CTCLabelConverter(glyphs)
m = Model(num_class=len(conv.character), device='cpu'); m.load_state_dict(torch.load('best_norm_ED.pth', map_location='cpu')); m.eval()
for k in range(1, 6): setattr(m, f'dropout{k}', NoDrop())

# ---- PIL-style antialiased bicubic resize, as it will be written in Kotlin ----
def cubic(x, a=-0.5):
    x = abs(x)
    if x < 1: return ((a + 2) * x - (a + 3)) * x * x + 1
    if x < 2: return (((x - 5) * x + 8) * x - 4) * a
    return 0.0
def coeffs(insz, outsz):
    scale = insz / outsz; fs = max(scale, 1.0); support = 2.0 * fs; out = []
    for xx in range(outsz):
        center = (xx + 0.5) * scale
        xmin = max(int(center - support + 0.5), 0); xmax = min(int(center + support + 0.5), insz)
        w = [cubic((x - center + 0.5) / fs) for x in range(xmin, xmax)]
        s = sum(w); out.append((xmin, [v / s for v in w]))
    return out
def resize_gray(a, ow, oh):
    h, w = a.shape
    tmp = a.astype(np.float64)
    if ow != w:
        cs = coeffs(w, ow); t = np.zeros((h, ow))
        for i, (x0, ws) in enumerate(cs): t[:, i] = tmp[:, x0:x0 + len(ws)] @ np.array(ws)
        tmp = np.clip(np.round(t), 0, 255)
    if oh != h:
        cs = coeffs(h, oh); t = np.zeros((oh, tmp.shape[1]))
        for i, (y0, ws) in enumerate(cs): t[i, :] = np.array(ws) @ tmp[y0:y0 + len(ws), :]
        tmp = np.clip(np.round(t), 0, 255)
    return tmp.astype(np.uint8)
def gray(img):
    a = np.asarray(img.convert('RGB')).astype(np.int64)
    return ((a[..., 0] * 299 + a[..., 1] * 587 + a[..., 2] * 114) // 1000).astype(np.uint8)
def prep_manual(crop):
    g = gray(crop)[:, ::-1]
    h, w = g.shape; rw = min(400, math.ceil(32 * w / h))
    r = resize_gray(g, rw, 32).astype(np.float32) / 255.0
    r = (r - 0.5) / 0.5
    out = np.empty((32, 400), np.float32); out[:, :rw] = r; out[:, rw:] = r[:, rw - 1:rw]
    return out[None, None]
def prep_pil(crop):
    img = crop.convert('L').transpose(Image.Transpose.FLIP_LEFT_RIGHT); w, h = img.size
    rw = min(400, math.ceil(32 * w / h)); img = img.resize((rw, 32), Image.Resampling.BICUBIC)
    return NormalizePAD((1, 32, 400))(img).unsqueeze(0).numpy()
def ctc(logits):
    idx = logits.argmax(-1); out = []; prev = 0
    for i in idx:
        if i != 0 and i != prev: out.append(conv.character[i])
        prev = i
    return ''.join(out)
def read(crops, prep, runner):
    return '\n'.join(ctc(runner(prep(c))[0]) for c in crops)
torch_run = lambda x: m(torch.from_numpy(np.ascontiguousarray(x))).detach().numpy()

def report(name, text, t=None):
    h, n = words(gt, text); extra = f'  {t}' if t else ''
    print(f'\n=== {name}: CER {cer(gt, text):.3f}  words {h}/{n}{extra}')
    for l in text.split('\n'): print('  | ' + l)

# ---- line finding 1: our projection method (port of Layout.kt), tightened per line ----
def projection_lines(img):
    g = gray(img); dark = g < 140; H, W = dark.shape
    runs = np.zeros(H, int)
    for y in range(H):
        row = dark[y]; best = cur = 0
        for v in row:
            cur = cur + 1 if v else 0; best = max(best, cur)
        runs[y] = best
    rule = runs > W * 0.2
    d2 = dark.copy(); d2[rule] = False
    prof = d2.sum(1); thr = max(2, int(W * 0.004))
    lines = []; s = -1
    for y in range(H):
        on = prof[y] > thr
        if on and s < 0: s = y
        if not on and s >= 0: lines.append([s, y]); s = -1
    if s >= 0: lines.append([s, H])
    med = sorted(b - a for a, b in lines)[len(lines) // 2]
    merged = []
    for a, b in lines:
        if merged and ((b - a) < med * 0.45 or a - merged[-1][1] < med * 0.25): merged[-1][1] = b
        else: merged.append([a, b])
    crops = []
    for a, b in merged:
        top, bot = max(0, a - 10), min(H, b + 10)
        cols = np.where(d2[top:bot].any(0))[0]
        x0, x1 = max(0, cols.min() - 10), min(W, cols.max() + 11)
        crops.append(img.crop((x0, top, x1, bot)))
    return crops
t0 = time.time(); pl = projection_lines(page); tp = time.time() - t0
report(f'own line cutting ({len(pl)} lines, {tp:.1f}s in Python), PIL resize', read(pl, prep_pil, torch_run))

# ---- line finding 2: YOLO through ONNX with a fixed 1280 letterbox ----
det = YOLO('yolov8m_UrduDoc.pt')
yp = det.export(format='onnx', imgsz=1280, opset=12)
print('\nYOLO ONNX', os.path.getsize(yp) / 1e6, 'MB')
ys = ort.InferenceSession(yp, providers=['CPUExecutionProvider'])
def yolo_lines(img, conf=0.2, iou=0.7):
    W, H = img.size; r = min(1280 / W, 1280 / H); nw, nh = round(W * r), round(H * r)
    canvas = Image.new('RGB', (1280, 1280), (114, 114, 114)); px, py = (1280 - nw) // 2, (1280 - nh) // 2
    canvas.paste(img.resize((nw, nh), Image.Resampling.BILINEAR), (px, py))
    x = (np.asarray(canvas).astype(np.float32) / 255.0).transpose(2, 0, 1)[None]
    t0 = time.time(); o = ys.run(None, {ys.get_inputs()[0].name: x})[0][0]; dt = time.time() - t0
    cx, cy, w, h, sc = o; keep = sc > conf
    b = np.stack([cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2], 1)[keep]; s = sc[keep]
    order = s.argsort()[::-1]; sel = []
    while len(order):
        i = order[0]; sel.append(i)
        xx1 = np.maximum(b[i, 0], b[order[1:], 0]); yy1 = np.maximum(b[i, 1], b[order[1:], 1])
        xx2 = np.minimum(b[i, 2], b[order[1:], 2]); yy2 = np.minimum(b[i, 3], b[order[1:], 3])
        inter = np.clip(xx2 - xx1, 0, None) * np.clip(yy2 - yy1, 0, None)
        area = (b[:, 2] - b[:, 0]) * (b[:, 3] - b[:, 1])
        ov = inter / (area[i] + area[order[1:]] - inter)
        order = order[1:][ov <= iou]
    boxes = sorted([((bb[0] - px) / r, (bb[1] - py) / r, (bb[2] - px) / r, (bb[3] - py) / r) for bb in b[sel]], key=lambda q: q[1])
    return [img.crop((max(0, a), max(0, c), min(W, bb), min(H, d))) for a, c, bb, d in boxes], dt
yl, ydt = yolo_lines(page)
report(f'YOLO ONNX lines ({len(yl)} lines, {ydt:.1f}s), PIL resize', read(yl, prep_pil, torch_run))

# ---- recognition through ONNX with the hand-written resize ----
torch.onnx.export(m, torch.zeros(1, 1, 32, 400), 'utrnet.onnx', opset_version=17, input_names=['image'], output_names=['logits'])
us = ort.InferenceSession('utrnet.onnx', providers=['CPUExecutionProvider'])
onnx_run = lambda x: us.run(None, {'image': np.ascontiguousarray(x)})[0]
diff = max(np.abs(prep_manual(c) - prep_pil(c)).max() for c in yl)
print(f'\nhand-written resize vs PIL: max difference {diff:.4f} (1/127.5 = one grey level)')
report('YOLO ONNX lines + UTRNet ONNX + hand-written resize (exactly the phone pipeline)', read(yl, prep_manual, onnx_run))
report('own line cutting + UTRNet ONNX + hand-written resize', read(pl, prep_manual, onnx_run))
