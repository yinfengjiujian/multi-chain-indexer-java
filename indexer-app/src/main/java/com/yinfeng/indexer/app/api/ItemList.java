package com.yinfeng.indexer.app.api;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record ItemList<T>(List<T> items) {
    @JsonProperty
    public int count() {
        return items.size();
    }
}
