package com.yinfeng.indexer.engine.scheduler;

import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.engine.runner.Ingestor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 基于 JDK 21 虚拟线程的多链调度器（故障隔离 + 优雅停机）。
 * JDK 21 virtual-thread multi-chain scheduler with fault isolation and graceful shutdown.
 */
public class ChainScheduler implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(ChainScheduler.class);

    public record ChainWorkerSpec(String network, Ingestor ingestor, Duration pollInterval) {}

    private final List<ChainWorkerSpec> specs;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final List<Thread> threads = new ArrayList<>();

    public ChainScheduler(List<ChainWorkerSpec> specs) {
        this.specs = List.copyOf(specs);
    }

    public void start() {
        if (!running.compareAndSet(false, true)) return;
        for (ChainWorkerSpec spec : specs) {
            Duration poll = spec.pollInterval() == null || spec.pollInterval().isZero()
                    ? Duration.ofSeconds(12) : spec.pollInterval();
            Thread vt = Thread.ofVirtual()
                    .name("indexer-" + spec.network())
                    .start(() -> runLoop(spec.network(), spec.ingestor(), poll));
            threads.add(vt);
        }
    }

    private void runLoop(String network, Ingestor ingestor, Duration pollInterval) {
        log.info("chain scheduler started for {}", network);
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                long n = ingestor.syncOnce();
                if (n == 0L) {
                    Thread.sleep(pollInterval);
                }
            } catch (IndexerException.ReorgTooDeepException fatal) {
                log.error("FATAL reorg too deep on {}; halting chain worker: {}", network, fatal.getMessage());
                break;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ex) {
                log.error("sync error on {}: {}", network, ex.getMessage());
                try {
                    Thread.sleep(pollInterval);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        log.info("chain scheduler stopped for {}", network);
    }

    @Override
    public void close() {
        running.set(false);
        for (Thread t : threads) t.interrupt();
        for (Thread t : threads) {
            try {
                t.join(5000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
