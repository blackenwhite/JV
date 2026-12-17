# A recreated topic is empty

Deleting a topic removes its partition count, its records, and its committed offsets. Creating the same name again stores a new empty topic. A lookup on it returns 0. Keeping the old committed offsets, or refusing to reuse the name, were the other options. Reuse is allowed because the old log is gone, and a stored offset from that log would point at nothing.
