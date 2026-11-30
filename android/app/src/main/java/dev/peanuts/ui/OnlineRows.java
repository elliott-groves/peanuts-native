package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.Toast;

import dev.peanuts.online.Nextendo;
import dev.peanuts.online.OnlineStatus;

import java.io.File;
import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * PEANUTS: Settings › Online, on the account's backend (dev.peanuts.online.Nextendo, its status, sign-in and consent text), offered for Play together
 * (peanuts/docs/PLAY-TOGETHER.md) as one way the frontend can look; the frontend's owner may take it, change it or build another. Three rows, placed by
 * SettingsSections in its Online section:
 *
 * - Online play: on or off for the next starts (a launcher setting: a file in the app's storage, read by the start; PlayMode's in Play together).
 * - Nextendo account: signed out, it shows the consent text once and signs in in the browser; signed in, a dialog with what each verified game can do
 *   now (Nextendo.status), New game token (a controller can reach it) and Sign out. A build without a Nextendo application shows neither this row nor
 *   Country: Online play says so in a few words.
 * - Country: the account's country for the flag Mario Kart 8 Deluxe shows, the phone's unless one is picked.
 *
 * Rows are refreshed by LibrarySettings.refreshRows and after each action; nothing here holds a listener in another object, so the Settings screen is not
 * kept alive after it closes. The two start hooks (prepare, envFor) stand in for PlayMode until it exists.
 */
public final class OnlineRows {
    private OnlineRows() {}

    private static final String TAG = "peanuts-online";
    /** The titles of the verified games, for the account dialog (Nextendo.status by title ID) */
    private static final String[][] GAMES = {{"0100152000022000", "Mario Kart 8 Deluxe"}, {"01006F8002326000", "Animal Crossing: New Horizons"}};
    private static PUi.Setting onlineRow, accountRow, countryRow;
    private static Activity rowsOf;

    // ---- the switch (a file, so the game's process reads the newest at each start) ----
    private static File flag(Context c) { return new File(c.getApplicationContext().getFilesDir(), "online-play-on"); }
    public static boolean on(Context c) { return flag(c).isFile(); }
    static void on(Context c, boolean on) {
        File f = flag(c);
        try { if (on) { if (!f.isFile() && !f.createNewFile()) throw new IOException("cannot create " + f); } else if (f.exists() && !f.delete()) throw new IOException("cannot remove " + f); }
        catch (IOException e) { Log.w(TAG, "online switch: " + e.getClass().getSimpleName()); }
    }
    private static File consented(Context c) { return new File(c.getApplicationContext().getFilesDir(), "online-consent-shown"); }

    /** The rows, added to Settings' card (SettingsPage moves them to the Online section by their titles) */
    public static void rows(Activity a, LinearLayout card) {
        rowsOf = a;
        onlineRow = new PUi.Setting(a, "", "Online play", null)   // its tile: Peanuts' "globe" icon (SettingsSections)
                .toggle(a, on(a), (b, now) -> { Feel.toggled(b, now); on(a, now); if (now) prepareAll(a); refresh(); });
        onlineRow.view.setOnClickListener(v -> onlineRow.toggle.toggle());
        card.addView(onlineRow.view);
        if (!Nextendo.configured()) { onlineRow.toggle.setEnabled(false); onlineRow.view.setOnClickListener(null); refresh(); return; }
        accountRow = new PUi.Setting(a, "", "Nextendo account", Haptics.on(Haptics.Word.TICK, v -> account(a))).chevron(a);
        card.addView(accountRow.view);
        countryRow = new PUi.Setting(a, "", "Country", Haptics.on(Haptics.Word.TICK, v -> country(a))).chevron(a);
        card.addView(countryRow.view);
        refresh();
    }

    /** The rows' values as they are now */
    public static void refresh() {
        Activity a = rowsOf;
        if (a == null || onlineRow == null) return;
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
    private static void account(Activity a) {
        if (Nextendo.username(a) == null) { signIn(a); return; }
        StringBuilder m = new StringBuilder();
        for (String[] g : GAMES) m.append(g[1]).append(": ").append(words(Nextendo.status(a, g[0]))).append("\n");
        new AlertDialog.Builder(a).setTitle(accountRow.value.getText()).setMessage(m.toString().trim())
                .setPositiveButton("Done", null)
                .setNeutralButton("New game token", (d, w) -> { prepareAll(a); Toast.makeText(a, "Asking Nextendo for a new game token", Toast.LENGTH_SHORT).show(); })
                .setNegativeButton("Sign out", (d, w) -> PUi.confirmDanger(a, "Sign out of Nextendo?", "Online play stops until you sign in again. Your saves stay.", "Sign out",
                        () -> { Nextendo.signOut(a); refresh(); }))
                .show();
    }

    private static void signIn(Activity a) { signIn(a, false, null); }
    /** The consent text the first time, then the sign-in in the browser; after runs on the UI thread once it ends (Home's Nextendo button too). social: also
     *  the friend list's scopes (Home's friends page asks for them; a plain sign-in asks only for what online play needs) */
    public static void signIn(Activity a, boolean social, Runnable after) {
        Runnable go = () -> {
            Toast.makeText(a, "Sign in on the Nextendo page, then come back to Peanuts Native", Toast.LENGTH_LONG).show();
            Nextendo.signIn(a, social, why -> {
                Toast.makeText(a, why == null ? "Signed in to Nextendo" : "Not signed in: " + why, Toast.LENGTH_LONG).show();
                prepareAll(a);
                refresh();
                if (after != null) after.run();
            });
            refresh();
        };
        if (consented(a).isFile()) { go.run(); return; }
        new AlertDialog.Builder(a).setTitle("Online play").setMessage(Nextendo.CONSENT)
                .setPositiveButton("Continue", (d, w) -> {
                    try { if (!consented(a).createNewFile()) Log.w(TAG, "consent already noted"); } catch (IOException e) { Log.w(TAG, "consent: " + e.getMessage()); }
                    go.run();
                })
                .setNegativeButton("Not now", null).show();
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

    private static void country(Activity a) {
        String phone = Locale.getDefault().getCountry();
        List<String> codes = new ArrayList<>();
        for (String cc : Locale.getISOCountries()) if (!cc.equals(phone)) codes.add(cc);
        Collator col = Collator.getInstance();
        codes.sort((x, y) -> col.compare(countryName(x), countryName(y)));
        if (phone != null && phone.matches("[A-Z]{2}")) codes.add(0, phone);
        String[] names = new String[codes.size()];
        for (int i = 0; i < names.length; i++) names[i] = countryName(codes.get(i)) + (codes.get(i).equals(phone) ? " (Device)" : "");
        int now = codes.indexOf(Nextendo.country(a));
        new AlertDialog.Builder(a).setTitle("Country").setSingleChoiceItems(names, now, (d, w) -> {
            String cc = codes.get(w);
            Nextendo.country(a, cc.equals(phone) ? null : cc);   // the phone's: no choice kept, so it follows the phone
            d.dismiss();
            refresh();
        }).setNegativeButton("Cancel", null).show();
    }

    // ---- stand-ins for PlayMode (Play together, contract 1) ----
    /** Before online starts, in the launcher's process: a game token for each verified game when online play is on (Home's and Settings' resume) */
    public static void prepareAll(Context c) {
        if (!on(c)) return;
        for (String[] g : GAMES) Nextendo.prepare(c, g[0], s -> refresh());
    }

    /** The online lines for one start: Nextendo's when online play is on (GameActivity's start, in the game's process) */
    public static List<String> envFor(Context c, String titleId) {
        if (!on(c)) return new ArrayList<>();
        return Nextendo.envLines(c, titleId);
    }
}
