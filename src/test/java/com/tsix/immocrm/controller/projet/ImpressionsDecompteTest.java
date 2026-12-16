package com.tsix.immocrm.controller.projet;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Liste des impressions d'un décompte et impression par code — FEATURE-imp3-impression-decomptes.md R1, R2, décision 2.
 * Chaque refus porte un témoin : une route absente répond déjà 404 (« No static resource »). Aucun droit d'écran : la fiche
 * ne refuse que par 404 (périmètre projet).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDecompteTest {

    private static final String LISTE = DECOMPTES + "/{id}/impressions";
    private static final String IMPRESSION = DECOMPTES + "/{id}/impressions/{code}.pdf";
    private static final String COMPARATIF = "comparatif";
    private static final String CUMUL_GROUPES = "cumul-groupes";
    private static final String FICHE = "fiche";
    private static final String INCONNU = "inconnu";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin : %s";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureImpressionsDecompte fixture;
    @Autowired private FixtureProjetLots lots;

    private Chantier c;
    private RequestPostProcessor complet;
    private RequestPostProcessor sansImpression;

    @BeforeEach
    void setUp() {
        c = fixture.chantier();
        complet = fixture.compte(c, "C", DROIT_IMPRESSION);
        sansImpression = fixture.compte(c, "S");
    }

    private MockHttpServletResponse lister(RequestPostProcessor qui, UUID id) throws Exception {
        return executer(mockMvc, get(LISTE, id).with(qui)).getResponse();
    }

    private MockHttpServletResponse imprimer(RequestPostProcessor qui, UUID id, String code) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, code).with(qui)).getResponse();
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    private static List<String> textes(MockHttpServletResponse r, String chemin) throws Exception {
        return JsonPath.read(corps(r), chemin);
    }

    // ------------------------------------------------------------------ R1 liste des impressions

    // R1 : décompte visible → [comparatif, cumul-groupes, fiche] (tri OMRAN), libellés OMRAN.
    @Test
    void r1_decompteVisible_troisEtatsDansLOrdre_avecLibelles() throws Exception {
        MockHttpServletResponse r = lister(complet, c.decompte());

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        List<String> codes = textes(r, "$[*].code");
        List<String> libelles = textes(r, "$[*].libelle");
        assertAll(
                () -> assertThat(codes).containsExactly(COMPARATIF, CUMUL_GROUPES, FICHE),
                () -> assertThat(libelles).containsExactly(
                        "Tableau comparatif des quantités et des dépenses exécutés et prévues", "CUMUL HT PAR GROUPE",
                        "FICHE"));
    }

    // R1 : compte habilité sans droit d'impression → 200 [] (jamais 403).
    @Test
    void r1_sansDroitImpression_listeVide_jamais403() throws Exception {
        MockHttpServletResponse r = lister(sansImpression, c.decompte());

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertThat(textes(r, "$[*].code")).isEmpty();
    }

    // R1 : refus de la fiche — décompte inconnu ou hors périmètre (projet non habilité) → 404 ; témoin 200.
    @Test
    void r1_inconnuOuHorsPerimetre_404() throws Exception {
        MockHttpServletResponse temoin = lister(complet, c.decompte());
        MockHttpServletResponse hors = lister(complet, c.decompteHorsPerimetre());
        MockHttpServletResponse inconnu = lister(complet, UUID.randomUUID());

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(hors.getStatus()).as(corps(hors)).isEqualTo(404),
                () -> assertThat(corps(hors)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(inconnu.getStatus()).as(corps(inconnu)).isEqualTo(404),
                () -> assertThat(corps(inconnu)).doesNotContain(ROUTE_ABSENTE));
    }

    // ------------------------------------------------------------------ R2 impression : 200 sur les 3 codes

    // R2 : 200 application/pdf inline, nom « <code>-<code décompte, / → ->.pdf ».
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {COMPARATIF, CUMUL_GROUPES, FICHE})
    void r2_chaqueCode_200_pdf_nomDeFichier(String code) throws Exception {
        MockHttpServletResponse r = imprimer(complet, c.decompte(), code);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(r.getHeader("Content-Disposition")).startsWith("inline")
                        .contains("filename=\"" + code + "-26-IM3-" + c.jeton() + ".pdf\""));
    }

    // R2 : code de décompte vide → « <code>.pdf » (pas « fiche-.pdf »).
    @Test
    void r2_codeDecompteVide_nomDeFichierSansTiret() throws Exception {
        UUID sansCode = lots.decompte(c.lot(), "", 2, Map.of(TTC, new BigDecimal("100")));

        MockHttpServletResponse r = imprimer(complet, sansCode, FICHE);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertThat(r.getHeader("Content-Disposition")).contains("filename=\"fiche.pdf\"");
    }

    // ------------------------------------------------------------------ R2 ordre des refus

    // R2.1 : décompte inconnu ou hors périmètre → 404 sans PDF ; témoin 200.
    @Test
    void r2_1_inconnuOuHorsPerimetre_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, c.decompte(), FICHE);
        MockHttpServletResponse hors = imprimer(complet, c.decompteHorsPerimetre(), FICHE);
        MockHttpServletResponse inconnu = imprimer(complet, UUID.randomUUID(), FICHE);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(hors.getStatus()).isEqualTo(404),
                () -> assertThat(corps(hors)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(hors.getContentAsByteArray())).isFalse(),
                () -> assertThat(inconnu.getStatus()).isEqualTo(404));
    }

    // R2.1 avant R2.3 : hors périmètre, compte sans droit d'impression → 404 (pas 403) ; témoin 403 sur le décompte
    // visible pour ce même compte.
    @Test
    void r2_1_horsPerimetreSansDroitImpression_404_avant403() throws Exception {
        MockHttpServletResponse temoin = imprimer(sansImpression, c.decompte(), FICHE);
        MockHttpServletResponse refus = imprimer(sansImpression, c.decompteHorsPerimetre(), FICHE);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(403),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2.2 : code inconnu → 404 sans PDF ; témoin 200 « fiche ».
    @Test
    void r2_2_codeInconnu_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, c.decompte(), FICHE);
        MockHttpServletResponse refus = imprimer(complet, c.decompte(), INCONNU);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
    }

    // R2.2 avant R2.3 : code inconnu, compte sans droit d'impression → 404 (pas 403) ; témoin 403 « fiche ».
    @Test
    void r2_2_codeInconnuSansDroit_404_avant403() throws Exception {
        MockHttpServletResponse temoin = imprimer(sansImpression, c.decompte(), FICHE);
        MockHttpServletResponse refus = imprimer(sansImpression, c.decompte(), INCONNU);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(403),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2.3 : compte habilité sans droit d'impression → 403 sans PDF sur chacun des 3 codes ; témoin 200.
    @Test
    void r2_3_sansDroitImpression_403_surLesTroisCodes() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, c.decompte(), FICHE);
        MockHttpServletResponse comparatif = imprimer(sansImpression, c.decompte(), COMPARATIF);
        MockHttpServletResponse groupes = imprimer(sansImpression, c.decompte(), CUMUL_GROUPES);
        MockHttpServletResponse fiche = imprimer(sansImpression, c.decompte(), FICHE);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(comparatif.getStatus()).isEqualTo(403),
                () -> assertThat(groupes.getStatus()).isEqualTo(403),
                () -> assertThat(fiche.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(fiche.getContentAsByteArray())).isFalse());
    }
}
