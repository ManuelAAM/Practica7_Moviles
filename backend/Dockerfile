# Base image: official lightweight Python 3.12
FROM python:3.12-slim

# Prevent Python bytecode files and keep stdout/stderr unbuffered for Docker logs
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

# Working directory inside container
WORKDIR /app

# Install Python dependencies first for optimal Docker layer caching
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# Copy backend source code (credentials are NEVER copied into the image)
COPY app ./app
COPY scripts ./scripts
COPY wsgi.py .

# Create unprivileged user for container hardening
RUN useradd --create-home --shell /bin/bash appuser && chown -R appuser:appuser /app
USER appuser

# Expose HTTP port
EXPOSE 5000

# Run production WSGI server (gunicorn)
CMD ["gunicorn", "--bind", "0.0.0.0:5000", "--workers", "2", "--threads", "4", "wsgi:app"]
