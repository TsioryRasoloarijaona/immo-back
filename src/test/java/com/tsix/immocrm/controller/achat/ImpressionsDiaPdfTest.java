package com.tsix.immocrm.controller.achat;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureDemandesAchatB;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DEMANDE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.qui;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.pagesPdf;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Texte des 4 états de la DIA — FEATURE-imp5b-impression-dia.md « Tests d'acceptation » 2 (PDF), 5 (argent) et 6 (dates
 * nulles, CHOIX). Le cadre {@code FixtureDemandesAchatB.cadre} a une entité sans {@code StrReport} : les 4 états sont proposés.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDiaPdfTest {

    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = DROIT_LECTURE + ".toolPrint";
    private static final String FICHE = "fiche";
    private static final String COMPARAISON = "comparaison";
    private static final String OUVERTURE = "ouverture-plis";
    private static final String CHOIX = "choix-fournisseur";
    private static final String SUPPLIER = "BuySelectionSupplier";
    private static final String ESTIMATION = "ESTIMATION";
    private static final LocalDate DEPOT = LocalDate.of(2026, 3, 20);

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDemandesAchat demandes;
    @Autowired private FixtureDemandesAchatB b;
    @Autowired private FixtureAchat achat;

    private DemandesAchatAppels appels;
    private Cadre c;
    private RequestPostProcessor compte;

    @BeforeEach
    void setUp() {
        appels = new DemandesAchatAppels(mockMvc);
        c = b.cadre("IDIA");
        compte = qui(demandes.libre(c, "imp5b.pdf." + c.jeton(), List.of(DROIT_LECTURE, DROIT_IMPRESSION)));
    }

    private UUID dia(String suffixe) {
        return demandes.demande(c, c.code(suffixe), c.prep());
    }

    private String nom(String suffixe) {
        return "Fournisseur " + suffixe + " " + c.jeton();
    }

    private UUID tiers(String suffixe) {
        return achat.fournisseur("T" + suffixe + "-" + c.jeton(), nom(suffixe));
    }

    private MockHttpServletResponse pdf(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(compte)).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return r;
    }

    private String texte(UUID id, String etat) throws Exception {
        return compact(textePdf(pdf(id, etat).getContentAsByteArray()));
    }

    /** Montant JSON (nombre) au format FR des états, sans séparateur de milliers (montants &lt; 1000) : « 234,00 ». */
    private static String fr(Object nombre) {
        return new BigDecimal(String.valueOf(nombre)).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** Valeur d'un champ de l'offre {@code offre} dans une réponse {@code List<OffreDemandeAchat>}. */
    private static Object champ(String json, UUID offre, String nomChamp) {
        List<Object> valeurs = JsonPath.read(json, "$[?(@.id == '" + offre + "')]." + nomChamp);
        assertThat(valeurs).as("offre %s dans %s", offre, json).hasSize(1);
        return valeurs.getFirst();
    }

    // ------------------------------------------------------------------ 2 : les 4 PDF

    /** DIA consultée auprès de A (offre sélectionnée HT 450 / TTC 540), estimation stockée HT 500 / TTC 600. */
    private UUID diaComplete() {
        UUID dia = dia("PDF");
        UUID t = tiers("A");
        b.preselection(dia, t, DEPOT);
        UUID offre = b.offre(dia, t, c.code("OA"), true);
        b.ligneOffre(offre, 1, "L1", "450", "0");
        achat.montants(offre, "450", "540", "540");
        demandes.poser(DEMANDE, dia, "PriceEstimatedHT", new BigDecimal("500"));
        demandes.poser(DEMANDE, dia, "PriceEstimatedTTC", new BigDecimal("600"));
        return dia;
    }

    // Test 2 : 200 application/pdf, code DIA, fournisseur et un montant FR (CHOIX : TTC de l'offre ; OUVERTURE : budget estimé TTC).
    @ParameterizedTest
    @CsvSource({FICHE + ",'540,00'", COMPARAISON + ",'540,00'", OUVERTURE + ",'600,00'"})
    void t2_pdf_codeDiaFournisseurMontantFr(String etat, String montant) throws Exception {
        UUID dia = diaComplete();

        MockHttpServletResponse r = pdf(dia, etat);
        String texte = compact(textePdf(r.getContentAsByteArray()));

        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(texte).contains(compact(c.code("PDF")), montant)
                        .containsIgnoringCase(compact(nom("A"))));
    }

    // Test 2, CHOIX : lettre au fournisseur (nom en majuscules) avec le TTC de l'offre sélectionnée (« 540,000 dt » contient « 540,00 »).
    @Test
    void t2_pdfChoix_fournisseurEtMontantFr() throws Exception {
        UUID dia = diaComplete();

        MockHttpServletResponse r = pdf(dia, CHOIX);
        String texte = compact(textePdf(r.getContentAsByteArray()));

        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(texte).containsIgnoringCase(compact(nom("A"))).contains("540,00"));
    }

    // ------------------------------------------------------------------ 5 : argent de la COMPARAISON

    /** Offres de A (cher) et B (moins-disant, remise 10 % sur L1) ; lignes d'offre de quantité 1. */
    private record DeuxOffres(UUID dia, UUID offreA, UUID offreB) {
    }

    private DeuxOffres deuxOffres(String suffixe) {
        UUID dia = dia(suffixe);
        UUID ta = tiers("A");
        UUID tb = tiers("B");
        UUID oa = b.offre(dia, ta, c.code(suffixe + "OA"), false);
        b.ligneOffre(oa, 1, "L1", "173", "0");
        b.ligneOffre(oa, 2, "L2", "61", "0");
        UUID ob = b.offre(dia, tb, c.code(suffixe + "OB"), false);
        b.ligneOffre(ob, 1, "L1", "131", "0.1");
        b.ligneOffre(ob, 2, "L2", "47", "0");
        // Pieds stockés = Σ lignes : le tri (AmountHT OMRAN ou total calculé) donne le même ordre.
        achat.montants(oa, "234", "280.8", "280.8");
        achat.montants(ob, "164.9", "197.88", "197.88");
        demandes.poser(DEMANDE, dia, "PriceEstimatedHT", new BigDecimal("777"));
        demandes.poser(DEMANDE, dia, "PriceEstimatedTTC", new BigDecimal("932.4"));
        return new DeuxOffres(dia, oa, ob);
    }

    /** Bordereau de la DIA : L1 2 × 111 (HT 222), L2 2 × 37 (HT 74) ; Σ HT 296, TTC 355,20. */
    private void bordereau(UUID dia, String suffixe) {
        UUID categorie = achat.categorie("CAT" + suffixe + "-" + c.jeton());
        UUID groupe = b.groupe(dia, "G" + suffixe, null, 1);
        b.ligne(dia, groupe, 1, "L1", "111", categorie);
        b.ligne(dia, groupe, 2, "L2", "37", categorie);
    }

    // Test 5 : totaux HT et TTC de chaque fournisseur du PDF = ceux de l'écran GET /offres (MontantsPieceAchat).
    @Test
    void t5_comparaison_totauxParFournisseur_egauxEcranOffres() throws Exception {
        DeuxOffres d = deuxOffres("CMO");
        bordereau(d.dia(), "CMO");
        DemandesAchatAppels.Reponse ecran = appels.lire(compte, d.dia(), "/offres");
        assertThat(ecran.statut()).as(ecran.corps()).isEqualTo(200);

        String texte = texte(d.dia(), COMPARAISON);

        assertThat(texte).contains(
                fr(champ(ecran.corps(), d.offreA(), "totalHT")), fr(champ(ecran.corps(), d.offreA(), "totalTTC")),
                fr(champ(ecran.corps(), d.offreB(), "totalHT")), fr(champ(ecran.corps(), d.offreB(), "totalTTC")));
    }

    // Test 5 : mêmes totaux que l'écran GET /comparaison (offres non écartées, lignes rattachées au bordereau par le code).
    @Test
    void t5_comparaison_totauxParFournisseur_egauxEcranComparaison() throws Exception {
        DeuxOffres d = deuxOffres("CMC");
        bordereau(d.dia(), "CMC");
        DemandesAchatAppels.Reponse ecran = appels.lire(compte, d.dia(), "/comparaison");
        assertThat(ecran.statut()).as(ecran.corps()).isEqualTo(200);

        String texte = texte(d.dia(), COMPARAISON);

        assertThat(texte).contains(
                fr(champ(ecran.corps(), d.offreA(), "totalHT")), fr(champ(ecran.corps(), d.offreA(), "totalTTC")),
                fr(champ(ecran.corps(), d.offreB(), "totalHT")), fr(champ(ecran.corps(), d.offreB(), "totalTTC")));
    }

    // Test 5 : ESTIMATION = Σ des lignes de la DIA (HT 296, TTC 355,20), pas PriceEstimatedHT/TTC (777 / 932,40).
    @Test
    void t5_estimation_sommeDesLignesDeLaDia() throws Exception {
        DeuxOffres d = deuxOffres("EST");
        bordereau(d.dia(), "EST");

        String texte = texte(d.dia(), COMPARAISON);

        assertThat(texte).contains(ESTIMATION, "296,00", "355,20").doesNotContain("777,00", "932,40");
    }

    // Test 5 : DIA sans ligne (Σ HT = 0) → ESTIMATION = PriceEstimatedHT/TTC stockés (777 / 932,40).
    @Test
    void t5_estimation_sansLigne_repliPriceEstimated() throws Exception {
        DeuxOffres d = deuxOffres("ESR");

        String texte = texte(d.dia(), COMPARAISON);

        assertThat(texte).contains(ESTIMATION, "777,00", "932,40");
    }

    // Test 5 : fournisseurs triés par montant HT croissant → B (moins-disant, HT 164,90) avant A (HT 234,00).
    @Test
    void t5_fournisseurs_triesParHtCroissant() throws Exception {
        DeuxOffres d = deuxOffres("TRI");
        bordereau(d.dia(), "TRI");

        String texte = texte(d.dia(), COMPARAISON);
        int a = texte.indexOf(compact(nom("A")));
        int bIndex = texte.indexOf(compact(nom("B")));

        assertAll(
                () -> assertThat(bIndex).as("B présent").isNotNegative(),
                () -> assertThat(a).as("A après B").isGreaterThan(bIndex));
    }

    // ------------------------------------------------------------------ 6 : dates nulles, CHOIX

    // Test 6 : DIA sans les 9 dates, fournisseur consulté sans aucune date, sans offre → jamais « 01/01/0001 » ni « null ».
    @ParameterizedTest
    @ValueSource(strings = {FICHE, COMPARAISON, OUVERTURE, CHOIX})
    void t6_datesNulles_jamais0001NiNull(String etat) throws Exception {
        UUID dia = dia("SDT");
        UUID consulte = b.preselection(dia, tiers("A"), null);
        demandes.poser(SUPPLIER, consulte, "SelectionLetterSendDate", null);
        demandes.poser(SUPPLIER, consulte, "TenderAcquisitionDate", null);

        String texte = texte(dia, etat);

        assertThat(texte).isNotEmpty().doesNotContain("01/01/0001", "0001-01-01").doesNotContainIgnoringCase("null");
    }

    // Test 6 / décision 4 : une lettre par fournisseur consulté, rejeté compris (parité stricte du SQL OMRAN).
    @Test
    void t6_choix_unePageParFournisseurConsulte_rejeteCompris() throws Exception {
        UUID dia = dia("CHX");
        b.preselection(dia, tiers("A"), DEPOT);
        b.ecarter(b.preselection(dia, tiers("B"), DEPOT));

        List<String> pages = pagesPdf(pdf(dia, CHOIX).getContentAsByteArray()).stream().map(p -> compact(p).toLowerCase()).toList();

        assertThat(pages).hasSize(2)
                .anyMatch(p -> p.contains(compact(nom("A")).toLowerCase()))
                .anyMatch(p -> p.contains(compact(nom("B")).toLowerCase()));
    }

    // Test 6 : sans offre sélectionnée → 200, « Votre offre du » présent, montant de l'offre non sélectionnée absent.
    @Test
    void t6_choix_sansOffreSelectionnee_200SansMontant() throws Exception {
        UUID dia = dia("CNS");
        UUID t = tiers("A");
        b.preselection(dia, t, DEPOT);
        UUID offre = b.offre(dia, t, c.code("ONS"), false);
        b.ligneOffre(offre, 1, "L1", "450", "0");
        achat.montants(offre, "450", "540", "540");

        String texte = texte(dia, CHOIX);

        assertThat(texte).contains(compact("Votre offre du")).doesNotContain("540,0", "null");
    }
}
