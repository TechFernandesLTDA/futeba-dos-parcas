#!/usr/bin/env node
'use strict';

/**
 * Valida o changelog pt-BR obrigatório para publicação na Google Play e,
 * opcionalmente, gera `whatsnew-pt-BR` para a action `r0adkll/upload-google-play`.
 *
 * Fonte única: `fastlane/metadata/android/pt-BR/changelogs/<versionCode>.txt`.
 *
 * Uso:
 *   node scripts/ci/validate-play-changelog.js
 *   node scripts/ci/validate-play-changelog.js --version-code 121
 *   node scripts/ci/validate-play-changelog.js --prepare-whatsnew "$RUNNER_TEMP/play-whatsnew"
 */

const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');
const DEFAULT_CHANGELOG_DIR = path.join(ROOT, 'fastlane/metadata/android/pt-BR/changelogs');
const DEFAULT_VERSIONS_PATH = path.join(ROOT, 'versions.json');
const PLAY_CHANGELOG_MAX_LENGTH = 500;
const FORBIDDEN_VOCAB_PATTERN = /\bIA\b/;
const FORBIDDEN_MARKUP_PATTERN = /`/;

function parseArgs(argv) {
  const opts = {
    versionCode: '',
    changelogDir: DEFAULT_CHANGELOG_DIR,
    versionsPath: DEFAULT_VERSIONS_PATH,
    prepareWhatsNewDir: '',
  };
  for (let i = 0; i < argv.length; i += 1) {
    const key = argv[i];
    const value = argv[i + 1];
    if (key === '--version-code') {
      opts.versionCode = String(value || '');
      i += 1;
    } else if (key === '--changelog-dir') {
      opts.changelogDir = path.resolve(String(value || ''));
      i += 1;
    } else if (key === '--versions-file') {
      opts.versionsPath = path.resolve(String(value || ''));
      i += 1;
    } else if (key === '--prepare-whatsnew') {
      opts.prepareWhatsNewDir = path.resolve(String(value || ''));
      i += 1;
    } else {
      throw new Error(`Argumento desconhecido: ${key}`);
    }
  }
  return opts;
}

function readAndroidBuildNumber(versionsPath = DEFAULT_VERSIONS_PATH) {
  if (!fs.existsSync(versionsPath)) {
    throw new Error(`versions.json não encontrado em ${versionsPath}`);
  }
  const versions = JSON.parse(fs.readFileSync(versionsPath, 'utf8'));
  const buildNumber = versions && versions.android && versions.android.buildNumber;
  if (!Number.isInteger(buildNumber) || buildNumber <= 0) {
    throw new Error(`android.buildNumber inválido em ${versionsPath}: ${String(buildNumber)}`);
  }
  return buildNumber;
}

function resolveChangelogPath(versionCode, changelogDir = DEFAULT_CHANGELOG_DIR) {
  const normalized = String(versionCode || '').trim();
  if (!/^\d+$/.test(normalized)) {
    throw new Error(`versionCode inválido para changelog Play: "${normalized}"`);
  }
  return path.join(changelogDir, `${normalized}.txt`);
}

function validateChangelogText(rawText, sourceLabel = 'changelog') {
  if (typeof rawText !== 'string') {
    throw new Error(`${sourceLabel}: conteúdo inválido`);
  }
  const text = rawText.replace(/\r\n/g, '\n').trim();
  if (!text) {
    throw new Error(`${sourceLabel}: changelog pt-BR está vazio`);
  }
  const length = Array.from(text).length;
  if (length > PLAY_CHANGELOG_MAX_LENGTH) {
    throw new Error(
      `${sourceLabel}: changelog pt-BR excede ${PLAY_CHANGELOG_MAX_LENGTH} caracteres (${length})`
    );
  }
  if (FORBIDDEN_VOCAB_PATTERN.test(text)) {
    throw new Error(`${sourceLabel}: changelog pt-BR contém termo proibido ("IA")`);
  }
  if (FORBIDDEN_MARKUP_PATTERN.test(text)) {
    throw new Error(`${sourceLabel}: changelog pt-BR não deve conter crases de código`);
  }
  return text;
}

function validateAndPreparePlayChangelog(options = {}) {
  const versionsPath = options.versionsPath || DEFAULT_VERSIONS_PATH;
  const changelogDir = options.changelogDir || DEFAULT_CHANGELOG_DIR;
  const versionCode = options.versionCode
    ? String(options.versionCode).trim()
    : String(readAndroidBuildNumber(versionsPath));
  const changelogPath = resolveChangelogPath(versionCode, changelogDir);

  if (!fs.existsSync(changelogPath)) {
    throw new Error(
      `Changelog pt-BR ausente para versionCode ${versionCode}: esperado em ${changelogPath}`
    );
  }

  const rawText = fs.readFileSync(changelogPath, 'utf8');
  const text = validateChangelogText(rawText, changelogPath);

  let whatsNewPath = null;
  if (options.prepareWhatsNewDir) {
    fs.mkdirSync(options.prepareWhatsNewDir, { recursive: true });
    whatsNewPath = path.join(options.prepareWhatsNewDir, 'whatsnew-pt-BR');
    fs.writeFileSync(whatsNewPath, `${text}\n`, 'utf8');
  }

  return {
    versionCode: Number(versionCode),
    changelogPath,
    whatsNewPath,
    text,
    length: Array.from(text).length,
  };
}

function main() {
  const opts = parseArgs(process.argv.slice(2));
  const result = validateAndPreparePlayChangelog(opts);
  console.log(
    `OK changelog Play pt-BR vc=${result.versionCode} (${result.length}/${PLAY_CHANGELOG_MAX_LENGTH} chars): ${result.changelogPath}`
  );
  if (result.whatsNewPath) {
    console.log(`OK whatsnew gerado: ${result.whatsNewPath}`);
  }
}

if (require.main === module) {
  try {
    main();
  } catch (err) {
    console.error(`erro: ${err.message || err}`);
    process.exit(1);
  }
}

module.exports = {
  PLAY_CHANGELOG_MAX_LENGTH,
  parseArgs,
  readAndroidBuildNumber,
  resolveChangelogPath,
  validateChangelogText,
  validateAndPreparePlayChangelog,
};
