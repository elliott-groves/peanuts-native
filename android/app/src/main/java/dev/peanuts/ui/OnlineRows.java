package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.Toast;

import dev.peanuts.online.Nextendo;
import dev.peanuts.online.OnlineStatus;
import dev.peanuts.users.UsersPort;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * PEANUTS: Settings › Online (Play together, peanuts/docs/PLAY-TOGETHER.md), on the account's backend (dev.peanuts.online: Nextendo.status, the sign-in, the
 * consent text, the country). Three rows, placed by SettingsSections in its Online section:
 *
 * - Online play: on or off for the next starts. A launcher setting, a file in the app's storage: PlayMode reads it with {@link #on(Context)} and, when it is
 *   on, asks Nextendo.envLines for the start (contract 1). Nothing here writes a start's lines.
 * - Nextendo account: signed out, it shows the consent text once and signs in in the browser, then offers the Nextendo username as the console user's name while
 *   that is still "Player"; signed in, a dialog with what each verified game can do now (Nextendo.status for OnlineStatus.games), New game token (a controller can
 *   reach it) and Sign out. A build without a Nextendo application shows neither this row nor Country: Online play says so in a few words.
 * - Country: the account's country for the flag Mario Kart 8 Deluxe shows, the device's unless one is picked.
 *
 * The rows belong to the Settings screen that built them: refresh() reaches them through a weak reference, so nothing static keeps that Activity after it closes.
 * LibrarySettings.refreshRows calls refresh(), and so does each action here.
 */
public final class OnlineRows {
    private static final String TAG = "peanuts-online";
    private static WeakReference<OnlineRows> shown = new WeakReference<>(null);

    private final Activity a;
    private final PUi.Setting onlineRow;
    private PUi.Setting accountRow, countryRow;

    private OnlineRows(Activity a, PUi.Setting onlineRow) { this.a = a; this.onlineRow = onlineRow; }

    // ---- the switch (a file, so the game's process reads the newest at each start) ----
    private static File flag(Context c) { return new File(c.getApplicationContext().getFilesDir(), "online-play-on"); }
    /** Whether the player has online play on for the next starts (PlayMode asks) */
    public static boolean on(Context c) { return flag(c).isFile(); }
    static void on(Context c, boolean on) {
        File f = flag(c);
        try { if (on) { if (!f.isFile() && !f.createNewFile()) throw new IOException("cannot create the switch"); } else if (f.exists() && !f.delete()) throw new IOException("cannot remove the switch"); }
        catch (IOException e) { Log.w(TAG, "online switch: " + e.getClass().getSimpleName()); }
    }
    private static File consented(Context c) { return new File(c.getApplicationContext().getFilesDir(), "online-consent-shown"); }

    /** The rows, added to Settings' card (SettingsPage moves them to the Online section by their titles) */
    public static void rows(Activity a, LinearLayout card) {
        OnlineRows r = new OnlineRows(a, new PUi.Setting(a, "", "Online play", null));   // its tile: Peanuts' "globe" icon (SettingsSections)
        r.onlineRow.toggle(a, on(a), (b, now) -> { Feel.toggled(b, now); on(a, now); if (now) prepare(a); r.update(); });
        r.onlineRow.view.setOnClickListener(v -> r.onlineRow.toggle.toggle());
        card.addView(r.onlineRow.view);
        shown = new WeakReference<>(r);
        if (!Nextendo.configured()) { r.onlineRow.toggle.setEnabled(false); r.onlineRow.view.setOnClickListener(null); r.update(); return; }
        r.accountRow = new PUi.Setting(a, "", "Nextendo account", Haptics.on(Haptics.Word.TICK, v -> r.account())).chevron(a);
        card.addView(r.accountRow.view);
        r.countryRow = new PUi.Setting(a, "", "Country", Haptics.on(Haptics.Word.TICK, v -> r.country())).chevron(a);
        card.addView(r.countryRow.view);
        r.update();
    }

    /** The rows' values as they are now, on the Settings screen that shows them (none: nothing to do) */
    public static void refresh() {
        OnlineRows r = shown.get();
        if (r != null) r.update();
    }

    private void update() {
        if (a.isDestroyed()) return;
        if (!Nextendo.configured()) { onlineRow.value("Not in this build"); return; }
        onlineRow.toggle.setChecked(on(a));
        onlineRow.value(on(a) ? "On: verified games go online" : "Off: every game stays offline");
        if (accountRow != null) {
            String u = Nextendo.username(a);
            accountRow.value(Nextendo.working() ? "Signing in…" : u == null ? "Not signed in" : u.isEmpty() ? "Signed in" : "Signed in as " + u);
        }
        if (countryRow != null) {
            String cc = Nextendo.country(a);
            countryRow.value(cc == null ? "None" : countryName(cc) + (Nextendo.countryChosen(a) ? "" : " (Device)"));
        }
    }

    // ---- the account ----
    private void account() {
        if (Nextendo.username(a) == null) { signIn(); return; }
        StringBuilder m = new StringBuilder();
        for (String[] g : OnlineStatus.games()) m.append(g[1]).append(": ").append(words(Nextendo.status(a, g[0]))).append("\n");
        new AlertDialog.Builder(a).setTitle(accountRow.value.getText()).setMessage(m.toString().trim())
                .setPositiveButton("Done", null)
                .setNeutralButton("New game token", (d, w) -> { prepare(a); Toast.makeText(a, "Asking Nextendo for a new game token", Toast.LENGTH_SHORT).show(); })
                .setNegativeButton("Sign out", (d, w) -> PUi.confirmDanger(a, "Sign out of Nextendo?", "Online play stops until you sign in again. Your saves stay.", "Sign out",
                        () -> { Nextendo.signOut(a); update(); }))
                .show();
    }

    /** The consent text the first time, then the sign-in in the browser */
    private void signIn() {
        Context app = a.getApplicationContext();
        Runnable go = () -> {
            Toast.makeText(app, "Sign in on the Nextendo page, then come back to Peanuts Native", Toast.LENGTH_LONG).show();
            Nextendo.signIn(a, why -> {
                Toast.makeText(app, why == null ? "Signed in to Nextendo" : "Not signed in: " + why, Toast.LENGTH_LONG).show();
                OnlineRows now = shown.get();   // the Settings screen that shows now (it may have been opened again meanwhile)
                if (now != null) { now.update(); if (why == null) now.offerName(); }
            });
            update();
        };
        if (consented(a).isFile()) { go.run(); return; }
        new AlertDialog.Builder(a).setTitle("Online play").setMessage(Nextendo.CONSENT)
                .setPositiveButton("Continue", (d, w) -> {
                    try { if (!consented(a).createNewFile()) Log.w(TAG, "consent already noted"); } catch (IOException e) { Log.w(TAG, "consent: " + e.getClass().getSimpleName()); }
                    go.run();
                })
                .setNegativeButton("Not now", null).show();
    }

    /** After a sign-in: the Nextendo username offered as the name of the user games start with, while that is still "Player" (Settings › Users renames it later) */
    private void offerName() {
        if (a.isDestroyed() || a.isFinishing()) return;
        String u = Nextendo.username(a);
        String name = u == null ? "" : UsersPort.clean(u);
        if (name.isEmpty() || name.equals("Player")) return;
        String uid = UsersPort.defaultUid(a);
        UsersPort.User user = null;
        for (UsersPort.User x : UsersPort.list(a)) if (x.uid.equals(uid)) user = x;
        if (user == null || !user.name.equals("Player")) return;
        String id = user.uid;
        new AlertDialog.Builder(a).setTitle("Use your Nextendo name?")
                .setMessage("Games show your user's name, now \"Player\". Use \"" + name + "\" instead? You can change it again in Settings › Users.")
                .setPositiveButton("Use " + name, (d, w) -> UsersPort.rename(a, id, name))
                .setNegativeButton("Keep Player", null).show();
    }

    /** A game token for each verified game, before online starts (Nextendo.prepare: only when the kept one runs low; the launcher's process) */
    private static void prepare(Context c) {
        for (String[] g : OnlineStatus.games()) Nextendo.prepare(c, g[0], s -> refresh());
    }

    /** What a status means, in a few words */
    static String words(OnlineStatus s) {
        switch (s.reason) {
            case AVAILABLE: return "ready to go online";
            case NO_APPLICATION: return "not in this build";
            case SIGNED_OUT: return "sign in first";
            case NOT_VERIFIED: return "not verified for online play";
            case NEEDS_UPDATE: return "needs version " + s.requiredVersion;
            case BUILD_UNKNOWN: return "build the game first";
            case APP_SUSPENDED: return "Nextendo refused this app" + (s.detail == null || s.detail.isEmpty() ? "" : " (" + s.detail + ")");
            case DISCORD_NOT_LINKED: return "link Discord and verify your e-mail on nextendo.network";
            case NO_GAME_TOKEN: return "waiting for a game token" + (s.detail == null ? "" : " (" + s.detail + ")");
        }
        return s.reason.name();
    }

    // ---- the country ----
    private static String countryName(String cc) { return new Locale.Builder().setRegion(cc).build().getDisplayCountry(); }

    private void country() {
        String device = Locale.getDefault().getCountry();
        List<String> codes = new ArrayList<>();
        for (String cc : Locale.getISOCountries()) if (!cc.equals(device)) codes.add(cc);
        Collator col = Collator.getInstance();
        codes.sort((x, y) -> col.compare(countryName(x), countryName(y)));
        if (device != null && device.matches("[A-Z]{2}")) codes.add(0, device);
        String[] names = new String[codes.size()];
        for (int i = 0; i < names.length; i++) names[i] = countryName(codes.get(i)) + (codes.get(i).equals(device) ? " (Device)" : "");
        int now = codes.indexOf(Nextendo.country(a));
        new AlertDialog.Builder(a).setTitle("Country").setSingleChoiceItems(names, now, (d, w) -> {
            String cc = codes.get(w);
            Nextendo.country(a, cc.equals(device) ? null : cc);   // the device's: no choice kept, so it follows the device
            d.dismiss();
            update();
        }).setNegativeButton("Cancel", null).show();
    }
}
