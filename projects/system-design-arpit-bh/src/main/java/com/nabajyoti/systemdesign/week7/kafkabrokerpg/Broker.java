package com.nabajyoti.systemdesign.week7.kafkabrokerpg;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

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
}