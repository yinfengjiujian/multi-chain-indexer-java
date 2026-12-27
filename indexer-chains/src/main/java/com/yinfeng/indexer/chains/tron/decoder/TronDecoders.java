package com.yinfeng.indexer.chains.tron.decoder;

import com.yinfeng.indexer.chains.evm.tokenmeta.AbiCodec;
import com.yinfeng.indexer.chains.tron.address.TronAddress;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

/**
 * 波场固定版本解码器集合（trc20_transfer@v1 与 native_transfer@v1，保留 Base58 大小写）。
 * TRON pinned-version decoders supporting both TronGrid pre-decoded events and raw TVM logs.
 */
public final class TronDecoders {
    private TronDecoders() {}

    public static final String TOPIC_TRC20_TRANSFER = "ddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef";
    public static final String TOPIC_NATIVE_TRX = "tron:native_transfer";

    /** TronGrid /v1/contracts/{addr}/events 预解码载荷。/ Pre-decoded TronGrid contract event payload. */
    public record Trc20ParsedPayload(String contractAddress, String from, String to, BigInteger amount) {}

    /** TVM 原始回执日志载荷。/ Raw TVM receipt log payload. */
    public record Trc20LogPayload(String contractAddress, List<String> topics, String data) {}

    /** 原生 TRX TransferContract 载荷。/ Native TRX TransferContract payload. */
    public record NativeTrxPayload(String from, String to, BigInteger amount) {}

    public static class Trc20TransferDecoder implements ChainPorts.Decoder {
        @Override public String name() { return "trc20_transfer"; }
        @Override public String version() { return "v1"; }
        @Override public ChainConstants.ChainType chainType() { return ChainConstants.ChainType.TRON; }
        @Override public List<String> supportedTypes() { return List.of(TOPIC_TRC20_TRANSFER); }

        @Override
        public List<CoreModels.DecodedRecord> decode(CoreModels.RawEvent ev) {
            if (ev == null) return List.of();
            if (ev.topicOrType() != null && !ev.topicOrType().isEmpty()
                    && !strip0x(ev.topicOrType()).equalsIgnoreCase(TOPIC_TRC20_TRANSFER)) {
                return List.of();
            }
            if (ev.payload() instanceof Trc20ParsedPayload p) {
                if (p.amount() == null) return List.of();
                return List.of(new CoreModels.DecodedRecord(name(), "tron/trc20_transfer@v1",
                        new CoreModels.DecodedTransfer(
                                ev.chainNetworkId(), ev.blockHeight(), ev.blockHash(), ev.txHash(), ev.txIndex(),
                                ev.eventIndex(), TronAddress.normalize(p.contractAddress()),
                                TronAddress.normalize(p.from()), TronAddress.normalize(p.to()),
                                p.amount(), ChainConstants.TransferType.TOKEN, name(), version())));
            }
            if (ev.payload() instanceof Trc20LogPayload lg) {
                if (lg.topics() == null || lg.topics().size() != 3) return List.of();
                if (!strip0x(lg.topics().get(0)).equalsIgnoreCase(TOPIC_TRC20_TRANSFER)) return List.of();
                byte[] data = AbiCodec.hexToBytes(lg.data());
                if (data.length < 32) return List.of();
                BigInteger amount = new BigInteger(1, Arrays.copyOfRange(data, 0, 32));
                return List.of(new CoreModels.DecodedRecord(name(), "tron/trc20_transfer@v1",
                        new CoreModels.DecodedTransfer(
                                ev.chainNetworkId(), ev.blockHeight(), ev.blockHash(), ev.txHash(), ev.txIndex(),
                                ev.eventIndex(), TronAddress.normalize(lg.contractAddress()),
                                TronAddress.topicToBase58(lg.topics().get(1)),
                                TronAddress.topicToBase58(lg.topics().get(2)),
                                amount, ChainConstants.TransferType.TOKEN, name(), version())));
            }
            return List.of();
        }
    }

    public static class TrxTransferDecoder implements ChainPorts.Decoder {
        @Override public String name() { return "native_transfer"; }
        @Override public String version() { return "v1"; }
        @Override public ChainConstants.ChainType chainType() { return ChainConstants.ChainType.TRON; }
        @Override public List<String> supportedTypes() { return List.of(TOPIC_NATIVE_TRX); }

        @Override
        public List<CoreModels.DecodedRecord> decode(CoreModels.RawEvent ev) {
            if (ev == null) return List.of();
            if (ev.topicOrType() != null && !ev.topicOrType().isEmpty()
                    && !ev.topicOrType().equalsIgnoreCase(TOPIC_NATIVE_TRX)) {
                return List.of();
            }
            if (!(ev.payload() instanceof NativeTrxPayload p) || p.amount() == null || p.amount().signum() <= 0) {
                return List.of();
            }
            return List.of(new CoreModels.DecodedRecord(name(), "tron/native_transfer@v1",
                    new CoreModels.DecodedTransfer(
                            ev.chainNetworkId(), ev.blockHeight(), ev.blockHash(), ev.txHash(), ev.txIndex(),
                            ev.eventIndex(), ChainConstants.NATIVE_TOKEN_ADDRESS,
                            TronAddress.normalize(p.from()), TronAddress.normalize(p.to()),
                            p.amount(), ChainConstants.TransferType.NATIVE, name(), version())));
        }
    }

    private static String strip0x(String s) {
        String c = s.trim();
        return (c.startsWith("0x") || c.startsWith("0X")) ? c.substring(2) : c;
    }
}
