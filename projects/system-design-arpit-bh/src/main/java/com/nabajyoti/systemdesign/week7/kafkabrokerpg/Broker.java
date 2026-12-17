package com.nabajyoti.systemdesign.week7.kafkabrokerpg;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

public final class Broker {
    private final String url;
    private final String user;
    private final String password;


    public Broker(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
        try (Connection connection = open()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(
                        "CREATE TABLE IF NOT EXISTS topics ("
                                + "name text PRIMARY KEY, "
                                + "partition_count integer NOT NULL)");
                statement.execute(
                        "CREATE TABLE IF NOT EXISTS records ("
                                + "topic text NOT NULL, "
                                + "partition integer NOT NULL, "
                                + "log_offset bigint NOT NULL, "
                                + "record_key bytea NOT NULL, "
                                + "record_value bytea NOT NULL, "
                                + "PRIMARY KEY (topic, partition, log_offset))");
                statement.execute(
                        "CREATE TABLE IF NOT EXISTS committed_offsets ("
                                + "consumer_name text NOT NULL, "
                                + "topic text NOT NULL, "
                                + "partition integer NOT NULL, "
                                + "next_offset bigint NOT NULL, "
                                + "PRIMARY KEY (consumer_name, topic, partition))");
            }
        } catch (SQLException exception) {
            throw new BrokerException(exception.getMessage());
        }
    }

    public void create(String topic, int partitionCount) {
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO topics (name, partition_count) VALUES (?, ?)")) {
            statement.setString(1, topic);
            statement.setInt(2, partitionCount);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new BrokerException(exception.getMessage());
        }
    }

    public long lookup(String consumerName, String topic, int partition) {
        try (Connection connection = open()) {
            int partitionCount = partitionCount(connection, topic);
            if (partition < 0 || partition >= partitionCount) {
                throw new BrokerException("partition is outside this topic");
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT next_offset FROM committed_offsets "
                            + "WHERE consumer_name = ? AND topic = ? AND partition = ?")) {
                statement.setString(1, consumerName);
                statement.setString(2, topic);
                statement.setInt(3, partition);
                try (ResultSet rows = statement.executeQuery()) {
                    if (!rows.next()) {
                        return 0L;
                    }
                    return rows.getLong(1);
                }
            }
        } catch (SQLException exception) {
            throw new BrokerException(exception.getMessage());
        }
    }

    public record AppendResult(int partition, long offset) {
    }

    public record BrokerRecord(byte[] key, byte[] value, long offset) {
    }

    public AppendResult append(String topic, byte[] key, byte[] value) {
        try (Connection connection = open()) {
            connection.setAutoCommit(false);

            try {
                int partitionCount;

                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT partition_count FROM topics WHERE name = ? FOR UPDATE")) {
                    statement.setString(1, topic);

                    try (ResultSet rows = statement.executeQuery()) {
                        if (!rows.next()) {
                            throw new BrokerException("unknown topic");
                        }
                        partitionCount = rows.getInt(1);
                    }
                }

                int partition = Math.floorMod(java.util.Arrays.hashCode(key), partitionCount);
                long offset = nextOffset(connection, topic, partition);

                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO records "
                                + "(topic, partition, log_offset, record_key, record_value) "
                                + "VALUES (?, ?, ?, ?, ?)")) {
                    statement.setString(1, topic);
                    statement.setInt(2, partition);
                    statement.setLong(3, offset);
                    statement.setBytes(4, key);
                    statement.setBytes(5, value);
                    statement.executeUpdate();
                }

                connection.commit();
                return new AppendResult(partition, offset);
            } catch (RuntimeException | SQLException exception) {
                connection.rollback();
                if (exception instanceof BrokerException brokerException) {
                    throw brokerException;
                }
                throw new BrokerException(exception.getMessage());
            }
        } catch (SQLException exception) {
            throw new BrokerException(exception.getMessage());
        }
    }

    public List<BrokerRecord> read(String topic, int partition, long fromOffset) {
        try (Connection connection = open()) {
            int partitionCount = partitionCount(connection, topic);

            if (partition < 0 || partition >= partitionCount) {
                throw new BrokerException("partition is outside this topic");
            }

            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT log_offset, record_key, record_value "
                            + "FROM records "
                            + "WHERE topic = ? AND partition = ? AND log_offset >= ? "
                            + "ORDER BY log_offset")) {
                statement.setString(1, topic);
                statement.setInt(2, partition);
                statement.setLong(3, fromOffset);

                try (ResultSet rows = statement.executeQuery()) {
                    List<BrokerRecord> records = new java.util.ArrayList<>();

                    while (rows.next()) {
                        records.add(new BrokerRecord(
                                rows.getBytes("record_key"),
                                rows.getBytes("record_value"),
                                rows.getLong("log_offset")));
                    }

                    return records;
                }
            }
        } catch (SQLException exception) {
            throw new BrokerException(exception.getMessage());
        }
    }

    public void commit(
            String consumerName,
            String topic,
            int partition,
            long nextOffset) {
        try(Connection connection = open()) {
            connection.setAutoCommit(false);

            try {
                int partitionCount = partitionCount(connection, topic);

                if(partition < 0 || partition >= partitionCount) {
                    throw new BrokerException("partition is outside this topic");
                }

                try(PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO committed_offsets "
                                + "(consumer_name, topic, partition, next_offset) "
                                + "VALUES (?, ?, ?, ?) "
                                + "ON CONFLICT (consumer_name, topic, partition) "
                                + "DO UPDATE SET next_offset = EXCLUDED.next_offset"
                )) {
                    statement.setString(1, consumerName);
                    statement.setString(2, topic);
                    statement.setInt(3, partition);
                    statement.setLong(4, nextOffset);
                    statement.executeUpdate();
                }

                connection.commit();
            } catch (RuntimeException | SQLException exception) {
                connection.rollback();

                if(exception instanceof BrokerException brokerException) {
                    throw brokerException;
                }

                throw new BrokerException(exception.getMessage());
            }
        } catch (SQLException e) {
            throw new BrokerException(e.getMessage());
        }
    }

    public void delete(String topic) {
        try (Connection connection = open()) {
            connection.setAutoCommit(false);

            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM committed_offsets WHERE topic = ?")) {
                    statement.setString(1, topic);
                    statement.executeUpdate();
                }

                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM records WHERE topic = ?")) {
                    statement.setString(1, topic);
                    statement.executeUpdate();
                }

                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM topics WHERE name = ?")) {
                    statement.setString(1, topic);
                    statement.executeUpdate();
                }

                connection.commit();
            } catch (RuntimeException | SQLException exception) {
                connection.rollback();

                if (exception instanceof BrokerException brokerException) {
                    throw brokerException;
                }

                throw new BrokerException(exception.getMessage());
            }
        } catch (SQLException exception) {
            throw new BrokerException(exception.getMessage());
        }
    }

    private int partitionCount(Connection  connection, String topic) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT partition_count FROM topics where name = ?"
        )) {
            statement.setString(1, topic);
            try (ResultSet rows = statement.executeQuery()) {
                if(!rows.next()) {
                    throw new BrokerException("unknown topic");
                }
                return rows.getInt(1);
            }

        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    private long nextOffset(Connection connection, String topic, int partition) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COALESCE(MAX(log_offset) + 1, 0) "
                        + "FROM records "
                        + "WHERE topic = ? AND partition = ?"
        )) {
            statement.setString(1, topic);
            statement.setInt(2, partition);

            try(ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getLong(1);
            }
        }
    }
}