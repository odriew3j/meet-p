FROM python:3.15-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY meetp ./meetp
COPY web ./web
RUN useradd -m app
USER app
EXPOSE 8765
CMD ["python", "-m", "meetp.server"]
