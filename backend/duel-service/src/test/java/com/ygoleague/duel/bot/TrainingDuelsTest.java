package com.ygoleague.duel.bot;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/** The training duels' run (YGO-233) finishes when a duel never returns from the engine. */
class TrainingDuelsTest {

    @Test
    void aDuelThatNeverEndsIsLeftOutAndNamed() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            return t;
        });
        AtomicLong done = new AtomicLong();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            boolean stuck = i == 3;
            futures.add(pool.submit(() -> {
                if (stuck) never.await();
                done.incrementAndGet();
                return null;
            }));
        }
        List<Integer> left = TrainingDuels.waitOrLeaveStuck(futures, done, 2, 100, 300);
        assertThat(left).containsExactly(103);
        assertThat(done.get()).isEqualTo(5);
        pool.shutdownNow();
    }

    @Test
    void aRunWithoutStuckDuelsWaitsForAll() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicLong done = new AtomicLong();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 6; i++) futures.add(pool.submit(() -> {
            Thread.sleep(50);
            return done.incrementAndGet();
        }));
        assertThat(TrainingDuels.waitOrLeaveStuck(futures, done, 2, 0, 10_000)).isEmpty();
        assertThat(done.get()).isEqualTo(6);
        pool.shutdown();
    }
}
