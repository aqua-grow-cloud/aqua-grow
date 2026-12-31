package com.aquagrow.api.model;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** What a request body leaves out keeps the default of its class. */
class RequestBodyDefaultsTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void fishAreActive() {
        assertThat(json.readValue("{\"quantity\":5}", FishSeed.class).getStatus()).isEqualTo("Active");
    }

    @Test
    void aBatchHasAnEmptyListOfFish() {
        assertThat(json.readValue("{\"name\":\"B1\"}", Batch.class).getFishSeeds()).isEmpty();
    }

    @Test
    void feedStockHasAnIdAUnitAndATime() {
        FeedStock stock = json.readValue("{\"feedType\":\"Starter\"}", FeedStock.class);

        assertThat(stock.getId()).isNotBlank();
        assertThat(stock.getUnit()).isEqualTo("kg");
        assertThat(stock.getLastUpdated()).isNotNull();
    }

    @Test
    void aFeedOrderHasAnId() {
        assertThat(json.readValue("{\"feedType\":\"Starter\"}", FeedOrder.class).getId()).isNotBlank();
    }
}
