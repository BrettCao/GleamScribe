package com.tianshu.miaoji;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** Validates Ogg pages and fills the missing CRC on Mic Pro's OpusTags page.
 * The source recording is never modified; at most one Ogg page is buffered. */
public final class OggOpusInputStream extends InputStream {
    private final InputStream source;
    private byte[] page;
    private int position;
    private int channels;
    private long serial;
    private long nextSequence;
    private boolean closed;
    private static final int[] CRC_TABLE = new int[256];
    static {
        for (int i = 0; i < 256; i++) {
            int crc = i << 24;
            for (int bit = 0; bit < 8; bit++) crc = (crc << 1) ^ (crc < 0 ? 0x04c11db7 : 0);
            CRC_TABLE[i] = crc;
        }
    }

    public OggOpusInputStream(InputStream source) throws IOException {
        this.source = new BufferedInputStream(source);
        try {
            if (!loadPage()) throw invalid("录音文件为空");
        } catch (IOException | RuntimeException e) {
            try { this.source.close(); } catch (IOException ignored) { }
            throw e;
        }
    }

    public int getChannels() { return channels; }

    private static IOException invalid(String detail) { return new IOException("录音格式异常：" + detail); }
    private static long u32(byte[] bytes, int offset) {
        return (bytes[offset] & 255L) | ((bytes[offset + 1] & 255L) << 8)
            | ((bytes[offset + 2] & 255L) << 16) | ((bytes[offset + 3] & 255L) << 24);
    }
    private static boolean starts(byte[] bytes, int offset, String value) {
        if (bytes.length - offset < value.length()) return false;
        for (int i = 0; i < value.length(); i++) if (bytes[offset + i] != (byte)value.charAt(i)) return false;
        return true;
    }
    private void readFully(byte[] bytes, int offset, int count) throws IOException {
        while (count > 0) {
            int size = source.read(bytes, offset, count);
            if (size < 0) throw invalid("文件不完整，请重新同步录音");
            if (size == 0) continue;
            offset += size;
            count -= size;
        }
    }
    private boolean loadPage() throws IOException {
        int first = source.read();
        if (first < 0) { page = null; return false; }
        byte[] header = new byte[27];
        header[0] = (byte)first;
        readFully(header, 1, 26);
        if (!starts(header, 0, "OggS") || header[4] != 0) throw invalid("不是支持的 Ogg 音频");
        int count = header[26] & 255;
        byte[] lacing = new byte[count];
        readFully(lacing, 0, count);
        int bodyLength = 0;
        for (byte segment : lacing) bodyLength += segment & 255;
        int bodyOffset = 27 + count;
        byte[] next = Arrays.copyOf(header, bodyOffset + bodyLength);
        System.arraycopy(lacing, 0, next, 27, count);
        readFully(next, bodyOffset, bodyLength);
        long sequence = u32(next, 18);
        if (channels == 0) {
            if (sequence != 0 || (header[5] & 2) == 0 || bodyLength < 19 || !starts(next, bodyOffset, "OpusHead"))
                throw invalid("仅支持 Ogg Opus 录音");
            channels = next[bodyOffset + 9] & 255;
            if (channels < 1 || channels > 2) throw invalid("不支持的录音声道数");
            serial = u32(next, 14);
        }
        if (u32(next, 14) != serial || sequence != nextSequence) throw invalid("录音分段缺失或乱序，请重新同步");
        nextSequence = (sequence + 1) & 0xffffffffL;
        long stored = u32(next, 22);
        Arrays.fill(next, 22, 26, (byte)0);
        int crc = 0;
        for (byte value : next) crc = (crc << 8) ^ CRC_TABLE[((crc >>> 24) ^ (value & 255)) & 255];
        long expected = crc & 0xffffffffL;
        // Only the known missing comment-header CRC may be repaired. Never mask
        // corrupt audio pages or a nonzero but incorrect checksum.
        boolean missingCommentCrc = stored == 0 && sequence == 1 && (header[5] & 1) == 0
            && starts(next, bodyOffset, "OpusTags");
        if (stored != expected && !missingCommentCrc) throw invalid("录音校验失败，请重新同步录音");
        for (int i = 0; i < 4; i++) next[22 + i] = (byte)(crc >>> (i * 8));
        page = next;
        position = 0;
        return true;
    }

    @Override public int read() throws IOException {
        if (closed) throw new IOException("Stream closed");
        if (page == null || (position == page.length && !loadPage())) return -1;
        return page[position++] & 255;
    }
    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
        if (bytes == null) throw new NullPointerException();
        if (offset < 0 || length < 0 || length > bytes.length - offset) throw new IndexOutOfBoundsException();
        if (closed) throw new IOException("Stream closed");
        if (length == 0) return 0;
        if (page == null || (position == page.length && !loadPage())) return -1;
        int count = Math.min(length, page.length - position);
        System.arraycopy(page, position, bytes, offset, count);
        position += count;
        return count;
    }
    @Override public void close() throws IOException {
        if (!closed) { closed = true; page = null; source.close(); }
    }
}
