package edu.usc.sudoku.game;

import java.util.concurrent.atomic.AtomicReference;

/**
 * One-shot board worker: READY -> RUNNING -> STOPPED, or READY -> STOPPED.
 * Moves may queue before the executor starts the worker. STOPPED is terminal, including
 * interruption/failure; concurrent or repeated run() calls cannot start a second consumer.
 */
public final class WorkerLifecycle {
    public enum State { READY, RUNNING, STOPPED }

    private final AtomicReference<State> state = new AtomicReference<>(State.READY);

    public boolean start() {
        return state.compareAndSet(State.READY, State.RUNNING);
    }

    public void stop() {
        state.set(State.STOPPED);
    }

    public boolean acceptsWork() {
        return state.get() != State.STOPPED;
    }

    public State state() {
        return state.get();
    }
}
