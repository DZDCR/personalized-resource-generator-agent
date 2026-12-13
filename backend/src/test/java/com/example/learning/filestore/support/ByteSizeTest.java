package com.example.learning.filestore.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ByteSizeTest {

    @Test
    void formatsAcrossUnits() {
        assertEquals("512 B", ByteSize.format(512));
        assertEquals("1.0 KB", ByteSize.format(1024));
        assertEquals("10.0 MB", ByteSize.format(10L * 1024 * 1024));
        assertEquals("5.0 GB", ByteSize.format(5L * 1024 * 1024 * 1024));
    }
}