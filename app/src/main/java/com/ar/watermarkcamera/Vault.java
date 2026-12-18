package com.ar.watermarkcamera;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Private archive: a database of records plus one file per photo, all AES-256-GCM encrypted.
 * The data key is itself encrypted by a key that never leaves the phone's secure key store.
 */
final class Vault {
    static final class Item {
        long id;
        String text, number, who, mark, file, plain;
        long taken;
        /** For a series file: "pdf" or "docx", what is written inside it, and its number of photos. Empty for a photo. */
        String format = "", body = "";
        int count;
        /** The words of each photo in the file, as JSON. Empty in files made before they could be edited. */
        String entries = "";
        boolean isFile() { return !format.isEmpty(); }
    }

    private static final String ALIAS = "ar_camera_vault";
    private static final int IV = 12;

    private final Context app;
    private final File dir;
    private final Db db;
    private SecretKey key;

    private static final class Db extends SQLiteOpenHelper {
        Db(Context c) { super(c, "archive.db", null, 1); }
        @Override public void onCreate(SQLiteDatabase d) {
            d.execSQL("CREATE TABLE records(id INTEGER PRIMARY KEY AUTOINCREMENT, data BLOB NOT NULL, thumb BLOB NOT NULL)");
        }
        @Override public void onUpgrade(SQLiteDatabase d, int a, int b) { }
    }

    Vault(Context c) {
        app = c.getApplicationContext();
        dir = new File(app.getFilesDir(), "vault");
        db = new Db(app);
    }

    // ---- encryption ----

    private synchronized SecretKey key() throws Exception {
        if (key != null) return key;
        SharedPreferences p = app.getSharedPreferences("vault", Context.MODE_PRIVATE);
        String wrapped = p.getString("key", null);
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        // An existing archive must never get a new key: that would make it unreadable.
        if (wrapped != null) {
            SecretKey master = (SecretKey) ks.getKey(ALIAS, null);
            if (master == null) throw new IOException("master key missing");
            return key = new SecretKeySpec(open(master, Base64.decode(wrapped, Base64.NO_WRAP)), "AES");
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        SecretKey master = g.generateKey();
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        if (!p.edit().putString("key", Base64.encodeToString(seal(master, raw), Base64.NO_WRAP)).commit())
            throw new IOException("key not stored");
        return key = new SecretKeySpec(raw, "AES");
    }

    private static byte[] seal(SecretKey k, byte[] plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, k);
        byte[] iv = c.getIV(), body = c.doFinal(plain);
        byte[] out = Arrays.copyOf(iv, iv.length + body.length);
        System.arraycopy(body, 0, out, iv.length, body.length);
        return out;
    }

    private static byte[] open(SecretKey k, byte[] sealed) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, sealed, 0, IV));
        return c.doFinal(sealed, IV, sealed.length - IV);
    }

    private void write(String name, byte[] plain) throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
        File part = new File(dir, name + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(seal(key(), plain));
            out.getFD().sync();
        }
        if (!part.renameTo(new File(dir, name))) throw new IOException("rename failed");
    }

    private byte[] read(String name) throws Exception {
        return open(key(), Files.readAllBytes(new File(dir, name).toPath()));
    }

    // ---- records ----

    private byte[] pack(String text, String number, String who, String mark, long taken, String file) throws Exception {
        return seal(key(), new JSONObject().put("text", text).put("number", number).put("who", who).put("mark", mark).put("taken", taken).put("file", file)
                .toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Stores a photo with its text and returns the record id, after proving it can be read back. */
    long add(byte[] jpeg, byte[] thumb, String text, String number, String who, String mark, long taken) throws Exception {
        return store(0, jpeg, thumb, f -> pack(text, number, who, mark, taken, f));
    }

    /** Stores a finished PDF or Word file the same way. With a record id it takes the place of that record. */
    long saveFile(long old, byte[] made, byte[] thumb, String title, String body, String who, String mark, long taken, String format, int count, String entries) throws Exception {
        return store(old, made, thumb, f -> seal(key(), new JSONObject().put("text", title).put("who", who).put("mark", mark).put("taken", taken)
                .put("file", f).put("format", format).put("body", body).put("count", count).put("entries", entries).toString().getBytes(StandardCharsets.UTF_8)));
    }

    /** The finished file followed by the photos it was made from, so that it can be changed later. */
    static byte[] bundle(byte[] made, List<byte[]> photos) {
        int size = 8 + made.length;
        for (byte[] p : photos) size += 4 + p.length;
        ByteBuffer b = ByteBuffer.allocate(size).putInt(made.length).put(made).putInt(photos.size());
        for (byte[] p : photos) b.putInt(p.length).put(p);
        return b.array();
    }

    private static byte[] part(ByteBuffer b) {
        byte[] p = new byte[b.getInt()];
        b.get(p);
        return p;
    }

    List<byte[]> sources(Item i) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(read(i.file));
        part(b);
        List<byte[]> list = new ArrayList<>();
        for (int n = b.getInt(); n > 0; n--) list.add(part(b));
        return list;
    }

    private interface Packer { byte[] pack(String file) throws Exception; }

    private long store(long old, byte[] jpeg, byte[] thumb, Packer packer) throws Exception {
        String file = UUID.randomUUID() + ".bin";
        try {
            write(file, jpeg);
            if (!Arrays.equals(jpeg, read(file))) throw new IOException("verify failed");
            ContentValues v = new ContentValues();
            v.put("data", packer.pack(file));
            v.put("thumb", seal(key(), thumb));
            if (old != 0) {
                String before = null;
                try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id, data FROM records WHERE id=?", new String[]{"" + old})) {
                    if (c.moveToFirst()) before = item(c).file;
                }
                if (before != null && db.getWritableDatabase().update("records", v, "id=?", new String[]{"" + old}) == 1) {
                    new File(dir, before).delete();
                    return old;
                }
            }
            return db.getWritableDatabase().insertOrThrow("records", null, v);
        } catch (Exception e) {
            new File(dir, file).delete();
            throw e;
        }
    }

    void updateText(long id, String text, String number, String who) throws Exception {
        Item it;
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id, data FROM records WHERE id=?", new String[]{"" + id})) {
            if (!c.moveToFirst()) throw new IOException("record missing");
            it = item(c);
        }
        ContentValues v = new ContentValues();
        v.put("data", pack(text, number, who, it.mark, it.taken, it.file));
        db.getWritableDatabase().update("records", v, "id=?", new String[]{"" + id});
    }

    /** Newest first. */
    List<Item> all() throws Exception {
        List<Item> list = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id, data FROM records ORDER BY id DESC", null)) {
            while (c.moveToNext()) list.add(item(c));
        }
        return list;
    }

    private Item item(Cursor c) throws Exception {
        JSONObject o = new JSONObject(new String(open(key(), c.getBlob(1)), StandardCharsets.UTF_8));
        Item i = new Item();
        i.id = c.getLong(0);
        i.text = o.getString("text");
        i.number = o.optString("number");
        i.who = o.optString("who");
        i.mark = o.optString("mark");
        i.taken = o.getLong("taken");
        i.file = o.getString("file");
        i.format = o.optString("format");
        i.body = o.optString("body");
        i.count = o.optInt("count");
        i.entries = o.optString("entries");
        // Numbers saved with spaces by older versions are found both ways.
        String said = i.text + "\n" + i.number + "\n" + i.body + "\n" + i.who, joined = Words.joinDigits(said);
        i.plain = Words.plain(said + (joined.equals(said) ? "" : "\n" + joined) + " " + i.mark + " " + Watermark.dateTimeText(i.taken));
        return i;
    }

    byte[] thumb(long id) throws Exception {
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT thumb FROM records WHERE id=?", new String[]{"" + id})) {
            return c.moveToFirst() ? open(key(), c.getBlob(0)) : null;
        }
    }

    /** The photo, or the finished PDF or Word file. */
    byte[] photo(Item i) throws Exception { return i.entries.isEmpty() ? read(i.file) : part(ByteBuffer.wrap(read(i.file))); }

    void delete(Item i) {
        db.getWritableDatabase().delete("records", "id=?", new String[]{"" + i.id});
        new File(dir, i.file).delete();
    }

    // ---- backup, locked with a password instead of this phone's key ----

    /** Writes every record, oldest first, and returns how many there were. */
    int exportTo(OutputStream o, char[] password) throws Exception {
        List<Item> list = all();
        Backup.Writer w = new Backup.Writer(o, password);
        for (int n = list.size() - 1; n >= 0; n--) {
            Item i = list.get(n);
            JSONObject about = new JSONObject().put("text", i.text).put("number", i.number).put("who", i.who).put("mark", i.mark).put("taken", i.taken);
            if (i.isFile()) about.put("format", i.format).put("body", i.body).put("count", i.count).put("entries", i.entries);
            byte[] info = about.toString().getBytes(StandardCharsets.UTF_8);
            byte[] small = thumb(i.id);
            w.add(info, read(i.file), small == null ? new byte[0] : small);
        }
        w.finish();
        return list.size();
    }

    /** Reads a whole backup without storing anything, and returns its number of records. */
    static int check(InputStream in, char[] password) throws Exception {
        Backup.Reader r = new Backup.Reader(in, password);
        int n = 0;
        while (r.next() != null) n++;
        return n;
    }

    /** Adds the records that are not here yet. Nothing already in the archive is changed. */
    int importFrom(InputStream in, char[] password) throws Exception {
        Set<String> have = new HashSet<>();
        for (Item i : all()) have.add(same(i.taken, i.text, i.who, i.mark) + i.format + i.number);
        Backup.Reader r = new Backup.Reader(in, password);
        int n = 0;
        for (byte[][] e = r.next(); e != null; e = r.next()) {
            JSONObject o = new JSONObject(new String(e[0], StandardCharsets.UTF_8));
            String text = o.getString("text"), who = o.optString("who"), mark = o.optString("mark"), number = o.optString("number");
            long taken = o.getLong("taken");
            String format = o.optString("format");
            if (!format.isEmpty() && !format.equals("pdf") && !format.equals("docx")) throw new IOException("unknown file");
            if (!have.add(same(taken, text, who, mark) + format + number)) continue;
            if (format.isEmpty()) add(e[1], e[2], text, number, who, mark, taken);
            else saveFile(0, e[1], e[2], text, o.optString("body"), who, mark, taken, format, o.optInt("count"), o.optString("entries"));
            n++;
        }
        return n;
    }

    private static String same(long taken, String text, String who, String mark) {
        return taken + "\n" + text.length() + "\n" + text + who.length() + "\n" + who + mark;
    }

    // ---- the photo being written about, kept safe if the phone closes the app ----

    void saveDraft(byte[] jpeg, String mark, long taken) throws Exception {
        clearDraft();
        write("draft.img", jpeg);
        saveDraftText("", "", "", mark, taken);
    }

    void saveDraftText(String text, String number, String who, String mark, long taken) throws Exception {
        write("draft.txt", new JSONObject().put("text", text).put("number", number).put("who", who).put("mark", mark).put("taken", taken)
                .toString().getBytes(StandardCharsets.UTF_8));
    }

    boolean hasDraft() { return new File(dir, "draft.img").exists() && new File(dir, "draft.txt").exists(); }

    byte[] draftPhoto() throws Exception { return read("draft.img"); }

    JSONObject draftInfo() throws Exception { return new JSONObject(new String(read("draft.txt"), StandardCharsets.UTF_8)); }

    // ---- a series that is not finished yet ----

    /** Stores one photo of the series and returns its name. */
    String addSeriesPhoto(byte[] jpeg) throws Exception {
        String name = "series-" + UUID.randomUUID() + ".img";
        write(name, jpeg);
        return name;
    }

    byte[] seriesPhoto(String name) throws Exception { return read(name); }

    void dropSeriesPhoto(String name) { new File(dir, name).delete(); }

    void saveSeries(String state) throws Exception { write("series.txt", state.getBytes(StandardCharsets.UTF_8)); }

    JSONObject series() throws Exception {
        return new File(dir, "series.txt").exists() ? new JSONObject(new String(read("series.txt"), StandardCharsets.UTF_8)) : null;
    }

    void clearSeries() {
        new File(dir, "series.txt").delete();
        File[] files = dir.listFiles((d, n) -> n.startsWith("series-"));
        if (files != null) for (File f : files) f.delete();
    }

    void clearDraft() {
        new File(dir, "draft.txt").delete();
        new File(dir, "draft.img").delete();
    }
}
