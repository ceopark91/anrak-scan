package com.anrak.tvpointer.phone;

/**
 * 글자를 키보드 누름(HID 코드)으로 바꾼다. 한글은 두벌식 자판 순서로 풀어 보내므로
 * 티비 키보드가 한글일 때 조합된다(영문이면 'dkssud'처럼 나온다).
 */
final class KeyText {
    static final int SHIFT = 0x02, RIGHT_ALT = 0x40;
    static final int ENTER = 0x28, BACKSPACE = 0x2A;

    private static final String[] FIRST = "r R s e E f a q Q t T d w W c z x v g".split(" ");
    private static final String[] VOWEL = "k o i O j p u P h hk ho hl y n nj np nl b m ml l".split(" ");
    private static final String[] LAST = " r R rt s sw sg e f fr fa fq ft fx fv fg a q qt t T d w c z x v g".split(" ", -1);
    /** ㄱ(U+3131)부터 ㅎ까지 낱자. 뒤로는 VOWEL 순서와 같다. */
    private static final String[] LETTER = "r R rt s sw sg e E f fr fa fq ft fx fv fg a q Q qt t T d w W c z x v g".split(" ");
    private static final String PLAIN = "-=[]\\\0;'`,./", SHIFTED = "_+{}|\0:\"~<>?", DIGIT = "!@#$%^&*()";

    /** 한글을 두벌식 영문 자리로 푼다. 다른 글자는 그대로 둔다. */
    static String qwerty(String text) {
        StringBuilder b = new StringBuilder();
        for (char c : java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC).toCharArray()) {
            if (c >= 0xAC00 && c <= 0xD7A3) {
                int n = c - 0xAC00;
                b.append(FIRST[n / 588]).append(VOWEL[n % 588 / 28]).append(LAST[n % 28]);
            } else if (c >= 0x3131 && c <= 0x314E) b.append(LETTER[c - 0x3131]);
            else if (c >= 0x314F && c <= 0x3163) b.append(VOWEL[c - 0x314F]);
            else b.append(c);
        }
        return b.toString();
    }

    /** 위 8비트는 Shift 같은 조합키, 아래 8비트는 키 코드. 자판에 없는 글자는 -1. */
    static int key(char c) {
        if (c >= 'a' && c <= 'z') return 0x04 + c - 'a';
        if (c >= 'A' && c <= 'Z') return SHIFT << 8 | 0x04 + c - 'A';
        if (c >= '1' && c <= '9') return 0x1E + c - '1';
        if (c == '0') return 0x27;
        if (c == ' ') return 0x2C;
        if (c == '\n') return ENTER;
        if (c == 0) return -1;
        int i = DIGIT.indexOf(c);
        if (i >= 0) return SHIFT << 8 | 0x1E + i;
        i = PLAIN.indexOf(c);
        if (i >= 0) return 0x2D + i;
        i = SHIFTED.indexOf(c);
        return i >= 0 ? SHIFT << 8 | 0x2D + i : -1;
    }
}
