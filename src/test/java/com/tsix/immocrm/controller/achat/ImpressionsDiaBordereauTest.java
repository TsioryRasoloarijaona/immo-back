package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureDemandesAchatB;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DEMANDE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.qui;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * BORDEREAU DES PRIX et BORDEREAU VIERGE de la DIA — FEATURE-imp5c-impression-dia.md « Tests d'acceptation » 2 à 4, décision 3.
 * Pose des {@code BuySelectionGroup} (absente de yesRemsTest, présente en CI) : classe isolée, verte en CI seulement (décision 8).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDiaBordereauTest {

    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = DROIT_LECTURE + ".toolPrint";
    private static final String PRIX = "bordereau-prix";
    private static final String VIERGE = "bordereau-prix-vierge";
    private static final String LIGNE = "BuySelectionLine";
    private static final String APPRO = "approvisionnement";
    private static final String PU_APPRO = "43,00";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDemandesAchat demandes;
    @Autowired private FixtureDemandesAchatB b;
    @Autowired private FixtureAchat achat;
    @Autowired private JdbcTemplate jdbc;

    private Cadre c;
    private RequestPostProcessor compte;

    @BeforeEach
    void setUp() {
        c = b.cadre("IBOR");
        compte = qui(demandes.libre(c, "imp5c.bor." + c.jeton(), List.of(DROIT_LECTURE, DROIT_IMPRESSION)));
    }

    private UUID dia(String suffixe) {
        UUID dia = demandes.demande(c, c.code(suffixe), c.prep());
        demandes.poser(DEMANDE, dia, "PriceEstimatedHT", new BigDecimal("777"));
        demandes.poser(DEMANDE, dia, "PriceEstimatedTTC", new BigDecimal("932.4"));
        return dia;
    }

    private MockHttpServletResponse pdf(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(compte)).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return r;
    }

    private String texte(UUID id, String etat) throws Exception {
        return compact(textePdf(pdf(id, etat).getContentAsByteArray()));
    }

    /** Libellé imprimé d'un groupe posé par {@code FixtureDemandesAchatB.groupe}, sans blanc. */
    private static String groupe(String code) {
        return compact("Groupe " + code);
    }

    /**
     * Arbre à 2 niveaux : G1 (racine) ⊃ { G2 ⊃ L1 2 × 100 = 200 ; GV vide ; L2 3 × 50 = 150 } → G1 = 350, G2 = 200, GV = 0 ;
     * G4 (racine) ⊃ L4 2 × 61 = 122. Σ lignes HT 472, TVA 94,40, TTC 566,40 ; estimation stockée 777 / 932,40.
     */
    private record Arbre(UUID dia, String g1, String g2, String gv, String g4, String l1, String l2, String l4) {
    }

    private Arbre arbre(String suffixe) {
        UUID dia = dia(suffixe);
        UUID categorie = achat.categorie("CAT" + suffixe + "-" + c.jeton());
        Arbre a = new Arbre(dia, c.code(suffixe + "G1"), c.code(suffixe + "G2"), c.code(suffixe + "GV"), c.code(suffixe + "G4"),
                c.code(suffixe + "L1"), c.code(suffixe + "L2"), c.code(suffixe + "L4"));
        UUID g1 = b.groupe(dia, a.g1(), null, 1);
        UUID g2 = b.groupe(dia, a.g2(), g1, 1);
        b.groupe(dia, a.gv(), g1, 2);
        UUID g4 = b.groupe(dia, a.g4(), null, 2);
        b.ligne(dia, g2, 1, a.l1(), "100", categorie);
        UUID l2 = b.ligne(dia, g1, 2, a.l2(), "50", categorie);
        demandes.poser(LIGNE, l2, "Quantity", new BigDecimal("3"));
        b.ligne(dia, g4, 1, a.l4(), "61", categorie);
        return a;
    }

    /** Ligne d'approvisionnement (quantité 1, TVA 0,2, PU HT 43) ; aucune fabrique ne l'écrit. */
    private String approvisionnement(UUID dia, String suffixe) {
        String code = c.code(suffixe + "AP");
        jdbc.update("""
                INSERT INTO BuySelectionStockLine (PKey, BuySelectionId, Sorting, Code, Description, Unity, Quantity, UnitPriceHT,
                    FODECRatio, VatRatio, UnitPriceTTC)
                VALUES (?, ?, 1, ?, ?, N'U', 1, 43, 0, 0.2, 51.6)""",
                UUID.randomUUID().toString(), dia.toString(), code, "Appro " + code);
        return code;
    }

    // ------------------------------------------------------------------ 2 : 200 application/pdf

    // Test 2 : les deux bordereaux sont proposés et rendent un PDF portant le code de la DIA.
    @ParameterizedTest
    @ValueSource(strings = {PRIX, VIERGE})
    void t2_bordereaux_200Pdf_codeDia(String etat) throws Exception {
        Arbre a = arbre("PDF");

        MockHttpServletResponse r = pdf(a.dia(), etat);
        String texte = compact(textePdf(r.getContentAsByteArray()));

        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(texte).contains(compact(c.code("PDF"))));
    }

    // ------------------------------------------------------------------ 3 : BORDEREAU DES PRIX

    // Test 3 : total d'un groupe = Σ des feuilles de tout son sous-arbre (G1 = 200 via G2 + 150 direct = 350), groupes exclus.
    @Test
    void t3_prix_totalGroupe_sommeFeuillesDuSousArbre() throws Exception {
        Arbre a = arbre("SAR");

        String texte = texte(a.dia(), PRIX);

        assertThat(texte).contains(groupe(a.g1()) + "350,00", groupe(a.g2()) + "200,00", groupe(a.g4()) + "122,00")
                .doesNotContain("550,00");
    }

    // Test 3 : un groupe sans ligne a un total de 0.
    @Test
    void t3_prix_groupeVide_totalZero() throws Exception {
        Arbre a = arbre("GVZ");

        String texte = texte(a.dia(), PRIX);

        assertThat(texte).contains(groupe(a.gv()) + "0,00");
    }

    // Test 3 : arborescence — le sous-groupe G2 est imprimé sous son parent G1, avant la racine suivante G4.
    @Test
    void t3_prix_arbre_sousGroupeSousSonParent() throws Exception {
        Arbre a = arbre("ARB");

        String texte = texte(a.dia(), PRIX);
        int g1 = texte.indexOf(groupe(a.g1()));
        int g2 = texte.indexOf(groupe(a.g2()));
        int g4 = texte.indexOf(groupe(a.g4()));

        assertAll(
                () -> assertThat(g1).as("G1 présent").isNotNegative(),
                () -> assertThat(g2).as("G2 après G1").isGreaterThan(g1),
                () -> assertThat(g4).as("G4 après G2").isGreaterThan(g2));
    }

    // Test 3 : lignes-feuilles imprimées avec PU HT et Total HT (L1 100 → 200, L2 50 × 3 → 150, L4 61 → 122).
    @Test
    void t3_prix_lignes_puEtTotalHt() throws Exception {
        Arbre a = arbre("LIG");

        String texte = texte(a.dia(), PRIX);

        assertThat(texte).contains(compact(a.l1()), compact(a.l2()), compact(a.l4()), "100,00", "61,00", "150,00", "122,00");
    }

    // Test 3 : pied = ConfidentialPriceHT / TTC ; Σ lignes ≠ 0 → HT 472, TVA 94,40, TTC 566,40 (pas l'estimation 777 / 932,40).
    @Test
    void t3_prix_pied_sommeDesLignes() throws Exception {
        Arbre a = arbre("PSL");

        String texte = texte(a.dia(), PRIX);

        assertThat(texte).contains("472,00", "94,40", "566,40").doesNotContain("777,00", "932,40");
    }

    // Test 3 : pied, repli — DIA sans ligne (Σ HT = 0) → PriceEstimatedHT 777, TVA 155,40, PriceEstimatedTTC 932,40.
    @Test
    void t3_prix_pied_sansLigne_repliPriceEstimated() throws Exception {
        UUID dia = dia("PRE");
        b.groupe(dia, c.code("PREG"), null, 1);

        String texte = texte(dia, PRIX);

        assertThat(texte).contains("777,00", "155,40", "932,40");
    }

    // Décision 3 : aucune ligne d'approvisionnement → ni titre ni en-tête du second tableau.
    @ParameterizedTest
    @ValueSource(strings = {PRIX, VIERGE})
    void d3_sansApprovisionnement_pasDeTitre(String etat) throws Exception {
        Arbre a = arbre("SAP");

        String texte = texte(a.dia(), etat);

        assertThat(texte).isNotEmpty().doesNotContainIgnoringCase(APPRO);
    }

    // Spec « Approvisionnements » : une ligne de BuySelectionStockLine → tableau titré, code et PU HT imprimés.
    @Test
    void t3_prix_approvisionnement_titreCodeEtPu() throws Exception {
        Arbre a = arbre("APP");
        String code = approvisionnement(a.dia(), "APP");

        String texte = texte(a.dia(), PRIX);

        assertThat(texte).containsIgnoringCase(APPRO).contains(compact(code), PU_APPRO);
    }

    // ------------------------------------------------------------------ 4 : BORDEREAU VIERGE

    // Test 4 : mêmes groupes et lignes que le BORDEREAU DES PRIX.
    @Test
    void t4_vierge_memesGroupesEtLignes() throws Exception {
        Arbre a = arbre("VML");

        String texte = texte(a.dia(), VIERGE);

        assertThat(texte).contains(groupe(a.g1()), groupe(a.g2()), groupe(a.gv()), groupe(a.g4()),
                compact(a.l1()), compact(a.l2()), compact(a.l4()));
    }

    // Test 4 : aucun montant — ni PU de la fixture, ni total de ligne ou de groupe, ni pied.
    @Test
    void t4_vierge_aucunMontant() throws Exception {
        Arbre a = arbre("VAM");

        String texte = texte(a.dia(), VIERGE);

        assertThat(texte).isNotEmpty()
                .doesNotContain("100,00", "61,00", "150,00", "122,00", "200,00", "350,00", "472,00", "94,40", "566,40", "777,00", "932,40");
    }

    // Test 4 : approvisionnement imprimé (titre, code) sans son PU HT.
    @Test
    void t4_vierge_approvisionnement_sansPu() throws Exception {
        Arbre a = arbre("VAP");
        String code = approvisionnement(a.dia(), "VAP");

        String texte = texte(a.dia(), VIERGE);

        assertThat(texte).containsIgnoringCase(APPRO).contains(compact(code)).doesNotContain(PU_APPRO);
    }
}
