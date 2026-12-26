package dev.satin.debugguard;

import android.app.ActivityManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.util.Log;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * After Perfil seguro steals focus from a bank app (cancelling biometrics),
 * bring that bank back to the foreground with a fresh launch.
 */
final class BankResume {
    private static final String TAG = "DebugGuard.BankResume";

    /**
     * Last resort when the launch intent cannot be resolved. CAIXA is absent on
     * purpose: its activity names are obfuscated and change on every release.
     */
    private static final String[][] FALLBACK_ACTIVITIES = {
            {"br.gov.meugovbr", "br.gov.meugovbr.MainActivity"},
            {"br.gov.caixa.fgts.trabalhador", "br.gov.caixa.fgts.trabalhador.ui.login.compose.SplashFgtsActivity"}
    };

    private static final long JUST_OPENED_MS = 3_000L;
    private static final long RETURN_LOOP_MS = 5_000L;
    private static String lastReturned;
    private static long lastReturnedAt;

    private BankResume() {}

    static String findInterrupted(Context context) {
        Set<String> banks = Prefs.protectedApps(context);
        String fromUsage = fromUsageStats(context, banks);
        if (fromUsage != null) {
            Log.i(TAG, "usage stats -> " + fromUsage);
            return fromUsage;
        }
        String fromProcs = fromRunningProcesses(context, banks);
        if (fromProcs != null) {
            Log.i(TAG, "running procs -> " + fromProcs);
            return fromProcs;
        }
        Log.w(TAG, "no interrupted bank detected");
        return null;
    }

    static String findUnprotectedInterrupted(Context context) {
        try {
            UsageStatsManager usm = context.getSystemService(UsageStatsManager.class);
            if (usm == null) return null;
            long now = System.currentTimeMillis();
            UsageEvents events = usm.queryEvents(now - JUST_OPENED_MS, now);
            if (events == null) return null;
            String last = null;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                if (event.getEventType() != UsageEvents.Event.ACTIVITY_RESUMED) continue;
                if (!ForegroundSession.isTransient(event.getPackageName())) last = event.getPackageName();
            }
            if (last == null || isBank(context, last) || isHome(context, last)) return null;
            return last;
        } catch (Exception e) {
            Log.w(TAG, "interrupted app lookup failed", e);
            return null;
        }
    }

    private static boolean isHome(Context context, String pkg) {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo info : context.getPackageManager().queryIntentActivities(home, 0)) {
            if (pkg.equals(info.activityInfo.packageName)) return true;
        }
        return false;
    }

    static void bringBack(Context context, String pkg) {
        long now = SystemClock.elapsedRealtime();
        boolean looping = pkg.equals(lastReturned) && now - lastReturnedAt < RETURN_LOOP_MS;
        lastReturned = pkg;
        lastReturnedAt = now;
        if (looping) {
            Log.w(TAG, "routine fired again right after returning to " + pkg);
            return;
        }
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) return;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            context.startActivity(launch);
        } catch (Exception e) {
            Log.w(TAG, "could not return to " + pkg, e);
        }
    }

    private static String fromUsageStats(Context context, Set<String> banks) {
        try {
            UsageStatsManager usm = context.getSystemService(UsageStatsManager.class);
            if (usm == null) return null;
            long end = System.currentTimeMillis();
            long begin = end - 30_000L;
            List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, begin, end);
            if (stats == null || stats.isEmpty()) return null;
            SortedMap<Long, String> found = new TreeMap<>();
            for (UsageStats stat : stats) {
                String pkg = stat.getPackageName();
                if (!banks.contains(pkg)) continue;
                long used = Math.max(stat.getLastTimeUsed(), stat.getLastTimeVisible());
                if (used >= begin) found.put(used, pkg);
            }
            if (found.isEmpty()) return null;
            return found.get(found.lastKey());
        } catch (Exception e) {
            Log.w(TAG, "usage stats failed", e);
            return null;
        }
    }

    private static String fromRunningProcesses(Context context, Set<String> banks) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return null;
        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
        if (procs == null) return null;
        String best = null;
        int bestImportance = Integer.MAX_VALUE;
        for (ActivityManager.RunningAppProcessInfo proc : procs) {
            if (proc.pkgList == null) continue;
            for (String pkg : proc.pkgList) {
                if (!banks.contains(pkg)) continue;
                if (proc.importance < bestImportance) {
                    bestImportance = proc.importance;
                    best = pkg;
                }
            }
        }
        return best;
    }

    static boolean isBank(Context context, String pkg) {
        return pkg != null && Prefs.protectedApps(context).contains(pkg);
    }

    /** First query after the service starts; older state is treated as unknown. */
    private static final long BACKFILL_MS = 6 * 60 * 60_000L;
    /**
     * Each poll re-reads this much before the previous query so an event that
     * lands slightly late is not skipped; replaying events is harmless.
     */
    private static final long REPLAY_MS = 5_000L;

    private static ForegroundSession session;
    private static Set<String> sessionBanks;
    private static long trackedUntil;

    /**
     * Whether a bank app is still the foreground app. Fails closed (still in
     * session) when usage events cannot tell.
     */
    static synchronized boolean isBankVisible(Context context) {
        long now = System.currentTimeMillis();
        Set<String> banks = Prefs.protectedApps(context);
        try {
            UsageStatsManager usm = context.getSystemService(UsageStatsManager.class);
            if (usm == null) return true;
            long begin;
            if (session == null || !banks.equals(sessionBanks) || now - trackedUntil > BACKFILL_MS) {
                session = new ForegroundSession(banks);
                sessionBanks = new HashSet<>(banks);
                begin = now - BACKFILL_MS;
            } else {
                begin = trackedUntil - REPLAY_MS;
            }
            UsageEvents events = usm.queryEvents(begin, now);
            if (events == null) return true;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                String pkg = event.getPackageName();
                String cls = event.getClassName();
                long ts = event.getTimeStamp();
                switch (event.getEventType()) {
                    case UsageEvents.Event.ACTIVITY_RESUMED: session.onResumed(pkg, cls, ts); break;
                    case UsageEvents.Event.ACTIVITY_PAUSED: session.onPaused(pkg, cls, ts); break;
                    case UsageEvents.Event.ACTIVITY_STOPPED: session.onStopped(pkg, cls, ts); break;
                    default: break;
                }
            }
            trackedUntil = now;
        } catch (Exception e) {
            Log.w(TAG, "usage events failed", e);
            return true;
        }
        Log.i(TAG, "foreground " + session.describe(now));
        return session.verdict(now) != ForegroundSession.Verdict.LEFT;
    }

    /**
     * CAIXA checks ADB at process start and then kills its own process, so a
     * launch that raced the pause has to be repeated. Other banks were not seen
     * doing this; relaunching them would undo a quick exit by the user.
     */
    static boolean closesItselfOnAdb(String pkg) {
        return "br.com.gabba.Caixa".equals(pkg);
    }

    /**
     * Fresh task after ADB pause. CLEAR_TASK drops the instance that already
     * ran Topaz while debugging was still on.
     */
    static void resume(Context context, String pkg) {
        if (pkg == null) return;
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) launch = fallbackIntent(pkg);
        if (launch == null) {
            Log.w(TAG, "no launch intent for " + pkg);
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        Log.i(TAG, "fresh launch " + pkg + " via " + launch.getComponent());
        context.startActivity(launch);
    }

    private static Intent fallbackIntent(String pkg) {
        for (String[] pair : FALLBACK_ACTIVITIES) {
            if (!pair[0].equals(pkg)) continue;
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.setComponent(new ComponentName(pair[0], pair[1]));
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            return intent;
        }
        return null;
    }
}
