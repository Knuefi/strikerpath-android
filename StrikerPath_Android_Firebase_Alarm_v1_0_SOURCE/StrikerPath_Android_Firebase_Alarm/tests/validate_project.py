"""Offline source-level sanity checks; not an Android SDK compilation or device test."""
from pathlib import Path
import xml.etree.ElementTree as ET
import re
root=Path(__file__).resolve().parents[1]
code=root/'app/src/main/java/com/strikerpath/timer'
files={p.name:p.read_text('utf-8') for p in code.glob('*.java')}
assert len(files)==10, f'Unexpected source count {len(files)}'
assert set(files)=={'AlarmReceiver.java','AlarmScheduler.java','AlertActivity.java','BootReceiver.java','FirebaseGateway.java','FirebaseLive.java','LocalStore.java','MainActivity.java','TimerModel.java','TimerService.java'}
assert 'SPREM4|' in files['TimerModel.java']
assert 'String[] BASE = {"q1","r1","r2","r3","r4","r5","b1","b2"}' in files['TimerModel.java']
assert 'new String[24]' in files['TimerModel.java'] and 'new String[15]' in files['TimerModel.java']
assert 'optJSONArray("z")' in files['TimerModel.java']
assert 'currentDocument.updateTime' in files['FirebaseGateway.java']
assert 'AndroidKeyStore' in files['LocalStore.java']
assert 'setExactAndAllowWhileIdle' in files['AlarmScheduler.java']
assert 'setChronometerCountDown(true)' in files['TimerService.java']
assert 'addSnapshotListener' in files['TimerService.java']
assert 'FirebaseApp.initializeApp' in files['FirebaseLive.java']
assert 'setFullScreenIntent(full,true)' in files['AlarmReceiver.java']
assert 'SCHEDULE_EXACT_ALARM' in files['MainActivity.java']
assert 'setShowWhenLocked(true)' in files['AlertActivity.java']
assert 'POST_NOTIFICATIONS' in files['MainActivity.java']
assert not any('tk_' in src for src in files.values()), 'No ntfy secrets in native app'
manifest=ET.parse(root/'app/src/main/AndroidManifest.xml').getroot()
perms={v for e in manifest.findall('uses-permission') for v in e.attrib.values()}
for p in ('android.permission.SCHEDULE_EXACT_ALARM','android.permission.POST_NOTIFICATIONS','android.permission.VIBRATE','android.permission.FOREGROUND_SERVICE_SPECIAL_USE'):
    assert p in perms, p
assert 'gradle-version' in (root/'.github/workflows/build-apk.yml').read_text('utf-8')
print('PASS: Android project/manifest/source wiring checks')
