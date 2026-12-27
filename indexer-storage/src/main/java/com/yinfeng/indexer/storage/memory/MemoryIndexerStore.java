package com.yinfeng.indexer.storage.memory;

import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 与 PostgreSQL 存储严格同语义的内存实现（供测试环境空 DSN 试跑与无外部依赖单测使用）。
 * In-memory store matching PostgreSQL semantics for dry runs and dependency-free unit tests.
 */
public class MemoryIndexerStore implements
        StorePorts.IngestStore,
        StorePorts.QueryStore,
        StorePorts.AdminStore,
        StorePorts.BackfillStore,
        StorePorts.GapStore,
        StorePorts.TokenMetaStore {

    private final AtomicLong seq = new AtomicLong(1);
    private final Set<Long> heldLocks = new HashSet<>();
    private final Map<Long, CoreModels.NetworkInfo> networks = new LinkedHashMap<>();
    private final Map<Long, Map<Long, CoreModels.RawBlock>> blocks = new HashMap<>();
    private final Map<Long, Map<String, CoreModels.TaskSpec>> tasks = new HashMap<>();
    private final Map<Long, Map<String, CoreModels.CursorTip>> cursors = new HashMap<>();
    private final Map<Long, Map<String, Long>> reorgCounts = new HashMap<>();
    private final Map<Long, List<CoreModels.StoredTransfer>> transfers = new HashMap<>();
    private final Map<Long, Set<String>> dedupKeys = new HashMap<>();
    private final Map<Long, Map<String, PlatformModels.TokenMeta>> tokens = new HashMap<>();
    private final Map<Long, PlatformModels.WatchedAddress> watched = new LinkedHashMap<>();
    private final Map<Long, PlatformModels.WebhookEndpoint> endpoints = new LinkedHashMap<>();
    private final Map<Long, PlatformModels.WebhookDelivery> deliveries = new LinkedHashMap<>();
    private final Map<Long, PlatformModels.FailedEvent> failedEvents = new LinkedHashMap<>();
    private final Map<Long, PlatformModels.BackfillJob> backfillJobs = new LinkedHashMap<>();
    private final Map<Long, PlatformModels.SyncGap> syncGaps = new LinkedHashMap<>();

    @Override
    public synchronized StorePorts.AdvisoryLock acquireAdvisoryLock(long lockKey) {
        if (!heldLocks.add(lockKey)) {
            throw new IndexerException.LockHeldException("memory lock already held: " + lockKey);
        }
        return () -> {
            synchronized (MemoryIndexerStore.this) {
                heldLocks.remove(lockKey);
            }
        };
    }

    @Override
    public synchronized long ensureNetwork(CoreModels.NetworkIdentity id) {
        for (CoreModels.NetworkInfo info : networks.values()) {
            if (info.network().equals(id.network())) {
                if (info.chainType() != id.chainType() || !info.nativeChainId().equalsIgnoreCase(id.nativeChainId())) {
                    throw new IndexerException.NetworkMismatchException("network mismatch for " + id.network());
                }
                return info.id();
            }
        }
        long netId = seq.getAndIncrement();
        networks.put(netId, new CoreModels.NetworkInfo(netId, id.chainType(), id.network(), id.nativeChainId(),
                id.genesisHash() == null ? "" : id.genesisHash(), true));
        return netId;
    }

    @Override
    public synchronized List<CoreModels.NetworkInfo> listNetworks() {
        return new ArrayList<>(networks.values());
    }

    @Override
    public synchronized void syncTasks(long chainNetworkId, List<CoreModels.TaskSpec> taskSpecs) {
        Map<String, CoreModels.TaskSpec> m = tasks.computeIfAbsent(chainNetworkId, k -> new LinkedHashMap<>());
        for (CoreModels.TaskSpec spec : taskSpecs) {
            m.put(spec.taskKey(), spec);
        }
    }

    @Override
    public synchronized CoreModels.CursorTip getNetworkCursor(long chainNetworkId) {
        Map<String, CoreModels.CursorTip> m = cursors.get(chainNetworkId);
        if (m == null || m.isEmpty()) {
            return new CoreModels.CursorTip(0L, "", false);
        }
        return m.values().stream()
                .filter(CoreModels.CursorTip::found)
                .min(Comparator.comparingLong(CoreModels.CursorTip::height))
                .orElse(new CoreModels.CursorTip(0L, "", false));
    }

    @Override
    public synchronized Optional<CoreModels.RawBlock> getRawBlock(long chainNetworkId, long height) {
        Map<Long, CoreModels.RawBlock> m = blocks.get(chainNetworkId);
        return m == null ? Optional.empty() : Optional.ofNullable(m.get(height));
    }

    @Override
    public synchronized void saveIngestBatch(long chainNetworkId, List<CoreModels.RawBlock> newBlocks, List<CoreModels.TaskCommit> commits) {
        saveBatch(chainNetworkId, newBlocks, commits, true);
    }

    @Override
    public synchronized long saveBackfillBatch(long chainNetworkId, List<CoreModels.RawBlock> newBlocks, List<CoreModels.TaskCommit> commits) {
        return saveBatch(chainNetworkId, newBlocks, commits, false);
    }

    private long saveBatch(long netId, List<CoreModels.RawBlock> newBlocks, List<CoreModels.TaskCommit> commits, boolean updateCursor) {
        Map<Long, CoreModels.RawBlock> blkMap = blocks.computeIfAbsent(netId, k -> new HashMap<>());
        for (CoreModels.RawBlock b : newBlocks) {
            blkMap.put(b.height(), b);
        }
        CoreModels.NetworkInfo info = networks.get(netId);
        ChainConstants.ChainType chainType = info == null ? ChainConstants.ChainType.EVM : info.chainType();

        List<CoreModels.StoredTransfer> list = transfers.computeIfAbsent(netId, k -> new ArrayList<>());
        Set<String> seen = dedupKeys.computeIfAbsent(netId, k -> new HashSet<>());
        Map<String, PlatformModels.TokenMeta> tokMap = tokens.computeIfAbsent(netId, k -> new HashMap<>());
        long inserted = 0;

        for (CoreModels.TaskCommit commit : commits) {
            if (commit.records() != null) {
                for (CoreModels.DecodedRecord rec : commit.records()) {
                    CoreModels.DecodedTransfer tr = rec.transfer();
                    if (tr == null) continue;
                    String amountStr = tr.amount() == null ? "0" : tr.amount().toString();
                    String tupleKey = "T|" + tr.txHash() + "|" + tr.tokenAddress() + "|" + tr.fromAddress()
                            + "|" + tr.toAddress() + "|" + amountStr + "|" + tr.transferType().value();
                    String eventKey = "E|" + tr.txHash() + "|" + tr.eventIndex();
                    if (tr.eventIndex().startsWith("alc:")) {
                        if (seen.contains(tupleKey)) continue;
                    } else {
                        if (seen.contains(eventKey) || seen.contains("A|" + tupleKey)) continue;
                    }
                    seen.add(eventKey);
                    if (tr.eventIndex().startsWith("alc:")) {
                        seen.add("A|" + tupleKey);
                    }
                    seen.add(tupleKey);

                    tokMap.computeIfAbsent(tr.tokenAddress(), addr -> new PlatformModels.TokenMeta(
                            seq.getAndIncrement(), netId, addr,
                            tr.tokenSymbol() == null ? "" : tr.tokenSymbol(),
                            "", tr.tokenDecimals(),
                            AddressUtils.tokenTypeFromTransfer(chainType, tr.transferType())));

                    list.add(new CoreModels.StoredTransfer(seq.getAndIncrement(), commit.taskKey(), tr));
                    inserted++;
                    maybeEnqueueWebhooks(netId, commit.taskKey(), updateCursor ? "live" : "backfill", amountStr, tr);
                }
            }
            if (updateCursor) {
                cursors.computeIfAbsent(netId, k -> new HashMap<>())
                        .put(commit.taskKey(), new CoreModels.CursorTip(commit.lastBlock(), commit.lastHash(), true));
            }
        }
        return inserted;
    }

    private void maybeEnqueueWebhooks(long netId, String taskKey, String source, String amountStr, CoreModels.DecodedTransfer tr) {
        String nf = AddressUtils.normalizeQueryAddr(tr.fromAddress());
        String nt = AddressUtils.normalizeQueryAddr(tr.toAddress());
        String matched = null;
        for (PlatformModels.WatchedAddress wa : watched.values()) {
            if (wa.chainNetworkId() == netId && wa.enabled()) {
                if (wa.address().equals(nf)) { matched = nf; break; }
                if (wa.address().equals(nt)) { matched = nt; break; }
            }
        }
        if (matched == null) return;
        String eventId = netId + ":" + tr.txHash() + ":" + tr.eventIndex();
        for (PlatformModels.WebhookEndpoint ep : endpoints.values()) {
            if (ep.chainNetworkId() != netId || !ep.enabled()) continue;
            if (ep.events() != null && !ep.events().isEmpty() && !ep.events().contains("transfer")) continue;
            boolean exists = deliveries.values().stream()
                    .anyMatch(d -> d.endpointId() == ep.id() && d.eventId().equals(eventId));
            if (exists) continue;
            long id = seq.getAndIncrement();
            Instant now = Instant.now();
            String payload = "{\"eventType\":\"transfer\",\"eventId\":\"" + eventId + "\",\"source\":\"" + source
                    + "\",\"amount\":\"" + amountStr + "\",\"matchedAddress\":\"" + matched + "\"}";
            deliveries.put(id, new PlatformModels.WebhookDelivery(
                    id, ep.id(), netId, ep.name(), ep.url(), ep.secretEnvKey(),
                    taskKey, eventId, payload, "pending", 0, 0, "", null, now, now));
        }
    }

    @Override
    public synchronized void rollbackNetworkFrom(long chainNetworkId, long fromHeight) {
        Map<Long, CoreModels.RawBlock> blkMap = blocks.get(chainNetworkId);
        if (blkMap != null) {
            blkMap.keySet().removeIf(h -> h >= fromHeight);
        }
        List<CoreModels.StoredTransfer> list = transfers.get(chainNetworkId);
        if (list != null) {
            list.removeIf(t -> t.transfer().blockHeight() >= fromHeight);
            Set<String> rebuilt = new HashSet<>();
            for (CoreModels.StoredTransfer st : list) {
                CoreModels.DecodedTransfer tr = st.transfer();
                String amt = tr.amount() == null ? "0" : tr.amount().toString();
                String tk = "T|" + tr.txHash() + "|" + tr.tokenAddress() + "|" + tr.fromAddress()
                        + "|" + tr.toAddress() + "|" + amt + "|" + tr.transferType().value();
                rebuilt.add("E|" + tr.txHash() + "|" + tr.eventIndex());
                rebuilt.add(tk);
                if (tr.eventIndex().startsWith("alc:")) rebuilt.add("A|" + tk);
            }
            dedupKeys.put(chainNetworkId, rebuilt);
        }
        if (fromHeight <= 0 || blkMap == null || !blkMap.containsKey(fromHeight - 1)) {
            cursors.remove(chainNetworkId);
            return;
        }
        CoreModels.RawBlock prev = blkMap.get(fromHeight - 1);
        Map<String, CoreModels.CursorTip> cm = cursors.computeIfAbsent(chainNetworkId, k -> new HashMap<>());
        Map<String, Long> rm = reorgCounts.computeIfAbsent(chainNetworkId, k -> new HashMap<>());
        for (String key : new ArrayList<>(cm.keySet())) {
            cm.put(key, new CoreModels.CursorTip(prev.height(), prev.hash(), true));
            rm.merge(key, 1L, Long::sum);
        }
    }

    @Override
    public synchronized List<CoreModels.TaskOverview> listTaskOverviews(long chainNetworkId) {
        Map<String, CoreModels.TaskSpec> tm = tasks.getOrDefault(chainNetworkId, Map.of());
        Map<String, CoreModels.CursorTip> cm = cursors.getOrDefault(chainNetworkId, Map.of());
        Map<String, Long> rm = reorgCounts.getOrDefault(chainNetworkId, Map.of());
        List<CoreModels.TaskOverview> out = new ArrayList<>();
        for (CoreModels.TaskSpec spec : tm.values()) {
            CoreModels.CursorTip tip = cm.getOrDefault(spec.taskKey(), new CoreModels.CursorTip(0L, "", false));
            out.add(new CoreModels.TaskOverview(spec.taskKey(), spec.decoderName(), spec.decoderVersion(),
                    spec.scopeName(), spec.enabled(), spec.startHeight(), tip.height(), tip.hash(),
                    rm.getOrDefault(spec.taskKey(), 0L)));
        }
        return out;
    }

    @Override
    public synchronized List<CoreModels.StoredTransfer> listDecodedTransfers(CoreModels.DecodedTransferFilter f) {
        int lim = f.limit() <= 0 || f.limit() > 200 ? 50 : f.limit();
        return transfers.getOrDefault(f.chainNetworkId(), List.of()).stream()
                .filter(st -> f.taskKey() == null || f.taskKey().isEmpty() || st.taskKey().equals(f.taskKey()))
                .filter(st -> f.tokenAddress() == null || f.tokenAddress().isEmpty() || st.transfer().tokenAddress().equals(f.tokenAddress()))
                .filter(st -> f.address() == null || f.address().isEmpty()
                        || st.transfer().fromAddress().equals(f.address())
                        || st.transfer().toAddress().equals(f.address()))
                .filter(st -> !f.hasCursor()
                        || st.transfer().blockHeight() < f.cursorBlock()
                        || (st.transfer().blockHeight() == f.cursorBlock() && st.id() < f.cursorId()))
                .sorted(Comparator.<CoreModels.StoredTransfer>comparingLong(st -> st.transfer().blockHeight()).reversed()
                        .thenComparing(Comparator.comparingLong(CoreModels.StoredTransfer::id).reversed()))
                .limit(lim)
                .toList();
    }

    @Override
    public synchronized List<PlatformModels.WatchedAddress> listWatchedAddresses(long chainNetworkId) {
        return watched.values().stream().filter(w -> w.chainNetworkId() == chainNetworkId).toList();
    }

    @Override
    public synchronized List<PlatformModels.WatchedAddress> listWatchedAddressUpdatesSince(long chainNetworkId, long lastId, int limit) {
        return watched.values().stream()
                .filter(w -> w.chainNetworkId() == chainNetworkId && w.id() > lastId)
                .sorted(Comparator.comparingLong(PlatformModels.WatchedAddress::id))
                .limit(limit <= 0 ? 500 : limit)
                .toList();
    }

    @Override
    public synchronized PlatformModels.WatchedAddress createWatchedAddress(long chainNetworkId, String address, String label, boolean enabled) {
        String norm = AddressUtils.normalizeQueryAddr(address);
        Instant now = Instant.now();
        for (PlatformModels.WatchedAddress w : watched.values()) {
            if (w.chainNetworkId() == chainNetworkId && w.address().equals(norm)) {
                PlatformModels.WatchedAddress upd = new PlatformModels.WatchedAddress(w.id(), chainNetworkId, norm, label == null ? "" : label.trim(), enabled, w.createdAt(), now);
                watched.put(w.id(), upd);
                return upd;
            }
        }
        long id = seq.getAndIncrement();
        PlatformModels.WatchedAddress created = new PlatformModels.WatchedAddress(id, chainNetworkId, norm, label == null ? "" : label.trim(), enabled, now, now);
        watched.put(id, created);
        return created;
    }

    @Override
    public synchronized PlatformModels.WatchedAddress updateWatchedAddress(long chainNetworkId, long id, String label, Boolean enabled) {
        PlatformModels.WatchedAddress w = watched.get(id);
        if (w == null || w.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("watched address not found");
        PlatformModels.WatchedAddress upd = new PlatformModels.WatchedAddress(w.id(), w.chainNetworkId(), w.address(),
                label != null ? label.trim() : w.label(), enabled != null ? enabled : w.enabled(), w.createdAt(), Instant.now());
        watched.put(id, upd);
        return upd;
    }

    @Override
    public synchronized void deleteWatchedAddress(long chainNetworkId, long id) {
        PlatformModels.WatchedAddress w = watched.get(id);
        if (w == null || w.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("watched address not found");
        watched.remove(id);
    }

    @Override
    public synchronized List<PlatformModels.WebhookEndpoint> listWebhookEndpoints(long chainNetworkId) {
        return endpoints.values().stream().filter(e -> e.chainNetworkId() == chainNetworkId).toList();
    }

    @Override
    public synchronized PlatformModels.WebhookEndpoint createWebhookEndpoint(PlatformModels.WebhookEndpoint ep) {
        Instant now = Instant.now();
        long id = seq.getAndIncrement();
        PlatformModels.WebhookEndpoint created = new PlatformModels.WebhookEndpoint(id, ep.chainNetworkId(), ep.name(), ep.url(),
                ep.secretEnvKey() == null ? "" : ep.secretEnvKey(), ep.events() == null ? List.of() : ep.events(), ep.enabled(), now, now);
        endpoints.put(id, created);
        return created;
    }

    @Override
    public synchronized PlatformModels.WebhookEndpoint updateWebhookEndpoint(long chainNetworkId, long id, String url, String secretEnvKey, List<String> events, Boolean enabled) {
        PlatformModels.WebhookEndpoint e = endpoints.get(id);
        if (e == null || e.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("webhook endpoint not found");
        PlatformModels.WebhookEndpoint upd = new PlatformModels.WebhookEndpoint(id, chainNetworkId, e.name(),
                url != null ? url : e.url(), secretEnvKey != null ? secretEnvKey : e.secretEnvKey(),
                events != null ? events : e.events(), enabled != null ? enabled : e.enabled(), e.createdAt(), Instant.now());
        endpoints.put(id, upd);
        return upd;
    }

    @Override
    public synchronized void deleteWebhookEndpoint(long chainNetworkId, long id) {
        PlatformModels.WebhookEndpoint e = endpoints.get(id);
        if (e == null || e.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("webhook endpoint not found");
        endpoints.remove(id);
    }

    @Override
    public synchronized List<PlatformModels.WebhookDelivery> listWebhookDeliveries(long chainNetworkId, String status, int limit) {
        return deliveries.values().stream()
                .filter(d -> d.chainNetworkId() == chainNetworkId && (status == null || status.isBlank() || d.status().equals(status)))
                .sorted(Comparator.comparingLong(PlatformModels.WebhookDelivery::id).reversed())
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public synchronized List<PlatformModels.WebhookDelivery> listDueWebhookDeliveries(int limit) {
        Instant now = Instant.now();
        return deliveries.values().stream()
                .filter(d -> d.status().equals("pending") || d.status().equals("retrying"))
                .filter(d -> d.nextRetryAt() == null || !d.nextRetryAt().isAfter(now))
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public synchronized void updateWebhookDeliveryResult(long id, String status, int attemptCount, int httpStatus, String lastError, Instant nextRetryAt) {
        PlatformModels.WebhookDelivery d = deliveries.get(id);
        if (d == null) return;
        deliveries.put(id, new PlatformModels.WebhookDelivery(d.id(), d.endpointId(), d.chainNetworkId(), d.endpointName(),
                d.endpointUrl(), d.secretEnvKey(), d.taskKey(), d.eventId(), d.payloadJson(), status, attemptCount,
                httpStatus, lastError == null ? "" : lastError, nextRetryAt, d.createdAt(), Instant.now()));
    }

    @Override
    public synchronized void retryWebhookDelivery(long chainNetworkId, long id) {
        PlatformModels.WebhookDelivery d = deliveries.get(id);
        if (d == null || d.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("delivery not found");
        updateWebhookDeliveryResult(id, "pending", d.attemptCount(), d.lastHttpStatus(), "", null);
    }

    @Override
    public synchronized List<PlatformModels.FailedEvent> listFailedEvents(long chainNetworkId, String status, int limit) {
        return failedEvents.values().stream()
                .filter(f -> f.chainNetworkId() == chainNetworkId && (status == null || status.isBlank() || f.status().equals(status)))
                .sorted(Comparator.comparingLong(PlatformModels.FailedEvent::id).reversed())
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public synchronized void updateFailedEventStatus(long chainNetworkId, long id, String status) {
        PlatformModels.FailedEvent f = failedEvents.get(id);
        if (f == null || f.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("failed event not found");
        failedEvents.put(id, new PlatformModels.FailedEvent(f.id(), f.chainNetworkId(), f.taskKey(), f.blockNumber(),
                f.txHash(), f.eventIndex(), f.decoderName(), f.decoderVersion(), f.errorMessage(), f.rawPayloadJson(),
                status, f.retryCount(), f.createdAt(), Instant.now()));
    }

    @Override
    public synchronized PlatformModels.BackfillJob createBackfillJob(PlatformModels.BackfillJob job) {
        long id = seq.getAndIncrement();
        Instant now = Instant.now();
        PlatformModels.BackfillJob created = new PlatformModels.BackfillJob(id, job.chainNetworkId(), job.mode(),
                job.taskKey(), job.addresses(), job.categories(), job.fromHeight(), job.toHeight(),
                job.fromTime(), job.toTime(), job.fromHeight(), "", "pending", 0, 0, "", now, now);
        backfillJobs.put(id, created);
        return created;
    }

    @Override
    public synchronized List<PlatformModels.BackfillJob> listBackfillJobs(long chainNetworkId, String mode, String status, int limit) {
        return backfillJobs.values().stream()
                .filter(j -> j.chainNetworkId() == chainNetworkId)
                .filter(j -> mode == null || mode.isBlank() || j.mode().equals(mode))
                .filter(j -> status == null || status.isBlank() || j.status().equals(status))
                .sorted(Comparator.comparingLong(PlatformModels.BackfillJob::id).reversed())
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public synchronized Optional<PlatformModels.BackfillJob> claimNextBackfillJob(long chainNetworkId) {
        for (PlatformModels.BackfillJob j : backfillJobs.values()) {
            if (j.chainNetworkId() == chainNetworkId && "pending".equals(j.status())) {
                PlatformModels.BackfillJob run = new PlatformModels.BackfillJob(j.id(), j.chainNetworkId(), j.mode(),
                        j.taskKey(), j.addresses(), j.categories(), j.fromHeight(), j.toHeight(), j.fromTime(),
                        j.toTime(), j.currentHeight(), j.pageKey(), "running", j.scannedCount(), j.insertedCount(),
                        j.lastError(), j.createdAt(), Instant.now());
                backfillJobs.put(j.id(), run);
                return Optional.of(run);
            }
        }
        return Optional.empty();
    }

    @Override
    public synchronized Optional<PlatformModels.BackfillJob> getBackfillJob(long chainNetworkId, long id) {
        PlatformModels.BackfillJob j = backfillJobs.get(id);
        return (j != null && j.chainNetworkId() == chainNetworkId) ? Optional.of(j) : Optional.empty();
    }

    @Override
    public synchronized void updateBackfillProgress(long id, long currentHeight, String pageKey, long scannedDelta, long insertedDelta) {
        PlatformModels.BackfillJob j = backfillJobs.get(id);
        if (j == null) return;
        backfillJobs.put(id, new PlatformModels.BackfillJob(j.id(), j.chainNetworkId(), j.mode(), j.taskKey(),
                j.addresses(), j.categories(), j.fromHeight(), j.toHeight(), j.fromTime(), j.toTime(),
                currentHeight, pageKey == null ? "" : pageKey, j.status(),
                j.scannedCount() + scannedDelta, j.insertedCount() + insertedDelta,
                j.lastError(), j.createdAt(), Instant.now()));
    }

    @Override
    public synchronized void finishBackfillJob(long id, ChainConstants.BackfillStatus status, String lastError) {
        PlatformModels.BackfillJob j = backfillJobs.get(id);
        if (j == null || "cancelled".equals(j.status())) return;
        backfillJobs.put(id, new PlatformModels.BackfillJob(j.id(), j.chainNetworkId(), j.mode(), j.taskKey(),
                j.addresses(), j.categories(), j.fromHeight(), j.toHeight(), j.fromTime(), j.toTime(),
                j.currentHeight(), j.pageKey(), status.value(), j.scannedCount(), j.insertedCount(),
                lastError == null ? "" : lastError, j.createdAt(), Instant.now()));
    }

    @Override
    public synchronized void cancelBackfillJob(long chainNetworkId, long id) {
        PlatformModels.BackfillJob j = backfillJobs.get(id);
        if (j == null || j.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("job not found");
        backfillJobs.put(id, new PlatformModels.BackfillJob(j.id(), j.chainNetworkId(), j.mode(), j.taskKey(),
                j.addresses(), j.categories(), j.fromHeight(), j.toHeight(), j.fromTime(), j.toTime(),
                j.currentHeight(), j.pageKey(), "cancelled", j.scannedCount(), j.insertedCount(),
                j.lastError(), j.createdAt(), Instant.now()));
    }

    @Override
    public synchronized PlatformModels.SyncGap recordSyncGap(PlatformModels.SyncGap gap) {
        for (PlatformModels.SyncGap g : syncGaps.values()) {
            if (g.chainNetworkId() == gap.chainNetworkId() && g.fromHeight() == gap.fromHeight() && g.toHeight() == gap.toHeight()) {
                return g;
            }
        }
        long id = seq.getAndIncrement();
        Instant now = Instant.now();
        PlatformModels.SyncGap created = new PlatformModels.SyncGap(id, gap.chainNetworkId(), gap.fromHeight(),
                gap.toHeight(), gap.reason(), gap.status() == null ? "open" : gap.status(), gap.backfillJobId(), now, now);
        syncGaps.put(id, created);
        return created;
    }

    @Override
    public synchronized List<PlatformModels.SyncGap> listSyncGaps(long chainNetworkId, String status, int limit) {
        return syncGaps.values().stream()
                .filter(g -> g.chainNetworkId() == chainNetworkId && (status == null || status.isBlank() || g.status().equals(status)))
                .sorted(Comparator.comparingLong(PlatformModels.SyncGap::fromHeight).reversed())
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public synchronized void updateSyncGapStatus(long chainNetworkId, long id, ChainConstants.GapStatus status, Long backfillJobId) {
        PlatformModels.SyncGap g = syncGaps.get(id);
        if (g == null || g.chainNetworkId() != chainNetworkId) throw new IndexerException.NotFoundException("gap not found");
        syncGaps.put(id, new PlatformModels.SyncGap(g.id(), g.chainNetworkId(), g.fromHeight(), g.toHeight(),
                g.reason(), status.value(), backfillJobId != null ? backfillJobId : g.backfillJobId(), g.createdAt(), Instant.now()));
    }

    @Override
    public synchronized void seedNativeToken(long chainNetworkId, String symbol, String name, int decimals) {
        tokens.computeIfAbsent(chainNetworkId, k -> new HashMap<>()).put("NATIVE",
                new PlatformModels.TokenMeta(seq.getAndIncrement(), chainNetworkId, "NATIVE", symbol, name, decimals, "NATIVE"));
    }

    @Override
    public synchronized List<PlatformModels.TokenMeta> listPendingTokens(long chainNetworkId, int limit) {
        return tokens.getOrDefault(chainNetworkId, Map.of()).values().stream()
                .filter(t -> !"NATIVE".equals(t.contractAddress()))
                .filter(t -> "ERC20".equals(t.tokenType()) || "TRC20".equals(t.tokenType()))
                .filter(t -> t.symbol().isEmpty() || t.decimals() == 0)
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public synchronized void updateTokenMeta(long id, String symbol, String name, int decimals) {
        for (Map<String, PlatformModels.TokenMeta> m : tokens.values()) {
            for (Map.Entry<String, PlatformModels.TokenMeta> e : m.entrySet()) {
                if (e.getValue().id() == id) {
                    PlatformModels.TokenMeta t = e.getValue();
                    m.put(e.getKey(), new PlatformModels.TokenMeta(t.id(), t.chainNetworkId(), t.contractAddress(),
                            symbol, name, decimals, t.tokenType()));
                    return;
                }
            }
        }
    }
}
