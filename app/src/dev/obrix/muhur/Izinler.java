package dev.obrix.muhur;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import java.util.ArrayList;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Izinler {
    private Izinler() {
    }

    public static boolean var_(Context context, String str) {
        return context.checkSelfPermission(str) == 0;
    }

    public static boolean mikrofonVar(Context context) {
        return var_(context, "android.permission.RECORD_AUDIO");
    }

    public static boolean kameraVar(Context context) {
        return var_(context, "android.permission.CAMERA");
    }

    public static void mikrofonIste(Activity activity, int i) {
        if (mikrofonVar(activity)) {
            return;
        }
        activity.requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, i);
    }

    public static void kameraIste(Activity activity, int i) {
        if (kameraVar(activity)) {
            return;
        }
        activity.requestPermissions(new String[]{"android.permission.CAMERA"}, i);
    }

    public static void aramaIzinleri(Activity activity, boolean z, int i) {
        ArrayList arrayList = new ArrayList();
        if (!mikrofonVar(activity)) {
            arrayList.add("android.permission.RECORD_AUDIO");
        }
        if (z && !kameraVar(activity)) {
            arrayList.add("android.permission.CAMERA");
        }
        if (arrayList.isEmpty()) {
            return;
        }
        activity.requestPermissions((String[]) arrayList.toArray(new String[0]), i);
    }

    public static void bildirimIste(Activity activity, int i) {
        if (Build.VERSION.SDK_INT < 33 || activity.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == 0) {
            return;
        }
        activity.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, i);
    }
}
