package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureControlesDecompte.Chantier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_DECOMPTE;
import static org.assertj.core.api.Assertions.assertThat;

/** {@code GET /api/projet/decomptes/controles} et périmètre (FEATURE-mcp-decomptes.md, lot A, « Contrat »). */
class ControlesDecompteListeTest extends SocleControlesDecompte {

    private static final String LISTE = DECOMPTES + CONTROLES;
    private static final String P_LOT = "lotId";
    private static final String P_GRAVITE = "gravite";
    private static final String P_CODES = "codes";
    private static final String QUANTITE_ANTERIEURE = "QUANTITE_ANTERIEURE";
    private static final String RETENUE_MANUELLE = "RETENUE_MANUELLE";
    private static final String IDS = "$.page.content[*].decompteId";
    private static final String TOTAL = "$.page.totalElements";

    private Reponse liste(RequestPostProcessor qui, String... params) throws Exception {
        Reponse r = appeler(qui, LISTE, params);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    private Reponse listeDuLot(String... params) throws Exception {
        String[] tous = Stream.concat(Stream.of(P_LOT, c.lot().toString()), Stream.of(params)).toArray(String[]::new);
        return liste(c.lecteur(), tous);
    }

    private static void examines(Reponse r, int nombre, Map<String, Integer> parCode) {
        assertThat(r.valeur("$.controles")).isEqualTo(nombre);
        assertThat(r.valeur("$.parCode")).isEqualTo(parCode);
    }

    private UUID retenueManuelle(int numero, String quantite, String anterieure) {
        UUID d = controles.decompte(c, numero, quantite, anterieure);
        decomptes.poser(TABLE_DECOMPTE, d, "WarrantyBasedOnAmount", true);
        return d;
    }

    @Test
    void controles_compteLesExamines_pageSeulementLesDecomptesAvecAnomalie() throws Exception {
        controles.decompte(c, 1, "4", "0");
        UUID faux = controles.decompte(c, 2, "2", "3");

        Reponse r = listeDuLot();

        examines(r, 2, Map.of(QUANTITE_ANTERIEURE, 1));
        assertThat(r.ids(IDS)).containsExactly(faux.toString());
        assertThat(r.valeur(TOTAL)).isEqualTo(1);
        assertThat(r.ids("$.page.content[0].anomalies[*].code")).containsExactly(QUANTITE_ANTERIEURE);
    }

    /** {@code parCode} compte des décomptes, pas des anomalies : deux montants faux = 1. */
    @Test
    void parCode_compteUnDecompteUneSeuleFois() throws Exception {
        UUID d = controles.decompte(c, 1, "4", "0");
        controles.decaler(d, "AmountVat", "1");
        controles.decaler(d, "AmountToPay", "1");

        examines(listeDuLot(), 1, Map.of("MONTANT", 1));
    }

    /** D1 : RETENUE_MANUELLE ; D2 : RETENUE_MANUELLE et QUANTITE_ANTERIEURE. */
    @ParameterizedTest
    @CsvSource({
            "gravite, ERREUR, QUANTITE_ANTERIEURE, 1",
            "gravite, A_VERIFIER, RETENUE_MANUELLE, 2",
            "codes, QUANTITE_ANTERIEURE, QUANTITE_ANTERIEURE, 1",
            "codes, RETENUE_MANUELLE, RETENUE_MANUELLE, 2"})
    void graviteEtCodes_filtrentParCodeEtPage_pasLesExamines(String filtre, String valeur, String code, int nombre)
            throws Exception {
        retenueManuelle(1, "4", "0");
        UUID d2 = retenueManuelle(2, "2", "3");

        Reponse r = listeDuLot(filtre, valeur);

        examines(r, 2, Map.of(code, nombre));
        assertThat(r.valeur(TOTAL)).isEqualTo(nombre);
        assertThat(r.ids(IDS)).hasSize(nombre).startsWith(d2.toString());
    }

    @Test
    void codes_repetable() throws Exception {
        retenueManuelle(1, "4", "0");
        controles.decompte(c, 2, "2", "3");

        Reponse r = listeDuLot(P_CODES, RETENUE_MANUELLE, P_CODES, QUANTITE_ANTERIEURE);

        examines(r, 2, Map.of(RETENUE_MANUELLE, 1, QUANTITE_ANTERIEURE, 1));
        assertThat(r.ids(IDS)).hasSize(2);
    }

    /** D2 et D3 à la même date : le code départage ; D1, plus ancien, vient en dernier. */
    @Test
    void page_triDatePuisCodeDecroissants() throws Exception {
        UUID d1 = retenueManuelle(1, "2", "0");
        UUID d2 = retenueManuelle(2, "2", "2");
        UUID d3 = retenueManuelle(3, "2", "4");
        decomptes.poser(TABLE_DECOMPTE, d2, "DocDate", Timestamp.valueOf(LocalDateTime.of(2026, 3, 3, 0, 0)));

        UUID[] attendus = {d3, d2, d1};
        for (int page = 0; page < attendus.length; page++) {
            Reponse r = listeDuLot("page", String.valueOf(page), "size", "1");
            assertThat(r.ids(IDS)).as("page %d", page).containsExactly(attendus[page].toString());
            assertThat(r.valeur(TOTAL)).isEqualTo(3);
        }
    }

    @Test
    void filtreDeDate_compareQuandMemeAToutLeLot() throws Exception {
        UUID d1 = controles.decompte(c, 1, "4", "0");
        UUID d2 = controles.decompte(c, 2, "2", "4");
        controles.facture(c, d2, "2160");

        examines(listeDuLot("du", "2026-03-02"), 1, Map.of());
        Reponse premierSeul = listeDuLot("au", "2026-03-01");

        examines(premierSeul, 1, Map.of("NON_FACTURE", 1));
        assertThat(premierSeul.ids(IDS)).containsExactly(d1.toString());
    }

    /** Deux lots chargés ensemble : numéros, cumuls et bordereaux ne se mélangent pas. */
    @Test
    void filtreProjet_chaqueLotCompareSeul() throws Exception {
        controles.decompte(c, 1, "4", "0");
        controles.decompte(c, 2, "2", "4");
        controles.decompte(controles.autreLot(c), 1, "3", "0");

        examines(liste(c.lecteur(), "projetIds", c.projet().toString()), 3, Map.of());
    }

    @ParameterizedTest
    @CsvSource({"gravite, ERREUR", "codes, MONTANT"})
    void valeurInconnue_400(String filtre, String valeurAdmise) throws Exception {
        listeDuLot(filtre, valeurAdmise);

        assertThat(appeler(c.lecteur(), LISTE, filtre, "X").statut()).isEqualTo(400);
    }

    @Test
    void projetNonHabilite_404SurLaFiche_absentDeLaListe() throws Exception {
        UUID d = retenueManuelle(1, "4", "0");
        Chantier etranger = controles.chantier();
        fiche(d);
        assertThat(listeDuLot(P_GRAVITE, A_VERIFIER).ids(IDS)).containsExactly(d.toString());

        assertThat(appeler(etranger.lecteur(), DECOMPTES + "/" + d + CONTROLES).statut()).isEqualTo(404);
        Reponse r = liste(etranger.lecteur(), P_LOT, c.lot().toString());
        examines(r, 0, Map.of());
        assertThat(r.ids(IDS)).isEmpty();
    }

    @Test
    void decompteInconnu_404() throws Exception {
        fiche(controles.decompte(c, 1, "4", "0"));

        assertThat(appeler(c.lecteur(), DECOMPTES + "/" + UUID.randomUUID() + CONTROLES).statut()).isEqualTo(404);
    }
}
