package com.anrak.tvpointer.phone;

/** 티비로 보내는 길. 와이파이와 블루투스 두 가지가 있다. */
interface Remote {
    interface Listener { void status(String text, boolean connected); }

    void move(float dx, float dy);
    /** 명령 글자는 티비 앱 Protocol과 같다. 블루투스는 방향키(U,D,L,R), 확인(O), 확인 길게(P), 끌기 시작·끝(m1, m0)도 받는다. */
    void send(String cmd, String arg);
    void close();
}
