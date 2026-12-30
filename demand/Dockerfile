# Demand prediction worker (RabbitMQ consumer of demand.requests). Contract: contract/demand-asyncapi.yaml.
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app

# numpy, scipy and shapely ship manylinux wheels: no compiler needed.
COPY requirements.txt .
RUN pip install -r requirements.txt

COPY src/ src/
COPY data/ data/

ENV PYTHONPATH=/app/src \
    DEMAND_WORKER_HEALTH_PORT=8091 \
    DEMAND_WORKER_LOG_FORMAT=json

RUN useradd --system --uid 10001 --no-create-home demand
USER demand

# Health endpoints of the worker (/health/live, /health/ready); internal to the Compose network.
EXPOSE 8091

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
    CMD ["python", "-c", "import sys, urllib.request; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8091/health/ready', timeout=3).status == 200 else 1)"]

ENTRYPOINT ["python", "-m", "routewaste_demand"]
