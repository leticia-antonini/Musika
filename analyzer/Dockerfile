# Analisador de áudio do Musika (Essentia + TensorFlow). Só x86_64: o essentia-tensorflow não tem
# pacote para ARM.
FROM python:3.12-slim AS models
RUN apt-get update && apt-get install -y --no-install-recommends curl ca-certificates && rm -rf /var/lib/apt/lists/*
COPY download-models.sh /
RUN /download-models.sh /models

FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY --from=models /models /models
COPY analyze.py server.py ./
ENV MODELS_DIR=/models PORT=8000 PYTHONUNBUFFERED=1 TF_CPP_MIN_LOG_LEVEL=2
EXPOSE 8000
HEALTHCHECK --interval=60s --timeout=5s CMD python -c "import urllib.request; urllib.request.urlopen('http://localhost:8000/health')"
CMD ["python", "server.py"]
