package com.ar.watermarkcamera;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Draws a series as an A4 PDF: the same right-to-left table as the Word file. Sizes are in points. */
final class SeriesPdf {
    private static final int W = 595, H = 842, M = 28, PAD = 6, PHOTO = 152, ROW = SeriesDocx.ROW, BOTTOM = H - 40;
    /** Serial, text, photo, relation; they add up to the page width without its margins. */
    private static final int[] WIDTHS = {30, 203, PHOTO + 2 * PAD, 142}, NO_PHOTOS = {30, 299, 0, 210};

    private final int[] widths;
    private final int least;

    private final PdfDocument doc = new PdfDocument();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(), picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private PdfDocument.Page page;
    private Canvas c;
    private int pages;
    private float y;

    private SeriesPdf(boolean photos) {
        widths = photos ? WIDTHS : NO_PHOTOS;
        least = photos ? ROW : SeriesDocx.LOW_ROW;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(0.8f);
        line.setColor(0xFF7A8793);
        shade.setColor(0xFFE3E9EE);
    }

    static byte[] build(String title, String date, List<SeriesDocx.Row> rows) throws Exception {
        SeriesPdf p = new SeriesPdf(SeriesDocx.anyPhoto(rows));
        byte[] plain;
        try {
            plain = p.draw(title, date, rows);
        } finally {
            p.doc.close();
        }
        try {
            return PdfShrink.shrink(plain, (rgb, w, h) -> {
                int[] px = new int[w * h];
                for (int i = 0, k = 0; i < px.length; i++, k += 3)
                    px[i] = 0xFF000000 | (rgb[k] & 255) << 16 | (rgb[k + 1] & 255) << 8 | rgb[k + 2] & 255;
                Bitmap b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 88, out);
                b.recycle();
                return out.toByteArray();
            });
        } catch (Exception | OutOfMemoryError e) {
            Log.w("ARCamera", "pdf kept at full size", e);
            return plain;
        }
    }

    private byte[] draw(String title, String date, List<SeriesDocx.Row> rows) throws Exception {
        open();
        y = M;
        centred(title, 17, true);
        centred(date, 11, false);
        y += 8;
        heads();
        int side = rows.size() > 30 ? 560 : 800;
        for (int i = 0; i < rows.size(); i++) row(i + 1, rows.get(i), side);
        close();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.writeTo(out);
        return out.toByteArray();
    }

    private void open() {
        page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pages).create());
        c = page.getCanvas();
        y = M;
    }

    private void close() {
        TextPaint p = paint(10, false);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText("" + pages, W / 2f, H - 20, p);
        doc.finishPage(page);
    }

    private void nextPage() {
        close();
        open();
        heads();
    }

    private void centred(String s, float size, boolean bold) {
        StaticLayout l = text(s, W - 2 * M, size, bold, Layout.Alignment.ALIGN_CENTER);
        c.save();
        c.translate(M, y);
        l.draw(c);
        c.restore();
        y += l.getHeight() + 2;
    }

    private void heads() {
        c.drawRect(M, y, W - M, y + 24, shade);
        for (int i = 0; i < widths.length; i++) {
            if (widths[i] == 0) continue;
            StaticLayout l = text(SeriesDocx.HEADS[i], widths[i], 12, true, Layout.Alignment.ALIGN_CENTER);
            c.save();
            c.translate(left(i), y + (24 - l.getHeight()) / 2f);
            l.draw(c);
            c.restore();
        }
        box(24);
    }

    /** Text taller than the space left carries on in the same row on the next page. */
    private void row(int n, SeriesDocx.Row r, int side) throws Exception {
        StaticLayout text = fitted(r.text, widths[1] - 2 * PAD);
        StaticLayout link = fitted(r.link, widths[3] - 2 * PAD);
        StaticLayout serial = text("" + n, widths[0], 13, true, Layout.Alignment.ALIGN_CENTER);
        int tall = Math.max(least, Math.max(text.getHeight(), link.getHeight()) + 2 * PAD);
        if (y + Math.min(tall, ROW) > BOTTOM) nextPage();
        int textLine = 0, linkLine = 0;
        boolean first = true;
        while (first || textLine < text.getLineCount() || linkLine < link.getLineCount()) {
            if (!first) nextPage();
            float room = BOTTOM - y - 2 * PAD;
            int textEnd = fit(text, textLine, room), linkEnd = fit(link, linkLine, room);
            float textH = height(text, textLine, textEnd), linkH = height(link, linkLine, linkEnd);
            float h = Math.max(Math.max(textH, linkH) + 2 * PAD, first ? least : 0);
            if (first) {
                c.save();
                c.translate(left(0), y + (h - serial.getHeight()) / 2f);
                serial.draw(c);
                c.restore();
                if (r.hasPhoto()) {
                    Bitmap b = BitmapFactory.decodeByteArray(r.jpeg, 0, r.jpeg.length);
                    if (b == null) throw new java.io.IOException("decode failed");
                    // Not recycled here: the page is only written out at the end.
                    Bitmap small = Bitmap.createScaledBitmap(b, side, side, true);
                    float x = left(2) + PAD, top = y + (h - PHOTO) / 2f;
                    c.drawBitmap(small, null, new RectF(x, top, x + PHOTO, top + PHOTO), picture);
                }
            }
            part(text, textLine, textEnd, left(1) + PAD, y + (h - textH) / 2f);
            part(link, linkLine, linkEnd, left(3) + PAD, y + (h - linkH) / 2f);
            box(h);
            textLine = textEnd;
            linkLine = linkEnd;
            first = false;
        }
    }

    /** 16 point text, made smaller only when long words would push the fourth photo off the page. */
    private static StaticLayout fitted(String s, int width) {
        StaticLayout l = null;
        for (int size = 16; size >= 9; size--) {
            l = text(s, width, size, true, Layout.Alignment.ALIGN_CENTER);
            if (l.getHeight() <= ROW - 2 * PAD) break;
        }
        return l;
    }

    private static int fit(StaticLayout l, int from, float room) {
        int to = from;
        while (to < l.getLineCount() && l.getLineBottom(to) - l.getLineTop(from) <= room) to++;
        return to;
    }

    private static float height(StaticLayout l, int from, int to) { return to > from ? l.getLineBottom(to - 1) - l.getLineTop(from) : 0; }

    private void part(StaticLayout l, int from, int to, float x, float top) {
        if (to <= from) return;
        c.save();
        c.translate(x, top - l.getLineTop(from));
        c.clipRect(0, l.getLineTop(from), l.getWidth(), l.getLineBottom(to - 1));
        l.draw(c);
        c.restore();
    }

    private void box(float h) {
        c.drawRect(M, y, W - M, y + h, line);
        for (int i = 0; i < widths.length - 1; i++) if (widths[i] > 0) c.drawLine(left(i), y, left(i), y + h, line);
        y += h;
    }

    /** Left edge of a column, counted from the right-hand side of the page. */
    private float left(int column) {
        float x = W - M;
        for (int i = 0; i <= column; i++) x -= widths[i];
        return x;
    }

    private static TextPaint paint(float size, boolean bold) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTextSize(size);
        p.setColor(0xFF000000);
        if (bold) p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        return p;
    }

    private static StaticLayout text(String s, int width, float size, boolean bold, Layout.Alignment align) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), paint(size, bold), width).setAlignment(align)
                .setTextDirection(TextDirectionHeuristics.RTL).setIncludePad(false).build();
    }
}
