import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const script = path.join(os.homedir(), 'Code/personal/TechFernandesLTDA/mobile-tools/bin/store-intel.mjs');
if (!fs.existsSync(script)) {
  console.error(`Script store-intel não encontrado em: ${script}`);
  process.exit(1);
}

const res = spawnSync(process.execPath, [script, 'futeba', ...process.argv.slice(2)], { stdio: 'inherit' });
process.exit(res.status ?? 1);
