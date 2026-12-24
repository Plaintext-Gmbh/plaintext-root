/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * Karte 3159: a page served by a Spring controller (Thymeleaf) must be covered by the page access guard. The guard
 * looks at page extensions only and derives the roles from the menu, so
 * <ul>
 *   <li>every address of a method that returns a view ends in {@code .html}, and</li>
 *   <li>the address has a menu entry, and that entry names its {@code moduleId}; without one the module role is
 *       derived from the title and the page would be open to users without the module.</li>
 * </ul>
 * Methods that write the answer themselves ({@code void}, {@code ResponseEntity}, {@code @ResponseBody},
 * {@code @RestController}) are no pages. Exceptions with a reason: rule {@value #REGEL} in
 * {@code plaintext-arch-allowlist.txt}, target {@code Class.method}.
 */
@AnalyzeClasses(packages = "ch.plaintext", importOptions = ImportOption.DoNotIncludeTests.class)
class PlaintextControllerSeiteTest {

    static final String REGEL = "controller-seite";

    private static final String MAPPING = "org.springframework.web.bind.annotation.RequestMapping";
    private static final String CONTROLLER = "org.springframework.stereotype.Controller";
    private static final String RESPONSE_BODY = "org.springframework.web.bind.annotation.ResponseBody";
    private static final String MENUE = "ch.plaintext.boot.menu.MenuAnnotation";

    /** Pages of root itself that need no menu entry; the framework keeps no allowlist file. */
    private static final Set<String> IN_ROOT = Set.of(
            "ch.plaintext.boot.web.DashboardController.dashboard", // only redirects to index.html
            "ch.plaintext.boot.web.KopfzeileController.glocke", // fragment with the caller's own notifications
            "ch.plaintext.boot.web.KopfzeileController.gelesen",
            "ch.plaintext.boot.plugins.security.totp.TotpVerificationController.showTotpPage"); // step of the login, nobody has roles yet

    @ArchTest
    static final ArchRule controllerSeitenSindGeschuetzt = classes()
            .that(DescribedPredicate.describe("Controller sind", (JavaClass k) -> k.isAnnotatedWith(CONTROLLER)))
            .should(seitenMitHtmlAdresseUndModuleId())
            .allowEmptyShould(true)
            .because("der Seitenschutz prüft nur Adressen auf .html und leitet die Rollen aus dem Menüeintrag ab");

    private static ArchCondition<JavaClass> seitenMitHtmlAdresseUndModuleId() {
        return new ArchCondition<>("Seiten nur unter .html mit Menüeintrag und moduleId anbieten") {
            private final ArchAllowlist allowlist = ArchAllowlist.fuer(REGEL);
            private final Set<String> mitModuleId = new HashSet<>();

            @Override
            public void init(Collection<JavaClass> alle) {
                // The menu entry may sit on a class of its own, so all classes are searched, not only the controllers.
                for (JavaClass k : menueKlassen(alle)) {
                    JavaAnnotation<JavaClass> a = k.getAnnotationOfType(MENUE);
                    if (!text(a, "moduleId").isBlank()) {
                        mitModuleId.add(ohneSchraegstrich(text(a, "link")));
                    }
                }
            }

            @Override
            public void check(JavaClass klasse, ConditionEvents events) {
                for (JavaMethod methode : klasse.getMethods()) {
                    String name = klasse.getFullName() + "." + methode.getName();
                    if (!zeigtSeite(methode) || IN_ROOT.contains(name) || allowlist.erlaubt(name)) {
                        continue;
                    }
                    for (String adresse : adressen(klasse, methode)) {
                        if (!adresse.endsWith(".html")) {
                            melde(events, methode, name + ": Adresse «" + adresse + "» endet nicht auf .html");
                        } else if (!mitModuleId.contains(ohneSchraegstrich(adresse))) {
                            melde(events, methode, name + ": kein @MenuAnnotation(link = \"" + ohneSchraegstrich(adresse)
                                    + "\") mit moduleId");
                        }
                    }
                }
            }
        };
    }

    /** Dependencies of the checked classes included: ArchUnit hands {@code init} only the selected ones. */
    private static Set<JavaClass> menueKlassen(Collection<JavaClass> gewaehlte) {
        if (gewaehlte.isEmpty()) {
            return Set.of();
        }
        var wurzel = gewaehlte.iterator().next().getPackage();
        while (wurzel.getParent().isPresent() && !"ch.plaintext".equals(wurzel.getName())) {
            wurzel = wurzel.getParent().get();
        }
        Set<JavaClass> treffer = new HashSet<>();
        for (JavaClass k : wurzel.getClassesInPackageTree()) {
            if (k.isAnnotatedWith(MENUE)) {
                treffer.add(k);
            }
        }
        return treffer;
    }

    private static boolean zeigtSeite(JavaMethod methode) {
        String typ = methode.getRawReturnType().getName();
        return mapping(methode).isPresent() && !methode.isAnnotatedWith(RESPONSE_BODY)
                && !methode.getOwner().isAnnotatedWith(RESPONSE_BODY)
                && !"void".equals(typ) && !typ.startsWith("org.springframework.http.");
    }

    private static List<String> adressen(JavaClass klasse, JavaMethod methode) {
        String[] basis = klasse.tryGetAnnotationOfType(MAPPING).map(PlaintextControllerSeiteTest::pfade).orElse(new String[]{""});
        List<String> alle = new ArrayList<>();
        for (String b : basis) {
            for (String p : pfade(mapping(methode).orElseThrow())) {
                alle.add(b + p);
            }
        }
        return alle;
    }

    /** {@code @GetMapping} and its siblings, or {@code @RequestMapping} itself. */
    private static Optional<? extends JavaAnnotation<?>> mapping(JavaMethod methode) {
        return methode.getAnnotations().stream().filter(a -> a.getRawType().getName().startsWith("org.springframework.web.bind.annotation.")
                && a.getRawType().getSimpleName().endsWith("Mapping")).findFirst();
    }

    private static String[] pfade(JavaAnnotation<?> a) {
        for (String name : new String[]{"value", "path"}) {
            if (a.get(name).orElse(null) instanceof String[] werte && werte.length > 0) {
                return werte;
            }
        }
        return new String[]{""};
    }

    private static String text(JavaAnnotation<?> a, String name) {
        return a.get(name).map(String::valueOf).orElse("");
    }

    private static String ohneSchraegstrich(String pfad) {
        return pfad.startsWith("/") ? pfad.substring(1) : pfad;
    }

    private static void melde(ConditionEvents events, JavaMethod methode, String text) {
        events.add(SimpleConditionEvent.violated(methode, text));
    }
}
