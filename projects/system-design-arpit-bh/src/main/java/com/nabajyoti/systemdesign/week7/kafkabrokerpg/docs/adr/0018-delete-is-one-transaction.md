# Delete is one transaction

Removing a topic deletes its partition count, its records, and its committed offsets in one transaction. A crash before the delete returns leaves all of them in place. Deleting them as separate steps was the other option. A crash between those steps would leave records with no topic, or a saved offset for a topic that is already gone.
