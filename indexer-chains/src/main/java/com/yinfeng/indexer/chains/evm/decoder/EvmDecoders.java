package com.yinfeng.indexer.chains.evm.decoder;

import com.yinfeng.indexer.chains.evm.tokenmeta.AbiCodec;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;

/**
 * EVM 固定版本解码器集合（erc20_transfer@v1、erc721_transfer@v1、native_transfer@v1）。
 * EVM pinned-version decoders for ERC-20, ERC-721, and native ETH outer transfers.
 */
public final class EvmDecoders {
    private EvmDecoders() {}

    /** 标准 ERC-20 / ERC-721 Transfer(address,address,uint256) Topic0。/ Canonical Transfer topic0. */
    public static final String TOPIC_TRANSFER = "0xddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef";

    /** 原生 ETH 转账内部事件标识。/ Internal event identifier for native ETH transfers. */
    public static final String TOPIC_NATIVE_ETH = "evm:native_transfer";

    /** 原始日志载荷。/ Raw EVM log payload. */
    public record LogPayload(String contractAddress, List<String> topics, String data) {}

    /** 原始原生 ETH 转账载荷。/ Raw native ETH transfer payload. */
    public record NativeEthPayload(String from, String to, BigInteger value) {}

    public static class Erc20TransferDecoder implements ChainPorts.Decoder {
        @Override public String name() { return "erc20_transfer"; }
        @Override public String version() { return "v1"; }
        @Override public ChainConstants.ChainType chainType() { return ChainConstants.ChainType.EVM; }
        @Override public List<String> supportedTypes() { return List.of(TOPIC_TRANSFER); }

        @Override
        public List<CoreModels.DecodedRecord> decode(CoreModels.RawEvent ev) {
            if (ev == null || !(ev.payload() instanceof LogPayload log)) return List.of();
            if (log.topics() == null || log.topics().size() != 3) return List.of();
            if (!TOPIC_TRANSFER.equalsIgnoreCase(log.topics().get(0))) return List.of();
            byte[] data = AbiCodec.hexToBytes(log.data());
            if (data.length < 32) return List.of();
            BigInteger amount = new BigInteger(1, java.util.Arrays.copyOfRange(data, 0, 32));
            return List.of(new CoreModels.DecodedRecord(name(), "evm/erc20_transfer@v1",
                    new CoreModels.DecodedTransfer(
                            ev.chainNetworkId(), ev.blockHeight(), ev.blockHash(), ev.txHash(), ev.txIndex(),
                            ev.eventIndex(), log.contractAddress().toLowerCase(Locale.ROOT),
                            topicToAddress(log.topics().get(1)), topicToAddress(log.topics().get(2)),
                            amount, ChainConstants.TransferType.TOKEN, name(), version())));
        }
    }

    public static class Erc721TransferDecoder implements ChainPorts.Decoder {
        @Override public String name() { return "erc721_transfer"; }
        @Override public String version() { return "v1"; }
        @Override public ChainConstants.ChainType chainType() { return ChainConstants.ChainType.EVM; }
        @Override public List<String> supportedTypes() { return List.of(TOPIC_TRANSFER); }

        @Override
        public List<CoreModels.DecodedRecord> decode(CoreModels.RawEvent ev) {
            if (ev == null || !(ev.payload() instanceof LogPayload log)) return List.of();
            if (log.topics() == null || log.topics().size() != 4) return List.of();
            if (!TOPIC_TRANSFER.equalsIgnoreCase(log.topics().get(0))) return List.of();
            BigInteger tokenId = AbiCodec.parseHexBigInt(log.topics().get(3));
            return List.of(new CoreModels.DecodedRecord(name(), "evm/erc721_transfer@v1",
                    new CoreModels.DecodedTransfer(
                            ev.chainNetworkId(), ev.blockHeight(), ev.blockHash(), ev.txHash(), ev.txIndex(),
                            ev.eventIndex(), log.contractAddress().toLowerCase(Locale.ROOT),
                            topicToAddress(log.topics().get(1)), topicToAddress(log.topics().get(2)),
                            tokenId, ChainConstants.TransferType.NFT, name(), version())));
        }
    }

    public static class NativeEthTransferDecoder implements ChainPorts.Decoder {
        @Override public String name() { return "native_transfer"; }
        @Override public String version() { return "v1"; }
        @Override public ChainConstants.ChainType chainType() { return ChainConstants.ChainType.EVM; }
        @Override public List<String> supportedTypes() { return List.of(TOPIC_NATIVE_ETH); }

        @Override
        public List<CoreModels.DecodedRecord> decode(CoreModels.RawEvent ev) {
            if (ev == null || !(ev.payload() instanceof NativeEthPayload p)) return List.of();
            if (p.value() == null || p.value().signum() <= 0) return List.of();
            return List.of(new CoreModels.DecodedRecord(name(), "evm/native_transfer@v1",
                    new CoreModels.DecodedTransfer(
                            ev.chainNetworkId(), ev.blockHeight(), ev.blockHash(), ev.txHash(), ev.txIndex(),
                            ev.eventIndex(), ChainConstants.NATIVE_TOKEN_ADDRESS,
                            p.from().toLowerCase(Locale.ROOT), p.to().toLowerCase(Locale.ROOT),
                            p.value(), ChainConstants.TransferType.NATIVE, name(), version())));
        }
    }

    public static String topicToAddress(String topic) {
        String clean = topic == null ? "" : topic.trim().toLowerCase(Locale.ROOT);
        if (clean.startsWith("0x")) clean = clean.substring(2);
        if (clean.length() < 40) return "";
        return "0x" + clean.substring(clean.length() - 40);
    }
}
