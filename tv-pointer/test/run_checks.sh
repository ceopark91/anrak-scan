#!/bin/bash
# 안드로이드 없이 돌리는 계산·통신 규칙 확인
set -e
cd "$(dirname "$0")"
out=$(mktemp -d)
javac -encoding UTF-8 -d "$out" ../android/tv/src/main/java/com/anrak/tvpointer/tv/Protocol.java tv/ProtocolCheck.java \
    ../android/phone/src/main/java/com/anrak/tvpointer/phone/PointerMath.java ../android/phone/src/main/java/com/anrak/tvpointer/phone/MouseCurve.java phone/PointerMathCheck.java \
    ../android/phone/src/main/java/com/anrak/tvpointer/phone/KeyText.java phone/KeyTextCheck.java \
    ../android/phone/src/main/java/com/anrak/tvpointer/phone/TouchMath.java phone/TouchMathCheck.java
java -cp "$out" com.anrak.tvpointer.tv.ProtocolCheck
java -cp "$out" com.anrak.tvpointer.phone.PointerMathCheck
java -cp "$out" com.anrak.tvpointer.phone.KeyTextCheck
java -cp "$out" com.anrak.tvpointer.phone.TouchMathCheck
