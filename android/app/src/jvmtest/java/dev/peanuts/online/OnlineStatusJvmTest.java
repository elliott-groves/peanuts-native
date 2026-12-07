package dev.peanuts.online;

import dev.peanuts.online.OnlineStatus.Reason;

import java.util.Collections;
import java.util.List;

/** PEANUTS: OnlineStatus.parse, match, decide and refusal, on the JVM (peanuts/tests/test_online_verified.py) */
public final class OnlineStatusJvmTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    // A profile line's column 45 as build.gradle writes it (game.tsv online_verified): the fixture's own values, as the profiles have none in code
    private static final String MK = "0100152000022000", MAIN = "158c0c7399aabd7bf83795c2ef3484c7", OLD = "2c336a9bcf79c3040ce506cdd391b578";
    private static final List<OnlineStatus.Build> V = OnlineStatus.parse(MK, "Mario Kart 8 Deluxe", "4.0.1|" + MAIN), NONE = Collections.emptyList();
    private static final long H = 3600_000L;
    private static void is(OnlineStatus s, Reason r, String what) { check(s.reason == r, what + ": " + s); }

    public static void main(String[] args) {
        // the column
        check(V.size() == 1 && V.get(0).version.equals("4.0.1") && V.get(0).main.equals(MAIN) && V.get(0).name.equals("Mario Kart 8 Deluxe") && V.get(0).titleId.equals(MK), "parse one");
        List<OnlineStatus.Build> two = OnlineStatus.parse(MK, "MK", "4.0.0|" + OLD + ";4.0.1|" + MAIN);
        check(two.size() == 2 && two.get(1).version.equals("4.0.1"), "parse two, in order");
        check(OnlineStatus.parse(MK, "MK", "").isEmpty(), "parse: an empty column");
        check(OnlineStatus.parse(MK, "MK", "4.0.1|" + MAIN.toUpperCase() + ";x|" + MAIN + ";4.0.1;4.0.1|158c").isEmpty(), "parse: malformed entries left out");
        check(OnlineStatus.parse(null, "MK", "4.0.1|" + MAIN).isEmpty(), "parse: no title");
        check(OnlineStatus.match(V, MAIN) != null && OnlineStatus.match(V, OLD) == null && OnlineStatus.match(V, "158c0c") == null, "match");

        is(OnlineStatus.decide(true, true, V, MAIN, 20 * H, null, null), Reason.AVAILABLE, "verified build, account, token");
        is(OnlineStatus.decide(true, true, V, MAIN.toUpperCase() + "00000000000000000000000000000000", 20 * H, null, null), Reason.AVAILABLE, "the whole 64-digit id, any case");
        is(OnlineStatus.decide(true, true, V, MAIN.substring(0, 16), 20 * H, null, null), Reason.AVAILABLE, "the host's 16-digit id");
        is(OnlineStatus.decide(false, true, V, MAIN, 20 * H, null, null), Reason.NO_APPLICATION, "no application in the build");
        is(OnlineStatus.decide(true, false, V, MAIN, 20 * H, null, null), Reason.SIGNED_OUT, "signed out");
        is(OnlineStatus.decide(true, true, NONE, "21450c647b8c5940ed5b68218ea128fd", 20 * H, null, null), Reason.NOT_VERIFIED, "a game not verified");
        is(OnlineStatus.decide(true, true, null, MAIN, 20 * H, null, null), Reason.NOT_VERIFIED, "no list");
        OnlineStatus up = OnlineStatus.decide(true, true, V, OLD, 20 * H, null, null);
        is(up, Reason.NEEDS_UPDATE, "another build of a verified game");
        check("4.0.1".equals(up.requiredVersion) && "Mario Kart 8 Deluxe".equals(up.game), "the version it needs: " + up.requiredVersion);
        OnlineStatus older = OnlineStatus.decide(true, true, two, OLD, 20 * H, null, null);
        is(older, Reason.AVAILABLE, "one of two verified builds");
        check("4.0.0".equals(older.requiredVersion), "the version it runs: " + older.requiredVersion);
        check("4.0.1".equals(OnlineStatus.decide(true, true, two, "21450c647b8c5940ed5b68218ea128fd", 20 * H, null, null).requiredVersion), "neither: the last listed");
        is(OnlineStatus.decide(true, true, V, null, 20 * H, null, null), Reason.BUILD_UNKNOWN, "the build not known yet");
        is(OnlineStatus.decide(true, true, V, "158c0c", 20 * H, null, null), Reason.BUILD_UNKNOWN, "too short an id");
        is(OnlineStatus.decide(true, true, V, MAIN, 4 * H - 1, null, null), Reason.NO_GAME_TOKEN, "a token with less than 4 h");
        is(OnlineStatus.decide(true, true, V, MAIN, 4 * H, null, null), Reason.AVAILABLE, "a token with 4 h");
        is(OnlineStatus.decide(true, true, V, MAIN, 0, null, null), Reason.NO_GAME_TOKEN, "no token");
        is(OnlineStatus.decide(true, true, V, MAIN, 20 * H, Reason.DISCORD_NOT_LINKED, "link discord"), Reason.DISCORD_NOT_LINKED, "Discord not linked");
        is(OnlineStatus.decide(true, true, V, MAIN, 0, Reason.APP_SUSPENDED, "suspended"), Reason.APP_SUSPENDED, "the application suspended");
        is(OnlineStatus.decide(true, true, V, OLD, 20 * H, Reason.APP_SUSPENDED, null), Reason.NEEDS_UPDATE, "the version comes first");
        check(OnlineStatus.refusal(403, "discord_not_linked") == Reason.DISCORD_NOT_LINKED, "refusal: discord");
        check(OnlineStatus.refusal(403, "account suspended") == Reason.APP_SUSPENDED, "refusal: suspended");
        check(OnlineStatus.refusal(403, "insufficient_scope") == null, "refusal: a scope is no account state");
        check(OnlineStatus.refusal(503, null) == null, "refusal: none");
        System.out.println("ok");
    }
}
