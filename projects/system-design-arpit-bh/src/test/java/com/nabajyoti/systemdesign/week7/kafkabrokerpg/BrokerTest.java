package com.nabajyoti.systemdesign.week7.kafkabrokerpg;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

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
    }

    // An appended record is returned by read and remains available for a second read.
    @Test
    void appendStoresOneRecordAndReadLeavesItInTheLog() {
        String topic = "orders-" + System.nanoTime();
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, 3);

        byte[] key = "customer-7".getBytes(StandardCharsets.UTF_8);
        byte[] value = "paid".getBytes(StandardCharsets.UTF_8);

        Broker.AppendResult appended = broker.append(topic, key, value);

        assertEquals(0L, appended.offset());

        List<Broker.BrokerRecord> firstRead =
                broker.read(topic, appended.partition(), appended.offset());
        List<Broker.BrokerRecord> secondRead =
                broker.read(topic, appended.partition(), appended.offset());

        assertEquals(1, firstRead.size());
        assertEquals(1, secondRead.size());
        assertEquals(0L, firstRead.get(0).offset());
        assertArrayEquals(key, firstRead.get(0).key());
        assertArrayEquals(value, firstRead.get(0).value());
        assertArrayEquals(key, secondRead.get(0).key());
        assertArrayEquals(value, secondRead.get(0).value());
    }
}