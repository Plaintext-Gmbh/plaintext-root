/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 3445: hostile files are refused, all others come out as a small upright square without metadata. Drawn pictures only. */
class BildZuschnittTest {

    /** Left half red, right half blue, upper quarter green. */
    private static byte[] bild(int breite, int hoehe, String art) {
        BufferedImage b = new BufferedImage(breite, hoehe, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, breite / 2, hoehe);
        g.setColor(Color.BLUE);
        g.fillRect(breite / 2, 0, breite, hoehe);
        g.setColor(Color.GREEN);
        g.fillRect(0, 0, breite, hoehe / 4);
        g.dispose();
        return alsDatei(b, art);
    }

    private static byte[] alsDatei(BufferedImage b, String art) {
        ByteArrayOutputStream aus = new ByteArrayOutputStream();
        try {
            ImageIO.write(b, art, aus);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return aus.toByteArray();
    }

    static byte[] png(int breite, int hoehe) {
        return bild(breite, hoehe, "png");
    }

    /** Puts an Exif block with the orientation and a readable comment behind the start marker. */
    private static byte[] mitDrehung(byte[] jpeg, int drehung) {
        byte[] text = "Muster-Ort".getBytes(StandardCharsets.US_ASCII);
        ByteBuffer tiff = ByteBuffer.allocate(6 + 8 + 2 + 12 + 4 + text.length);
        tiff.put("Exif\0\0".getBytes(StandardCharsets.US_ASCII)).put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(8)
                .putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) drehung).putShort((short) 0)
                .putInt(0).put(text);
        ByteBuffer neu = ByteBuffer.allocate(jpeg.length + 4 + tiff.capacity());
        neu.put(jpeg, 0, 2).putShort((short) 0xFFE1).putShort((short) (tiff.capacity() + 2)).put(tiff.array()).put(jpeg, 2, jpeg.length - 2);
        return neu.array();
    }

    private static BufferedImage gezeichnet(byte[] datei) throws Exception {
        byte[] jpeg = BildZuschnitt.zeichne(datei);
        assertThat(jpeg).startsWith(0xFF, 0xD8, 0xFF);
        BufferedImage b = ImageIO.read(new ByteArrayInputStream(jpeg));
        assertThat(b.getWidth()).isEqualTo(BildZuschnitt.KANTE);
        assertThat(b.getHeight()).isEqualTo(BildZuschnitt.KANTE);
        return b;
    }

    private static char farbe(BufferedImage b, int x, int y) {
        Color c = new Color(b.getRGB(x, y));
        int hoechste = Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue()));
        return hoechste == c.getRed() ? 'R' : hoechste == c.getGreen() ? 'G' : 'B';
    }

    /** Colours at the middle of the edges: left, right, top, bottom left of the middle. */
    private static String raender(BufferedImage b) {
        int m = BildZuschnitt.KANTE / 2;
        int r = BildZuschnitt.KANTE - 10;
        return "" + farbe(b, 10, m + 30) + farbe(b, r, m + 30) + farbe(b, m + 30, 10) + farbe(b, m + 30, r);
    }

    @ParameterizedTest
    @CsvSource({"300, 300", "3000, 3000", "40, 40"})
    void grossUndKlein(int breite, int hoehe) throws Exception {
        assertThat(raender(gezeichnet(bild(breite, hoehe, "jpg")))).isEqualTo("RBGB");
        assertThat(raender(gezeichnet(bild(breite, hoehe, "png")))).isEqualTo("RBGB");
    }

    /** 6 is the upright phone: the sensor's upper edge is on the right. */
    @ParameterizedTest
    @CsvSource({"1, RBGB", "2, BRGR", "3, BRRG", "4, RBBG", "5, GBRB", "6, BGRB", "7, RGBR", "8, GRBR", "9, RBGB"})
    void drehtNachDenBilddaten(int drehung, String raender) throws Exception {
        assertThat(raender(gezeichnet(mitDrehung(bild(400, 400, "jpg"), drehung)))).isEqualTo(raender);
    }

    @Test
    void nimmtDieMitte() throws Exception {
        BufferedImage breit = new BufferedImage(900, 300, BufferedImage.TYPE_INT_RGB);
        breit.createGraphics().fillRect(300, 0, 300, 300);
        BufferedImage b = gezeichnet(alsDatei(breit, "png"));
        assertThat(new Color(b.getRGB(8, 128)).getRed()).isGreaterThan(240);
        assertThat(new Color(b.getRGB(247, 128)).getRed()).isGreaterThan(240);
    }

    @Test
    void angabenAusDemBildFallenWeg() throws Exception {
        byte[] mit = mitDrehung(bild(400, 400, "jpg"), 6);
        assertThat(new String(mit, StandardCharsets.ISO_8859_1)).contains("Exif", "Muster-Ort");
        assertThat(new String(BildZuschnitt.zeichne(mit), StandardCharsets.ISO_8859_1)).doesNotContain("Exif", "Muster-Ort");
    }

    @Test
    void durchsichtigesWirdWeiss() throws Exception {
        BufferedImage b = gezeichnet(alsDatei(new BufferedImage(50, 50, BufferedImage.TYPE_INT_ARGB), "png"));
        assertThat(new Color(b.getRGB(100, 100)).getGreen()).isGreaterThan(250);
    }

    @ParameterizedTest
    @ValueSource(strings = {"rotblau.webp", "rotblau-verlustfrei.webp"})
    void webp(String name) throws Exception {
        BufferedImage b = gezeichnet(getClass().getResourceAsStream("/bild/" + name).readAllBytes());
        assertThat(farbe(b, 20, 128)).isEqualTo('R');
        assertThat(farbe(b, 235, 128)).isEqualTo('B');
    }

    @Test
    void andereArtenUndKaputteDateien() {
        byte[] gif = alsDatei(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "gif");
        byte[] halb = Arrays.copyOf(png(300, 300), 60);
        for (byte[] datei : new byte[][]{gif, halb, {}, {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, "RIFF0000WEBPVP8 ".getBytes(),
                "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes()}) {
            assertThatThrownBy(() -> BildZuschnitt.zeichne(datei)).isInstanceOf(BildZuschnitt.UngueltigesBild.class)
                    .hasMessage(BildZuschnitt.UNBEKANNT);
        }
    }

    /** Nobody waits forever, and the next one gets through again. */
    @Test
    void besetztGibtEineAntwort() throws Exception {
        CountDownLatch belegt = new CountDownLatch(1);
        CountDownLatch frei = new CountDownLatch(1);
        Thread anderer = Thread.ofVirtual().start(() -> {
            BildZuschnitt.SPERRE.lock();
            belegt.countDown();
            try {
                frei.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                BildZuschnitt.SPERRE.unlock();
            }
        });
        belegt.await();
        assertThatThrownBy(() -> BildZuschnitt.zeichne(png(20, 20))).hasMessage(BildZuschnitt.BESETZT);
        frei.countDown();
        anderer.join();
        gezeichnet(png(20, 20));
    }

    /** A tiny file that claims 60000 x 60000 pixels is refused by its header. */
    @Test
    void bildbombe() {
        byte[] png = png(20, 20);
        ByteBuffer kopf = ByteBuffer.wrap(png);
        kopf.putInt(16, 60_000).putInt(20, 60_000);
        CRC32 summe = new CRC32();
        summe.update(png, 12, 17);
        kopf.putInt(29, (int) summe.getValue());
        assertThatThrownBy(() -> BildZuschnitt.zeichne(png)).hasMessage(BildZuschnitt.ZU_GROSS);
    }
}
