package com.aquagrow.finance.support;

import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Runs work at the same moment, each on its own thread as the calling thread's user. */
public final class Race {

    public record Result(Object value, RuntimeException error) {
        public boolean succeeded() {
            return error == null;
        }
    }

    private Race() {
    }

    public static List<Result> race(Supplier<?>... work) throws Exception {
        Caller caller = CallerContext.get();
        CyclicBarrier start = new CyclicBarrier(work.length);
        try (ExecutorService threads = Executors.newFixedThreadPool(work.length)) {
            List<Future<Result>> running = Arrays.stream(work).map(w -> threads.submit(() -> {
                CallerContext.set(caller);
                start.await(20, TimeUnit.SECONDS);
                try {
                    return new Result(w.get(), null);
                } catch (RuntimeException e) {
                    return new Result(null, e);
                }
            })).toList();
            List<Result> results = new java.util.ArrayList<>();
            for (Future<Result> result : running) {
                results.add(result.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
    }
}
