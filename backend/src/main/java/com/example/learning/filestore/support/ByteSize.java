package com.example.learning.filestore.support;

import java.util.Locale;

/**
 * 字节数的可读格式。
 *
 * <p>原本 tus 链路与批量链路各写了一份格式化：一个只认 GB/MB（小于 1MB 会显示
 * 「0.0 MB」），一个小数位与单位也不一致。统一到这里，提示文案只此一处。
 */
public final class ByteSize {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};

    private ByteSize() {
    }

    /** 例：512 B、10.0 MB、5.0 GB。 */
    public static String format(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes;
        int unit = 0;
        while (value >= 1024 && unit < UNITS.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, UNITS[unit]);
    }
}