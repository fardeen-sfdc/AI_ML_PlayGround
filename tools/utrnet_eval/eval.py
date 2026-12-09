"""Score UTRNet (YOLOv8 line detection + UTRNet recognition) on page 7 against the ground truth.

Run from a folder that contains the UTRNet web-app code (model.py, modules/, utils.py, UrduGlyphs.txt)
and the weights best_norm_ED.pth and yolov8m_UrduDoc.pt.
"""
import math, sys, time, unicodedata, random
import numpy as np
import torch
from PIL import Image, ImageOps
from ultralytics import YOLO
from model import Model
from utils import CTCLabelConverter, NormalizePAD


FOLD = {'ي':'ی','ى':'ی','ئ':'ی','ے':'ی','ۓ':'ی','ك':'ک','ه':'ہ','ة':'ہ','ۀ':'ہ','ھ':'ہ','ۃ':'ہ',
        'أ':'ا','إ':'ا','آ':'ا','ٱ':'ا','ؤ':'و'}
def is_mark(c): return 'ً' <= c <= 'ٟ' or c == 'ٰ' or 'ؐ' <= c <= 'ؚ'
def fold(s):
    s = unicodedata.normalize('NFC', s)
    return ''.join(m for m in (FOLD.get(c, c) for c in s) if '؀' <= m <= 'ۿ' and not is_mark(m) and m.isalpha())
def lev(a, b):
    p = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        c = [i]
        for j, cb in enumerate(b, 1): c.append(min(p[j] + 1, c[j - 1] + 1, p[j - 1] + (ca != cb)))
        p = c
    return p[-1]
def cer(gt, t): g = fold(gt); return lev(g, fold(t)) / len(g)
def words(gt, t):
    g = gt.split(); h = set(fold(w) for w in t.split())
    return sum(1 for w in g if fold(w) in h), len(g)

class NoDrop(__import__('torch').nn.Module):
    def forward(self, x): return x

if __name__ == '__main__':
    PAGE, GT = sys.argv[1], sys.argv[2]
    glyphs = ''.join(l.strip('\n') for l in open('UrduGlyphs.txt', encoding='utf-8')) + ' '
    conv = CTCLabelConverter(glyphs)
    model = Model(num_class=len(conv.character), device='cpu')
    model.load_state_dict(torch.load('best_norm_ED.pth', map_location='cpu'))
    model.eval()
    params = sum(p.numel() for p in model.parameters())
    print(f'UTRNet params: {params/1e6:.1f} M')


    def recognise(img, m, pad=0):
        img = img.convert('L')
        if pad: img = ImageOps.expand(img, border=pad, fill=255)
        img = img.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
        w, h = img.size
        rw = min(400, math.ceil(32 * w / h))
        img = img.resize((rw, 32), Image.Resampling.BICUBIC)
        x = NormalizePAD((1, 32, 400))(img).unsqueeze(0)
        with torch.no_grad():
            p = m(x)
        _, idx = p.max(2)
        return conv.decode(idx.data, torch.IntTensor([p.size(1)]))[0]

    page = Image.open(PAGE).convert('RGB')
    gt = open(GT, encoding='utf-8').read()
    det = YOLO('yolov8m_UrduDoc.pt')
    t0 = time.time()
    r = det.predict(source=page, conf=0.2, imgsz=1280, save=False, nms=True, device='cpu', verbose=False)
    boxes = sorted(r[0].boxes.xyxy.cpu().numpy().tolist(), key=lambda b: b[1])
    print(f'detection: {len(boxes)} lines in {time.time()-t0:.1f}s')

    def run(name, m, pad=0, expand=0):
        torch.manual_seed(0); np.random.seed(0); random.seed(0)
        t0 = time.time(); lines = []
        for b in boxes:
            x0, y0, x1, y1 = b
            crop = page.crop((max(0, x0 - expand), max(0, y0 - expand), min(page.width, x1 + expand), min(page.height, y1 + expand)))
            lines.append(recognise(crop, m, pad))
        ms = (time.time() - t0) * 1000 / max(1, len(lines))
        text = '\n'.join(lines)
        h, n = words(gt, text)
        print(f'\n=== {name}: CER {cer(gt, text):.3f}  words {h}/{n}  {ms:.0f} ms/line')
        for l in lines: print('  | ' + l)
        return text

    run('UTRNet as published (random temporal dropout)', model)
    nd = Model(num_class=len(conv.character), device='cpu'); nd.load_state_dict(model.state_dict()); nd.eval()
    for k in range(1, 6): setattr(nd, f'dropout{k}', NoDrop())
    run('UTRNet without dropout (what a phone export would run)', nd)
    run('without dropout, crops widened 8 px', nd, expand=8)

    # Is it exportable for Android?
    try:
        torch.onnx.export(nd, torch.zeros(1, 1, 32, 400), 'utrnet.onnx', opset_version=17, input_names=['image'], output_names=['logits'])
        import os; print(f'\nONNX export OK: {os.path.getsize("utrnet.onnx")/1e6:.1f} MB')
    except Exception as e:
        print('\nONNX export failed:', e)
