package edu.usc.sudoku.match;

import static edu.usc.sudoku.match.CompetitiveMatchTest.SOLUTION;
import static edu.usc.sudoku.match.CompetitiveMatchTest.START;
import static edu.usc.sudoku.match.CompetitiveMatchTest.WAIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.player.GuestPlayer;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/** "Allow previews?" at the start of a match, and previews of the opponent's board. */
class PreviewTest {

    /** 50 ms countdown, 2 s to answer, 3 previews of 5 s. */
    static final MatchTimings TIMINGS = new MatchTimings(50, 60_000, 400, 2_000, 3, 5_000);

    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final Fakes.Notifier notifier = new Fakes.Notifier();
    private final Fakes.Recorder recorder = new Fakes.Recorder();
    private final Player alice = new RegisteredPlayer(1, "alice", "fox", 1000);
    private final Player bob = new GuestPlayer("bobkey", "Guest 1234");
    /** Alice's previews.decided message from {@link #startWithVotes}. */
    private Map<String, Object> decidedForAlice;

    @AfterEach
    void tearDown() {
        threads.shutdownNow();
    }

    private CompetitiveMatch create(GameMode mode, Player first, Player second, MatchTimings timings) {
        SudokuPuzzle puzzle = SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION);
        CompetitiveMatch match = new CompetitiveMatch("5", mode, puzzle, first, second, timings, notifier, recorder,
                threads, Clock.systemUTC());
        threads.execute(match);
        return match;
    }

    /** A casual match where both players answer; returns once play has started. */
    private CompetitiveMatch startWithVotes(boolean aliceAllows, boolean bobAllows) throws InterruptedException {
        CompetitiveMatch match = create(GameMode.CASUAL, alice, bob, TIMINGS);
        Map<String, Object> found = notifier.await(alice.getPlayerID(), "match.found", WAIT);
        assertThat(((Map<?, ?>) found.get("previews")).get("offered")).isEqualTo(true);
        match.votePreviews(alice.getPlayerID(), aliceAllows);
        match.votePreviews(bob.getPlayerID(), bobAllows);
        decidedForAlice = notifier.await(alice.getPlayerID(), "previews.decided", WAIT);
        notifier.await(alice.getPlayerID(), "match.started", WAIT);
        notifier.await(bob.getPlayerID(), "match.started", WAIT);
        return match;
    }

    @Test
    @DisplayName("Both allow: previews are on, and the match starts as soon as both have answered")
    void bothAllow() throws Exception {
        long before = System.currentTimeMillis();
        CompetitiveMatch match = create(GameMode.CASUAL, alice, bob, TIMINGS);
        notifier.await(alice.getPlayerID(), "match.found", WAIT);
        match.votePreviews(alice.getPlayerID(), true);
        match.votePreviews(bob.getPlayerID(), true);
        Map<String, Object> decided = notifier.await(alice.getPlayerID(), "previews.decided", WAIT);
        assertThat(decided).containsEntry("enabled", true).containsEntry("uses", 3)
                .containsEntry("yourVote", true).containsEntry("opponentVote", true);
        notifier.await(alice.getPlayerID(), "match.started", WAIT);
        assertThat(System.currentTimeMillis() - before).as("didn't wait out the 2 s vote").isLessThan(1_500);
    }

    @Test
    @DisplayName("A preview shows which cells the opponent filled, never their numbers; 3 per player")
    void previewShowsProgressNotNumbers() throws Exception {
        CompetitiveMatch match = startWithVotes(true, true);
        match.submitMove(bob.getPlayerID(), 0, 2, 4); // correct
        match.submitMove(bob.getPlayerID(), 0, 3, 9); // wrong (the answer is 6)
        notifier.await(bob.getPlayerID(), "move.result", WAIT);
        notifier.await(bob.getPlayerID(), "move.result", WAIT);

        match.requestPreview(alice.getPlayerID());
        Map<String, Object> shown = notifier.await(alice.getPlayerID(), "preview.show", WAIT);
        String cells = (String) shown.get("cells");
        assertThat(cells).hasSize(81).matches("[g012]{81}"); // no digits from the board
        assertThat(cells.charAt(0)).isEqualTo('g');         // a starting number
        assertThat(cells.charAt(2)).isEqualTo('1');         // bob's correct entry
        assertThat(cells.charAt(3)).isEqualTo('2');         // bob's wrong entry
        assertThat(cells.charAt(5)).isEqualTo('0');         // still empty
        assertThat(shown).containsEntry("usesLeft", 2).containsEntry("durationMs", 5_000L);

        Map<String, Object> told = notifier.await(bob.getPlayerID(), "preview.used", WAIT);
        assertThat(told).containsEntry("by", "alice").containsEntry("usesLeft", 2);

        match.requestPreview(alice.getPlayerID());
        match.requestPreview(alice.getPlayerID());
        assertThat(notifier.await(alice.getPlayerID(), "preview.show", WAIT).get("usesLeft")).isEqualTo(1);
        assertThat(notifier.await(alice.getPlayerID(), "preview.show", WAIT).get("usesLeft")).isEqualTo(0);
        match.requestPreview(alice.getPlayerID());
        assertThat(notifier.await(alice.getPlayerID(), "preview.rejected", WAIT).get("reason").toString())
                .contains("used all");

        // bob's previews are his own
        match.requestPreview(bob.getPlayerID());
        assertThat(notifier.await(bob.getPlayerID(), "preview.show", WAIT).get("usesLeft")).isEqualTo(2);
    }

    @Test
    @DisplayName("If either player says no, nobody gets previews")
    void oneDeclines() throws Exception {
        CompetitiveMatch match = startWithVotes(true, false);
        assertThat(decidedForAlice).containsEntry("enabled", false).containsEntry("opponentVote", false);
        match.requestPreview(alice.getPlayerID());
        assertThat(notifier.await(alice.getPlayerID(), "preview.rejected", WAIT).get("reason").toString())
                .contains("off");
    }

    @Test
    @DisplayName("No answer in time counts as no; the match still starts")
    void noAnswer() throws Exception {
        CompetitiveMatch match = create(GameMode.CASUAL, alice, bob, new MatchTimings(50, 60_000, 5_000, 300, 3, 5_000));
        match.votePreviews(alice.getPlayerID(), true);
        Map<String, Object> decided = notifier.await(alice.getPlayerID(), "previews.decided", WAIT);
        assertThat(decided).containsEntry("enabled", false).containsEntry("yourVote", true);
        assertThat(decided.get("opponentVote")).isNull();
        notifier.await(alice.getPlayerID(), "match.started", WAIT);
        assertThat(match.isOver()).isFalse();
    }

    @Test
    @DisplayName("A player's first answer counts; a reload while answering gets the question back")
    void firstAnswerCountsAndReloadShowsQuestion() throws Exception {
        CompetitiveMatch match = create(GameMode.CASUAL, alice, bob, TIMINGS);
        notifier.await(alice.getPlayerID(), "match.found", WAIT);
        match.votePreviews(alice.getPlayerID(), false);
        match.votePreviews(alice.getPlayerID(), true);
        Thread.sleep(200);
        Map<?, ?> previews = (Map<?, ?>) match.stateFor(bob.getPlayerID()).get("previews");
        assertThat(previews.get("voting")).isEqualTo(true);
        assertThat(previews.get("yourVote")).isNull();
        assertThat((Long) previews.get("voteMsLeft")).isPositive();
        match.votePreviews(bob.getPlayerID(), true);
        assertThat(notifier.await(alice.getPlayerID(), "previews.decided", WAIT).get("enabled")).isEqualTo(false);
    }

    @Test
    @DisplayName("Ranked individual boards ask too; shared boards never offer previews")
    void whichModes() throws Exception {
        Player bobAccount = new RegisteredPlayer(2, "bob", "owl", 1000);
        create(GameMode.RANKED, alice, bobAccount, TIMINGS);
        Map<String, Object> ranked = notifier.await(alice.getPlayerID(), "match.found", WAIT);
        assertThat(((Map<?, ?>) ranked.get("previews")).get("offered")).isEqualTo(true);

        Player carol = new RegisteredPlayer(3, "carol", "cat", 1000);
        Player dave = new RegisteredPlayer(4, "dave", "owl", 1000);
        CompetitiveMatch shared = create(GameMode.SHARED, carol, dave, TIMINGS);
        Map<String, Object> found = notifier.await(carol.getPlayerID(), "match.found", WAIT);
        assertThat(((Map<?, ?>) found.get("previews")).get("offered")).isEqualTo(false);
        assertThatThrownBy(() -> shared.votePreviews(carol.getPlayerID(), true))
                .isInstanceOf(IllegalStateException.class);
        notifier.await(carol.getPlayerID(), "match.started", WAIT); // no question, no wait
    }
}
