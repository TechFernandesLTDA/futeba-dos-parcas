'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {
  PLAY_CHANGELOG_MAX_LENGTH,
  validateChangelogText,
  validateAndPreparePlayChangelog,
} = require('./validate-play-changelog');

test('validateChangelogText aceita texto pt-BR válido dentro de 500 caracteres', () => {
  const text = validateChangelogText('  Melhorias na pelada.\n- Novo feedback tátil.  ', 'test.txt');
  assert.equal(text, 'Melhorias na pelada.\n- Novo feedback tátil.');
  assert.equal(Array.from('a'.repeat(PLAY_CHANGELOG_MAX_LENGTH)).length, 500);
  assert.equal(validateChangelogText('a'.repeat(PLAY_CHANGELOG_MAX_LENGTH), 'ok.txt').length, 500);
});

test('validateChangelogText rejeita vazio, >500 chars, IA e crases', () => {
  assert.throws(() => validateChangelogText('', 'vazio.txt'), /vazio/);
  assert.throws(() => validateChangelogText('   \n\t  ', 'espacos.txt'), /vazio/);
  assert.throws(() => validateChangelogText('a'.repeat(501), 'longo.txt'), /excede 500/);
  assert.throws(() => validateChangelogText('Sorteio com IA para equilibrar times', 'ia.txt'), /proibido/);
  assert.throws(() => validateChangelogText('Correção em `LiveGameScreen`', 'md.txt'), /crases/);
});

test('validateAndPreparePlayChangelog falha se arquivo não existe e gera whatsnew-pt-BR quando válido', () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'play-changelog-'));
  try {
    const changelogDir = path.join(tmpDir, 'changelogs');
    const whatsNewDir = path.join(tmpDir, 'whatsnew');
    const versionsPath = path.join(tmpDir, 'versions.json');
    fs.mkdirSync(changelogDir, { recursive: true });
    fs.writeFileSync(versionsPath, JSON.stringify({ android: { version: '1.60.0', buildNumber: 121 } }));

    assert.throws(
      () => validateAndPreparePlayChangelog({ versionsPath, changelogDir }),
      /ausente para versionCode 121/
    );

    const content = 'Novidades da 1.60.0:\n- Feedback tátil nos gols e no fim de tempo.';
    fs.writeFileSync(path.join(changelogDir, '121.txt'), content, 'utf8');

    const result = validateAndPreparePlayChangelog({
      versionsPath,
      changelogDir,
      prepareWhatsNewDir: whatsNewDir,
    });
    assert.equal(result.versionCode, 121);
    assert.equal(result.text, content);
    assert.equal(fs.readFileSync(path.join(whatsNewDir, 'whatsnew-pt-BR'), 'utf8'), `${content}\n`);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test('changelog real do versionCode atual no repositório é válido', () => {
  const result = validateAndPreparePlayChangelog();
  assert.ok(result.length > 0 && result.length <= PLAY_CHANGELOG_MAX_LENGTH);
});
