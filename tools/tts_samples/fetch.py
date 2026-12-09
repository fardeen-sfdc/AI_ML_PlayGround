"""Collect the Matcha Urdu + Vocos files and a reference decode, for porting the vocoder to the app."""
import json, os, shutil, numpy as np, torch, onnxruntime as ort, soundfile as sf
from huggingface_hub import hf_hub_download
from vocos import Vocos
os.makedirs('models', exist_ok=True)
for repo, f in [("AhsanTalal/urdu-matcha-tts", "matcha_tts.onnx"), ("AhsanTalal/urdu-matcha-tts", "vocab.json"),
                ("AhsanTalal/urdu-matcha-tts", "config.yaml"), ("BSC-LT/vocos-mel-22khz", "mel_spec_22khz_univ.onnx"),
                ("BSC-LT/vocos-mel-22khz", "config.yaml")]:
    p = hf_hub_download(repo, f)
    shutil.copy(p, 'models/' + (f if f != 'config.yaml' else repo.split('/')[1] + '_config.yaml'))
for f in ['models/urdu-matcha-tts_config.yaml', 'models/vocos-mel-22khz_config.yaml']:
    print('----', f); print(open(f).read())
for f in ['models/matcha_tts.onnx', 'models/mel_spec_22khz_univ.onnx']:
    s = ort.InferenceSession(f)
    print(f, [(i.name, i.shape, i.type) for i in s.get_inputs()], '->', [(o.name, o.shape, o.type) for o in s.get_outputs()])
stoi = json.load(open('models/vocab.json', encoding='utf-8'))
text = "کاشتکار کے لئے ہل، بیل یا ٹریکٹر وغیرہ بھی حج کے خرچہ کے علاوہ ہونا چاہئے۔"
ids = [stoi.get(ch, stoi[" "]) for ch in text]
inter = [0] * (len(ids) * 2 + 1)
for i, v in enumerate(ids): inter[i * 2 + 1] = v
s = ort.InferenceSession('models/matcha_tts.onnx')
np.random.seed(0)
mel, ml = s.run(None, {"x": np.array([inter], np.int64), "x_lengths": np.array([len(inter)], np.int64),
                        "scales": np.array([0.667, 1.0], np.float32)})
np.save('models/ref_mel.npy', mel)
voc = Vocos.from_pretrained("BSC-LT/vocos-mel-22khz")
print(voc)
with torch.no_grad(): a = voc.decode(torch.from_numpy(mel)).numpy()[0]
np.save('models/ref_audio.npy', a)
sf.write('models/ref.wav', a, 22050)
print('mel', mel.shape, 'audio', a.shape)
