# Analisador de áudio do Musika (Essentia + TensorFlow). Só x86_64: o essentia-tensorflow não tem
# pacote para ARM.
FROM docker.io/library/python:3.12-slim AS models
RUN apt-get update && apt-get install -y --no-install-recommends curl ca-certificates && rm -rf /var/lib/apt/lists/*
COPY download-models.sh /
RUN /download-models.sh /models

# ffmpeg estático para decodificar (o leitor do Essentia não abre Opus).
FROM docker.io/mwader/static-ffmpeg:7.1 AS ffmpeg

FROM docker.io/library/python:3.12-slim
WORKDIR /app
COPY --from=ffmpeg /ffmpeg /usr/local/bin/ffmpeg
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY --from=models /models /models
COPY analyze.py server.py ./
ENV MODELS_DIR=/models PORT=8000 PYTHONUNBUFFERED=1 TF_CPP_MIN_LOG_LEVEL=2
EXPOSE 8000
HEALTHCHECK --interval=60s --timeout=5s CMD python -c "import urllib.request; urllib.request.urlopen('http://localhost:8000/health')"
CMD ["python", "server.py"]
