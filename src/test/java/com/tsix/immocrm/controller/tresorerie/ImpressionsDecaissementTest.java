package com.tsix.immocrm.controller.tresorerie;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.controller.tresorerie.AppelsTresorerie.Reponse;
import com.tsix.immocrm.fixtures.FixtureTresorerie;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Cadre;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Reglement;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.controller.tresorerie.AppelsTresorerie.DECAISSEMENTS;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Liste des impressions d'un décaissement et impression par code — FEATURE-imp2-impression-reglements.md R1, R2.
 * Chaque refus porte un témoin : une route absente répond déjà 404 (« No static resource »).
 * <pre>
 *   société habilitée : projet A habilité ← FA ; projet B non habilité ← FB
 *   RA : 1 200, ligne 300 → FA (visible) ; RB : 800, ligne 800 → FB (invisible : 404 de la fiche)
 * </pre>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDecaissementTest {

    private static final String LISTE = DECAISSEMENTS + "/{id}/impressions";
    private static final String IMPRESSION = DECAISSEMENTS + "/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = "Yes.Stl.Front.Debit.SettlementList.toolPrint";
    private static final String FICHE = "fiche";
    private static final String CRAS = "cras";
    private static final String INCONNU = "inconnu";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin : %s";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureTresorerie fixture;

    private AppelsTresorerie appels;
    private Cadre c;
    private UUID ra;
    private UUID rb;
    private String codeRa;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        appels = new AppelsTresorerie(mockMvc);
        c = fixture.cadre("IMR");
        UUID fa = fixture.piece(c.code("-FA"), c.societe(), c.projet(), c.fournisseur(), c.fournisseurNom(),
                c.modulePrj(), "1000");
        UUID fb = fixture.piece(c.code("-FB"), c.societe(), c.projetNonHabilite(), c.fournisseur(), c.fournisseurNom(),
                c.modulePrj(), "1000");
        codeRa = "26/" + c.jeton() + "-RA";
        ra = fixture.reglement(Reglement.debit(codeRa, c, "1200"));
        fixture.ligne(ra, fa, "300");
        rb = fixture.reglement(Reglement.debit(c.code("-RB"), c, "800"));
        fixture.ligne(rb, fb, "800");
        complet = avec("IMRC", FixtureTresorerie.DROIT_DECAISSEMENTS, DROIT_IMPRESSION);
    }

    private RequestPostProcessor avec(String code, String... droits) {
        return connecte(fixture.compte(c, code, droits), FixtureTresorerie.ROLE);
    }

    private Reponse lister(RequestPostProcessor qui, UUID id) throws Exception {
        return appels.lire(qui, LISTE.replace("{id}", id.toString()));
    }

    private MockHttpServletResponse imprimer(RequestPostProcessor qui, UUID id, String code) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, code).with(qui)).getResponse();
    }

    private static List<String> textes(Reponse r, String chemin) {
        return JsonPath.read(r.corps(), chemin);
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ R1 liste des impressions

    // R1 (IMP-2 bis) : décaissement visible → [fiche, piece-reglement, recu, proposition, cras], libellés OMRAN
    // (proposition corrigée), le 5ᵉ « CERTIFICAT DE RETENUE A LA SOURCE ».
    @Test
    void r1_decaissementVisible_cinqEtatsDansLOrdre_crasEnDernier_avecLibelles() throws Exception {
        Reponse r = lister(complet, ra);

        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        assertAll(
                () -> assertThat(textes(r, "$[*].code"))
                        .containsExactly(FICHE, "piece-reglement", "recu", "proposition", CRAS),
                () -> assertThat(textes(r, "$[*].libelle"))
                        .containsExactly("FICHE", "PIECE DE REGLEMENT", "RECU", "PROPOSITION DE PAIEMENT",
                                "CERTIFICAT DE RETENUE A LA SOURCE"));
    }

    // R1 : droit d'écran sans droit d'impression → 200 [] (jamais 403).
    @Test
    void r1_sansDroitImpression_listeVide_jamais403() throws Exception {
        Reponse r = lister(avec("IMRS", FixtureTresorerie.DROIT_DECAISSEMENTS), ra);

        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        assertThat((List<?>) r.valeur("$")).isEmpty();
    }

    // R1 : refus de la fiche — sans droit d'écran → 403 ; témoin 200 avec les droits.
    @Test
    void r1_sansDroitEcran_403() throws Exception {
        Reponse temoin = lister(complet, ra);
        Reponse refus = lister(avec("IMR0"), ra);

        assertAll(
                () -> assertThat(temoin.statut()).as(TEMOIN, temoin.corps()).isEqualTo(200),
                () -> assertThat(refus.statut()).as(refus.corps()).isEqualTo(403));
    }

    // R1 : refus de la fiche — décaissement inconnu ou invisible (projet non habilité) → 404 ; témoin 200.
    @Test
    void r1_inconnuOuInvisible_404() throws Exception {
        Reponse temoin = lister(complet, ra);
        Reponse invisible = lister(complet, rb);
        Reponse inconnu = lister(complet, UUID.randomUUID());

        assertAll(
                () -> assertThat(temoin.statut()).as(TEMOIN, temoin.corps()).isEqualTo(200),
                () -> assertThat(invisible.statut()).as(invisible.corps()).isEqualTo(404),
                () -> assertThat(invisible.corps()).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(inconnu.statut()).as(inconnu.corps()).isEqualTo(404));
    }

    // ------------------------------------------------------------------ R2 impression : 200 sur les 4 codes

    // R2 : 200 application/pdf inline, nom « <code>-<code règlement, / → ->.pdf » ; IMP-2 bis R2 : cras inclus.
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {FICHE, "piece-reglement", "recu", "proposition", CRAS})
    void r2_chaqueCode_200_pdf_nomDeFichier(String code) throws Exception {
        MockHttpServletResponse r = imprimer(complet, ra, code);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(r.getHeader("Content-Disposition")).startsWith("inline")
                        .contains("filename=\"" + code + "-26-" + c.jeton() + "-RA.pdf\""));
    }

    // ------------------------------------------------------------------ R2 ordre des refus

    // R2.1 : décaissement inconnu ou invisible → 404 sans PDF ; témoin 200.
    @Test
    void r2_1_inconnuOuInvisible_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, ra, FICHE);
        MockHttpServletResponse invisible = imprimer(complet, rb, FICHE);
        MockHttpServletResponse inconnu = imprimer(complet, UUID.randomUUID(), FICHE);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(invisible.getStatus()).isEqualTo(404),
                () -> assertThat(corps(invisible)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(invisible.getContentAsByteArray())).isFalse(),
                () -> assertThat(inconnu.getStatus()).isEqualTo(404));
    }

    // R2.1 : sans droit d'écran → 403 sans PDF ; témoin 200.
    @Test
    void r2_1_sansDroitEcran_403() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, ra, FICHE);
        MockHttpServletResponse refus = imprimer(avec("IMR1"), ra, FICHE);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(refus.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
    }

    // R2.1 avant R2.2 : sans droit d'écran, code inconnu → 403 (refus de la fiche d'abord) ; témoin 404 du code
    // inconnu avec les droits. (IMP-2 bis : « cras » n'est plus inconnu.)
    @Test
    void r2_1_sansDroitEcran_codeInconnu_403_avant404() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, ra, INCONNU);
        MockHttpServletResponse refus = imprimer(avec("IMR2"), ra, INCONNU);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(404),
                () -> assertThat(corps(temoin)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(refus.getStatus()).isEqualTo(403));
    }

    // R2.1 avant R2.3 : décaissement invisible, compte sans droit d'impression → 404 (pas 403) ; témoin 403 sur le
    // décaissement visible pour ce même compte.
    @Test
    void r2_1_invisibleSansDroitImpression_404_avant403() throws Exception {
        RequestPostProcessor sansImpression = avec("IMR3", FixtureTresorerie.DROIT_DECAISSEMENTS);

        MockHttpServletResponse temoin = imprimer(sansImpression, ra, FICHE);
        MockHttpServletResponse refus = imprimer(sansImpression, rb, FICHE);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(403),
                () -> assertThat(refus.getStatus()).isEqualTo(404));
    }

    // R2.2 : code hors registre → 404 ; témoin 200 « fiche ». (IMP-2 bis : « cras » remplacé par « retenue ».)
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"retenue", INCONNU})
    void r2_2_codeHorsRegistre_404(String code) throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, ra, FICHE);
        MockHttpServletResponse refus = imprimer(complet, ra, code);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
    }

    // R2.2 avant R2.3 : code inconnu, compte sans droit d'impression → 404 (pas 403) ; témoin 403 « fiche ».
    @Test
    void r2_2_codeHorsRegistreSansDroit_404_avant403() throws Exception {
        RequestPostProcessor sansImpression = avec("IMR4", FixtureTresorerie.DROIT_DECAISSEMENTS);

        MockHttpServletResponse temoin = imprimer(sansImpression, ra, FICHE);
        MockHttpServletResponse refus = imprimer(sansImpression, ra, INCONNU);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(403),
                () -> assertThat(refus.getStatus()).isEqualTo(404));
    }

    // R2.3 : droit d'écran sans droit d'impression → 403 sans PDF sur chacun des 4 codes ; témoin 200.
    @Test
    void r2_3_sansDroitImpression_403_surLesQuatreCodes() throws Exception {
        RequestPostProcessor sansImpression = avec("IMR5", FixtureTresorerie.DROIT_DECAISSEMENTS);

        MockHttpServletResponse temoin = imprimer(complet, ra, FICHE);
        MockHttpServletResponse fiche = imprimer(sansImpression, ra, FICHE);
        MockHttpServletResponse piece = imprimer(sansImpression, ra, "piece-reglement");
        MockHttpServletResponse recu = imprimer(sansImpression, ra, "recu");
        MockHttpServletResponse proposition = imprimer(sansImpression, ra, "proposition");

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(fiche.getStatus()).isEqualTo(403),
                () -> assertThat(piece.getStatus()).isEqualTo(403),
                () -> assertThat(recu.getStatus()).isEqualTo(403),
                () -> assertThat(proposition.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(fiche.getContentAsByteArray())).isFalse());
    }

    // ------------------------------------------------------------------ IMP-2 bis R2 : refus sur cras

    // IMP-2 bis R2 : cras sur un décaissement inconnu ou invisible → 404 ; témoin 200 cras.
    @Test
    void crasR2_inconnuOuInvisible_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, ra, CRAS);
        MockHttpServletResponse invisible = imprimer(complet, rb, CRAS);
        MockHttpServletResponse inconnu = imprimer(complet, UUID.randomUUID(), CRAS);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(invisible.getStatus()).isEqualTo(404),
                () -> assertThat(corps(invisible)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(invisible.getContentAsByteArray())).isFalse(),
                () -> assertThat(inconnu.getStatus()).isEqualTo(404));
    }

    // IMP-2 bis R2 : droit d'écran sans droit d'impression → 403 sans PDF sur cras ; témoin 200 cras.
    @Test
    void crasR2_sansDroitImpression_403() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, ra, CRAS);
        MockHttpServletResponse refus = imprimer(avec("IMR6", FixtureTresorerie.DROIT_DECAISSEMENTS), ra, CRAS);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(refus.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
    }
}
