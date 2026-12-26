package dev.satin.debugguard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private AndroidBackend backend;
    private Transaction transaction;

    private TextView permText;
    private TextView sessionText;
    private TextView appsSummaryText;
    private TextView messageText;
    private final Map<String, TextView> valueViews = new LinkedHashMap<>();
    private TextView safeButton;
    private TextView pauseButton;
    private TextView restoreButton;

    private int colorBg;
    private int colorSurface;
    private int colorInk;
    private int colorMuted;
    private int colorLine;
    private int colorRipple;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        resolveThemeColors();
        backend = new AndroidBackend(this);
        transaction = new Transaction(backend, backend);
        setContentView(buildUi());
        safeButton.setOnClickListener(v -> runSafeProfile());
        pauseButton.setOnClickListener(v -> runPauseRestore(true));
        restoreButton.setOnClickListener(v -> runPauseRestore(false));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        GuardService.start(this);
        worker.execute(() -> {
            try {
                transaction.recoverInterrupted();
                if (backend.load() != null) Notifications.show(this, false);
            } catch (Exception e) {
                Notifications.show(this, true);
            }
            refresh();
        });
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private void resolveThemeColors() {
        TypedArray ta = obtainStyledAttributes(new int[] {
                android.R.attr.colorBackground,
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary
        });
        try {
            colorBg = ta.getColor(0, 0xFFFFFFFF);
            colorInk = ta.getColor(1, 0xFF111111);
            colorMuted = ta.getColor(2, 0xFF888888);
        } finally {
            ta.recycle();
        }
        // Surface slightly lifted from the window background so lists read as a panel.
        colorSurface = mix(colorBg, colorInk, isDark() ? 0.10f : 0.04f);
        colorLine = mix(colorBg, colorInk, isDark() ? 0.22f : 0.12f);
        colorRipple = mix(colorInk, colorBg, 0.72f);
    }

    private boolean isDark() {
        return luminance(colorBg) < 0.45f;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(colorBg);

        LinearLayout root = column();
        int pad = dp(20);
        root.setPadding(pad, dp(24), pad, dp(32));
        scroll.addView(root, matchWrap());

        LinearLayout header = row();
        header.setGravity(Gravity.BOTTOM);
        TextView title = label("DebugGuard", 28, colorInk, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);
        TextView version = label(BuildInfo.VERSION_NAME, 13, colorMuted, false);
        version.setGravity(Gravity.END | Gravity.BOTTOM);
        header.addView(version);
        root.addView(header);
        root.addView(gap(18));

        permText = label("", 13, colorMuted, false);
        root.addView(permText);
        root.addView(gap(14));

        root.addView(sectionTitle("Estado"));
        root.addView(gap(6));
        LinearLayout values = column();
        values.setBackground(hairlineBox());
        values.setPadding(dp(14), dp(4), dp(14), dp(4));
        addValueRow(values, Transaction.DEVELOPER, "Modo desenvolvedor");
        addValueRow(values, Transaction.USB, "Depuração USB");
        addValueRow(values, Transaction.WIFI, "Depuração Wi‑Fi");
        addValueRow(values, SafeProfile.WINDOW, "Animação · janela");
        addValueRow(values, SafeProfile.TRANSITION, "Animação · transição");
        addValueRow(values, SafeProfile.ANIMATOR, "Animação · animador");
        root.addView(values);
        root.addView(gap(10));
        sessionText = label("", 13, colorMuted, false);
        root.addView(sessionText);
        root.addView(gap(22));

        root.addView(sectionTitle("Ações"));
        root.addView(gap(10));
        safeButton = accentButton("Aplicar perfil seguro");
        root.addView(safeButton);
        root.addView(gap(8));
        pauseButton = quietButton("Pausar ADB");
        root.addView(pauseButton);
        root.addView(gap(8));
        restoreButton = quietButton("Restaurar pausa");
        root.addView(restoreButton);
        root.addView(gap(22));

        root.addView(sectionTitle("Apps protegidos"));
        root.addView(gap(6));
        appsSummaryText = label("", 13, colorMuted, false);
        root.addView(appsSummaryText);
        root.addView(gap(10));
        TextView selectAppsButton = quietButton("Selecionar apps");
        selectAppsButton.setOnClickListener(v -> openAppPicker());
        root.addView(selectAppsButton);
        updateProtectedAppsSummary();
        root.addView(gap(22));

        root.addView(sectionTitle("Notificações"));
        root.addView(gap(8));
        root.addView(label(
                "Por padrão nada fica no painel. O Android pode exigir um flash mínimo ao iniciar o Guard.",
                12, colorMuted, false));
        root.addView(gap(10));
        root.addView(prefSwitch(
                "Mostrar no painel (perfil seguro)",
                Prefs.showInPanel(this),
                checked -> {
                    Prefs.setShowInPanel(this, checked);
                    GuardService.refreshFromPrefs(this);
                    tip(checked ? "Aviso contínuo no painel." : "Painel limpo no dia a dia.");
                }));
        root.addView(gap(8));
        root.addView(prefSwitch(
                "Notificação extra de pausa",
                Prefs.extraPauseNotification(this),
                checked -> {
                    Prefs.setExtraPauseNotification(this, checked);
                    if (!checked) Notifications.clear(this);
                    tip(checked ? "Segunda notificação de pausa ligada." : "Notificação extra off.");
                }));
        root.addView(gap(8));
        root.addView(prefSwitch(
                "Som / vibração",
                Prefs.notificationSound(this),
                checked -> {
                    Prefs.setNotificationSound(this, checked);
                    GuardService.refreshFromPrefs(this);
                    tip(checked ? "Canais com som." : "Canais silenciosos.");
                }));
        root.addView(gap(12));
        TextView openNotifSettings = quietButton("Configurações de notificação do sistema");
        openNotifSettings.setOnClickListener(v -> openSystemNotificationSettings());
        root.addView(openNotifSettings);
        root.addView(gap(16));

        messageText = label("", 13, colorMuted, false);
        root.addView(messageText);
        root.addView(gap(18));
        root.addView(label("Rotina: ao abrir banco → pausa ADB, reabre o app; ao sair → restaura.", 12, colorMuted, false));

        return scroll;
    }

    private void addValueRow(LinearLayout parent, String key, String title) {
        LinearLayout row = row();
        row.setPadding(0, dp(11), 0, dp(11));
        TextView left = label(title, 14, colorInk, false);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView right = label("—", 14, colorMuted, false);
        right.setGravity(Gravity.END);
        right.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valueViews.put(key, right);
        row.addView(left);
        row.addView(right);
        parent.addView(row);
        if (!SafeProfile.ANIMATOR.equals(key)) {
            View line = new View(this);
            line.setBackgroundColor(colorLine);
            parent.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        }
    }

    private void runSafeProfile() {
        setBusy(true);
        worker.execute(() -> {
            String error = null;
            try {
                requireSecureSettings();
                new SafeProfile(backend).apply();
                GuardService.start(MainActivity.this);
            } catch (Exception e) {
                error = shortError(e);
            }
            finishWork(error, error == null ? "Perfil seguro aplicado." : null);
        });
    }

    private void runPauseRestore(boolean pauseRequested) {
        setBusy(true);
        worker.execute(() -> {
            String error = null;
            String ok = null;
            try {
                requireSecureSettings();
                if (pauseRequested) {
                    transaction.pause();
                    Notifications.show(this, false);
                    ok = "ADB pausado. Restaure pela notificação ou pelo botão.";
                } else {
                    transaction.restore();
                    Notifications.clear(this);
                    ok = "Pausa restaurada.";
                }
            } catch (Exception e) {
                error = shortError(e);
                try {
                    if (backend.load() != null) Notifications.show(this, true);
                } catch (Exception ignored) {
                    Notifications.show(this, true);
                }
            }
            finishWork(error, ok);
        });
    }

    private void finishWork(String error, String ok) {
        runOnUiThread(() -> {
            messageText.setText(error != null ? error : (ok != null ? ok : ""));
            messageText.setTextColor(error != null ? 0xFFD14343 : colorMuted);
            setBusy(false);
            refresh();
        });
    }

    private void requireSecureSettings() {
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Falta WRITE_SECURE_SETTINGS (ADB grant).");
        }
    }

    private void refresh() {
        worker.execute(() -> {
            boolean granted = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
            String session;
            try {
                Transaction.Record record = backend.load();
                session = record == null ? "Sem pausa pendente." : "Pausa ativa · fase " + record.phase + ".";
            } catch (Exception e) {
                session = "Falha ao ler sessão: " + e.getMessage();
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (String key : valueViews.keySet()) {
                try {
                    values.put(key, formatValue(key, backend.read(key)));
                } catch (Exception e) {
                    values.put(key, "erro");
                }
            }
            final boolean okPerm = granted;
            final String sessionFinal = session;
            final Map<String, String> valuesFinal = values;
            runOnUiThread(() -> {
                permText.setText(okPerm ? "WRITE_SECURE_SETTINGS ok" : "WRITE_SECURE_SETTINGS ausente");
                permText.setTextColor(okPerm ? colorMuted : 0xFFD14343);
                sessionText.setText(sessionFinal);
                for (Map.Entry<String, TextView> entry : valueViews.entrySet()) {
                    String formatted = valuesFinal.get(entry.getKey());
                    entry.getValue().setText(formatted);
                    entry.getValue().setTextColor(valueColor(formatted));
                }
                setBusy(false);
            });
        });
    }

    private int valueColor(String formatted) {
        if (formatted == null) return colorMuted;
        if (formatted.startsWith("on") || formatted.equals("0.5")) return colorInk;
        if (formatted.startsWith("off")) return colorMuted;
        return colorInk;
    }

    private static String formatValue(String key, String raw) {
        if (Transaction.DEVELOPER.equals(key) || Transaction.USB.equals(key) || Transaction.WIFI.equals(key)) {
            if ("1".equals(raw)) return "on";
            if ("0".equals(raw)) return "off";
        }
        return raw == null || raw.isEmpty() ? "—" : raw;
    }

    private static String shortError(Exception e) {
        String msg = e.getMessage();
        return e.getClass().getSimpleName() + (msg == null ? "" : ": " + msg);
    }

    private void setBusy(boolean busy) {
        safeButton.setEnabled(!busy);
        pauseButton.setEnabled(!busy);
        restoreButton.setEnabled(!busy);
    }

    private View prefSwitch(String title, boolean checked, Consumer<Boolean> onChange) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView labelView = label(title, 14, colorInk, false);
        labelView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((button, value) -> onChange.accept(value));
        row.addView(labelView);
        row.addView(sw);
        return row;
    }

    private void tip(String text) {
        if (messageText == null) return;
        messageText.setText(text);
        messageText.setTextColor(colorMuted);
    }

    private void openSystemNotificationSettings() {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        try {
            startActivity(intent);
        } catch (Exception e) {
            Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            fallback.setData(Uri.parse("package:" + getPackageName()));
            startActivity(fallback);
        }
    }

    private TextView sectionTitle(String value) {
        TextView view = label(value.toUpperCase(), 12, colorMuted, true);
        view.setLetterSpacing(0.08f);
        return view;
    }

    private TextView accentButton(String text) {
        // Hard contrast pair so the label survives OLED + screenshot downscale.
        int fill = isDark() ? 0xFFFFFFFF : 0xFF111111;
        int fg = isDark() ? 0xFF000000 : 0xFFFFFFFF;
        TextView button = baseButton(text);
        button.setTextColor(fg);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        button.setBackground(ripple(filled(fill, dp(10)), 0x44000000));
        return button;
    }

    private TextView quietButton(String text) {
        TextView button = baseButton(text);
        button.setTextColor(colorInk);
        GradientDrawable stroke = filled(colorSurface, dp(10));
        stroke.setStroke(dp(1), colorLine);
        button.setBackground(ripple(stroke, colorRipple));
        return button;
    }

    private TextView baseButton(String text) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), dp(14), dp(16), dp(14));
        button.setClickable(true);
        button.setFocusable(true);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        button.setLayoutParams(lp);
        return button;
    }

    private TextView label(String value, float sp, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private GradientDrawable hairlineBox() {
        GradientDrawable drawable = filled(colorSurface, dp(12));
        drawable.setStroke(dp(1), colorLine);
        return drawable;
    }

    private GradientDrawable filled(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private RippleDrawable ripple(GradientDrawable content, int ripple) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), content, null);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private View gap(int dp) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(dp)));
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static int mix(int base, int tint, float amount) {
        float a = clamp(amount);
        int br = (base >> 16) & 0xFF, bg = (base >> 8) & 0xFF, bb = base & 0xFF;
        int tr = (tint >> 16) & 0xFF, tg = (tint >> 8) & 0xFF, tb = tint & 0xFF;
        int r = Math.round(br + (tr - br) * a);
        int g = Math.round(bg + (tg - bg) * a);
        int b = Math.round(bb + (tb - bb) * a);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static float luminance(int color) {
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private void updateProtectedAppsSummary() {
        Set<String> selected = Prefs.protectedApps(this);
        if (selected.isEmpty()) {
            appsSummaryText.setText("Nenhum app selecionado.");
            return;
        }
        PackageManager pm = getPackageManager();
        List<String> names = new ArrayList<>();
        for (String pkg : selected) {
            try {
                CharSequence lbl = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
                names.add(lbl != null ? lbl.toString() : pkg);
            } catch (Exception e) {
                names.add(pkg);
            }
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        StringBuilder sb = new StringBuilder();
        sb.append(names.size()).append(names.size() == 1 ? " selecionado: " : " selecionados: ");
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(names.get(i));
        }
        appsSummaryText.setText(sb.toString());
    }

    private void openAppPicker() {
        PackageManager pm = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
        Map<String, String> byPkg = new LinkedHashMap<>();
        String selfPkg = getPackageName();
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg == null || pkg.equals(selfPkg) || byPkg.containsKey(pkg)) continue;
            CharSequence lbl = info.loadLabel(pm);
            byPkg.put(pkg, lbl != null && lbl.length() > 0 ? lbl.toString() : pkg);
        }
        Set<String> current = Prefs.protectedApps(this);
        for (String pkg : current) {
            if (!byPkg.containsKey(pkg)) byPkg.put(pkg, pkg);
        }
        List<Map.Entry<String, String>> entries = new ArrayList<>(byPkg.entrySet());
        Collections.sort(entries, new Comparator<Map.Entry<String, String>>() {
            @Override public int compare(Map.Entry<String, String> a, Map.Entry<String, String> b) {
                boolean ac = current.contains(a.getKey());
                boolean bc = current.contains(b.getKey());
                if (ac != bc) return ac ? -1 : 1;
                return String.CASE_INSENSITIVE_ORDER.compare(a.getValue(), b.getValue());
            }
        });
        Set<String> next = new LinkedHashSet<>(current);
        AppPickerAdapter adapter = new AppPickerAdapter(this, entries, worker);
        AlertDialog picker = new AlertDialog.Builder(this)
                .setTitle("Apps protegidos")
                .setAdapter(adapter, null)
                .setPositiveButton("Salvar", (dialog, which) -> {
                    Prefs.setProtectedApps(this, next);
                    updateProtectedAppsSummary();
                    tip("Lista atualizada. Marque os mesmos apps na rotina do Samsung.");
                })
                .setNegativeButton("Cancelar", null)
                .create();
        ListView list = picker.getListView();
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        list.setOnItemClickListener((parent, view, position, id) -> {
            String pkg = entries.get(position).getKey();
            if (list.isItemChecked(position)) next.add(pkg); else next.remove(pkg);
        });
        picker.show();
        for (int i = 0; i < entries.size(); i++) {
            list.setItemChecked(i, current.contains(entries.get(i).getKey()));
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        worker.shutdown();
    }
}
