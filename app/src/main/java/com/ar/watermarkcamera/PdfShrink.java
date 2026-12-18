package com.ar.watermarkcamera;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/**
 * Android writes photos into a PDF without photo compression, which makes it many times larger than needed.
 * This swaps each such photo for a JPEG and rebuilds the file's index. Anything unexpected throws, and the caller keeps the original.
 */
final class PdfShrink {
    interface Jpeg { byte[] encode(byte[] rgb, int width, int height) throws Exception; }

    private PdfShrink() { }

    static byte[] shrink(byte[] pdf, Jpeg coder) throws Exception {
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        int mark = s.lastIndexOf("startxref");
        Matcher at = Pattern.compile("startxref\\s+(\\d+)").matcher(s);
        if (mark < 0 || !at.find(mark)) throw new Exception("no index");
        int table = Integer.parseInt(at.group(1)), trailer = s.indexOf("trailer", table);
        Matcher head = Pattern.compile("xref\\s+0 (\\d+)\\s+").matcher(s);
        if (trailer < 0 || !head.find(table) || head.start() != table) throw new Exception("unknown index");
        int count = Integer.parseInt(head.group(1));
        int[] from = new int[count];
        int[] order = new int[count + 1];
        for (int i = 0; i < count; i++) {
            String line = s.substring(head.end() + i * 20, head.end() + i * 20 + 18);
            from[i] = line.charAt(17) == 'n' ? Integer.parseInt(line.substring(0, 10)) : -1;
            order[i] = from[i] < 0 ? table : from[i];
        }
        order[count] = table;
        Arrays.sort(order);

        ByteArrayOutputStream out = new ByteArrayOutputStream(pdf.length / 2);
        out.write(pdf, 0, order[0]);
        int[] to = new int[count];
        for (int k = 0; k < count; k++) {
            if (order[k] >= table) break;
            int id = -1;
            for (int i = 1; i < count; i++) if (from[i] == order[k]) id = i;
            if (id < 0 || !s.startsWith(id + " 0 obj", order[k])) throw new Exception("unknown object");
            to[id] = out.size();
            byte[] small = photo(pdf, s, order[k], order[k + 1], coder);
            if (small == null) out.write(pdf, order[k], order[k + 1] - order[k]);
            else out.write(small);
        }
        int start = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + count + "\n0000000000 65535 f \n");
        for (int i = 1; i < count; i++) x.append(String.format(java.util.Locale.US, "%010d 0000%s \n", to[i], to[i] == 0 ? "0 f" : "0 n"));
        x.append(s, trailer, mark).append("startxref\n").append(start).append("\n%%EOF\n");
        out.write(x.toString().getBytes(StandardCharsets.ISO_8859_1));
        return out.toByteArray();
    }

    /** The rewritten object when it is a plain colour picture, or null to copy it as it is. */
    private static byte[] photo(byte[] pdf, String s, int a, int b, Jpeg coder) throws Exception {
        int body = s.indexOf("stream", a);
        if (body < 0 || body >= b) return null;
        String info = s.substring(a, body);
        if (!info.contains("/Image") || !info.contains("/DeviceRGB") || !info.contains("/FlateDecode")
                || info.contains("/DecodeParms") || info.contains("/SMask")) return null;
        int w = number(info, "Width"), h = number(info, "Height"), length = number(info, "Length");
        if (w < 64 || h < 64 || length <= 0 || number(info, "BitsPerComponent") != 8) return null;
        int data = body + 6;
        if (pdf[data] == '\r') data++;
        if (pdf[data] == '\n') data++;
        byte[] rgb = new byte[w * h * 3];
        Inflater z = new Inflater();
        z.setInput(pdf, data, length);
        int n = 0;
        while (n < rgb.length) {
            int got = z.inflate(rgb, n, rgb.length - n);
            if (got <= 0) break;
            n += got;
        }
        z.end();
        if (n != rgb.length) return null;
        byte[] jpeg = coder.encode(rgb, w, h);
        if (jpeg.length >= length) return null;
        ByteArrayOutputStream o = new ByteArrayOutputStream(jpeg.length + 200);
        o.write((s.substring(a, s.indexOf("obj", a) + 3) + "\n<</Type /XObject /Subtype /Image /Width " + w + " /Height " + h
                + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length " + jpeg.length + ">>\nstream\n").getBytes(StandardCharsets.ISO_8859_1));
        o.write(jpeg);
        o.write("\nendstream\nendobj\n".getBytes(StandardCharsets.ISO_8859_1));
        return o.toByteArray();
    }

    private static int number(String info, String name) {
        Matcher m = Pattern.compile("/" + name + " (\\d+)(?! \\d+ R)(?=\\D)").matcher(info);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }
}
