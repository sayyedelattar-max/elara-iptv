// Turns the project that `tauri android init` generates into an Android TV app.
// Run from the repo root after `tauri android init`. Safe to run twice.
//
//   node android/patch-android-project.mjs

import { readFileSync, writeFileSync, mkdirSync, copyFileSync, existsSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const proj = join(here, '..', 'src-tauri', 'gen', 'android', 'app', 'src', 'main');
if (!existsSync(proj)) {
  console.error('No generated Android project. Run `tauri android init` first.');
  process.exit(1);
}

function edit(file, fn) {
  const before = readFileSync(file, 'utf8');
  const after = fn(before);
  if (after === before) return;
  writeFileSync(file, after);
}
function must(s, needle, what) {
  if (!s.includes(needle)) throw new Error(`template changed: could not find ${what}`);
}

// ---- resources
mkdirSync(join(proj, 'res', 'drawable-xhdpi'), { recursive: true });
mkdirSync(join(proj, 'res', 'xml'), { recursive: true });
copyFileSync(join(here, 'res', 'tv_banner.png'), join(proj, 'res', 'drawable-xhdpi', 'tv_banner.png'));
copyFileSync(join(here, 'network_security_config.xml'), join(proj, 'res', 'xml', 'network_security_config.xml'));

// ---- manifest
edit(join(proj, 'AndroidManifest.xml'), (m) => {
  must(m, 'LEANBACK_LAUNCHER', 'the leanback launcher category');
  must(m, '<application', '<application>');
  must(m, 'android:name=".MainActivity"', 'MainActivity');

  // a TV has no touch screen: without this some stores and installers refuse the app
  if (!m.includes('android.hardware.touchscreen')) {
    m = m.replace('<uses-feature android:name="android.software.leanback"', '<uses-feature android:name="android.hardware.touchscreen" android:required="false" />\n    <uses-feature android:name="android.software.leanback"');
  }
  if (!m.includes('android.hardware.faketouch')) {
    m = m.replace('<uses-feature android:name="android.hardware.touchscreen"', '<uses-feature android:name="android.hardware.faketouch" android:required="false" />\n    <uses-feature android:name="android.hardware.touchscreen"');
  }

  // application: banner on the TV home screen, no cloud backup of saved passwords, loopback-only cleartext
  m = m.replace(/\s*android:usesCleartextTraffic="[^"]*"/, '');
  if (!m.includes('android:networkSecurityConfig')) {
    m = m.replace('<application', '<application\n        android:banner="@drawable/tv_banner"\n        android:allowBackup="false"\n        android:fullBackupContent="false"\n        android:dataExtractionRules="@xml/data_extraction_rules"\n        android:networkSecurityConfig="@xml/network_security_config"');
  }

  // activity: always landscape, with the banner too
  if (!m.includes('android:screenOrientation')) {
    m = m.replace('android:name=".MainActivity"', 'android:name=".MainActivity"\n            android:screenOrientation="sensorLandscape"\n            android:banner="@drawable/tv_banner"');
  }
  return m;
});

// Android 12+ reads this instead of allowBackup: keep everything out of backups and device transfers.
writeFileSync(
  join(proj, 'res', 'xml', 'data_extraction_rules.xml'),
  `<?xml version="1.0" encoding="utf-8"?>
<data-extraction-rules>
    <cloud-backup><exclude domain="root" /><exclude domain="file" /><exclude domain="database" /><exclude domain="sharedpref" /></cloud-backup>
    <device-transfer><exclude domain="root" /><exclude domain="file" /><exclude domain="database" /><exclude domain="sharedpref" /></device-transfer>
</data-extraction-rules>
`,
);

// ---- theme: dark window background so there is no white flash before the page paints
for (const dir of ['values', 'values-night']) {
  const f = join(proj, 'res', dir, 'themes.xml');
  if (!existsSync(f)) continue;
  edit(f, (x) => {
    if (x.includes('android:windowBackground')) return x;
    must(x, '</style>', 'theme </style>');
    return x.replace('</style>', '    <item name="android:windowBackground">#0E0F11</item>\n    </style>');
  });
}

// ---- activity: keep the screen on while the app is in front (a TV must not dim during a long match)
edit(join(proj, 'java', 'app', 'tally', 'player', 'MainActivity.kt'), (k) => {
  if (k.includes('FLAG_KEEP_SCREEN_ON')) return k;
  must(k, 'super.onCreate(savedInstanceState)', 'onCreate');
  k = k.replace('import android.os.Bundle', 'import android.os.Bundle\nimport android.view.WindowManager');
  return k.replace('super.onCreate(savedInstanceState)', 'super.onCreate(savedInstanceState)\n    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)');
});

console.log('Android TV patch applied.');
