# 사용: source start_emulator.sh 이미지 기기   (깃허브 리눅스 러너용)
set -eo pipefail
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
# avdmanager와 emulator가 서로 다른 폴더를 보는 일을 막는다.
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
(yes || true) | sdkmanager --install emulator platform-tools "$1" >/dev/null
echo no | avdmanager create avd -n t -k "$1" -d "$2"
emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >emu_t.log 2>&1 &
EMU=$!
ready() { [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
for i in $(seq 100); do
  ready && break
  kill -0 $EMU 2>/dev/null || { echo "가상 기기가 꺼짐"; cat emu_t.log; exit 1; }
  [ $i = 100 ] && { tail -40 emu_t.log; exit 1; }
  sleep 3
done
sleep 15
