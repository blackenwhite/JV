package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RecordCodecTest {

    // Checks that an encoded record is exactly RECORD_BYTES long.
    @Test
    void encodeIsNineBytes() {
        byte[] encoded = RecordCodec.encode(1, new Entry.Value(2));

        assertEquals(RecordFormat.RECORD_BYTES, encoded.length);
    }

    // Checks that a live value comes back with the same key and value after encode and decode.
    @Test
    void roundTripKeepsKeyAndValue() {
        SstRecord decoded = RecordCodec.decode(RecordCodec.encode(7, new Entry.Value(9)));

        assertEquals(7, decoded.key());
        assertEquals(new Entry.Value(9), decoded.entry());
    }

    // Checks that a tombstone comes back as a tombstone after encode and decode.
    @Test
    void roundTripKeepsATombstone() {
        SstRecord decoded = RecordCodec.decode(RecordCodec.encode(7, new Entry.Tombstone()));

        assertEquals(7, decoded.key());
        assertInstanceOf(Entry.Tombstone.class, decoded.entry());
    }

    // Checks that a live Integer.MIN_VALUE is decoded as a live value, not as a tombstone.
    @Test
    void minValueRoundTripsAsALiveValue() {
        SstRecord decoded = RecordCodec.decode(
                RecordCodec.encode(Integer.MIN_VALUE, new Entry.Value(Integer.MIN_VALUE)));

        assertEquals(Integer.MIN_VALUE, decoded.key());
        assertEquals(new Entry.Value(Integer.MIN_VALUE), decoded.entry());
    }

    // Checks that a live Integer.MAX_VALUE round trips correctly at the upper edge of the range.
    @Test
    void maxValueRoundTripsAsALiveValue() {
        SstRecord decoded = RecordCodec.decode(
                RecordCodec.encode(Integer.MAX_VALUE, new Entry.Value(Integer.MAX_VALUE)));

        assertEquals(Integer.MAX_VALUE, decoded.key());
        assertEquals(new Entry.Value(Integer.MAX_VALUE), decoded.entry());
    }

    // Checks that the record type is read from the flag byte at index 8, so a live MIN_VALUE and a tombstone differ.
    @Test
    void tombstoneUsesTheFlagByteNotMinValue() {
        byte[] liveMin = RecordCodec.encode(1, new Entry.Value(Integer.MIN_VALUE));
        byte[] tombstone = RecordCodec.encode(1, new Entry.Tombstone());

        assertEquals(RecordFormat.FLAG_VALUE, liveMin[8]);
        assertEquals(RecordFormat.FLAG_TOMBSTONE, tombstone[8]);
        assertEquals(Integer.MIN_VALUE, ByteBuffer.wrap(liveMin, 4, 4).getInt());
    }

    // Checks that decoding an array that is not RECORD_BYTES long throws IllegalArgumentException.
    @Test
    void decodeRejectsWrongLength() {
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode(new byte[8]));
    }

    // Checks that a record with an unknown flag byte is rejected with IllegalArgumentException.
    @Test
    void decodeRejectsUnknownFlag() {
        byte[] bytes = RecordCodec.encode(1, new Entry.Value(2));
        bytes[8] = 99;

        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode(bytes));
    }

    // Checks that a footer has the right size, stores the magic number, and returns the record count it was built with.
    @Test
    void footerRoundTripsRecordCount() {
        byte[] footer = RecordCodec.encodeFooter(12);

        assertEquals(RecordFormat.FOOTER_BYTES, footer.length);
        assertEquals(12, RecordCodec.decodeFooterRecordCount(footer));
        assertEquals(RecordFormat.MAGIC, ByteBuffer.wrap(footer, 4, 4).getInt());
    }

    // Checks that a footer with a corrupted magic number is rejected with IllegalArgumentException.
    @Test
    void decodeFooterRejectsWrongMagic() {
        byte[] footer = RecordCodec.encodeFooter(1);
        footer[4] = 0;

        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decodeFooterRecordCount(footer));
    }
}
