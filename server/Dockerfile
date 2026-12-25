FROM python:3.12-slim
RUN useradd -u 1000 app
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir --root-user-action=ignore -r requirements.txt
COPY . .
USER app
CMD ["python", "server.py"]
