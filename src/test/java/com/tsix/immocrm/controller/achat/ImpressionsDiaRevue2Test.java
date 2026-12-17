package com.tsix.immocrm.controller.achat;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureDemandesAchatB;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DEMANDE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_CONFIDENTIEL;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.qui;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 2ᵉ revue IMP-5b (règle 6) : visibilité avant tout refus sur liste ET PDF, confidentialité, montants de la COMPARAISON
 * (TVA = écran, FODEC de l'estimation = vue OMRAN BuySelectionLineView).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDiaRevue2Test {

    private static final String LISTE = "/api/achat/demandes-achat/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = DROIT_LECTURE + ".toolPrint";
    private static final String COMPARAISON = "comparaison";
    private static final List<String> ETATS = List.of("fiche", COMPARAISON, "ouverture-plis", "choix-fournisseur");

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDemandesAchat demandes;
    @Autowired private FixtureDemandesAchatB b;
    @Autowired private FixtureAchat achat;

    private Cadre c;
    private AdmUser tout;
    private AdmUser rien;

    @BeforeEach
    void setUp() {
        c = b.cadre("IDR2");
        tout = demandes.libre(c, "imp5b.r2.tout." + c.jeton(), List.of(DROIT_LECTURE, DROIT_IMPRESSION, DROIT_CONFIDENTIEL));
        rien = demandes.libre(c, "imp5b.r2.rien." + c.jeton(), List.of());
    }

    private MockHttpServletResponse appel(String route, AdmUser compte, Object... vars) throws Exception {
        return executer(mockMvc, get(route, vars).with(qui(compte))).getResponse();
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    /** Liste et les 4 PDF de {@code dia} pour {@code compte} répondent tous {@code statut}. */
    private void tousEn(SoftAssertions s, UUID dia, AdmUser compte, int statut, String cas) throws Exception {
        MockHttpServletResponse liste = appel(LISTE, compte, dia);
        s.assertThat(liste.getStatus()).as(cas + " liste " + corps(liste)).isEqualTo(statut);
        for (String etat : ETATS) {
            MockHttpServletResponse pdf = appel(IMPRESSION, compte, dia, etat);
            s.assertThat(pdf.getStatus()).as(cas + " " + etat + " " + corps(pdf)).isEqualTo(statut);
        }
    }

    // Projet de la même société sans habilitation : 404 sur liste et 4 PDF, avec tous les droits comme sans aucun.
    @Test
    void projetHorsPerimetre_404PartoutAvantTouteAutreRegle() throws Exception {
        UUID hors = demandes.demande(c, c.code("HP"), c.prep());
        demandes.poser(DEMANDE, hors, "PrjProjectId", demandes.projetDe(c, "PRJ-HP-" + c.jeton()));
        UUID visible = demandes.demande(c, c.code("VI"), c.prep());

        SoftAssertions s = new SoftAssertions();
        tousEn(s, hors, tout, 404, "hors périmètre, tous droits");
        tousEn(s, hors, rien, 404, "hors périmètre, aucun droit");
        tousEn(s, visible, tout, 200, "témoin");
        s.assertAll();
    }

    // DIA d'une autre société (cadre non habilité) : 404 ; la procédure confidentielle ne change pas l'ordre (404, pas 403 / []).
    @Test
    void autreSociete_memeConfidentielle_404() throws Exception {
        Cadre ailleurs = b.cadre("IDR2Y");
        UUID autre = demandes.demande(ailleurs, ailleurs.code("Y"), ailleurs.prep());
        demandes.confidentielle(ailleurs.procedure());
        AdmUser sansConfidentiel = demandes.libre(c, "imp5b.r2.sc." + c.jeton(), List.of(DROIT_LECTURE, DROIT_IMPRESSION));

        SoftAssertions s = new SoftAssertions();
        tousEn(s, autre, tout, 404, "autre société, tous droits");
        tousEn(s, autre, sansConfidentiel, 404, "autre société, sans confidentiel");
        s.assertAll();
    }

    // Compte restreint ne voyant que PREP : DIA au statut DEP → 404 partout ; témoin PREP → 200.
    @Test
    void statutNonVisible_404() throws Exception {
        AdmUser restreint = demandes.restreintSansStatut(c, "imp5b.r2.rs." + c.jeton(),
                List.of(DROIT_LECTURE, DROIT_IMPRESSION));
        demandes.voitStatuts(c.entite(), demandes.roleDe(restreint), List.of(c.prep()));
        UUID cachee = demandes.demande(c, c.code("SC"), c.depouil());
        UUID visible = demandes.demande(c, c.code("SV"), c.prep());

        SoftAssertions s = new SoftAssertions();
        tousEn(s, cachee, restreint, 404, "statut caché");
        tousEn(s, visible, restreint, 200, "témoin");
        s.assertAll();
    }

    // Confidentielle dans le périmètre : sans le droit → [] et 403 ×4 ; avec → 4 états et 200 ×4.
    @Test
    void confidentielle_sansDroit_videEt403_avecDroit_200() throws Exception {
        UUID dia = demandes.demande(c, c.code("CF"), c.prep());
        demandes.confidentielle(c.procedure());
        AdmUser sansConfidentiel = demandes.libre(c, "imp5b.r2.cf." + c.jeton(), List.of(DROIT_LECTURE, DROIT_IMPRESSION));

        MockHttpServletResponse listeSans = appel(LISTE, sansConfidentiel, dia);
        MockHttpServletResponse listeAvec = appel(LISTE, tout, dia);
        List<String> codesAvec = JsonPath.read(corps(listeAvec), "$[*].code");

        SoftAssertions s = new SoftAssertions();
        s.assertThat(listeSans.getStatus()).isEqualTo(200);
        s.assertThat(corps(listeSans)).isEqualTo("[]");
        s.assertThat(codesAvec).hasSize(9).containsSubsequence(ETATS);
        for (String etat : ETATS) {
            s.assertThat(appel(IMPRESSION, sansConfidentiel, dia, etat).getStatus()).as(etat + " sans").isEqualTo(403);
            s.assertThat(appel(IMPRESSION, tout, dia, etat).getStatus()).as(etat + " avec").isEqualTo(200);
        }
        s.assertAll();
    }

    private static String fr(Object nombre) {
        return new BigDecimal(String.valueOf(nombre)).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    // TVA par offre du PDF = totalTVA de GET /offres ; ESTIMATION avec FODEC 1 % sur L1 = formule de BuySelectionLineView :
    // HT = 111 × 1,01 × 2 + 37 × 2 = 298,22 ; TVA 59,644 ; TTC 357,864.
    @Test
    void comparaison_tvaEcran_estimationAvecFodec() throws Exception {
        UUID dia = demandes.demande(c, c.code("MT"), c.prep());
        UUID offre = b.offre(dia, achat.fournisseur("TM-" + c.jeton(), "Fournisseur M " + c.jeton()), c.code("OM"), false);
        b.ligneOffre(offre, 1, "L1", "173", "0");
        b.ligneOffre(offre, 2, "L2", "61", "0.1");
        UUID groupe = b.groupe(dia, "GM", null, 1);
        UUID categorie = achat.categorie("CATM-" + c.jeton());
        UUID l1 = b.ligne(dia, groupe, 1, "L1", "111", categorie);
        b.ligne(dia, groupe, 2, "L2", "37", categorie);
        demandes.poser("BuySelectionLine", l1, "FODECRatio", new BigDecimal("0.01"));

        MockHttpServletResponse ecran = appel("/api/achat/demandes-achat/{id}/offres", tout, dia);
        assertThat(ecran.getStatus()).as(corps(ecran)).isEqualTo(200);
        List<Object> tva = JsonPath.read(corps(ecran), "$[?(@.id == '" + offre + "')].totalTVA");
        assertThat(tva).hasSize(1);
        MockHttpServletResponse pdf = appel(IMPRESSION, tout, dia, COMPARAISON);
        assertThat(pdf.getStatus()).isEqualTo(200);
        String texte = compact(textePdf(pdf.getContentAsByteArray()));

        assertThat(texte).contains(fr(tva.getFirst()), "298,22", "59,64", "357,86");
    }
}
