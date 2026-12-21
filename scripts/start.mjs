// One-command launcher for the full RouteWaste stack in Docker.
//
//   npm start               build everything, start the containers, print (and open) the URL
//   npm start -- --no-open  same, without opening the browser
//   npm start -- --skip-front-build   reuse the existing front-end/dist
//   npm start -- --observability      also start Grafana/otel-lgtm and attach the OpenTelemetry
//                                     agent to the back-end (same as `npm run start:observability`
//                                     or OBSERVABILITY=true in .env). Off by default.
//
// Stack (docker compose profile "full"): mongodb -> back-end -> front-end (nginx, proxies /api/).
// With --observability, also profile "observability": otel-lgtm (Grafana + OpenTelemetry).
// The back-end runs the algorithm image (sensor-app_algorithm:latest) through the host Docker socket.

import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const args = new Set(process.argv.slice(2));
const OPEN_BROWSER = !args.has('--no-open');
const SKIP_FRONT_BUILD = args.has('--skip-front-build');
const OTEL_JAVA_AGENT_OPTIONS = '-javaagent:/otel/opentelemetry-javaagent.jar';
const WAIT_TIMEOUT_SECONDS = 300;
const PROXY_CHECK_ATTEMPTS = 30;
const PROXY_CHECK_DELAY_MS = 2000;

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
  const observability = args.has('--observability')
    || String(process.env.OBSERVABILITY || '').trim().toLowerCase() === 'true';
  // The back-end only gets the OpenTelemetry agent when observability is requested.
  process.env.OTEL_JAVA_AGENT_OPTIONS = observability ? OTEL_JAVA_AGENT_OPTIONS : '';
  const profiles = observability
    ? ['--profile', 'full', '--profile', 'observability']
    : ['--profile', 'full'];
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

  step(observability
    ? 'Building and starting MongoDB, back-end, front-end and observability (Grafana)'
    : 'Building and starting MongoDB, back-end and front-end (observability off)');
  const upOk = run('docker', [
    'compose', ...profiles, 'up', '-d', '--build',
    '--wait', '--wait-timeout', String(WAIT_TIMEOUT_SECONDS),
  ]);
  if (!upOk) {
    run('docker', ['compose', ...profiles, 'ps']);
    run('docker', ['compose', ...profiles, 'logs', '--tail', '40', 'back-end']);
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
