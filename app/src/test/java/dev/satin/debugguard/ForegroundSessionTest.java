package dev.satin.debugguard;

import static dev.satin.debugguard.ForegroundSession.Verdict.IN_BANK;
import static dev.satin.debugguard.ForegroundSession.Verdict.LEFT;
import static dev.satin.debugguard.ForegroundSession.Verdict.UNKNOWN;

import java.util.Collections;

/** Event sequences copied from dumpsys usagestats on the S25 (2026-12-10). */
public final class ForegroundSessionTest {
    private static final String CAIXA = "br.com.gabba.Caixa";
    private static final String SPLASH = "ui.wShPG1.uIWcC3";
    private static final String GATE = "ui.vQSYj9.ihMOu3";
    private static final String HOME_SCREEN = "mEfye0.ui.bTvKe6.ys0LJ4.d2BJa4";
    private static final String L = "com.sec.android.app.launcher";
    private static final String LAUNCHER = "com.sec.android.app.launcher.Launcher";
    private static final String RECENTS = "com.android.quickstep.RecentsActivity";

    public static void main(String[] args) {
        closedFromRecentsThenIdleOnHome();
        idleOnHomeThenScreenOff();
        bankInFrontAfterTrampoline();
        launcherRaceKeepsSession();
        homeWithinMillisecondsStillLeaves();
        screenLockedInsideBank();
        selfKilledBankLeaves();
        overlayKeepsSessionUntilGraceEnds();
        foreignOnlyMeansLeft();
        onlyTransientIsUnknown();
        customProtectedAppTracked();
        System.out.println("11 foreground scenarios passed");
    }

    private static ForegroundSession closeFromRecents() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed(CAIXA, GATE, at(18, 20));
        s.onStopped(CAIXA, SPLASH, at(18, 21));
        s.onPaused(CAIXA, GATE, at(18, 32));
        s.onResumed(CAIXA, HOME_SCREEN, at(18, 32) + 1);
        s.onStopped(CAIXA, GATE, at(18, 33));
        s.onResumed(L, LAUNCHER, at(18, 40));
        s.onPaused(CAIXA, HOME_SCREEN, at(18, 40) + 1);
        s.onResumed(L, RECENTS, at(18, 40) + 2);
        s.onPaused(L, LAUNCHER, at(18, 40) + 3);
        s.onStopped(L, LAUNCHER, at(18, 40) + 4);
        s.onStopped(CAIXA, HOME_SCREEN, at(18, 40) + 5);
        s.onPaused(L, RECENTS, at(18, 41));
        s.onResumed(L, LAUNCHER, at(18, 41) + 1);
        s.onStopped(L, RECENTS, at(18, 41) + 2);
        return s;
    }

    private static void closedFromRecentsThenIdleOnHome() {
        expect(closeFromRecents().verdict(at(23, 0)), LEFT, "idle on home 4 min after closing CAIXA");
    }

    private static void idleOnHomeThenScreenOff() {
        ForegroundSession s = closeFromRecents();
        s.onPaused(L, LAUNCHER, at(23, 2));
        s.onStopped(L, LAUNCHER, at(23, 2) + 1);
        expect(s.verdict(at(23, 30)), LEFT, "screen off after leaving");
    }

    private static void bankInFrontAfterTrampoline() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed(L, LAUNCHER, at(18, 18));
        s.onPaused(L, LAUNCHER, at(18, 19));
        s.onResumed("dev.satin.debugguard", "dev.satin.debugguard.ApplySafeProfileActivity", at(18, 19) + 1);
        s.onResumed(CAIXA, SPLASH, at(18, 19) + 2);
        expect(s.verdict(at(19, 30)), IN_BANK, "CAIXA relaunched after trampoline");
    }

    private static void launcherRaceKeepsSession() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed(CAIXA, SPLASH, at(18, 15));
        s.onResumed(L, LAUNCHER, at(18, 15) + 6);
        s.onPaused(L, LAUNCHER, at(18, 15) + 40);
        expect(s.verdict(at(25, 0)), IN_BANK, "launcher stamp 6 ms after CAIXA, then paused");
    }

    private static void homeWithinMillisecondsStillLeaves() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed(CAIXA, HOME_SCREEN, at(18, 32));
        s.onResumed(L, LAUNCHER, at(18, 32) + 500);
        s.onPaused(CAIXA, HOME_SCREEN, at(18, 32) + 510);
        s.onStopped(CAIXA, HOME_SCREEN, at(18, 32) + 900);
        expect(s.verdict(at(40, 0)), LEFT, "home 500 ms after CAIXA, then idle");
    }

    private static void screenLockedInsideBank() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed(CAIXA, HOME_SCREEN, at(18, 15));
        s.onResumed("com.android.systemui", "Keyguard", at(20, 0));
        s.onPaused(CAIXA, HOME_SCREEN, at(20, 0) + 1);
        s.onStopped(CAIXA, HOME_SCREEN, at(20, 0) + 2);
        expect(s.verdict(at(40, 0)), IN_BANK, "screen locked inside CAIXA");
    }

    private static void selfKilledBankLeaves() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed(CAIXA, GATE, at(56, 8));
        s.onStopped(CAIXA, SPLASH, at(56, 8) + 1);
        s.onStopped(CAIXA, GATE, at(56, 11));
        s.onResumed(L, LAUNCHER, at(56, 11) + 1);
        expect(s.verdict(at(56, 12)), LEFT, "CAIXA killed itself after the ADB warning");
    }

    private static void overlayKeepsSessionUntilGraceEnds() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed(CAIXA, HOME_SCREEN, at(18, 15));
        s.onResumed("com.example.overlay", "Dialog", at(18, 30));
        s.onPaused(CAIXA, HOME_SCREEN, at(18, 30) + 1);
        expect(s.verdict(at(18, 50)), IN_BANK, "overlay over CAIXA for 20 s");
        expect(s.verdict(at(19, 30)), LEFT, "overlay still up after 60 s");
    }

    private static void foreignOnlyMeansLeft() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed("com.instagram.android", "MainActivity", at(38, 40));
        expect(s.verdict(at(39, 0)), LEFT, "only Instagram in window");
    }

    private static void onlyTransientIsUnknown() {
        ForegroundSession s = new ForegroundSession();
        s.onResumed("dev.satin.debugguard", "dev.satin.debugguard.ApplySafeProfileActivity", at(18, 14));
        expect(s.verdict(at(19, 0)), UNKNOWN, "only transient events");
    }

    private static void customProtectedAppTracked() {
        String custom = "com.example.custombank";
        ForegroundSession s = new ForegroundSession(Collections.singleton(custom));
        s.onResumed(custom, "MainActivity", at(18, 15));
        expect(s.verdict(at(18, 20)), IN_BANK, "custom protected app resumed");
        s.onResumed(L, LAUNCHER, at(18, 25));
        s.onStopped(custom, "MainActivity", at(18, 26));
        expect(s.verdict(at(18, 30)), LEFT, "custom protected app stopped after home");
    }

    private static long at(int minute, int second) {
        return (13 * 3600L + minute * 60L + second) * 1000L;
    }

    private static void expect(ForegroundSession.Verdict actual, ForegroundSession.Verdict expected, String name) {
        if (actual != expected) {
            throw new AssertionError(name + ": expected " + expected + " but was " + actual);
        }
    }
}
