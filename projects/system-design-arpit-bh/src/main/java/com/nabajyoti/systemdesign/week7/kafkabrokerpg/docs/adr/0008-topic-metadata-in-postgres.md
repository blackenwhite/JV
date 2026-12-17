# Topic metadata in Postgres

Postgres stores each topic's name and its partition count. A restart shows the same topics. Keeping that list only in memory was the other option. Memory is simpler and drops the topics when the process stops.
