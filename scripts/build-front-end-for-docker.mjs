import { execSync } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

// Builds front-end/dist on the host so Dockerfile.dist can package it with nginx.
// `npm install` only runs when node_modules is missing (or FORCE_FRONT_END_INSTALL=1):
// re-downloading @ull-tfg/ull-tfg-typescript from GitHub Packages currently fails
// with "409 Package file checksum mismatch".

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const envPath = resolve(root, '.env');
const frontEndDir = resolve(root, 'front-end');
const nodeModulesDir = resolve(frontEndDir, 'node_modules', '@ull-tfg');

function readGithubToken() {
  let token = process.env.GITHUB_TOKEN?.trim();
  if (token) {
    return token;
  }

  try {
    const env = readFileSync(envPath, 'utf8');
    const match = env.match(/^GITHUB_TOKEN=(.+)$/m);
    token = match?.[1]?.trim();
  } catch {
    // .env missing
  }

  if (!token) {
    throw new Error(
      'Set GITHUB_TOKEN in .env (copy .env.example). Required for @ull-tfg npm packages.',
    );
  }

  return token;
}

const mustInstall = !existsSync(nodeModulesDir) || process.env.FORCE_FRONT_END_INSTALL === '1';

if (mustInstall) {
  const token = readGithubToken();
  writeFileSync(
    resolve(frontEndDir, '.npmrc'),
    `@ull-tfg:registry=https://npm.pkg.github.com/\n//npm.pkg.github.com/:_authToken=${token}\n`,
  );
  try {
    execSync('npm install', { cwd: frontEndDir, stdio: 'inherit' });
  } catch (error) {
    console.error(
      '\nnpm install failed. If the error is "409 ... checksum mismatch", the @ull-tfg package\n' +
        'published on GitHub Packages is broken: copy a working front-end/node_modules/@ull-tfg\n' +
        'from another machine or ask for the package to be republished.\n',
    );
    throw error;
  }
} else {
  console.log('front-end/node_modules already present, skipping npm install.');
}

execSync('npm run build', { cwd: frontEndDir, stdio: 'inherit' });

console.log('Front-end built in front-end/dist');
