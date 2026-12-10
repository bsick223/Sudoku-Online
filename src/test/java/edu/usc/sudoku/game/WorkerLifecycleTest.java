package edu.usc.sudoku.game;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class WorkerLifecycleTest {
    @Test
    void concurrentStartsHaveOneConsumerAndStopIsTerminal() throws Exception {
        WorkerLifecycle lifecycle = new WorkerLifecycle();
        assertThat(lifecycle.acceptsWork()).isTrue(); // moves can queue before executor startup
        AtomicInteger started = new AtomicInteger();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 40; i++) {
                executor.submit(() -> { if (lifecycle.start()) started.incrementAndGet(); });
            }
        }
        assertThat(started.get()).isEqualTo(1);
        assertThat(lifecycle.state()).isEqualTo(WorkerLifecycle.State.RUNNING);
        lifecycle.stop();
        lifecycle.stop();
        assertThat(lifecycle.acceptsWork()).isFalse();
        assertThat(lifecycle.start()).isFalse();
    }

    @Test
    void stoppingBeforeExecutionPreventsStartup() {
        WorkerLifecycle lifecycle = new WorkerLifecycle();
        lifecycle.stop();
        assertThat(lifecycle.start()).isFalse();
        assertThat(lifecycle.state()).isEqualTo(WorkerLifecycle.State.STOPPED);
    }
}
