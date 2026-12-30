#!/usr/bin/env python3
"""Load test of the algorithm execution endpoint (RabbitMQ workers or Docker runner).

For every combination of problem size (number of containers) and concurrency (simultaneous
executions) it launches N executions at the same time against
POST /api/v1/algorithms/execute, follows each infrastructure plan until it leaves QUEUED /
RUNNING and reports, per scenario: time until all executions finished, failures, and median /
p95 of the individual execution times (from the POST until the plan is COMPLETED or FAILED, as a
client sees it, so it includes the time a job waits in the queue).

To compare runners, run it once per stack and tell the runs apart with --label:
  npm start                    -> python loadtest/run.py --label rabbitmq
  npm run start:docker-runner  -> python loadtest/run.py --label docker

Safety:
  * Scenarios run from low to high concurrency. A background monitor samples the host RAM every
    second; when it goes above --ram-limit (85 % by default) no new scenario is started, the
    executions in flight are waited for, and the test stops.
  * Synthetic containers are only created when the database does not have enough containers.
    They are named "LOADTEST-xxxxx" and their gisReference starts with "LOADTEST", so they can
    always be found and deleted (also with --cleanup-only).
  * Every plan and container created is written to results/.loadtest-state.json as soon as it
    exists. At the end (or on Ctrl+C, or at the next run if the process died) they are deleted.
    Real containers, facilities, vehicles and plans are never modified or deleted.

While it runs, `docker stats` is sampled into results/<run>/docker-stats.jsonl and the RAM
samples into results/<run>/ram.csv. The summary is printed and saved as summary.md / results.json.

Only the Python standard library is used. Usage (from the repository root, with the stack up):

    python loadtest/run.py                       # sizes 10,100,300 x concurrency 1,5,10,20
    python loadtest/run.py --sizes 10,100 --concurrency 1,5
    python loadtest/run.py --cleanup-only        # delete leftovers of an interrupted run
"""

from __future__ import annotations

import argparse
import ctypes
import json
import re
import math
import random
import statistics
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from dataclasses import asdict, dataclass, field
from datetime import datetime
from pathlib import Path

DEFAULT_BASE_URL = "http://localhost:8080/api/v1"
DEFAULT_SIZES = "10,100,300"
DEFAULT_CONCURRENCY = "1,5,10,20"
DEFAULT_RAM_LIMIT = 85.0
DEFAULT_DAYS = 7
DEFAULT_PICKUP_MINUTES = 10
DEFAULT_POLL_INTERVAL = 0.5
DEFAULT_SCENARIO_TIMEOUT = 900.0
DEFAULT_COOLDOWN = 5.0
HTTP_TIMEOUT = 60
PAGE_SIZE = 200
BULK_CHUNK = 100
RAM_SAMPLE_SECONDS = 1.0
DOCKER_STATS_TIMEOUT = 30
RANDOM_SEED = 20261221

MARKER = "LOADTEST"
STATE_QUEUED = "QUEUED"
STATE_RUNNING = "RUNNING"
STATE_COMPLETED = "COMPLETED"
STATE_FAILED = "FAILED"
STATE_TIMEOUT = "TIMEOUT"
STATE_REJECTED = "REJECTED"
IN_PROGRESS_STATES = {STATE_QUEUED, STATE_RUNNING}

# Long-lived containers whose peak memory is reported; algorithm workers are matched by name
# (sensor-app-algorithm-worker-N). Any other container is a one-off algorithm container
# (Docker runner).
TRACKED_CONTAINERS = ("back-end", "mongo", "otel-lgtm", "front-end", "rabbitmq")
WORKER_CONTAINER_MARK = "algorithm-worker"

RESULTS_DIR = Path(__file__).resolve().parent / "results"
STATE_FILE = RESULTS_DIR / ".loadtest-state.json"

# Synthetic containers are spread around these two areas of Tenerife.
AREAS = [
    {"name": "San Cristobal de La Laguna", "lat": 28.4874, "lon": -16.3159,
     "dlat": (-0.012, 0.012), "dlon": (-0.018, 0.018)},
    {"name": "Santa Cruz de Tenerife", "lat": 28.4636, "lon": -16.2618,
     "dlat": (-0.015, 0.012), "dlon": (-0.020, 0.012)},
]
WASTE_TYPES = ["ORGANIC", "PACKAGING", "PAPER_CARDBOARD", "GLASS", "RESIDUAL"]
SERVICE_ZONES = ["NEIGHBORHOOD", "DISTRICT", "GEOGRAPHICAL_AREA"]
CAPACITIES_LITERS = [800, 1100, 2400, 3200]


# --------------------------------------------------------------------------------------------
# HTTP helpers
# --------------------------------------------------------------------------------------------

class Api:
    """Minimal JSON client for the RouteWaste REST API."""

    def __init__(self, base_url: str):
        self.base_url = base_url.rstrip("/")

    def request(self, method: str, path: str, body=None, query: dict | None = None):
        url = self.base_url + path
        if query:
            url += "?" + urllib.parse.urlencode(query)
        data = None if body is None else json.dumps(body).encode("utf-8")
        req = urllib.request.Request(url, data=data, method=method,
                                     headers={"Content-Type": "application/json",
                                              "Accept": "application/json"})
        with urllib.request.urlopen(req, timeout=HTTP_TIMEOUT) as response:
            raw = response.read()
            return response.status, (json.loads(raw) if raw else None)

    def get_all(self, path: str, query: dict | None = None) -> list[dict]:
        """Reads every page of a paginated list endpoint."""
        items, page = [], 0
        while True:
            params = {"page": page, "size": PAGE_SIZE, **(query or {})}
            _, body = self.request("GET", path, query=params)
            items.extend(body.get("content", []))
            if body.get("last", True) or not body.get("content"):
                return items
            page += 1


# --------------------------------------------------------------------------------------------
# Host RAM and docker stats monitors
# --------------------------------------------------------------------------------------------

def host_ram_percent() -> float | None:
    """Percentage of physical memory in use on this machine (Windows or Linux)."""
    if sys.platform == "win32":
        class MemoryStatusEx(ctypes.Structure):
            _fields_ = [("dwLength", ctypes.c_ulong), ("dwMemoryLoad", ctypes.c_ulong),
                        ("ullTotalPhys", ctypes.c_ulonglong), ("ullAvailPhys", ctypes.c_ulonglong),
                        ("ullTotalPageFile", ctypes.c_ulonglong), ("ullAvailPageFile", ctypes.c_ulonglong),
                        ("ullTotalVirtual", ctypes.c_ulonglong), ("ullAvailVirtual", ctypes.c_ulonglong),
                        ("ullAvailExtendedVirtual", ctypes.c_ulonglong)]
        status = MemoryStatusEx()
        status.dwLength = ctypes.sizeof(MemoryStatusEx)
        if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)):
            return 100.0 * (status.ullTotalPhys - status.ullAvailPhys) / status.ullTotalPhys
        return None
    try:
        info = {}
        with open("/proc/meminfo", encoding="utf-8") as meminfo:
            for line in meminfo:
                key, value = line.split(":", 1)
                info[key] = int(value.split()[0])
        return 100.0 * (info["MemTotal"] - info["MemAvailable"]) / info["MemTotal"]
    except (OSError, KeyError, ValueError):
        return None


class RamMonitor(threading.Thread):
    """Samples host RAM every second and raises `exceeded` above the limit."""

    def __init__(self, limit: float, csv_path: Path):
        super().__init__(daemon=True)
        self.limit = limit
        self.csv_path = csv_path
        self.stop_event = threading.Event()
        self.exceeded = threading.Event()
        self.peak = 0.0
        self.exceeded_value = None

    def run(self):
        with open(self.csv_path, "w", encoding="utf-8") as out:
            out.write("timestamp,ram_percent\n")
            while not self.stop_event.is_set():
                value = host_ram_percent()
                if value is not None:
                    self.peak = max(self.peak, value)
                    out.write(f"{datetime.now().isoformat(timespec='seconds')},{value:.1f}\n")
                    out.flush()
                    if value > self.limit and not self.exceeded.is_set():
                        self.exceeded_value = value
                        self.exceeded.set()
                        log(f"!! Host RAM at {value:.1f}% (> {self.limit:.0f}%): "
                            "no new scenarios will be started")
                self.stop_event.wait(RAM_SAMPLE_SECONDS)


class DockerStatsRecorder(threading.Thread):
    """Writes `docker stats --no-stream` snapshots (one JSON line per container) to a file."""

    def __init__(self, jsonl_path: Path):
        super().__init__(daemon=True)
        self.jsonl_path = jsonl_path
        self.stop_event = threading.Event()
        self.scenario = "setup"
        self.peak_algorithm_containers = 0
        self.peak_mem_by_name: dict[str, str] = {}
        self.peak_mem_bytes: dict[str, float] = {}

    def run(self):
        with open(self.jsonl_path, "w", encoding="utf-8") as out:
            while not self.stop_event.is_set():
                try:
                    result = subprocess.run(
                        ["docker", "stats", "--no-stream", "--format", "{{json .}}"],
                        capture_output=True, text=True, timeout=DOCKER_STATS_TIMEOUT)
                except (OSError, subprocess.TimeoutExpired):
                    self.stop_event.wait(1)
                    continue
                timestamp = datetime.now().isoformat(timespec="seconds")
                algorithm_containers = 0
                for line in result.stdout.splitlines():
                    try:
                        sample = json.loads(line)
                    except json.JSONDecodeError:
                        continue
                    sample["timestamp"] = timestamp
                    sample["scenario"] = self.scenario
                    out.write(json.dumps(sample) + "\n")
                    name = sample.get("Name", "")
                    if name in TRACKED_CONTAINERS or WORKER_CONTAINER_MARK in name:
                        used = parse_bytes(sample.get("MemUsage", "0B / 0B").split("/")[0])
                        if used > self.peak_mem_bytes.get(name, 0):
                            self.peak_mem_bytes[name] = used
                            self.peak_mem_by_name[name] = sample.get("MemUsage", "").split("/")[0].strip()
                    else:
                        algorithm_containers += 1
                out.flush()
                self.peak_algorithm_containers = max(self.peak_algorithm_containers, algorithm_containers)


def parse_bytes(text: str) -> float:
    units = {"B": 1, "KIB": 1024, "MIB": 1024 ** 2, "GIB": 1024 ** 3,
             "KB": 1000, "MB": 1000 ** 2, "GB": 1000 ** 3}
    text = text.strip().upper()
    for unit in sorted(units, key=len, reverse=True):
        if text.endswith(unit):
            try:
                return float(text[: -len(unit)]) * units[unit]
            except ValueError:
                return 0.0
    return 0.0


# --------------------------------------------------------------------------------------------
# State file (what must be cleaned up)
# --------------------------------------------------------------------------------------------

class State:
    """Plans and containers created by the load test, persisted immediately."""

    def __init__(self):
        self.lock = threading.Lock()
        self.plans: list[str] = []
        self.containers: list[str] = []
        if STATE_FILE.exists():
            data = json.loads(STATE_FILE.read_text(encoding="utf-8"))
            self.plans = data.get("plans", [])
            self.containers = data.get("containers", [])

    def save(self):
        RESULTS_DIR.mkdir(parents=True, exist_ok=True)
        STATE_FILE.write_text(json.dumps({"plans": self.plans, "containers": self.containers}, indent=2),
                              encoding="utf-8")

    def add_plan(self, plan_id: str):
        with self.lock:
            self.plans.append(plan_id)
            self.save()

    def add_containers(self, ids: list[str]):
        with self.lock:
            self.containers.extend(i for i in ids if i not in self.containers)
            self.save()

    def is_empty(self) -> bool:
        return not self.plans and not self.containers


# --------------------------------------------------------------------------------------------
# Test data
# --------------------------------------------------------------------------------------------

def find_marked_containers(api: Api) -> list[dict]:
    return [c for c in api.get_all("/containers/", {"name": MARKER})
            if c.get("name", "").startswith(MARKER)]


def synthetic_container(index: int, rng: random.Random) -> dict:
    area = AREAS[index % len(AREAS)]
    return {
        "name": f"{MARKER}-{index:05d}",
        "location": {
            "latitude": round(area["lat"] + rng.uniform(*area["dlat"]), 6),
            "longitude": round(area["lon"] + rng.uniform(*area["dlon"]), 6),
            "postalAddress": f"{MARKER} synthetic container, {area['name']}",
            "gisReference": f"{MARKER}-{index:05d}",
        },
        "wasteType": rng.choice(WASTE_TYPES),
        "capacityLiters": rng.choice(CAPACITIES_LITERS),
        "dailyDemandLitersPerDay": rng.randint(80, 400),
        "serviceZone": rng.choice(SERVICE_ZONES),
    }


def ensure_containers(api: Api, state: State, needed: int) -> list[str]:
    """Returns `needed` container ids: real ones first, synthetic ones to fill the gap."""
    real = [c["id"] for c in api.get_all("/containers/") if not c.get("name", "").startswith(MARKER)]
    marked = [c["id"] for c in find_marked_containers(api)]
    state.add_containers(marked)
    missing = needed - len(real) - len(marked)
    if missing > 0:
        log(f"Database has {len(real)} real containers; creating {missing} synthetic ones "
            f"({MARKER}-xxxxx, La Laguna / Santa Cruz)")
        rng = random.Random(RANDOM_SEED)
        start = len(marked)
        batch = [synthetic_container(start + i, rng) for i in range(missing)]
        for offset in range(0, len(batch), BULK_CHUNK):
            chunk = batch[offset: offset + BULK_CHUNK]
            _, body = api.request("POST", "/containers/bulk", {"containers": chunk})
            created = (body or {}).get("createdCount")
            if created is not None and int(created) != len(chunk):
                raise RuntimeError(f"Bulk creation created {created} of {len(chunk)}: {body}")
            # The bulk endpoint does not return ids: look them up by the marker name.
            state.add_containers([c["id"] for c in find_marked_containers(api)])
        marked = [c["id"] for c in find_marked_containers(api)]
        state.add_containers(marked)
    else:
        log(f"Database has {len(real)} real containers (+{len(marked)} synthetic): enough")
    pool = real + marked
    if len(pool) < needed:
        raise RuntimeError(f"Only {len(pool)} containers available, {needed} needed")
    return pool


def build_selection(api: Api) -> tuple[list[dict], int, int]:
    """All facilities, with every vehicle assigned round-robin to one facility."""
    facilities = api.get_all("/facilities/")
    vehicles = api.get_all("/vehicles/")
    if not facilities or not vehicles:
        raise RuntimeError("The database needs at least one facility and one vehicle")
    vehicle_ids = [v["id"] for v in vehicles]
    selection = []
    for index, facility in enumerate(facilities):
        assigned = vehicle_ids[index::len(facilities)]
        if assigned:
            selection.append({"facilityId": facility["id"], "selectedVehicleIds": assigned})
    return selection, len(facilities), len(vehicles)


# --------------------------------------------------------------------------------------------
# Scenario execution
# --------------------------------------------------------------------------------------------

@dataclass
class Execution:
    submitted_at: float
    plan_id: str | None = None
    finished_at: float | None = None
    state: str = STATE_RUNNING
    error: str | None = None

    @property
    def duration(self) -> float | None:
        if self.finished_at is None:
            return None
        return self.finished_at - self.submitted_at


@dataclass
class ScenarioResult:
    size: int
    concurrency: int
    wall_seconds: float
    completed: int
    failed: int
    median_seconds: float | None
    p95_seconds: float | None
    min_seconds: float | None
    max_seconds: float | None
    started_at: str
    errors: list[str] = field(default_factory=list)


def percentile(values: list[float], fraction: float) -> float | None:
    """Nearest-rank percentile."""
    if not values:
        return None
    ordered = sorted(values)
    return ordered[max(0, math.ceil(fraction * len(ordered)) - 1)]


def plan_states(api: Api) -> dict[str, str]:
    return {plan["id"]: plan.get("executionState", STATE_COMPLETED)
            for plan in api.get_all("/infrastructure-plans", {"sortBy": "executedAt", "sortOrder": "desc"})}


def run_scenario(api: Api, state: State, selection: list[dict], container_ids: list[str],
                 concurrency: int, args) -> ScenarioResult:
    body = {
        "facilitiesWithVehicles": selection,
        "selectedContainerIds": container_ids,
        "numberOfDays": args.days,
        "averagePickupTimeMinutes": args.pickup_minutes,
    }
    barrier = threading.Barrier(concurrency)
    started_at = datetime.now().isoformat(timespec="seconds")

    def submit(_: int) -> Execution:
        barrier.wait()  # all requests leave at the same time
        execution = Execution(submitted_at=time.perf_counter())
        try:
            _, response = api.request("POST", "/algorithms/execute", body)
            execution.plan_id = response["infrastructurePlanId"]
            state.add_plan(execution.plan_id)
        except (urllib.error.URLError, KeyError, TimeoutError, json.JSONDecodeError) as error:
            execution.finished_at = time.perf_counter()
            execution.state = STATE_REJECTED
            execution.error = describe_error(error)
        return execution

    with ThreadPoolExecutor(max_workers=concurrency) as pool:
        executions = list(pool.map(submit, range(concurrency)))

    deadline = time.perf_counter() + args.timeout
    pending = {e.plan_id: e for e in executions if e.state == STATE_RUNNING}
    while pending and time.perf_counter() < deadline:
        time.sleep(args.poll_interval)
        try:
            states = plan_states(api)
        except (urllib.error.URLError, TimeoutError) as error:
            log(f"   poll failed ({describe_error(error)}), retrying")
            continue
        now = time.perf_counter()
        for plan_id, execution in list(pending.items()):
            current = states.get(plan_id)
            if current is not None and current not in IN_PROGRESS_STATES:
                execution.finished_at = now
                execution.state = current
                del pending[plan_id]
    for execution in pending.values():
        execution.state = STATE_TIMEOUT

    first_submit = min(e.submitted_at for e in executions)
    finished = [e.finished_at for e in executions if e.finished_at is not None]
    wall = (max(finished) if finished else time.perf_counter()) - first_submit
    completed = [e for e in executions if e.state == STATE_COMPLETED]
    durations = [e.duration for e in completed]
    return ScenarioResult(
        size=len(container_ids),
        concurrency=concurrency,
        wall_seconds=wall,
        completed=len(completed),
        failed=len(executions) - len(completed),
        median_seconds=statistics.median(durations) if durations else None,
        p95_seconds=percentile(durations, 0.95),
        min_seconds=min(durations) if durations else None,
        max_seconds=max(durations) if durations else None,
        started_at=started_at,
        errors=sorted({f"{e.state}: {e.error}" if e.error else e.state
                       for e in executions if e.state != STATE_COMPLETED}),
    )


def describe_error(error: Exception) -> str:
    if isinstance(error, urllib.error.HTTPError):
        return f"HTTP {error.code}"
    return f"{type(error).__name__}: {error}"


# --------------------------------------------------------------------------------------------
# Cleanup
# --------------------------------------------------------------------------------------------

def cleanup(api: Api, state: State, wait_seconds: float):
    """Waits for test plans still in progress, then deletes test plans and synthetic containers."""
    if state.plans:
        deadline = time.perf_counter() + wait_seconds
        while time.perf_counter() < deadline:
            try:
                states = plan_states(api)
            except (urllib.error.URLError, TimeoutError):
                break
            running = [p for p in state.plans if states.get(p) in IN_PROGRESS_STATES]
            if not running:
                break
            log(f"Waiting for {len(running)} test plan(s) still QUEUED/RUNNING before deleting...")
            time.sleep(2)
    deleted_plans = delete_all(api, "/infrastructure-plans/", state.plans)
    leftovers = [c["id"] for c in find_marked_containers(api)]
    container_ids = list(dict.fromkeys(state.containers + leftovers))
    deleted_containers = delete_all(api, "/containers/", container_ids)
    log(f"Cleanup: deleted {deleted_plans} test plan(s) and {deleted_containers} synthetic container(s)")
    remaining = find_marked_containers(api)
    if remaining:
        log(f"!! {len(remaining)} {MARKER} container(s) could not be deleted; run --cleanup-only again")
        return
    state.plans, state.containers = [], []
    if STATE_FILE.exists():
        STATE_FILE.unlink()


def delete_all(api: Api, path: str, ids: list[str]) -> int:
    deleted = 0
    for item_id in ids:
        try:
            api.request("DELETE", path + item_id)
            deleted += 1
        except urllib.error.HTTPError as error:
            if error.code == 404:
                deleted += 1  # already gone (e.g. plan deleted together with its container)
            else:
                log(f"   could not delete {path}{item_id}: HTTP {error.code}")
        except (urllib.error.URLError, TimeoutError) as error:
            log(f"   could not delete {path}{item_id}: {describe_error(error)}")
    return deleted


# --------------------------------------------------------------------------------------------
# Output
# --------------------------------------------------------------------------------------------

def log(message: str):
    print(f"[{datetime.now().strftime('%H:%M:%S')}] {message}", flush=True)


def fmt(seconds: float | None) -> str:
    return "-" if seconds is None else f"{seconds:.2f} s"


def summary_table(results: list[ScenarioResult]) -> str:
    header = ("| Containers | Concurrency | Time until all finished | Failures | Median | p95 |\n"
              "|-----------:|------------:|------------------------:|---------:|-------:|----:|\n")
    rows = "".join(
        f"| {r.size} | {r.concurrency} | {fmt(r.wall_seconds)} | {r.failed}/{r.concurrency} | "
        f"{fmt(r.median_seconds)} | {fmt(r.p95_seconds)} |\n" for r in results)
    return header + rows


# --------------------------------------------------------------------------------------------
# Main
# --------------------------------------------------------------------------------------------

def parse_args():
    parser = argparse.ArgumentParser(description="Load test of POST /api/v1/algorithms/execute")
    parser.add_argument("--base-url", default=DEFAULT_BASE_URL)
    parser.add_argument("--sizes", default=DEFAULT_SIZES, help="Containers per plan, e.g. 10,100,300")
    parser.add_argument("--concurrency", default=DEFAULT_CONCURRENCY,
                        help="Simultaneous executions, e.g. 1,5,10,20 (run in ascending order)")
    parser.add_argument("--days", type=int, default=DEFAULT_DAYS)
    parser.add_argument("--pickup-minutes", type=int, default=DEFAULT_PICKUP_MINUTES)
    parser.add_argument("--ram-limit", type=float, default=DEFAULT_RAM_LIMIT,
                        help="Stop when host RAM usage goes above this percentage")
    parser.add_argument("--poll-interval", type=float, default=DEFAULT_POLL_INTERVAL)
    parser.add_argument("--timeout", type=float, default=DEFAULT_SCENARIO_TIMEOUT,
                        help="Maximum seconds to wait for one scenario")
    parser.add_argument("--cooldown", type=float, default=DEFAULT_COOLDOWN,
                        help="Seconds to wait between scenarios")
    parser.add_argument("--cleanup-only", action="store_true",
                        help="Only delete the leftovers of a previous run")
    parser.add_argument("--keep", action="store_true", help="Do not delete test data at the end")
    parser.add_argument("--label", default="",
                        help="Free text stored with the results, e.g. the runner (rabbitmq / docker)")
    return parser.parse_args()


def main() -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    args = parse_args()
    sizes = sorted({int(s) for s in args.sizes.split(",") if s.strip()})
    levels = sorted({int(c) for c in args.concurrency.split(",") if c.strip()})
    api = Api(args.base_url)
    state = State()

    try:
        api.request("GET", "/application-overview")
    except (urllib.error.URLError, TimeoutError) as error:
        log(f"Back-end not reachable at {args.base_url}: {describe_error(error)}")
        return 2

    if not state.is_empty() or find_marked_containers(api):
        log("Leftovers from a previous run found: cleaning them up first")
        cleanup(api, state, args.timeout)
    if args.cleanup_only:
        return 0

    ram_now = host_ram_percent()
    if ram_now is not None and ram_now > args.ram_limit:
        log(f"Host RAM already at {ram_now:.1f}% (> {args.ram_limit:.0f}%). Free memory or raise "
            "--ram-limit before running the load test.")
        return 3

    run_dir = RESULTS_DIR / (datetime.now().strftime("%Y%m%d-%H%M%S")
                             + (f"-{re.sub(r'[^A-Za-z0-9_-]', '_', args.label)}" if args.label else ""))
    run_dir.mkdir(parents=True, exist_ok=True)
    ram_monitor = RamMonitor(args.ram_limit, run_dir / "ram.csv")
    docker_stats = DockerStatsRecorder(run_dir / "docker-stats.jsonl")
    results: list[ScenarioResult] = []
    stopped_reason = None
    log(f"Results in {run_dir}")
    log(f"Host RAM at start: {ram_now:.1f}% (limit {args.ram_limit:.0f}%)" if ram_now is not None
        else "Host RAM not measurable on this platform: RAM guard disabled")

    try:
        selection, facility_count, vehicle_count = build_selection(api)
        pool = ensure_containers(api, state, max(sizes))
        log(f"Selection: {facility_count} facilities, {vehicle_count} vehicles, {args.days} days")
        ram_monitor.start()
        docker_stats.start()
        for concurrency in levels:
            for size in sizes:
                if ram_monitor.exceeded.is_set():
                    stopped_reason = (f"host RAM reached {ram_monitor.exceeded_value:.1f}% "
                                      f"(> {args.ram_limit:.0f}%)")
                    break
                docker_stats.scenario = f"{size}x{concurrency}"
                log(f"Scenario: {size} containers x {concurrency} simultaneous execution(s)")
                result = run_scenario(api, state, selection, pool[:size], concurrency, args)
                results.append(result)
                log(f"   all finished in {fmt(result.wall_seconds)}, failures {result.failed}, "
                    f"median {fmt(result.median_seconds)}, p95 {fmt(result.p95_seconds)}"
                    + (f"  {result.errors}" if result.errors else ""))
                time.sleep(args.cooldown)
            if stopped_reason:
                break
    except KeyboardInterrupt:
        stopped_reason = "interrupted with Ctrl+C"
    finally:
        ram_monitor.stop_event.set()
        docker_stats.stop_event.set()
        docker_stats.scenario = "cleanup"
        if stopped_reason:
            log(f"Stopped early: {stopped_reason}")
        if args.keep:
            log(f"--keep: test data kept (listed in {STATE_FILE}); remove it with --cleanup-only")
        else:
            cleanup(api, state, args.timeout)

    table = summary_table(results)
    extra = [
        f"Host RAM peak: {ram_monitor.peak:.1f}% (limit {args.ram_limit:.0f}%)",
        f"Peak simultaneous one-off algorithm containers (Docker runner) seen by docker stats: "
        f"{docker_stats.peak_algorithm_containers}",
        "Peak memory: " + ", ".join(f"{k} {v}" for k, v in sorted(docker_stats.peak_mem_by_name.items())),
    ]
    if stopped_reason:
        extra.append(f"Stopped early: {stopped_reason}")
    print("\n" + table)
    for line in extra:
        print(line)
    (run_dir / "summary.md").write_text(
        f"# Load test {run_dir.name}\n\n"
        + (f"Label: **{args.label}**\n\n" if args.label else "")
        + f"Base URL `{args.base_url}`, {args.days} days, sizes {sizes}, concurrency {levels}.\n"
        "Times per execution go from the POST until the plan leaves QUEUED/RUNNING, as seen by the client.\n\n"
        + table + "\n" + "\n".join(f"- {line}" for line in extra) + "\n",
        encoding="utf-8")
    (run_dir / "results.json").write_text(
        json.dumps({"args": vars(args), "results": [asdict(r) for r in results],
                    "ram_peak": ram_monitor.peak, "stopped_reason": stopped_reason,
                    "peak_algorithm_containers": docker_stats.peak_algorithm_containers,
                    "peak_memory": docker_stats.peak_mem_by_name}, indent=2),
        encoding="utf-8")
    log(f"Saved {run_dir / 'summary.md'}, results.json, docker-stats.jsonl and ram.csv")
    return 1 if stopped_reason else 0


if __name__ == "__main__":
    sys.exit(main())
