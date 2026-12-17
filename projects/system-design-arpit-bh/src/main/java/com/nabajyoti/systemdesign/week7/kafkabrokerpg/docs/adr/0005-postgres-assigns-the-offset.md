# Postgres assigns the offset

Postgres assigns the next offset in the same transaction as the insert. The row shape stays valid if a second process appends later. Assigning the offset in the broker process, under a lock, was the other option. That lock fits one process and would have to be replaced for a second writer. Copying a partition to a follower and electing a leader stay out of this prototype.
