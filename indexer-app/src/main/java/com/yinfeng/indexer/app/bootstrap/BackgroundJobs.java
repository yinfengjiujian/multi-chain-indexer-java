package com.yinfeng.indexer.app.bootstrap;

import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.chains.evm.blocktime.BlockTimeResolver;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.engine.backfill.BackfillWorker;
import com.yinfeng.indexer.engine.registry.Registries;
import com.yinfeng.indexer.engine.runner.Ingestor;
import com.yinfeng.indexer.engine.scope.Scopes;
import com.yinfeng.indexer.engine.tokenmeta.TokenMetaWorker;
import com.yinfeng.indexer.engine.webhook.WebhookWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
class BackgroundJobs {
    private static final Logger log = LoggerFactory.getLogger(BackgroundJobs.class);
    private final StorePorts.BackfillStore backfill;
    private final StorePorts.IngestStore ingest;
    private final StorePorts.WatchedAddressStore addresses;
    private final StorePorts.TokenMetaStore tokens;
    private final NetworkRegistry networks;
    private final WebhookWorker webhook;
    private final List<Runnable> backfills = new ArrayList<>();
    private final List<Runnable> enrichments = new ArrayList<>();
    private final List<Runnable> reloads = new ArrayList<>();
    private volatile boolean started;
    private boolean deliverWebhooks;

    BackgroundJobs(StorePorts.BackfillStore backfill, StorePorts.IngestStore ingest,
                   StorePorts.WatchedAddressStore addresses, StorePorts.TokenMetaStore tokens,
                   StorePorts.WebhookStore webhooks, NetworkRegistry networks) {
        this.backfill = backfill;
        this.ingest = ingest;
        this.addresses = addresses;
        this.tokens = tokens;
        this.networks = networks;
        this.webhook = new WebhookWorker(webhooks);
    }

    void registerBackfill(ChainFactory.Chain chain, Registries.DecoderRegistry decoders) {
        var worker = new BackfillWorker(backfill, ingest, networks.providers(), decoders,
                chain.adapter(), chain.scanner(), new BlockTimeResolver(chain.scanner(), chain.adapter()), chain.id());
        backfills.add(worker::runOnce);
    }

    void registerLive(ChainFactory.Chain chain, List<Ingestor.TaskBinding> tasks) {
        enrichments.add(new TokenMetaWorker(tokens, chain.tokenResolver(), chain.id())::enrichOnce);
        var scopes = Scopes.extractAddressScopes(tasks.stream().map(Ingestor.TaskBinding::scope).toList());
        if (!scopes.isEmpty()) {
            reloads.add(new Scopes.AddressReloader(addresses, chain.id(), scopes)::reloadOnce);
        }
    }

    void start(boolean runIndexer) {
        deliverWebhooks = runIndexer;
        started = true;
    }

    void stop() {
        started = false;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 10_000)
    void runTokenMeta() {
        if (started) enrichments.forEach(job -> run("tokenmeta", job));
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 5_000)
    void runAddressReload() {
        if (started) reloads.forEach(job -> run("address reload", job));
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 5_000)
    void runWebhookDeliveries() {
        if (started && deliverWebhooks) run("webhook worker", webhook::deliverDueOnce);
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 6_000)
    void runBackfills() {
        if (started) backfills.forEach(job -> run("backfill worker", job));
    }

    private void run(String name, Runnable job) {
        try {
            job.run();
        } catch (RuntimeException ex) {
            log.warn("{} error: {}", name, ex.getMessage());
        }
    }
}
