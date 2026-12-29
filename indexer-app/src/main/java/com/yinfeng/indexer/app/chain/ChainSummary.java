package com.yinfeng.indexer.app.chain;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ChainSummary(long chainNetworkId, String network, String chainType,
                           @JsonProperty("isDefault") boolean isDefault, boolean active) {}
