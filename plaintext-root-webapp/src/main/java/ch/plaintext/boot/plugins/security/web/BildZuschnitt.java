/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import com.twelvemonkeys.imageio.metadata.CompoundDirectory;
import com.twelvemonkeys.imageio.metadata.Entry;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEG;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegment;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegmentUtil;
import com.twelvemonkeys.imageio.metadata.tiff.TIFF;
import com.twelvemonkeys.imageio.metadata.tiff.TIFFReader;
import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Karte 3445: turns an uploaded file into a small square JPEG. The upload counts as hostile: the kind is read from the content,
 * the size from the header before anything is decoded, and only newly drawn pixels leave this class, so no metadata does.
 */
final class BildZuschnitt {

    static final int KANTE = 256;
    /** Phones take 12 or 24 megapixels by default. A progressive JPEG is held in memory as a whole, about 6 bytes per pixel. */
    private static final long PIXEL_MAX = 25_000_000;
    /** The WebP reader always decodes the whole picture, whatever part is asked for. */
    private static final long PIXEL_MAX_WEBP = 16_000_000;

    static final String UNBEKANNT = "Dieses Bild lässt sich nicht lesen. Möglich sind JPEG, PNG und WebP.";
    static final String ZU_GROSS = "Dieses Bild hat zu viele Bildpunkte. Bitte wählen Sie ein kleineres.";
    static final String BESETZT = "Gerade werden andere Bilder verarbeitet. Bitte versuchen Sie es gleich nochmals.";

    /** One picture at a time: decoding needs a lot of memory for a moment. Whoever waits too long gets an answer, not a queue. */
    static final ReentrantLock SPERRE = new ReentrantLock();
    private static final long WARTEN_SEKUNDEN = 3;

    private BildZuschnitt() {
    }

    /** The message is a text for the person, see the constants. */
    static final class UngueltigesBild extends Exception {
        private static final long serialVersionUID = 1L;

        UngueltigesBild(String text) {
            super(text);
        }
    }

    static byte[] zeichne(byte[] datei) throws UngueltigesBild {
        try {
            if (!SPERRE.tryLock(WARTEN_SEKUNDEN, TimeUnit.SECONDS)) {
                throw new UngueltigesBild(BESETZT);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UngueltigesBild(BESETZT);
        }
        try {
            return gezeichnet(datei);
        } finally {
            SPERRE.unlock();
        }
    }

    private static byte[] gezeichnet(byte[] datei) throws UngueltigesBild {
        boolean webp = beginnt(datei, 0, "RIFF") && beginnt(datei, 8, "WEBP");
        boolean jpeg = beginnt(datei, 0, "\u00FF\u00D8\u00FF");
        if (!webp && !jpeg && !beginnt(datei, 0, "\u0089PNG\r\n\u001A\n")) {
            throw new UngueltigesBild(UNBEKANNT);
        }
        try (ImageInputStream strom = new MemoryCacheImageInputStream(new ByteArrayInputStream(datei))) {
            ImageReader leser = webp ? new WebPImageReaderSpi().createReaderInstance()
                    : ImageIO.getImageReadersByFormatName(jpeg ? "jpeg" : "png").next();
            try {
                leser.setInput(strom, true, true);
                return alsJpeg(mitte(leser, webp ? PIXEL_MAX_WEBP : PIXEL_MAX), jpeg ? drehung(datei) : 1);
            } finally {
                leser.dispose();
            }
        } catch (IOException | RuntimeException e) { // a broken file ends in many kinds of exceptions
            throw new UngueltigesBild(UNBEKANNT);
        }
    }

    /** The square in the middle, read coarsely when the picture is large. */
    private static BufferedImage mitte(ImageReader leser, long hoechstens) throws IOException, UngueltigesBild {
        int breite = leser.getWidth(0);
        int hoehe = leser.getHeight(0);
        if ((long) breite * hoehe > hoechstens) {
            throw new UngueltigesBild(ZU_GROSS);
        }
        int seite = Math.min(breite, hoehe);
        int schritt = Math.max(1, seite / (2 * KANTE));
        ImageReadParam teil = leser.getDefaultReadParam();
        teil.setSourceRegion(new Rectangle((breite - seite) / 2, (hoehe - seite) / 2, seite, seite));
        teil.setSourceSubsampling(schritt, schritt, 0, 0);
        return leser.read(0, teil);
    }

    private static byte[] alsJpeg(BufferedImage bild, int drehung) throws IOException {
        // in two steps, otherwise fine lines flicker
        BufferedImage klein = skaliert(skaliert(bild, 2 * KANTE, new AffineTransform()), KANTE, aufrecht(drehung));
        ByteArrayOutputStream aus = new ByteArrayOutputStream();
        ImageIO.write(klein, "jpg", aus);
        return aus.toByteArray();
    }

    private static BufferedImage skaliert(BufferedImage bild, int kante, AffineTransform lage) {
        BufferedImage neu = new BufferedImage(kante, kante, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = neu.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(Color.WHITE); // behind transparent parts
        g.fillRect(0, 0, kante, kante);
        g.scale(kante, kante);
        g.transform(lage);
        g.drawImage(bild, AffineTransform.getScaleInstance(1.0 / bild.getWidth(), 1.0 / bild.getHeight()), null);
        g.dispose();
        return neu;
    }

    /** Exif orientation 1 to 8 as a movement of the unit square. */
    private static AffineTransform aufrecht(int drehung) {
        return switch (drehung) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, 1, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, 1, 1);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, 1);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, 1, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, 1, 1);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, 1);
            default -> new AffineTransform();
        };
    }

    /** shortcut: Exif of JPEG only, that is what phones send; extend when turned WebP or PNG files turn up. */
    private static int drehung(byte[] datei) {
        try (ImageInputStream strom = new MemoryCacheImageInputStream(new ByteArrayInputStream(datei))) {
            List<JPEGSegment> exif = JPEGSegmentUtil.readSegments(strom, JPEG.APP1, "Exif");
            if (exif.isEmpty()) {
                return 1;
            }
            InputStream daten = exif.getFirst().data();
            daten.skipNBytes(1); // «Exif» ends with two zeros, data() skips one
            try (ImageInputStream inhalt = new MemoryCacheImageInputStream(daten)) {
                Entry wert = ((CompoundDirectory) new TIFFReader().read(inhalt)).getDirectory(0).getEntryById(TIFF.TAG_ORIENTATION);
                return wert != null && wert.getValue() instanceof Number n ? n.intValue() : 1;
            }
        } catch (IOException | RuntimeException e) { // a broken note about the rotation does not spoil the picture
            return 1;
        }
    }

    private static boolean beginnt(byte[] datei, int ab, String kennung) {
        byte[] k = kennung.getBytes(StandardCharsets.ISO_8859_1);
        return datei.length >= ab + k.length && Arrays.equals(datei, ab, ab + k.length, k, 0, k.length);
    }
}
