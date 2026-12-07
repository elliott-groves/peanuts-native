package dev.peanuts.online;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * PEANUTS: whether a game can start online on Nextendo Network, and why not (Play together, peanuts/docs/PLAY-TOGETHER.md, contract 2): what
 * {@link Nextendo#status} answers the frontend. Plain Java: the decision is {@link #decide} on facts Nextendo gathers, so the JVM test can check every case.
 */
public final class OnlineStatus {
    /** Why online play is not available for a start; AVAILABLE when it is */
    public enum Reason {
        AVAILABLE,
        NO_APPLICATION,       // this build has no Nextendo application (-PnxNextendoClientId): it cannot sign in
        SIGNED_OUT,
        NOT_VERIFIED,         // online play is not verified for this game
        NEEDS_UPDATE,         // verified for this game, at another version: requiredVersion
        BUILD_UNKNOWN,        // verified for this game, but the launcher does not know the installed build yet (the dump not scanned)
        APP_SUSPENDED,        // Nextendo refused this application, or the account's access to it
        DISCORD_NOT_LINKED,   // Nextendo needs a linked Discord account (and a verified e-mail address) to play online
        NO_GAME_TOKEN,        // signed in, but no game token with 4 hours left (prepare() gets one; offline until then)
    }

    /**
     * A game build online play is verified on: its profile's game.tsv online_verified row (shared code names no game, rule P5). version is the build row's
     * display version, main its main build ID (32 hex digits), name the game's name in its profile.
     */
    public static final class Build {
        public final String titleId, name, version, main;
        Build(String titleId, String name, String version, String main) { this.titleId = titleId; this.name = name; this.version = version; this.main = main; }
    }

    /** The builds of one profile line's column 45 (build.gradle onlineVerifiedOf: "<version>|<main build ID>", ';' between them); a malformed entry is left out */
    static List<Build> parse(String titleId, String name, String column) {
        List<Build> out = new ArrayList<>();
        if (titleId == null || column == null) return out;
        for (String e : column.split(";")) {
            String[] f = e.trim().split("\\|");
            if (f.length == 2 && f[0].matches("\\d+(\\.\\d+)*") && f[1].matches("[0-9a-f]{32}")) out.add(new Build(titleId, name, f[0], f[1]));
        }
        return out;
    }

    /** The verified build of a title among builds that main is, or null */
    static Build match(List<Build> builds, String main) {
        String b = main == null ? "" : main.trim().toLowerCase(Locale.ROOT);
        if (b.length() < 16) return null;
        for (Build v : builds) if (b.length() >= 32 ? b.startsWith(v.main) : v.main.startsWith(b)) return v;
        return null;
    }

    /** A game token with less than this left is not handed to a start (#1195: at least 4 h, else the start is offline) */
    public static final long MIN_TOKEN_MS = 4 * 3600_000L;

    public final Reason reason;
    public final String requiredVersion;   // the version online play needs (NEEDS_UPDATE, and every verified game: the one it runs, else the last verified); null for a game that is not verified
    public final String game;              // the game's name in its profile, for a verified game; null otherwise
    public final String detail;            // Nextendo's own words for a refusal, when it gave some; null otherwise

    private OnlineStatus(Reason r, String version, String game, String detail) { reason = r; requiredVersion = version; this.game = game; this.detail = detail; }

    public boolean available() { return reason == Reason.AVAILABLE; }

    /**
     * The decision. configured: the build has a Nextendo application; signedIn: a refresh token is kept; verified: the title's verified builds (empty: none);
     * build: main's build ID as the launcher knows it (PN_BUILD_ID, 16 to 64 hex digits; null when unknown); tokenMsLeft: the kept game token's time left (0
     * without one); refused: the last refusal Nextendo gave this account (APP_SUSPENDED, DISCORD_NOT_LINKED) since its last game token, else null, with its
     * words in detail. A game verified at several versions that runs none of them needs the last one listed.
     */
    public static OnlineStatus decide(boolean configured, boolean signedIn, List<Build> verified, String build, long tokenMsLeft, Reason refused, String detail) {
        Build last = verified == null || verified.isEmpty() ? null : verified.get(verified.size() - 1);
        String version = last == null ? null : last.version, game = last == null ? null : last.name;
        if (!configured) return new OnlineStatus(Reason.NO_APPLICATION, version, game, null);
        if (!signedIn) return new OnlineStatus(Reason.SIGNED_OUT, version, game, null);
        if (last == null) return new OnlineStatus(Reason.NOT_VERIFIED, null, null, null);
        String b = build == null ? "" : build.trim();
        if (b.length() < 16) return new OnlineStatus(Reason.BUILD_UNKNOWN, version, game, null);
        Build v = match(verified, b);
        if (v == null) return new OnlineStatus(Reason.NEEDS_UPDATE, version, game, null);
        if (refused == Reason.APP_SUSPENDED || refused == Reason.DISCORD_NOT_LINKED) return new OnlineStatus(refused, v.version, game, detail);
        if (tokenMsLeft < MIN_TOKEN_MS) return new OnlineStatus(Reason.NO_GAME_TOKEN, v.version, game, detail);
        return new OnlineStatus(Reason.AVAILABLE, v.version, game, null);
    }

    /** What a refusal of /api/nex-token (HTTP status and Nextendo's error words) means for the status: APP_SUSPENDED, DISCORD_NOT_LINKED, or null for any other */
    static Reason refusal(int http, String words) {
        String w = words == null ? "" : words.toLowerCase(Locale.ROOT);
        if (w.contains("discord") || w.contains("e-mail") || w.contains("email") || w.contains("dev_conditions")) return Reason.DISCORD_NOT_LINKED;
        if (w.contains("suspend") || w.contains("banned") || w.contains("disabled") || w.contains("revoked") || w.contains("application")) return Reason.APP_SUSPENDED;
        return null;
    }

    @Override public String toString() {
        return reason + (requiredVersion != null ? " (needs " + requiredVersion + ")" : "") + (detail != null ? ": " + detail : "");
    }
}
