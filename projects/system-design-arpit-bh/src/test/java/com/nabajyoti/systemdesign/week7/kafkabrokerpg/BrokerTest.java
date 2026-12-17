package com.nabajyoti.systemdesign.week7.kafkabrokerpg;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BrokerTest {

    private static final String URL = "jdbc:postgresql://localhost:5436/kafkabrokerpg";
    private static final String USER = "postgres";
    private static final String PASSWORD = "postgres";

    // A topic stored by one broker is visible to a new broker as committed offset 0, a missing topic cannot be looked up, and a partition outside the stored count cannot be looked up.
    @Test
    void aNewBrokerLooksUpATopicCreatedEarlier() {
        String topic = "orders-" + System.nanoTime();
        Broker first = new Broker(URL, USER, PASSWORD);
        first.create(topic, 3);

        Broker second = new Broker(URL, USER, PASSWORD);
        assertEquals(0L, second.lookup("alice", topic, 0));
        assertThrows(BrokerException.class, () -> second.lookup("alice", "missing-" + topic, 0));
        assertThrows(BrokerException.class, () -> second.lookup("alice", topic, 3));
    }
}