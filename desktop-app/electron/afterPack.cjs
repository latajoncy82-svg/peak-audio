const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

function findRceditX64() {
  const localAppData = process.env.LOCALAPPDATA;
  if (!localAppData) return null;
  const cacheDir = path.join(localAppData, 'electron-builder', 'Cache', 'winCodeSign');
  if (!fs.existsSync(cacheDir)) return null;
  const entries = fs.readdirSync(cacheDir, { withFileTypes: true });
  for (const entry of entries) {
    if (!entry.isDirectory()) continue;
    const candidate = path.join(cacheDir, entry.name, 'rcedit-x64.exe');
    if (fs.existsSync(candidate)) return candidate;
  }
  return null;
}

exports.default = async function afterPack(context) {
  if (context.electronPlatformName !== 'win32') return;
  const exePath = path.join(context.appOutDir, 'Peak Audio.exe');
  if (!fs.existsSync(exePath)) {
    console.warn(`[afterPack] Peak Audio.exe not found at ${exePath}`);
    return;
  }
  const rceditPath = findRceditX64();
  if (!rceditPath) {
    console.warn('[afterPack] rcedit-x64.exe not found in electron-builder winCodeSign cache; skipping PE metadata branding.');
    return;
  }
  const icoPath = path.join(__dirname, '..', 'assets', 'icon.ico');
  const version = context.packager?.appInfo?.version || '2.0.1';
  const versionQuad = `${version}.0`.split('.').slice(0, 4).join('.');
  const args = [
    exePath,
    '--set-version-string', 'ProductName', 'Peak Audio',
    '--set-version-string', 'FileDescription', 'Peak Audio — Offline Music & Cloud Sync',
    '--set-version-string', 'CompanyName', 'PEAK LABS',
    '--set-version-string', 'OriginalFilename', 'Peak Audio.exe',
    '--set-file-version', versionQuad,
    '--set-product-version', versionQuad,
  ];
  if (fs.existsSync(icoPath)) {
    args.push('--set-icon', icoPath);
  }
  execFileSync(rceditPath, args, { stdio: 'inherit' });
};
