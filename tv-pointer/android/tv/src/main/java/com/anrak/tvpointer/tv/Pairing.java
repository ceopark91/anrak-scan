package com.anrak.tvpointer.tv;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;
import java.util.Locale;

/** 폰에 한 번 입력하는 여섯 자리 연결 번호. */
final class Pairing {
    static synchronized String code(Context c) {
        SharedPreferences p = c.getSharedPreferences("pairing", Context.MODE_PRIVATE);
        String code = p.getString("code", null);
        if (code == null) {
            code = String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1_000_000));
            p.edit().putString("code", code).commit();
        }
        return code;
    }
}
