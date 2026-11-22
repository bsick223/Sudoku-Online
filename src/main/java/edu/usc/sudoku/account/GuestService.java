package edu.usc.sudoku.account;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;

import edu.usc.sudoku.match.MatchRepository;
import edu.usc.sudoku.match.MatchRepository.GameRecord;
import edu.usc.sudoku.rating.LevelInfo;
import edu.usc.sudoku.rating.LevelService;
import edu.usc.sudoku.security.GuestPrincipal;
import edu.usc.sudoku.security.Tokens;

/**
 * "Play as guest". A guest gets a random token stored in their browser; the server keeps only its
 * SHA-256 hash. Returning with the same token resumes the same guest, with their XP and games.
 */
@Service
public class GuestService {

    /** A started or resumed guest session. {@code token} goes back to the browser. */
    public record GuestSession(GuestPrincipal principal, String token, boolean created) {
    }

    /** What a guest has done so far (shown on the profile tab with an invitation to sign up). */
    public record GuestProgress(String name, LevelInfo level, int played, int won, int practiceSolved) {
    }

    private final GuestRepository guests;
    private final MatchRepository matches;
    private final Clock clock;

    public GuestService(GuestRepository guests, MatchRepository matches, Clock clock) {
        this.guests = guests;
        this.matches = matches;
        this.clock = clock;
    }

    public GuestSession startOrResume(String token) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (Tokens.looksValid(token)) {
            String key = Tokens.sha256(token);
            var existing = guests.find(key);
            if (existing.isPresent()) {
                guests.touch(key, now);
                return new GuestSession(new GuestPrincipal(key, existing.get().guestName()), token, false);
            }
        }
        String fresh = Tokens.newToken();
        String key = Tokens.sha256(fresh);
        String name = "Guest " + (1000 + Tokens.randomInt(9000));
        guests.insert(key, name, now);
        return new GuestSession(new GuestPrincipal(key, name), fresh, true);
    }

    public GuestProgress progress(GuestPrincipal guest) {
        List<GameRecord> games = matches.gamesForGuest(guest.guestKey());
        int played = (int) games.stream().filter(g -> !g.isPractice()).count();
        int won = (int) games.stream().filter(GameRecord::won).count();
        int practice = (int) games.stream().filter(GameRecord::isPractice).count();
        return new GuestProgress(guest.guestName(), LevelService.levelFor(guests.getXp(guest.guestKey())),
                played, won, practice);
    }
}
