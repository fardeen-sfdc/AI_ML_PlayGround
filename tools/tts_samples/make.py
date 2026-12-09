"""Speak the same Urdu sentences with Meta MMS (VITS) and Matcha-TTS Urdu, for listening side by side."""
import json, os, numpy as np, torch, soundfile as sf, onnxruntime as ort
from huggingface_hub import hf_hub_download
from transformers import VitsModel, AutoTokenizer
from vocos import Vocos

S = [
    "کاشتکار کے لئے ہل، بیل یا ٹریکٹر وغیرہ بھی حج کے خرچہ کے علاوہ ہونا چاہئے۔",
    "کاشْتکار کے لئے ہل، بیل یا ٹریکٹر وغیرہ بھی حج کے خرچہ کے علاوہ ہونا چاہئے۔",
    "اس کے بعد مولانا نے حکم دیا کہ ہر ایک اپنی اپنی رقم واپس لے لے، چنانچہ ایسا ہی کیا گیا۔",
    "حضرت عیسیٰ علیہ السلام آسمان سے نازل ہوں گے اور شریعت محمدیہ کا اتباع کریں گے۔",
]
os.makedirs('out', exist_ok=True)
gap = lambda sr: np.zeros(int(sr * 0.6), np.float32)

torch.manual_seed(0)
tok = AutoTokenizer.from_pretrained("facebook/mms-tts-urd-script_arabic")
mms = VitsModel.from_pretrained("facebook/mms-tts-urd-script_arabic").eval()
sr = mms.config.sampling_rate; parts = []
for s in S:
    with torch.no_grad(): w = mms(**tok(s, return_tensors="pt")).waveform[0].numpy()
    parts += [w, gap(sr)]
sf.write('out/mms_urdu.wav', np.concatenate(parts), sr)
print('MMS sr', sr, 'params', sum(p.numel() for p in mms.parameters()) / 1e6, 'M')

repo = "AhsanTalal/urdu-matcha-tts"
stoi = json.load(open(hf_hub_download(repo, "vocab.json"), encoding="utf-8"))
sess = ort.InferenceSession(hf_hub_download(repo, "matcha_tts.onnx"), providers=["CPUExecutionProvider"])
voc = Vocos.from_pretrained("charactr/vocos-mel-22khz")
parts = []
for s in S:
    ids = [stoi.get(ch, stoi[" "]) for ch in s]
    inter = [0] * (len(ids) * 2 + 1)
    for i, v in enumerate(ids): inter[i * 2 + 1] = v
    mel, _ = sess.run(None, {"x": np.array([inter], np.int64), "x_lengths": np.array([len(inter)], np.int64),
                            "scales": np.array([0.667, 1.0], np.float32)})
    with torch.no_grad(): a = voc.decode(torch.from_numpy(mel)).numpy()[0]
    parts += [a.astype(np.float32), gap(22050)]
sf.write('out/matcha_urdu.wav', np.concatenate(parts), 22050)
print('missing in Matcha vocab:', sorted({c for s in S for c in s if c not in stoi}))
