package edu.usc.sudoku.puzzle;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import edu.usc.sudoku.config.SudokuProperties;

/**
 * Keeps a few ready-made puzzles per difficulty so a match can start the moment two players are
 * paired. Background worker threads ("puzzle-generator-N") refill each pool whenever a puzzle is
 * taken or a player joins a queue, which implements the specification's "while players are queued
 * without a board, generate one".
 *
 * <p>Each {@link BlockingQueue} is the hand-off point between generator threads (producers) and the
 * matchmaker thread (consumer).
 */
@Component
public class PuzzlePool implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(PuzzlePool.class);

    private final Map<Difficulty, BlockingQueue<SudokuPuzzle>> ready = new EnumMap<>(Difficulty.class);
    private enum RefillState { IDLE, REFILLING }

    private final Map<Difficulty, AtomicReference<RefillState>> refilling = new EnumMap<>(Difficulty.class);
    private final ExecutorService workers;
    private final SudokuSolver solver = new SudokuSolver();

    public PuzzlePool(SudokuProperties properties) {
        int capacity = Math.max(1, properties.puzzles().poolSize());
        for (Difficulty difficulty : Difficulty.values()) {
            ready.put(difficulty, new ArrayBlockingQueue<>(capacity));
            refilling.put(difficulty, new AtomicReference<>(RefillState.IDLE));
        }
        AtomicInteger threadNumber = new AtomicInteger(1);
        workers = Executors.newFixedThreadPool(Math.max(1, properties.puzzles().generatorThreads()), runnable -> {
            Thread thread = new Thread(runnable, "puzzle-generator-" + threadNumber.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Fills every pool in the background once the server is up. */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        for (Difficulty difficulty : Difficulty.values()) {
            refill(difficulty);
        }
    }

    /**
     * Takes a ready puzzle, or generates one on the calling thread if the pool is momentarily empty
     * (a few milliseconds for easy, rarely more than a few hundred for hard).
     */
    public SudokuPuzzle take(Difficulty difficulty) {
        SudokuPuzzle puzzle = ready.get(difficulty).poll();
        if (puzzle == null) {
            puzzle = newGenerator().generate(difficulty);
        }
        refill(difficulty);
        return puzzle;
    }

    /** Called when a player joins a queue so a board is waiting by the time an opponent appears. */
    public void prefetch(Difficulty difficulty) {
        refill(difficulty);
    }

    public int available(Difficulty difficulty) {
        return ready.get(difficulty).size();
    }

    private void refill(Difficulty difficulty) {
        AtomicReference<RefillState> busy = refilling.get(difficulty);
        if (!busy.compareAndSet(RefillState.IDLE, RefillState.REFILLING)) {
            return; // a worker is already refilling this difficulty
        }
        try {
            workers.execute(() -> {
                BlockingQueue<SudokuPuzzle> pool = ready.get(difficulty);
                try {
                    while (pool.remainingCapacity() > 0 && !Thread.currentThread().isInterrupted()) {
                        if (!pool.offer(newGenerator().generate(difficulty))) {
                            break;
                        }
                    }
                } catch (RuntimeException e) {
                    log.warn("Puzzle generation failed for {}", difficulty.id(), e);
                } finally {
                    busy.set(RefillState.IDLE);
                }
            });
        } catch (RejectedExecutionException e) {
            busy.set(RefillState.IDLE); // shutting down
        }
    }

    private PuzzleGenerator newGenerator() {
        return new PuzzleGenerator(solver, new java.util.Random());
    }

    @Override
    public void destroy() {
        workers.shutdownNow();
    }
}
