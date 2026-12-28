package com.anrak.tvpointer.phone;

public class KeyTextCheck {
    static void eq(Object want, Object got) { if (!want.equals(got)) throw new AssertionError("기대 " + want + " / 실제 " + got); }

    public static void main(String[] a) {
        eq("dkssudgktpdy", KeyText.qwerty("안녕하세요"));
        eq("Rhc qkfRk ekfr", KeyText.qwerty("꽃 발까 닭"));
        eq("dnpfzja rhksckd", KeyText.qwerty("웰컴 관창"));
        eq("zz dbxbqm TV2", KeyText.qwerty("ㅋㅋ 유튜브 TV2"));
        eq("ghkrdls", KeyText.qwerty("확인"));
        eq("k", KeyText.qwerty("ㅏ")); eq("l", KeyText.qwerty("ㅣ")); eq("g", KeyText.qwerty("ㅎ"));
        eq(0x04, KeyText.key('a')); eq(0x21D, KeyText.key('Z')); eq(0x27, KeyText.key('0')); eq(0x21F, KeyText.key('@'));
        eq(0x37, KeyText.key('.')); eq(0x38, KeyText.key('/')); eq(0x33, KeyText.key(';')); eq(0x34, KeyText.key('\''));
        eq(0x36, KeyText.key(',')); eq(0x35, KeyText.key('`')); eq(0x2D, KeyText.key('-')); eq(0x22D, KeyText.key('_'));
        eq(0x238, KeyText.key('?')); eq(0x233, KeyText.key(':')); eq(0x31, KeyText.key('\\'));
        eq(-1, KeyText.key('漢'));
        System.out.println("KeyText OK");
    }
}
