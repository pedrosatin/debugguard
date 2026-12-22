package dev.satin.debugguard;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

final class Prefs {
    private static final String FILE = "debugguard_prefs";
    private static final String SHOW_IN_PANEL = "show_in_panel";
    private static final String EXTRA_PAUSE_NOTIF = "extra_pause_notification";
    private static final String NOTIFICATION_SOUND = "notification_sound";
    private static final String PROTECTED_APPS = "protected_apps";

    static final Set<String> DEFAULT_PROTECTED_APPS = new LinkedHashSet<>(Arrays.asList(
            "br.com.gabba.Caixa",
            "br.gov.meugovbr",
            "br.gov.caixa.fgts.trabalhador",
            "com.nu.production"
    ));

    private Prefs() {}

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static Set<String> protectedApps(Context context) {
        SharedPreferences sp = prefs(context);
        if (!sp.contains(PROTECTED_APPS)) {
            return new LinkedHashSet<>(DEFAULT_PROTECTED_APPS);
        }
        Set<String> saved = sp.getStringSet(PROTECTED_APPS, null);
        return saved == null ? new LinkedHashSet<>() : new LinkedHashSet<>(saved);
    }

    static void setProtectedApps(Context context, Set<String> packages) {
        prefs(context).edit()
                .putStringSet(PROTECTED_APPS, new LinkedHashSet<>(packages))
                .apply();
    }

    /** Ongoing "perfil seguro" in the shade while idle. Default off. */
    static boolean showInPanel(Context context) {
        return prefs(context).getBoolean(SHOW_IN_PANEL, false);
    }

    static void setShowInPanel(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(SHOW_IN_PANEL, enabled).apply();
    }

    /** Second "ADB pausado" notification with Restaurar. Default off. */
    static boolean extraPauseNotification(Context context) {
        return prefs(context).getBoolean(EXTRA_PAUSE_NOTIF, false);
    }

    static void setExtraPauseNotification(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(EXTRA_PAUSE_NOTIF, enabled).apply();
    }

    /** Allow sound/vibration on notification channels. Default off. */
    static boolean notificationSound(Context context) {
        return prefs(context).getBoolean(NOTIFICATION_SOUND, false);
    }

    static void setNotificationSound(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(NOTIFICATION_SOUND, enabled).apply();
    }

    /**
     * While ADB is paused the Guard must stay a foreground service: without it,
     * Samsung's Freecess freezes the process about a minute after the bank opens
     * and the auto-restore poll never runs.
     */
    static boolean shouldShowGuardNotification(Context context, boolean paused) {
        return paused || showInPanel(context);
    }
}
