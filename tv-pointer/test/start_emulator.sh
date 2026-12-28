# 사용: source start_emulator.sh 이미지 기기   (깃허브 리눅스 러너용)
set -eo pipefail
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
(yes || true) | sdkmanager --install emulator platform-tools "$1" | tail -2
echo no | avdmanager create avd -n t -k "$1" -d "$2"
emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >emu_t.log 2>&1 &
timeout 300 bash -c 'adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 3; done' || { tail -40 emu_t.log; exit 1; }
sleep 15
