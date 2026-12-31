/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.persistence;


import java.util.Collection;
import java.util.List;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface MyUserRepository extends JpaRepository<MyUserEntity, Long> {
    MyUserEntity findByUsername(String username);
    List<MyUserEntity> findByUsernameIn(Collection<String> usernames);
    MyUserEntity findByOidcSubject(String oidcSubject);

    /** Karte 3425: the open accounts with the tick «Nur über OpenID anmelden». */
    List<MyUserEntity> findByPasswordlessTrueAndGesperrtFalseOrderByUsername();

    /** Karte 3442: invented people are locked accounts. */
    List<MyUserEntity> findByGesperrtTrue();

    /** Karte 3388 (Teil 2): the account behind a passkey id (user handle). */
    MyUserEntity findByPasskeyKennung(String passkeyKennung);

    /**
     * Karte 3184: belegt den Benutzernamen für ein neues Konto. Kommen zwei gleichzeitig, wartet der spätere, bis die
     * Transaktion des ersten fertig ist. Nur mit umgebender Transaktion aufrufen, sonst bleibt ein leeres Konto stehen.
     *
     * @return das neue Konto zum Ausfüllen und Speichern, oder {@code null}, wenn es den Namen schon gibt
     */
    // S6809: Der Aufruf läuft über den Proxy des Repositorys, @Transactional gilt also.
    @SuppressWarnings("java:S6809")
    default MyUserEntity neuesKonto(String username) {
        if (anlegenFallsNeu(username) == 0) {
            return null;
        }
        MyUserEntity neu = new MyUserEntity();
        neu.setId(findByUsername(username).getId());
        neu.setUsername(username);
        return neu;
    }

    /** Ohne Konfliktziel, weil die Demo auf H2 läuft und H2 keines kennt (wie Karte 3054). */
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying
    @Query(value = "INSERT INTO my_user_entity (username) VALUES (:username) ON CONFLICT DO NOTHING", nativeQuery = true)
    int anlegenFallsNeu(@Param("username") String username);

    /** Karte 3243: only for {@code KontosperreService}. Clears the context, so that the list shows the new state. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE my_user_entity SET gesperrt = :gesperrt WHERE id = :id", nativeQuery = true)
    int setzeGesperrt(@Param("id") long id, @Param("gesperrt") boolean gesperrt);

    /** Karte 3425: all passkeys of the instance; asked before their address changes. */
    @Query(value = "SELECT count(*) FROM user_credentials", nativeQuery = true)
    long anzahlPasskeys();

    /** Karte 3425: passkeys of one account, by its {@code passkeyKennung}. */
    @Query(value = "SELECT count(*) FROM user_credentials WHERE user_entity_user_id = :kennung", nativeQuery = true)
    long anzahlPasskeys(@Param("kennung") String kennung);

    /** Karte 3446: one after the other for whoever changes accounts, in the order of {@code KontosperreService}. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "SELECT id FROM my_user_entity ORDER BY id FOR UPDATE", nativeQuery = true)
    List<Long> sperreZeilen();
}
