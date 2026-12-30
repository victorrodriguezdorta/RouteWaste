// One-command launcher for the full RouteWaste stack in Docker.
//
//   npm start               build everything, start the containers, print (and open) the URL
//   npm start -- --no-open  same, without opening the browser
//   npm start -- --skip-front-build   reuse the existing front-end/dist
//   npm start -- --observability      also start Grafana/otel-lgtm and attach the OpenTelemetry
//                                     agent to the back-end (same as `npm run start:observability`
//                                     or OBSERVABILITY=true in .env). Off by default.
//   npm start -- --runner docker      run the algorithm with one container per execution instead of
//                                     the RabbitMQ workers, only to compare them (same as
//                                     `npm run start:docker-runner` or ALGORITHM_RUNNER=docker in .env).
//
// Stack (docker compose profile "full"): mongodb + rabbitmq -> back-end -> front-end (nginx,
// proxies /api/), plus ALGORITHM_WORKERS algorithm workers (1 by default) and DEMAND_WORKERS demand
// prediction workers (Python, 1 by default) fed by RabbitMQ.
// With --runner docker, docker-compose.docker-runner.yml mounts the Docker socket in the back-end
// and leaves RabbitMQ and the workers out.
// With --observability, also profile "observability": otel-lgtm (Grafana + OpenTelemetry).

import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const argv = process.argv.slice(2);
const args = new Set(argv);
const OPEN_BROWSER = !args.has('--no-open');
const SKIP_FRONT_BUILD = args.has('--skip-front-build');
const OTEL_JAVA_AGENT_OPTIONS = '-javaagent:/otel/opentelemetry-javaagent.jar';
const WAIT_TIMEOUT_SECONDS = 300;
const PROXY_CHECK_ATTEMPTS = 30;
const PROXY_CHECK_DELAY_MS = 2000;
const RUNNER_RABBITMQ = 'rabbitmq';
const RUNNER_DOCKER = 'docker';
const RUNNERS = [RUNNER_RABBITMQ, RUNNER_DOCKER];
const RUNNER_OPTION = '--runner';
const DOCKER_RUNNER_COMPOSE_FILES = ['-f', 'docker-compose.yml', '-f', 'docker-compose.docker-runner.yml'];
const DEFAULT_WORKERS = '1';

// Value of --runner <name> or --runner=<name>, if given.
function runnerArgument() {
  for (let index = 0; index < argv.length; index++) {
    if (argv[index] === RUNNER_OPTION) {
      return argv[index + 1];
    }
    if (argv[index].startsWith(`${RUNNER_OPTION}=`)) {
      return argv[index].slice(RUNNER_OPTION.length + 1);
    }
  }
  return undefined;
}

function loadDotEnv() {
  const envPath = resolve(root, '.env');
  if (!existsSync(envPath)) {
    return;
  }
  for (const line of readFileSync(envPath, 'utf8').split(/\r?\n/)) {
    const match = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$/);
    if (match && process.env[match[1]] === undefined) {
      process.env[match[1]] = match[2].replace(/^["']|["']$/g, '');
    }
  }
}

function step(message) {
  console.log(`\n\x1b[36m==> ${message}\x1b[0m`);
}

function fail(message) {
  console.error(`\n\x1b[31m✖ ${message}\x1b[0m\n`);
  process.exit(1);
}

function run(command, commandArgs, options = {}) {
  const result = spawnSync(command, commandArgs, {
    cwd: root,
    stdio: 'inherit',
    env: process.env,
    shell: false,
    ...options,
  });
  return result.status === 0;
}

function dockerIsRunning() {
  const result = spawnSync('docker', ['info'], { cwd: root, stdio: 'ignore' });
  return result.status === 0;
}

function openInBrowser(url) {
  const opener =
    process.platform === 'win32'
      ? ['cmd', ['/c', 'start', '', url]]
      : process.platform === 'darwin'
        ? ['open', [url]]
        : ['xdg-open', [url]];
  spawnSync(opener[0], opener[1], { stdio: 'ignore' });
}

async function waitForProxy(url) {
  for (let attempt = 0; attempt < PROXY_CHECK_ATTEMPTS; attempt++) {
    try {
      const response = await fetch(url);
      if (response.ok) {
        return true;
      }
    } catch {
      // not ready yet
    }
    await new Promise((resolveDelay) => setTimeout(resolveDelay, PROXY_CHECK_DELAY_MS));
  }
  return false;
}

async function main() {
  loadDotEnv();
  process.env.FRONTEND_DOCKERFILE ??= 'Dockerfile.dist';
  const frontendPort = process.env.FRONTEND_PORT || '80';
  const backendPort = process.env.BACKEND_PORT || '8080';
  const mongoPort = process.env.MONGO_PORT || '27018';
  const grafanaPort = process.env.GRAFANA_PORT || '3000';
  const rabbitManagementPort = process.env.RABBITMQ_MANAGEMENT_PORT || '15672';
  const rabbitUser = process.env.RABBITMQ_USERNAME || 'routewaste';
  const runner = String(runnerArgument() ?? process.env.ALGORITHM_RUNNER ?? RUNNER_RABBITMQ).trim().toLowerCase();
  if (!RUNNERS.includes(runner)) {
    fail(`Unknown algorithm runner "${runner}". Use one of: ${RUNNERS.join(', ')}.`);
  }
  const dockerRunner = runner === RUNNER_DOCKER;
  process.env.ALGORITHM_RUNNER = runner;
  const workers = process.env.ALGORITHM_WORKERS || DEFAULT_WORKERS;
  const demandWorkers = process.env.DEMAND_WORKERS || DEFAULT_WORKERS;
  const composeFiles = dockerRunner ? DOCKER_RUNNER_COMPOSE_FILES : [];
  const observability = args.has('--observability')
    || String(process.env.OBSERVABILITY || '').trim().toLowerCase() === 'true';
  // The back-end only gets the OpenTelemetry agent when observability is requested.
  process.env.OTEL_JAVA_AGENT_OPTIONS = observability ? OTEL_JAVA_AGENT_OPTIONS : '';
  const profiles = [
    ...composeFiles,
    '--profile', 'full',
    ...(observability ? ['--profile', 'observability'] : []),
  ];
  const frontendUrl = frontendPort === '80' ? 'http://localhost' : `http://localhost:${frontendPort}`;

  step('Checking Docker');
  if (!dockerIsRunning()) {
    fail('Docker is not running. Start Docker Desktop and try again.');
  }
  if (!process.env.GITHUB_TOKEN?.trim()) {
    fail('GITHUB_TOKEN is empty. Copy .env.example to .env and set a GitHub token with read:packages.');
  }

  if (SKIP_FRONT_BUILD && existsSync(resolve(root, 'front-end', 'dist', 'index.html'))) {
    step('Skipping front-end build (using existing front-end/dist)');
  } else {
    step('Building front-end (front-end/dist)');
    if (!run(process.execPath, ['scripts/build-front-end-for-docker.mjs'])) {
      fail('Front-end build failed.');
    }
  }

  step('Building algorithm image (sensor-app_algorithm:latest)');
  if (!run('docker', ['compose', 'build', 'algorithm'])) {
    fail('Algorithm image build failed.');
  }

  if (dockerRunner) {
    // Containers of a previous RabbitMQ run would keep running (and using memory) otherwise.
    step('Docker runner: stopping RabbitMQ and the algorithm and demand workers if they are running');
    run('docker', ['compose', '--profile', 'rabbitmq', 'stop', 'rabbitmq', 'algorithm-worker', 'demand-worker']);
  }

  const services = dockerRunner
    ? 'MongoDB, back-end (Docker runner) and front-end'
    : `MongoDB, RabbitMQ, ${workers} algorithm worker(s), ${demandWorkers} demand worker(s), back-end and front-end`;
  step(observability
    ? `Building and starting ${services} and observability (Grafana)`
    : `Building and starting ${services} (observability off)`);
  const upOk = run('docker', [
    'compose', ...profiles, 'up', '-d', '--build',
    '--wait', '--wait-timeout', String(WAIT_TIMEOUT_SECONDS),
  ]);
  if (!upOk) {
    run('docker', ['compose', ...profiles, 'ps']);
    run('docker', ['compose', ...profiles, 'logs', '--tail', '40', 'back-end',
      ...(dockerRunner ? [] : ['rabbitmq', 'algorithm-worker', 'demand-worker'])]);
    fail('The stack did not become healthy. See the status and logs above.');
  }

  step('Checking front-end -> back-end -> MongoDB through nginx');
  if (!(await waitForProxy(`${frontendUrl}/api/v1/application-overview`))) {
    fail(`The front-end is up but ${frontendUrl}/api/ does not reach the back-end.`);
  }

  console.log(`
\x1b[32m✔ RouteWaste is running\x1b[0m

  \x1b[1mApplication:\x1b[0m  ${frontendUrl}
  API:          http://localhost:${backendPort}/api/v1/
  Swagger UI:   http://localhost:${backendPort}/swagger-ui.html
  MongoDB:      mongodb://localhost:${mongoPort}/db-application
${dockerRunner
    ? '  Algorithm:    Docker runner, one container per execution (npm start for the RabbitMQ workers)'
    : `  Algorithm:    RabbitMQ runner, ${workers} worker(s)
  Demand:       ${demandWorkers} demand prediction worker(s) (Python, population grid of Tenerife)
  RabbitMQ UI:  http://localhost:${rabbitManagementPort}  (user ${rabbitUser})`}
${observability
    ? `  Grafana:      http://localhost:${grafanaPort}/d/routewaste-algorithm  (algorithm execution times)`
    : '  Observability: off (npm run start:observability to enable it)'}

  Logs:  npm run logs
  Stop:  npm run stop
`);

  if (OPEN_BROWSER) {
    openInBrowser(frontendUrl);
  }
}

main().catch((error) => fail(error?.message ?? String(error)));
