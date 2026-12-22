package dev.satin.debugguard;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Decides from activity lifecycle events whether a bank app still owns the
 * screen. Fed in timestamp order; replaying events already seen is harmless.
 * <p>
 * The bank has left once another app resumed after it and the bank's
 * last-resumed activity was stopped. Every real leave seen on the S25 (home,
 * recents swipe, CAIXA killing its own process) logs that stop, and it never
 * expires, so idling on the home screen still counts. A foreign resume
 * without that stop is either a launcher stamp racing a CLEAR_TASK relaunch
 * (the launcher is paused right after) or an overlay drawn over the bank.
 */
final class ForegroundSession {
    enum Verdict { IN_BANK, LEFT, UNKNOWN }

    static final String[] BANKS = {
            "br.com.gabba.Caixa",
            "br.gov.meugovbr",
            "br.gov.caixa.fgts.trabalhador",
            "com.nu.production"
    };

    /**
     * Packages that briefly steal focus during a bank flow (permissions,
     * biometrics, our trampoline, Samsung Routines, the lock screen) without
     * meaning the user left the bank.
     */
    private static final String[] TRANSIENT = {
            "dev.satin.debugguard",
            "com.android.geto",
            "com.samsung.android.app.routines",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.android.systemui",
            "com.samsung.android.biometrics.app.setting",
            "com.samsung.android.biometrics.service",
            "android"
    };

    /**
     * A foreign app still resumed this long after it came up counts as a leave
     * even without the bank's stop event, so a lost stop cannot keep ADB
     * paused forever. An overlay held over the bank this long also ends the
     * session; that is the accepted cost.
     */
    static final long UNSTOPPED_LEAVE_MS = 60_000L;

    private final Set<String> banks;

    private long lastBank = -1L;
    private String bankPkg;
    private String bankClass;
    private boolean bankStopped;

    private long lastForeign = -1L;
    private String foreignPkg;
    private String foreignClass;
    private boolean foreignPaused;

    ForegroundSession() {
        this(new HashSet<>(Arrays.asList(BANKS)));
    }

    ForegroundSession(Set<String> banks) {
        this.banks = new HashSet<>(banks);
    }

    static boolean isBank(String pkg) {
        return contains(BANKS, pkg);
    }

    boolean isTrackedBank(String pkg) {
        return pkg != null && banks.contains(pkg);
    }

    static boolean isTransient(String pkg) {
        return contains(TRANSIENT, pkg);
    }

    void onResumed(String pkg, String cls, long timestamp) {
        if (pkg == null || isTransient(pkg)) return;
        if (isTrackedBank(pkg)) {
            if (timestamp < lastBank) return;
            lastBank = timestamp;
            bankPkg = pkg;
            bankClass = cls;
            bankStopped = false;
        } else {
            if (timestamp < lastForeign) return;
            lastForeign = timestamp;
            foreignPkg = pkg;
            foreignClass = cls;
            foreignPaused = false;
        }
    }

    /** Strictly after the resume: events in the same millisecond have no reliable order. */
    void onPaused(String pkg, String cls, long timestamp) {
        if (matches(pkg, cls, foreignPkg, foreignClass) && timestamp > lastForeign) {
            foreignPaused = true;
        }
    }

    void onStopped(String pkg, String cls, long timestamp) {
        if (matches(pkg, cls, bankPkg, bankClass) && timestamp > lastBank) bankStopped = true;
        onPaused(pkg, cls, timestamp);
    }

    Verdict verdict(long now) {
        if (lastBank < 0L && lastForeign < 0L) return Verdict.UNKNOWN;
        if (lastBank < 0L) return Verdict.LEFT;
        if (lastForeign <= lastBank) return Verdict.IN_BANK;
        if (bankStopped) return Verdict.LEFT;
        if (!foreignPaused && now - lastForeign >= UNSTOPPED_LEAVE_MS) return Verdict.LEFT;
        return Verdict.IN_BANK;
    }

    String describe(long now) {
        return verdict(now) + " bank=" + bankPkg + "/" + bankClass + "@" + lastBank
                + " stopped=" + bankStopped
                + " foreign=" + foreignPkg + "/" + foreignClass + "@" + lastForeign
                + " paused=" + foreignPaused;
    }

    private static boolean matches(String pkg, String cls, String wantPkg, String wantClass) {
        return pkg != null && pkg.equals(wantPkg) && cls != null && cls.equals(wantClass);
    }

    private static boolean contains(String[] list, String pkg) {
        for (String item : list) {
            if (item.equals(pkg)) return true;
        }
        return false;
    }
}
