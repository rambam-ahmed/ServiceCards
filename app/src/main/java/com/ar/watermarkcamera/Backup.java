package com.ar.watermarkcamera;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Backup file format, independent of this phone's key store so it opens on a new phone.
 * Header: magic, salt, PBKDF2 rounds. Then numbered AES-256-GCM blocks, the last one marked as the end,
 * so a wrong password, a changed byte, a missing block or a cut file are all refused.
 */
final class Backup {
    private static final byte[] MAGIC = {'A', 'R', 'C', 'B', 1};
    private static final int ROUNDS = 300_000, MAX_BLOCK = 120 * 1024 * 1024;

    private Backup() { }

    private static SecretKey key(char[] password, byte[] salt, int rounds) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, rounds, 256);
        try {
            return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded(), "AES");
        } finally {
            spec.clearPassword();
        }
    }

    /** The key is new for every file, so the block number is a safe, never repeated IV. */
    private static Cipher cipher(int mode, SecretKey key, long block, boolean end) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(block).array()));
        c.updateAAD(new byte[]{(byte) (end ? 1 : 0)});
        return c;
    }

    static final class Writer {
        private final DataOutputStream out;
        private final SecretKey key;
        private long block;

        Writer(OutputStream o, char[] password) throws Exception {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            key = key(password, salt, ROUNDS);
            out = new DataOutputStream(new BufferedOutputStream(o));
            out.write(MAGIC);
            out.write(salt);
            out.writeInt(ROUNDS);
        }

        void add(byte[] info, byte[] jpeg, byte[] thumb) throws Exception {
            put(false, ByteBuffer.allocate(8 + info.length + jpeg.length + thumb.length)
                    .putInt(info.length).put(info).putInt(jpeg.length).put(jpeg).put(thumb).array());
        }

        void finish() throws Exception {
            put(true, new byte[0]);
            out.flush();
        }

        private void put(boolean end, byte[] plain) throws Exception {
            byte[] body = cipher(Cipher.ENCRYPT_MODE, key, block++, end).doFinal(plain);
            out.writeBoolean(end);
            out.writeInt(body.length);
            out.write(body);
        }
    }

    static final class Reader {
        private final DataInputStream in;
        private final SecretKey key;
        private long block;

        Reader(InputStream i, char[] password) throws Exception {
            in = new DataInputStream(new BufferedInputStream(i));
            byte[] magic = new byte[MAGIC.length], salt = new byte[16];
            in.readFully(magic);
            if (!Arrays.equals(magic, MAGIC)) throw new IOException("not a backup");
            in.readFully(salt);
            int rounds = in.readInt();
            if (rounds < 100_000 || rounds > 5_000_000) throw new IOException("bad header");
            key = key(password, salt, rounds);
        }

        /** Returns info, jpeg and thumbnail, or null at the genuine end of the file. */
        byte[][] next() throws Exception {
            boolean end = in.readBoolean();
            int size = in.readInt();
            if (size < 16 || size > MAX_BLOCK) throw new IOException("bad block");
            byte[] body = new byte[size];
            in.readFully(body);
            ByteBuffer b = ByteBuffer.wrap(cipher(Cipher.DECRYPT_MODE, key, block++, end).doFinal(body));
            if (end) return null;
            byte[] info = new byte[b.getInt()];
            b.get(info);
            byte[] jpeg = new byte[b.getInt()];
            b.get(jpeg);
            byte[] thumb = new byte[b.remaining()];
            b.get(thumb);
            return new byte[][]{info, jpeg, thumb};
        }
    }
}
