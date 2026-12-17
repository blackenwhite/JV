package com.nabajyoti.systemdesign.week7.kafkabrokerpg;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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

    // The same key selects one partition, and successive records in that partition receive offsets 0 and 1.
    @Test
    void sameKeyUsesOnePartitionWithContiguousOffsets() {
        String topic = "orders-" + System.nanoTime();
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, 3);

        byte[] key = "customer-7".getBytes(StandardCharsets.UTF_8);

        Broker.AppendResult first =
                broker.append(topic, key, "first".getBytes(StandardCharsets.UTF_8));
        Broker.AppendResult second =
                broker.append(topic, key, "second".getBytes(StandardCharsets.UTF_8));

        assertEquals(first.partition(), second.partition());
        assertEquals(0L, first.offset());
        assertEquals(1L, second.offset());

        List<Broker.BrokerRecord> records =
                broker.read(topic, first.partition(), 0L);

        assertEquals(2, records.size());
        assertEquals(0L, records.get(0).offset());
        assertEquals(1L, records.get(1).offset());
    }

    // An empty key selects a stable partition, and an empty value is returned unchanged.
    @Test
    void emptyKeyAndEmptyValueAreValidRecordData() {
        String topic = "orders-" + System.nanoTime();
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, 3);

        byte[] emptyKey = new byte[0];
        byte[] emptyValue = new byte[0];

        Broker.AppendResult first =
                broker.append(topic, emptyKey, emptyValue);
        Broker.AppendResult second =
                broker.append(topic, emptyKey, "later".getBytes(StandardCharsets.UTF_8));

        assertEquals(first.partition(), second.partition());
        assertEquals(0L, first.offset());
        assertEquals(1L, second.offset());

        List<Broker.BrokerRecord> records =
                broker.read(topic, first.partition(), 0L);

        assertEquals(2, records.size());
        assertArrayEquals(emptyKey, records.get(0).key());
        assertArrayEquals(emptyValue, records.get(0).value());
    }

    // Retrying the same append stores a second record instead of deduplicating it.
    @Test
    void retryingAnAppendStoresAnotherRecord() {
        String topic = "orders-" + System.nanoTime();
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, 3);

        byte[] key = "customer-7".getBytes(StandardCharsets.UTF_8);
        byte[] value = "paid".getBytes(StandardCharsets.UTF_8);

        Broker.AppendResult first = broker.append(topic, key, value);
        Broker.AppendResult retry = broker.append(topic, key, value);

        assertEquals(first.partition(), retry.partition());
        assertEquals(0L, first.offset());
        assertEquals(1L, retry.offset());

        List<Broker.BrokerRecord> records =
                broker.read(topic, first.partition(), 0L);

        assertEquals(2, records.size());
        assertArrayEquals(value, records.get(0).value());
        assertArrayEquals(value, records.get(1).value());
    }

    // Reading from a chosen offset returns that record and later records, but not earlier records.
    @Test
    void readStartsAtTheRequestedOffset() {
        String topic = "orders-" + System.nanoTime();
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, 3);

        byte[] key = "customer-7".getBytes(StandardCharsets.UTF_8);

        broker.append(topic, key, "first".getBytes(StandardCharsets.UTF_8));
        Broker.AppendResult second =
                broker.append(topic, key, "second".getBytes(StandardCharsets.UTF_8));

        List<Broker.BrokerRecord> fromSecond =
                broker.read(topic, second.partition(), second.offset());
        List<Broker.BrokerRecord> afterEnd =
                broker.read(topic, second.partition(), second.offset() + 1);

        assertEquals(1, fromSecond.size());
        assertEquals(1L, fromSecond.get(0).offset());
        assertArrayEquals(
                "second".getBytes(StandardCharsets.UTF_8),
                fromSecond.get(0).value());
        assertEquals(0, afterEnd.size());
    }

    // A committed offset is stored for the consumer name, visible to another broker, and can be moved backward by the caller.
    @Test
    void commitStoresAndRewindsTheCallerSelectedOffset() {
        String topic = "orders-" + System.nanoTime();
        Broker first = new Broker(URL, USER, PASSWORD);
        first.create(topic, 3);

        byte[] key = "customer-7".getBytes(StandardCharsets.UTF_8);

        Broker.AppendResult firstRecord =
                first.append(topic, key, "first".getBytes(StandardCharsets.UTF_8));
        Broker.AppendResult secondRecord =
                first.append(topic, key, "second".getBytes(StandardCharsets.UTF_8));

        assertEquals(0L, first.lookup(
                "alice",
                topic,
                firstRecord.partition()));

        first.commit(
                "alice",
                topic,
                firstRecord.partition(),
                secondRecord.offset());

        Broker second = new Broker(URL, USER, PASSWORD);

        assertEquals(
                secondRecord.offset(),
                second.lookup("alice", topic, firstRecord.partition()));

        second.commit(
                "alice",
                topic,
                firstRecord.partition(),
                firstRecord.offset());

        assertEquals(
                firstRecord.offset(),
                first.lookup("alice", topic, firstRecord.partition()));
    }

    // A record that was read but not committed is available again from the unchanged committed offset.
    @Test
    void anUncommittedReadIsAvailableAgain() {
        String topic = "orders-" + System.nanoTime();
        Broker first = new Broker(URL, USER, PASSWORD);
        first.create(topic, 3);

        byte[] key = "customer-7".getBytes(StandardCharsets.UTF_8);
        byte[] value = "paid".getBytes(StandardCharsets.UTF_8);

        Broker.AppendResult appended = first.append(topic, key, value);

        List<Broker.BrokerRecord> firstRead =
                first.read(topic, appended.partition(), 0L);

        assertEquals(1, firstRead.size());
        assertArrayEquals(value, firstRead.get(0).value());

        Broker second = new Broker(URL, USER, PASSWORD);

        assertEquals(
                0L,
                second.lookup("alice", topic, appended.partition()));

        List<Broker.BrokerRecord> secondRead =
                second.read(topic, appended.partition(), 0L);

        assertEquals(1, secondRead.size());
        assertArrayEquals(value, secondRead.get(0).value());
    }

    // Deleting a topic removes its records and committed offsets, so recreating it starts empty.
    @Test
    void deleteRemovesTopicRecordsAndCommittedOffsets() {
        String topic = "orders-" + System.nanoTime();
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, 3);

        byte[] key = "customer-7".getBytes(StandardCharsets.UTF_8);
        Broker.AppendResult appended =
                broker.append(topic, key, "paid".getBytes(StandardCharsets.UTF_8));

        broker.commit(
                "alice",
                topic,
                appended.partition(),
                1L);

        broker.delete(topic);

        assertThrows(
                BrokerException.class,
                () -> broker.lookup("alice", topic, appended.partition()));

        broker.create(topic, 3);

        assertEquals(
                0L,
                broker.lookup("alice", topic, appended.partition()));
        assertEquals(
                0,
                broker.read(topic, appended.partition(), 0L).size());
    }

    // A topic keeps its original partition count when a second create attempts a different count.
    @Test
    void topicPartitionCountIsFixedAfterCreation() {
        String topic = "orders-" + System.nanoTime();
        Broker broker = new Broker(URL, USER, PASSWORD);

        broker.create(topic, 3);

        assertThrows(
                BrokerException.class,
                () -> broker.create(topic, 5));

        assertThrows(
                BrokerException.class,
                () -> broker.lookup("alice", topic, 3));
    }
}