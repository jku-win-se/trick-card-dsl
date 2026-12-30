#!/usr/bin/env node
import { spawn } from 'child_process';
import { existsSync, mkdirSync } from 'fs';
import { join, dirname } from 'path';
import { fileURLToPath } from 'url';

const __dirname = dirname(fileURLToPath(import.meta.url));
const ROOT_DIR = join(__dirname, '..');
const LIB_DIR = join(ROOT_DIR, 'lib');
const SRC_DIR = join(__dirname, 'src');
const BIN_DIR = join(__dirname, 'bin');

const PORT = process.env.PORT || '8765';

async function compile() {
  if (!existsSync(BIN_DIR)) {
    mkdirSync(BIN_DIR, { recursive: true });
  }

  console.log('Compiling TrickCardDSL Henshin UI Server sources...');
  const sep = process.platform === 'win32' ? ';' : ':';
  const classpath = join(LIB_DIR, '*') + sep + SRC_DIR;

  const javaFiles = [
    join(SRC_DIR, 'PhaseGate.java'),
    join(SRC_DIR, 'ActionFinder.java'),
    join(SRC_DIR, 'StateJson.java'),
    join(SRC_DIR, 'GameSession.java'),
    join(SRC_DIR, 'GameServer.java')
  ];

  const javac = spawn('javac', ['-cp', classpath, '-d', BIN_DIR, ...javaFiles], {
    cwd: ROOT_DIR,
    stdio: 'inherit'
  });

  return new Promise((resolve, reject) => {
    javac.on('close', (code) => {
      if (code === 0) {
        console.log('Java compilation successful.');
        resolve();
      } else {
        reject(new Error(`javac failed with exit code ${code}`));
      }
    });
  });
}

async function startServer() {
  const sep = process.platform === 'win32' ? ';' : ':';
  const classpath = join(LIB_DIR, '*') + sep + BIN_DIR;

  console.log(`Starting GameServer on port ${PORT}...`);
  const java = spawn('java', ['-cp', classpath, 'GameServer', PORT], {
    cwd: ROOT_DIR,
    stdio: 'inherit'
  });

  process.on('SIGINT', () => {
    console.log('\nShutting down GameServer...');
    java.kill('SIGINT');
    process.exit(0);
  });

  process.on('SIGTERM', () => {
    java.kill('SIGTERM');
    process.exit(0);
  });
}

try {
  await compile();
  await startServer();
} catch (err) {
  console.error('Error launching Henshin Game UI:', err.message);
  process.exit(1);
}
