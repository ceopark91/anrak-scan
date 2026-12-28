"""아이폰 앱 연결 확인용 가짜 티비. 사용: fake_tv.py 번호"""
import socket, sys
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind(('127.0.0.1', 45671)); s.settimeout(400)
first = True
try:
    while True:
        d, a = s.recvfrom(4096); f = d.decode().split('|')
        ok = f[0] == 'TVP1' and f[1] == sys.argv[1]
        if ok and first: print('아이폰 앱 연결 확인', f[4], flush=True); first = False
        s.sendto(f'TVP1|{"ok" if ok else "no"}|{f[3]}|MIBOX3'.encode(), a)
except socket.timeout: pass
