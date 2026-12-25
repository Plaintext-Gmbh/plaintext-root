package ch.plaintext.boot.web;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlattTest {

    @Test
    void begrenztNummerUndGroesse() {
        List<Integer> alle = IntStream.rangeClosed(1, 45).boxed().toList();

        assertEquals(List.of(41, 42, 43, 44, 45), Blatt.von(alle, 99, 7).zeilen());
        assertEquals(20, Blatt.von(alle, -3, 20).zeilen().size());
        assertEquals(1, Blatt.von(alle, 2, 50).nr());
        assertEquals(1, Blatt.von(List.of(), 1, 20).getLetztes());
    }
}
