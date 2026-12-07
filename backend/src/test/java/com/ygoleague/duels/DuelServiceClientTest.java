package com.ygoleague.duels;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DuelServiceClientTest {

    @Test
    void withoutTheSecretDuelsAreOffAndSaySo() {
        DuelServiceClient client = new DuelServiceClient("http://localhost:8090", "");
        assertThat(client.configured()).isFalse();
        assertThatThrownBy(() -> client.get(UUID.randomUUID())).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503").hasMessageContaining("aren't set up");
    }

    @Test
    void anUnreachableServiceIsAn503NotA500() {
        DuelServiceClient client = new DuelServiceClient("http://localhost:1", "s");
        assertThatThrownBy(() -> client.get(UUID.randomUUID())).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("didn't answer");
    }
}
