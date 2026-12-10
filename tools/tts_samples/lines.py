"""Speak tools/tts_samples/lines.txt with Matcha Urdu + Vocos (as the app does), one pause between sentences."""
import json, numpy as np, torch, soundfile as sf, onnxruntime as ort, os
from huggingface_hub import hf_hub_download
from vocos import Vocos
repo = "AhsanTalal/urdu-matcha-tts"
stoi = json.load(open(hf_hub_download(repo, "vocab.json"), encoding="utf-8"))
sess = ort.InferenceSession(hf_hub_download(repo, "matcha_tts.onnx"))
voc = Vocos.from_pretrained("BSC-LT/vocos-mel-22khz")
os.makedirs('out', exist_ok=True); parts = []
for s in open('lines.txt', encoding='utf-8').read().split('\n'):
    if not s.strip(): continue
    ids = [stoi.get(ch, stoi[" "]) for ch in s]
    x = [0] * (2 * len(ids) + 1)
    for i, v in enumerate(ids): x[2 * i + 1] = v
    mel, _ = sess.run(None, {"x": np.array([x], np.int64), "x_lengths": np.array([len(x)], np.int64), "scales": np.array([0.667, 1.0], np.float32)})
    with torch.no_grad(): a = voc.decode(torch.from_numpy(mel)).numpy()[0]
    parts += [a.astype(np.float32), np.zeros(int(22050 * 0.65), np.float32)]
sf.write('out/matcha_tazkira_p30.wav', np.concatenate(parts), 22050)
