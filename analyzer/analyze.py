"""Análise de áudio do Musika com Essentia: BPM, tom, volume, humores, gêneros e o embedding do som.

Os modelos (Discogs-EffNet e as cabeças de classificação) vêm do site do Essentia e ficam em
MODELS_DIR. A ordem das classes muda de modelo para modelo (happy/non_happy, non_sad/sad), então
cada uma é lida do .json do modelo.
"""

import base64
import json
import os
import subprocess
import threading

import numpy as np

# Antes do import do Essentia: o TensorFlow embutido é muito falante.
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
import essentia  # noqa: E402
import essentia.standard as es  # noqa: E402

essentia.log.infoActive = False
essentia.log.warningActive = False

MODELS_DIR = os.environ.get("MODELS_DIR", os.path.join(os.path.dirname(__file__), "models"))
# Muda quando os modelos ou o cálculo mudam: o servidor reanalisa o que tem versão antiga.
VERSION = 1
# Só os primeiros minutos de faixas muito longas (mixes, álbuns num arquivo só).
MAX_SECONDS = 600

# Nome do valor na resposta -> (modelo, classe positiva).
HEADS = {
    "happy": ("mood_happy", "happy"),
    "sad": ("mood_sad", "sad"),
    "relaxed": ("mood_relaxed", "relaxed"),
    "aggressive": ("mood_aggressive", "aggressive"),
    "party": ("mood_party", "party"),
    "acoustic": ("mood_acoustic", "acoustic"),
    "electronic": ("mood_electronic", "electronic"),
    "danceability": ("danceability", "danceable"),
    "instrumental": ("voice_instrumental", "instrumental"),
}
GENRE_MODEL = "genre_discogs400"
EFFNET = "discogs-effnet-bs64-1.pb"


FFMPEG = os.environ.get("FFMPEG", "ffmpeg")


def decode(path):
    """Áudio mono em 44,1 kHz (float32) pelo ffmpeg: o leitor do Essentia não abre Opus."""
    result = subprocess.run(
        [FFMPEG, "-v", "error", "-nostdin", "-i", path, "-map", "0:a:0", "-ac", "1", "-ar", "44100",
         "-t", str(MAX_SECONDS), "-f", "f32le", "pipe:1"],
        capture_output=True,
        check=False,
    )
    if result.returncode != 0:
        message = result.stderr.decode(errors="replace").strip().splitlines()
        raise ValueError(message[-1] if message else "O ffmpeg não conseguiu ler o arquivo.")
    return np.frombuffer(result.stdout, dtype=np.float32).copy()


def _classes(name):
    with open(os.path.join(MODELS_DIR, f"{name}-discogs-effnet-1.json")) as f:
        return json.load(f)["classes"]


class Analyzer:
    def __init__(self):
        self.lock = threading.Lock()
        self.effnet = es.TensorflowPredictEffnetDiscogs(
            graphFilename=os.path.join(MODELS_DIR, EFFNET), output="PartitionedCall:1"
        )
        self.heads = {}
        for key, (name, positive) in HEADS.items():
            model = es.TensorflowPredict2D(
                graphFilename=os.path.join(MODELS_DIR, f"{name}-discogs-effnet-1.pb"), output="model/Softmax"
            )
            self.heads[key] = (model, _classes(name).index(positive))
        self.genre = es.TensorflowPredict2D(
            graphFilename=os.path.join(MODELS_DIR, f"{GENRE_MODEL}-discogs-effnet-1.pb"),
            input="serving_default_model_Placeholder",
            output="PartitionedCall:0",
        )
        self.genre_classes = _classes(GENRE_MODEL)

    def analyze(self, path):
        # O TensorFlow do Essentia não é seguro entre threads: uma análise por vez por processo.
        with self.lock:
            return self._analyze(path)

    def _analyze(self, path):
        audio = decode(path)
        if len(audio) < 44100 * 3:
            raise ValueError("Áudio curto demais para analisar.")

        bpm, _, _, _, _ = es.RhythmExtractor2013(method="degara")(audio)
        key, scale, _ = es.KeyExtractor(profileType="edma")(audio)
        rms = float(np.sqrt(np.mean(np.square(audio))))
        loudness = 20 * np.log10(max(rms, 1e-9))

        audio16 = es.Resample(inputSampleRate=44100, outputSampleRate=16000, quality=4)(audio)
        frames = self.effnet(audio16)
        embedding = np.mean(frames, axis=0).astype(np.float32)

        result = {
            "version": VERSION,
            "bpm": round(float(bpm), 1),
            "key": f"{key} {scale}",
            "loudness": round(float(loudness), 2),
        }
        for name, (model, index) in self.heads.items():
            result[name] = round(float(np.mean(model(frames)[:, index])), 4)

        scores = np.mean(self.genre(frames), axis=0)
        top = np.argsort(scores)[::-1][:5]
        result["genres"] = [
            {"name": self.genre_classes[i], "score": round(float(scores[i]), 4)} for i in top if scores[i] >= 0.05
        ]
        result["embedding"] = base64.b64encode(embedding.tobytes()).decode("ascii")
        return result
