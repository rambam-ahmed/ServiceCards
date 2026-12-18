package com.ar.watermarkcamera;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes a series as a Word file: one right-to-left table, with a heading row repeated on every page. */
final class SeriesDocx {
    /** One line of the table. The photo is a square JPEG, already sized for the page, or empty when there is none. */
    static final class Row {
        final String text, link;
        final byte[] jpeg;
        Row(String text, String link, byte[] jpeg) { this.text = text; this.link = link; this.jpeg = jpeg; }
        boolean hasPhoto() { return jpeg.length > 0; }
    }

    static final String[] HEADS = {"م", "البيان", "الصورة", "الصلة"};
    /** Column widths in twentieths of a point; together they fill an A4 page with half-inch margins. */
    private static final int[] WIDTHS = {620, 3846, 3300, 2700}, NO_PHOTOS = {620, 5646, 0, 4200};
    private static final int PHOTO = 1_930_400; // EMU, 152 points
    /** Row height in points. Four rows and the headings fill a page, and a fifth does not fit. */
    static final int ROW = 168;
    /** Least row height in a file without any photo. Such a file has no photo column and fits more rows on a page. */
    static final int LOW_ROW = 44;

    static boolean anyPhoto(List<Row> rows) {
        for (Row r : rows) if (r.hasPhoto()) return true;
        return false;
    }

    private static final String NS = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";

    private SeriesDocx() { }

    static byte[] build(String title, String date, List<Row> rows) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            put(z, "[Content_Types].xml", HEAD + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>"
                    + type("document", "document.main") + type("styles", "styles") + type("footer1", "footer") + "</Types>");
            put(z, "_rels/.rels", HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + rel("rId1", "officeDocument", "word/document.xml") + "</Relationships>");
            StringBuilder rels = new StringBuilder(HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + rel("rIdS", "styles", "styles.xml") + rel("rIdF", "footer", "footer1.xml"));
            for (int i = 1; i <= rows.size(); i++) if (rows.get(i - 1).hasPhoto()) rels.append(rel("rIdP" + i, "image", "media/photo" + i + ".jpg"));
            put(z, "word/_rels/document.xml.rels", rels.append("</Relationships>").toString());
            put(z, "word/styles.xml", HEAD + "<w:styles " + NS + "><w:docDefaults><w:rPrDefault><w:rPr>"
                    + "<w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:eastAsia=\"Arial\" w:cs=\"Arial\"/><w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/>"
                    + "<w:lang w:val=\"en-US\" w:bidi=\"ar-EG\"/></w:rPr></w:rPrDefault></w:docDefaults>"
                    + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style></w:styles>");
            put(z, "word/footer1.xml", HEAD + "<w:ftr " + NS + "><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>"
                    + "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\"> PAGE </w:instrText></w:r>"
                    + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>1</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p></w:ftr>");
            put(z, "word/document.xml", document(title, date, rows));
            for (int i = 0; i < rows.size(); i++) {
                if (!rows.get(i).hasPhoto()) continue;
                z.putNextEntry(new ZipEntry("word/media/photo" + (i + 1) + ".jpg"));
                z.write(rows.get(i).jpeg);
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static String document(String title, String date, List<Row> rows) {
        boolean photos = anyPhoto(rows);
        int[] widths = photos ? WIDTHS : NO_PHOTOS;
        StringBuilder b = new StringBuilder(HEAD).append("<w:document ").append(NS)
                .append(" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"><w:body>")
                .append(para(title, "center", true, 34)).append(para(date, "center", false, 22))
                .append("<w:tbl><w:tblPr><w:bidiVisual/><w:tblW w:w=\"10466\" w:type=\"dxa\"/><w:tblBorders>");
        for (String side : new String[]{"top", "left", "bottom", "right", "insideH", "insideV"})
            b.append("<w:").append(side).append(" w:val=\"single\" w:sz=\"6\" w:space=\"0\" w:color=\"7A8793\"/>");
        b.append("</w:tblBorders><w:tblLayout w:type=\"fixed\"/><w:tblCellMar><w:top w:w=\"80\" w:type=\"dxa\"/><w:left w:w=\"100\" w:type=\"dxa\"/>")
                .append("<w:bottom w:w=\"80\" w:type=\"dxa\"/><w:right w:w=\"100\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>");
        for (int w : widths) if (w > 0) b.append("<w:gridCol w:w=\"").append(w).append("\"/>");
        b.append("</w:tblGrid><w:tr><w:trPr><w:cantSplit/><w:tblHeader/></w:trPr>");
        for (int i = 0; i < HEADS.length; i++) if (widths[i] > 0) cell(b, widths[i], "E3E9EE", para(HEADS[i], "center", true, 24));
        b.append("</w:tr>");
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            b.append("<w:tr><w:trPr>").append(photos ? "" : "<w:cantSplit/>").append("<w:trHeight w:val=\"").append((photos ? ROW : LOW_ROW) * 20).append("\" w:hRule=\"atLeast\"/></w:trPr>");
            cell(b, widths[0], null, para("" + (i + 1), "center", true, 26));
            cell(b, widths[1], null, para(r.text, "center", true, size(r.text, widths[1])));
            if (photos) cell(b, widths[2], null, r.hasPhoto() ? photo(i + 1) : "<w:p/>");
            cell(b, widths[3], null, para(r.link, "center", true, size(r.link, widths[3])));
            b.append("</w:tr>");
        }
        return b.append("</w:tbl><w:p/><w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdF\"/><w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"720\" w:right=\"720\" w:bottom=\"720\" w:left=\"720\" w:header=\"400\" w:footer=\"400\" w:gutter=\"0\"/><w:bidi/></w:sectPr>")
                .append("</w:body></w:document>").toString();
    }

    /** Half-points: 16 point text, made smaller only when long words would push the fourth photo off the page. */
    private static int size(String s, int column) {
        float room = column / 20f - 12;
        for (int pt = 16; pt > 9; pt--) {
            int lines = 0;
            for (String l : s.split("\n", -1)) lines += Math.max(1, (int) Math.ceil(l.length() * pt * 0.56f / room));
            if (lines * pt * 1.3f <= ROW - 12) return pt * 2;
        }
        return 18;
    }

    private static void cell(StringBuilder b, int width, String shade, String body) {
        b.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(width).append("\" w:type=\"dxa\"/>");
        if (shade != null) b.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(shade).append("\"/>");
        b.append("<w:vAlign w:val=\"center\"/></w:tcPr>").append(body).append("</w:tc>");
    }

    private static String para(String s, String align, boolean bold, int size) {
        String look = "<w:rPr>" + (bold ? "<w:b/><w:bCs/>" : "") + "<w:sz w:val=\"" + size + "\"/><w:szCs w:val=\"" + size + "\"/>";
        StringBuilder b = new StringBuilder("<w:p><w:pPr><w:bidi/><w:jc w:val=\"" + align + "\"/></w:pPr>");
        String[] lines = s.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) b.append("<w:r><w:br/></w:r>");
            // Latin runs stay left to right, so brackets and punctuation inside them are not mirrored.
            for (String run : runs(lines[i]))
                b.append("<w:r>").append(look).append(arabic(run) ? "<w:rtl/>" : "").append("</w:rPr><w:t xml:space=\"preserve\">")
                        .append(escape(run)).append("</w:t></w:r>");
        }
        return b.append("</w:p>").toString();
    }

    private static boolean rtl(char c) { return c >= '\u0590' && c <= '\u08FF' || c >= '\uFB1D' && c <= '\uFEFC'; }

    private static boolean arabic(String s) {
        boolean latin = false;
        for (int i = 0; i < s.length(); i++) {
            if (rtl(s.charAt(i))) return true;
            if (Character.isLetter(s.charAt(i))) latin = true;
        }
        return !latin;
    }

    /** Splits a line where the writing direction changes. Digits, spaces and marks stay with what comes before them. */
    private static List<String> runs(String s) {
        List<String> list = new java.util.ArrayList<>();
        int from = 0, dir = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int d = rtl(c) ? 1 : Character.isLetter(c) ? 2 : 0;
            if (d == 0) continue;
            if (dir != 0 && d != dir) { list.add(s.substring(from, i)); from = i; }
            dir = d;
        }
        if (from < s.length()) list.add(s.substring(from));
        return list;
    }

    private static String photo(int n) {
        String size = " cx=\"" + PHOTO + "\" cy=\"" + PHOTO + "\"/>";
        return "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent" + size
                + "<wp:docPr id=\"" + n + "\" name=\"photo" + n + "\"/>"
                + "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                + "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"" + n + "\" name=\"photo" + n + ".jpg\"/><pic:cNvPicPr/></pic:nvPicPr>"
                + "<pic:blipFill><a:blip r:embed=\"rIdP" + n + "\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>"
                + "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext" + size + "</a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>"
                + "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>";
    }

    /** Escapes markup and drops the characters XML does not allow, which would make Word refuse the file. */
    private static String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c == '&') b.append("&amp;");
            else if (c == '<') b.append("&lt;");
            else if (c == '>') b.append("&gt;");
            else if (c >= 0x20 && c < 0xD800 || c >= 0xE000 && c < 0xFFFE || c >= 0x10000 || c == '\t') b.appendCodePoint(c);
        }
        return b.toString();
    }

    private static String type(String part, String kind) {
        return "<Override PartName=\"/word/" + part + ".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml." + kind + "+xml\"/>";
    }

    private static String rel(String id, String kind, String target) {
        return "<Relationship Id=\"" + id + "\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/" + kind + "\" Target=\"" + target + "\"/>";
    }

    private static void put(ZipOutputStream z, String name, String body) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(body.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }
}
