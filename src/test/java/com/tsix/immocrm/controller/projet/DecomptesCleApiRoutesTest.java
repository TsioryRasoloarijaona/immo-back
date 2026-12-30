package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.domain.PorteeCleApi;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FEATURE-mcp-decomptes.md B : motifs des deux portées, sans HTTP. Seul moyen de couvrir les routes des lots A et D
 * tant qu'elles n'existent pas sur la branche.
 */
class DecomptesCleApiRoutesTest {

    private static final String LIRE = "DECOMPTES_LIRE";
    private static final String ECRIRE = "DECOMPTES_ECRIRE";
    private static final String ID = "7b0c1f7e-3f43-4b0e-9d0f-0d6a1f0b2c11";

    private static PorteeCleApi portee(String code) {
        return PorteeCleApi.parCode(code).orElseThrow(() -> new AssertionError("portée absente : " + code));
    }

    private static String chemin(String modele) {
        return "/api/projet" + modele.replace("{id}", ID);
    }

    /** La portée ouvre la route ; toutes les autres réunies ne l'ouvrent pas (ECRIRE n'inclut pas la lecture). */
    @ParameterizedTest
    @CsvSource({
            LIRE + ", GET, /decomptes/controles", LIRE + ", GET, /decomptes/{id}/controles",
            LIRE + ", GET, /decomptes/{id}", LIRE + ", GET, /lots/{id}/decomptes", LIRE + ", GET, /referentiels",
            ECRIRE + ", POST, /decomptes/{id}/simulation", ECRIRE + ", PUT, /decomptes/{id}",
            ECRIRE + ", POST, /lots/{id}/decomptes"})
    void route_ouverteParSaSeulePortee(String code, String methode, String route) {
        PorteeCleApi portee = portee(code);
        Set<PorteeCleApi> autres = EnumSet.complementOf(EnumSet.of(portee));

        assertThat(PorteeCleApi.autorise(EnumSet.of(portee), methode, chemin(route))).isTrue();
        assertThat(PorteeCleApi.autorise(autres, methode, chemin(route))).isFalse();
    }

    /** Mauvaise méthode ou route voisine : fermée avec les deux portées réunies. */
    @ParameterizedTest
    @CsvSource({"POST, /decomptes/controles", "POST, /decomptes/{id}/controles", "GET, /decomptes/{id}/simulation",
            "PUT, /decomptes/{id}/simulation", "GET, /decomptes/{id}/recalcul", "POST, /decomptes/{id}",
            "PATCH, /decomptes/{id}", "DELETE, /decomptes/{id}", "POST, /decomptes/{id}/facture",
            "POST, /decomptes/{id}/avoir", "GET, /decomptes/export", "GET, /lots/export", "GET, /lots/totaux",
            "GET, /decomptes/{id}/lignes-rechargees", "GET, /decomptes/{id}/controles/x",
            "POST, /decomptes/{id}/simulation/x", "POST, /decomptes", "POST, /referentiels", "GET, /referentiels/x",
            "GET, /config/referentiels"})
    void route_fermeeAuxDeuxPortees(String methode, String route) {
        Set<PorteeCleApi> deux = EnumSet.of(portee(LIRE), portee(ECRIRE));

        assertThat(PorteeCleApi.autorise(deux, methode, chemin(route))).isFalse();
    }
}
