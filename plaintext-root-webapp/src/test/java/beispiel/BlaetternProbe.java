package beispiel;

import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.table.TableSettings;
import ch.plaintext.boot.table.TableStateStore;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.IntStream;

/** Karte 3448: JSF page {@code nosec/blaettern-probe.xhtml}, a table of several pages with the bar above it. */
@Component("blaetternProbe") // @Import would name it after the whole class
@Scope("session")
public class BlaetternProbe {

    private final TableSettings anzeige = new TableSettings("blaetternprobe", true, 20);

    public BlaetternProbe(TableStateStore ablage) {
        anzeige.init(ablage, List.of(new TableColumn("zahl", "Zahl", 100)));
    }

    public TableSettings getAnzeige() {
        return anzeige;
    }

    public List<Integer> getZahlen() {
        return IntStream.rangeClosed(1, 60).boxed().toList();
    }
}
