"""가상 안드로이드 티비에서 실제로 움직이고 눌러 본다. 사용: tv_e2e.py 결과폴더"""
import re, socket, subprocess, sys, time
OUT, PKG = sys.argv[1], 'com.anrak.tvpointer.tv'

def adb(*a, check=True):
    return subprocess.run(['adb', *a], capture_output=True, text=True, check=check).stdout
def shot(n):
    with open(f'{OUT}/{n}.png', 'wb') as f: subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, check=True)
def wait(what, fn, sec=40):
    end = time.time() + sec
    while time.time() < end:
        v = fn()
        if v: return v
        time.sleep(1)
    shot('fail'); print('맨 위:', top(), re.findall(r'.*(?:ResumedActivity|mFocusedApp|Hist #).*', adb('shell', 'dumpsys', 'activity', 'activities'))); print(adb('logcat', '-d', '-t', '120')); sys.exit('실패: ' + what)
def top():
    m = re.search(r'mResumedActivity.*? (\S+/\S+)', adb('shell', 'dumpsys', 'activity', 'activities')); return m.group(1) if m else ''
def button():
    adb('shell', 'uiautomator', 'dump', '/sdcard/w.xml', check=False)
    m = re.search(r'text="접근성 설정 열기"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', adb('shell', 'cat', '/sdcard/w.xml', check=False))
    return m and [int(v) for v in m.groups()]

# 처음 설정을 마친 티비로 만든다. 안 그러면 홈 버튼이 막혀 있다.
adb('shell', 'settings', 'put', 'global', 'device_provisioned', '1')
adb('shell', 'settings', 'put', 'secure', 'user_setup_complete', '1')
adb('shell', 'am', 'start', '-n', PKG + '/.MainActivity')
box = wait('앱 화면', button)
code = re.search(r'name="code">(\d{6})<', adb('shell', 'run-as', PKG, 'cat', 'shared_prefs/pairing.xml')).group(1)
# uiautomator가 접근성 서비스를 잠시 끄므로 좌표를 읽은 뒤에 켠다.
adb('shell', 'settings', 'put', 'secure', 'enabled_accessibility_services', PKG + '/' + PKG + '.PointerService')
adb('shell', 'settings', 'put', 'secure', 'accessibility_enabled', '1')
adb('emu', 'redir', 'add', 'udp:45671:45671')
w, h = map(int, re.search(r'(\d+)x(\d+)', adb('shell', 'wm', 'size')).groups())

s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.settimeout(1)
seq, cx, cy = 0, 0.0, 0.0
def raw(cmd, args='', c=code):
    global seq
    seq += 1; s.sendto(f'TVP1|{c}|e2e|{seq}|{cmd}|{args}'.encode(), ('127.0.0.1', 45671)); return seq
def ask(cmd, args='', c=code):
    raw(cmd, args, c)
    try: return s.recv(999).decode()
    except socket.timeout: return ''
def move(px, py):
    global cx, cy
    for _ in range(20):
        cx += px / w / 20; cy += py / w / 20; raw('m', f'{cx:.5f}|{cy:.5f}'); time.sleep(.016)

print('연결:', wait('서비스 응답', lambda: ask('p')))
assert '|no|' in ask('p', c='000000' if code != '000000' else '111111')
raw('m', '0|0'); ask('z'); time.sleep(1); shot('1_가운데')
move((box[0] + box[2]) / 2 - w / 2, (box[1] + box[3]) / 2 - h / 2); time.sleep(1); shot('2_버튼위로이동')
before = top(); print('누르기 전:', before); assert PKG in before
ask('c'); print('누른 뒤:', wait('설정 화면이 열려야 함', lambda: PKG not in top() and top())); time.sleep(2); shot('3_누른뒤_설정열림')
ask('b'); wait('뒤로', lambda: PKG in top()); print('뒤로 OK')
ask('h'); print('홈:', wait('홈', lambda: PKG not in top() and top())); time.sleep(2)
move(-200, 100); shot('4_홈')
for d in 'DURL': ask('s', d); time.sleep(.5)
ask('u'); time.sleep(1); shot('5_음량')
assert '|ok|' in ask('p'); print('티비 시험 통과')
