package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.config.UploadProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 文件名与扩展名规则（纯内存，不依赖 Spring 上下文）。
 */
class UploadPolicyTest {

    private UploadPolicy policy() {
        return new UploadPolicy(new UploadProperties());
    }

    @Test
    void keepsOnlyLastPathSegment() {
        assertEquals("报告.pdf", policy().sanitizeFileName("../../etc/报告.pdf"));
        assertEquals("a.pdf", policy().sanitizeFileName("C:\\tmp\\a.pdf"));
    }

    @Test
    void stripsControlChars() {
        assertEquals("ab.pdf", policy().sanitizeFileName("a\nb.pdf"));
        assertEquals("ab.pdf", policy().sanitizeFileName("a\u0000b.pdf"));
    }

    @Test
    void rejectsBlankName() {
        assertThrows(BizException.class, () -> policy().sanitizeFileName("   "));
        assertThrows(BizException.class, () -> policy().sanitizeFileName(null));
    }

    @Test
    void extensionIsCaseInsensitive() {
        assertDoesNotThrow(() -> policy().validateExtension("a.PDF"));
    }

    @Test
    void rejectsUnknownOrMissingExtension() {
        assertThrows(BizException.class, () -> policy().validateExtension("a.exe"));
        assertThrows(BizException.class, () -> policy().validateExtension("README"));
    }
}