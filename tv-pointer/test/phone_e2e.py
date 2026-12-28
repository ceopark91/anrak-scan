"""가상 폰 한 대에 두 앱을 다 깔고, 자이로 값을 넣어 포인터가 움직이는지 본다."""
import re, subprocess, sys, time
OUT, TV, PH = sys.argv[1], 'com.anrak.tvpointer.tv', 'com.anrak.tvpointer.phone'
def adb(*a, check=True, **k): return subprocess.run(['adb', *a], capture_output=True, text=True, check=check, **k).stdout
def shot(n):
    with open(f'{OUT}/{n}.png', 'wb') as f: subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, check=True)
def pointer():
    # 포인터 창의 위치
    m = re.search(r'Window #\d+ Window\{\S+ u0 ' + re.escape(TV) + r'\}.*?(?=Window #|\Z)', adb('shell', 'dumpsys', 'window', 'windows'), re.S)
    f = m and re.search(r'mAttrs=\{\((-?\d+),(-?\d+)\)', m.group(0)); return f and tuple(map(int, f.groups()))

adb('shell', 'am', 'start', '-n', TV + '/.MainActivity'); time.sleep(6)
code = re.search(r'name="code">(\d{6})<', adb('shell', 'run-as', TV, 'cat', 'shared_prefs/pairing.xml')).group(1)
adb('shell', 'settings', 'put', 'secure', 'enabled_accessibility_services', TV + '/' + TV + '.PointerService')
adb('shell', 'settings', 'put', 'secure', 'accessibility_enabled', '1')
xml = f'<map><string name="mode">wifi</string><string name="pad">MOTION</string><string name="host">127.0.0.1</string><string name="code">{code}</string></map>'
adb('shell', 'run-as', PH, 'mkdir', '-p', 'shared_prefs')
adb('shell', f"run-as {PH} sh -c 'cat > shared_prefs/remote.xml'", input=xml)
adb('emu', 'sensor', 'set', 'acceleration', '0:0:9.81')
adb('shell', 'am', 'start', '-n', PH + '/.MainActivity'); time.sleep(8)
shot('6_폰화면')
def spin(v, sec):
    adb('emu', 'sensor', 'set', 'gyroscope', v); time.sleep(sec); adb('emu', 'sensor', 'set', 'gyroscope', '0:0:0'); time.sleep(.5)
spin('0:0:-0.3', .3); a = pointer()
spin('0:0:-0.5', .4); b = pointer(); shot('7_폰_오른쪽으로')
spin('0.5:0:0', .4); c = pointer(); shot('8_폰_위로')
print('위치', a, b, c)
ok = a and b and c and b[0] > a[0] and c[1] < b[1]
if not ok:
    print(adb('shell', 'dumpsys', 'window', 'windows')[:6000]); print(adb('logcat', '-d', '-t', '200')); sys.exit('실패: 자이로로 포인터가 움직이지 않음')
print('폰 시험 통과')

# 블루투스로 쓸 때의 방향키 화면 (가상 기기에서는 연결까지는 안 된다)
for p in ('BLUETOOTH_CONNECT', 'BLUETOOTH_ADVERTISE'): adb('shell', 'pm', 'grant', PH, 'android.permission.' + p)
adb('shell', 'am', 'force-stop', PH)
adb('shell', f"run-as {PH} sh -c 'cat > shared_prefs/remote.xml'", input='<map><string name="mode">bt</string><string name="device">00:11:22:33:44:55</string></map>')
adb('shell', 'am', 'start', '-n', PH + '/.MainActivity'); time.sleep(4)
shot('9_블루투스_포인터')
adb('shell', 'uiautomator', 'dump', '/sdcard/w.xml')
x = adb('shell', 'cat', '/sdcard/w.xml')
m = re.search(r'text="방향키"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
if not m: print(adb('logcat', '-d', '-t', '200')); sys.exit('실패: 방향키 버튼이 없음 ' + x[:1500])
l, t, r, b = map(int, m.groups()); adb('shell', 'input', 'tap', str((l + r) // 2), str((t + b) // 2)); time.sleep(1)
shot('10_블루투스_방향키')
if 'FATAL EXCEPTION' in adb('logcat', '-d'): print(adb('logcat', '-d', '*:E')); sys.exit('실패: 앱이 꺼짐')

# 글자 입력 창 (와이파이로 연결된 상태)
adb('shell', 'am', 'force-stop', PH)
adb('shell', f"run-as {PH} sh -c 'cat > shared_prefs/remote.xml'", input=xml)
adb('shell', 'am', 'start', '-n', PH + '/.MainActivity'); time.sleep(4)
adb('shell', 'uiautomator', 'dump', '/sdcard/w.xml')
m = re.search(r'content-desc="글자 입력"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', adb('shell', 'cat', '/sdcard/w.xml'))
l, t, r, b = map(int, m.groups())
time.sleep(4)  # 좌표를 읽는 동안 꺼졌던 접근성 서비스가 다시 붙기를 기다린다
adb('shell', 'input', 'tap', str((l + r) // 2), str((t + b) // 2)); time.sleep(3)
shot('11_글자입력')
if 'FATAL EXCEPTION' in adb('logcat', '-d'): print(adb('logcat', '-d', '*:E')); sys.exit('실패: 앱이 꺼짐')

# 터치패드: 실제로 손가락을 밀고 톡 쳐 본다
adb('shell', 'am', 'force-stop', PH)
adb('shell', f"run-as {PH} sh -c 'cat > shared_prefs/remote.xml'", input=xml.replace('MOTION', 'TOUCH'))
adb('shell', 'am', 'start', '-n', PH + '/.MainActivity'); time.sleep(5)
def swipe(*v): adb('shell', 'input', 'swipe', *map(str, v)); time.sleep(.6); return pointer()
a = swipe(300, 1200, 330, 1200, 300)
b = swipe(300, 1200, 600, 1200, 300); c = swipe(400, 1500, 400, 1200, 300)
slow = swipe(400, 1200, 300, 1200, 1500)
shot('12_터치패드')
adb('shell', 'input', 'tap', '400', '1300'); time.sleep(.5); d = pointer()  # 톡 쳐도 포인터는 그대로
print('터치', a, b, c, d, slow)
if not (a and b and c and b[0] > a[0] and c[1] < b[1] and d == slow and slow[0] < c[0]): sys.exit('실패: 터치패드')
if 'FATAL EXCEPTION' in adb('logcat', '-d'): print(adb('logcat', '-d', '*:E')); sys.exit('실패: 앱이 꺼짐')
