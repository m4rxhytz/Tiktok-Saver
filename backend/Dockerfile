FROM python:3.12-slim

RUN apt-get update && \
    apt-get install -y --no-install-recommends ffmpeg && \
    rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY server.py .

ENV CLIPSAVER_PORT=8000 \
    CLIPSAVER_MAX_CONCURRENT=3 \
    CLIPSAVER_MAX_SIZE_MB=500

EXPOSE 8000 41234/udp

CMD ["python", "server.py"]
