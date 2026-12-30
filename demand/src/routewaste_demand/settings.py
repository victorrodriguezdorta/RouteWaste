"""Worker configuration, read from environment variables."""

from __future__ import annotations

import os
import socket
from dataclasses import dataclass
from pathlib import Path
from typing import Mapping

DATASET_FILE = "tenerife_poblacion_250m_2025.geojson"
#: ``demand/data`` locally, ``/app/data`` in the Docker image.
DEFAULT_GRID_PATH = Path(__file__).resolve().parents[2] / "data" / DATASET_FILE

ENV_RABBITMQ_HOST = "RABBITMQ_HOST"
ENV_RABBITMQ_PORT = "RABBITMQ_PORT"
ENV_RABBITMQ_USERNAME = "RABBITMQ_USERNAME"
ENV_RABBITMQ_PASSWORD = "RABBITMQ_PASSWORD"
ENV_RABBITMQ_VIRTUAL_HOST = "RABBITMQ_VIRTUAL_HOST"
ENV_PREFETCH = "DEMAND_WORKER_PREFETCH"
ENV_HEALTH_PORT = "DEMAND_WORKER_HEALTH_PORT"
ENV_LOG_FORMAT = "DEMAND_WORKER_LOG_FORMAT"
ENV_WORKER_NAME = "DEMAND_WORKER_NAME"
ENV_GRID_PATH = "DEMAND_POPULATION_GRID_PATH"

DEFAULT_RABBITMQ_HOST = "localhost"
DEFAULT_RABBITMQ_PORT = 5672
DEFAULT_RABBITMQ_USERNAME = "routewaste"
DEFAULT_RABBITMQ_PASSWORD = "routewaste"
DEFAULT_RABBITMQ_VIRTUAL_HOST = "/"
DEFAULT_PREFETCH = 1
DEFAULT_HEALTH_PORT = 8091
LOG_FORMAT_TEXT = "text"
LOG_FORMAT_JSON = "json"

ERR_INTEGER = "{name} must be a positive integer, not {value!r}"


@dataclass(frozen=True)
class WorkerSettings:
    """Connection to RabbitMQ, dataset and process options."""

    rabbitmq_host: str = DEFAULT_RABBITMQ_HOST
    rabbitmq_port: int = DEFAULT_RABBITMQ_PORT
    rabbitmq_username: str = DEFAULT_RABBITMQ_USERNAME
    rabbitmq_password: str = DEFAULT_RABBITMQ_PASSWORD
    rabbitmq_virtual_host: str = DEFAULT_RABBITMQ_VIRTUAL_HOST
    prefetch: int = DEFAULT_PREFETCH
    health_port: int = DEFAULT_HEALTH_PORT
    log_format: str = LOG_FORMAT_TEXT
    worker_name: str = ""
    grid_path: Path = DEFAULT_GRID_PATH

    @classmethod
    def from_environment(cls, environment: Mapping[str, str] | None = None) -> "WorkerSettings":
        """Reads the settings, with the defaults for the variables that are not set."""
        env = os.environ if environment is None else environment
        return cls(
            rabbitmq_host=env.get(ENV_RABBITMQ_HOST, DEFAULT_RABBITMQ_HOST),
            rabbitmq_port=_positive_integer(env, ENV_RABBITMQ_PORT, DEFAULT_RABBITMQ_PORT),
            rabbitmq_username=env.get(ENV_RABBITMQ_USERNAME, DEFAULT_RABBITMQ_USERNAME),
            rabbitmq_password=env.get(ENV_RABBITMQ_PASSWORD, DEFAULT_RABBITMQ_PASSWORD),
            rabbitmq_virtual_host=env.get(ENV_RABBITMQ_VIRTUAL_HOST, DEFAULT_RABBITMQ_VIRTUAL_HOST),
            prefetch=_positive_integer(env, ENV_PREFETCH, DEFAULT_PREFETCH),
            health_port=_positive_integer(env, ENV_HEALTH_PORT, DEFAULT_HEALTH_PORT),
            log_format=env.get(ENV_LOG_FORMAT, LOG_FORMAT_TEXT).strip().lower(),
            worker_name=env.get(ENV_WORKER_NAME) or socket.gethostname(),
            grid_path=Path(env.get(ENV_GRID_PATH) or DEFAULT_GRID_PATH),
        )


def _positive_integer(env: Mapping[str, str], name: str, default: int) -> int:
    raw = env.get(name)
    if raw is None or not raw.strip():
        return default
    try:
        value = int(raw)
    except ValueError as error:
        raise ValueError(ERR_INTEGER.format(name=name, value=raw)) from error
    if value <= 0:
        raise ValueError(ERR_INTEGER.format(name=name, value=raw))
    return value
