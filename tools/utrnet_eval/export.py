"""Export UTRNet and its YOLOv8 line finder to ONNX for the app (run inside the web-app checkout)."""
import sys, os, shutil, torch
from ultralytics import YOLO
from model import Model
from utils import CTCLabelConverter

out = sys.argv[1]
os.makedirs(out, exist_ok=True)

class NoDrop(torch.nn.Module):
    def forward(self, x): return x

glyphs = ''.join(l.strip('\n') for l in open('UrduGlyphs.txt', encoding='utf-8')) + ' '
conv = CTCLabelConverter(glyphs)
m = Model(num_class=len(conv.character), device='cpu')
m.load_state_dict(torch.load('best_norm_ED.pth', map_location='cpu'))
m.eval()
for k in range(1, 6): setattr(m, f'dropout{k}', NoDrop())   # the temporal dropout is random even in eval
torch.onnx.export(m, torch.zeros(1, 1, 32, 400), os.path.join(out, 'utrnet.onnx'), opset_version=17,
                  input_names=['image'], output_names=['logits'])
p = YOLO('yolov8m_UrduDoc.pt').export(format='onnx', imgsz=1280, opset=12)
shutil.copy(p, os.path.join(out, 'lines.onnx'))
shutil.copy('UrduGlyphs.txt', os.path.join(out, 'glyphs.txt'))
for f in os.listdir(out): print(f, os.path.getsize(os.path.join(out, f)) // 1000, 'kB')
