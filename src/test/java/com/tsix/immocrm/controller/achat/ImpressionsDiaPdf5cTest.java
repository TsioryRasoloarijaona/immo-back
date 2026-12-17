package com.tsix.immocrm.controller.achat;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureDemandesAchatB;
import jakarta.persistence.EntityManager;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DEMANDE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_CONFIDENTIEL;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.TYPE_NOUVEAU;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.pagesPdf;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-5c : les 5 états ajoutés à l'impression de la DIA (hors bordereau, voir {@code ImpressionsDiaBordereauTest}) —
 * FEATURE-imp5c-impression-dia.md « Tests d'acceptation » 1, 2, 5 à 9 et « Décisions du manager (17/12) ».
 * Les lignes d'offre ont une quantité 1 : leur Total HT = PU HT net ; elles sont rattachées au bordereau par le code.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDiaPdf5cTest {

    private static final String LISTE = "/api/achat/demandes-achat/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = DROIT_LECTURE + ".toolPrint";
    private static final String TYPE_RAPPORT = "Yes.Buy.Front.CallOfTender.BuySelection";
    private static final String FICHE = "fiche";
    private static final String BORDEREAU = "bordereau-prix";
    private static final String BORDEREAU_VIERGE = "bordereau-prix-vierge";
    private static final String LETTRES = "lettres-consultation";
    private static final String COMPARAISON = "comparaison";
    private static final String DIFFERENCES = "comparaison-differences";
    private static final String PONDEREE = "comparaison-ponderee";
    private static final String OUVERTURE = "ouverture-plis";
    private static final String CHOIX = "choix-fournisseur";
    private static final List<String> NOUVEAUX = List.of(BORDEREAU, BORDEREAU_VIERGE, LETTRES, DIFFERENCES, PONDEREE);
    private static final String CODES = "$[*].code";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String ESTIMATION = "ESTIMATION";
    private static final String SUPPLIER = "BuySelectionSupplier";
    private static final LocalDate DEPOT = LocalDate.of(2026, 3, 20);

    /** Les 9 états OMRAN dans l'ordre {@code Sorting} : code API, code {@code AdmReportData}, PKey de prod. */
    private record Etat(String api, String rapport, String pkey) {
    }

    private static final List<Etat> ETATS = List.of(
            new Etat(FICHE, "BuySelectionFiche", "467ACB02-E25D-478A-B206-5B22ECFFA2C2"),
            new Etat(BORDEREAU, "BuySelectionPriceSchedule", "52DBBE87-449B-4192-8163-0623E43E74E4"),
            new Etat(BORDEREAU_VIERGE, "BuySelectionPriceScheduleEmpty", "B9B526F4-30B2-45BE-A9E8-1D2C665AEB34"),
            new Etat(LETTRES, "BuySelectionConsultLetterList", "F972ED0C-F8B7-4C2C-81F0-BA7B27D387A1"),
            new Etat(COMPARAISON, "BuySelectionComparaison", "9797020E-AF66-4C46-9314-BF794CFE8AC7"),
            new Etat(DIFFERENCES, "BuySelectionComparaisonDifferences", "01517959-1455-49CA-B216-DC8DFA7E5F6F"),
            new Etat(PONDEREE, "BuySelectionComparaisonPondere", "E3AB22F6-F8DE-41F3-97F1-053769091504"),
            new Etat(OUVERTURE, "BuySelectionOuvertureDesPlis", "AB37FD1C-7168-46B8-8FB1-24137BDA4337"),
            new Etat(CHOIX, "BuySelectionSupplierChoice", "40F2962F-ABC7-4399-A29D-E541D5A80990"));

    // Absentes de yesRemsTest et de la CI (StrReport, StrStatusReport) : créées dans la transaction du test.
    private static final String TABLE_RAPPORTS = """
            IF OBJECT_ID('dbo.AdmReportData', 'U') IS NULL
            CREATE TABLE dbo.AdmReportData (
                PKey uniqueidentifier NOT NULL PRIMARY KEY, Code nvarchar(255) NULL, Description nvarchar(255) NULL,
                [Type] nvarchar(1000) NULL, IsSystem bit NULL, Sorting int NULL, GroupName nvarchar(255) NULL,
                CfgImageId uniqueidentifier NULL, CategoryId uniqueidentifier NULL, Category nvarchar(255) NULL,
                OpenBeeSendActivated bit NULL, OpenBeeFolderId int NULL)""";
    private static final String TABLE_STR_REPORT = """
            IF OBJECT_ID('dbo.StrReport', 'U') IS NULL
            CREATE TABLE dbo.StrReport (
                PKey uniqueidentifier NOT NULL PRIMARY KEY, AdmReportId uniqueidentifier NULL, Code nvarchar(255) NULL,
                Description nvarchar(255) NULL, StrConfigEntityId uniqueidentifier NULL)""";
    private static final String TABLE_STR_STATUS_REPORT = """
            IF OBJECT_ID('dbo.StrStatusReport', 'U') IS NULL
            CREATE TABLE dbo.StrStatusReport (
                PKey uniqueidentifier NOT NULL PRIMARY KEY, StrReportId uniqueidentifier NULL, StrStatusId uniqueidentifier NULL)""";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDemandesAchat demandes;
    @Autowired private FixtureDemandesAchatB b;
    @Autowired private FixtureAchat achat;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager em;

    private DemandesAchatAppels appels;
    private Cadre c;
    private AdmUser utilisateur;
    private RequestPostProcessor compte;

    @BeforeEach
    void setUp() {
        appels = new DemandesAchatAppels(mockMvc);
        c = b.cadre("IDIC");
        maj(TABLE_RAPPORTS);
        maj(TABLE_STR_REPORT);
        maj(TABLE_STR_STATUS_REPORT);
        utilisateur = compteDe("imp5c." + c.jeton(), DROIT_LECTURE, DROIT_IMPRESSION);
        compte = FixtureDemandesAchat.qui(utilisateur);
    }

    // ------------------------------------------------------------------ outils

    private void maj(String sql, Object... parametres) {
        em.flush();
        jdbc.update(sql, parametres);
        em.clear();
    }

    private AdmUser compteDe(String code, String... droits) {
        return demandes.libre(c, code, List.of(droits));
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

    private static String majuscules(String texte) {
        return compact(texte.toUpperCase(Locale.FRENCH));
    }

    private ResultActions lister(UUID id, AdmUser qui) throws Exception {
        return mockMvc.perform(get(LISTE, id).with(FixtureDemandesAchat.qui(qui)));
    }

    private MockHttpServletResponse imprimer(UUID id, String code, RequestPostProcessor qui) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, code).with(qui)).getResponse();
    }

    private MockHttpServletResponse pdf(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = imprimer(id, etat, compte);
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return r;
    }

    private String texte(UUID id, String etat) throws Exception {
        return compact(textePdf(pdf(id, etat).getContentAsByteArray()));
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    /** Montant au format FR des états (2 décimales, HALF_UP, sans séparateur de milliers : montants &lt; 1000). */
    private static String fr(Object nombre) {
        return new BigDecimal(String.valueOf(nombre)).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** Valeur d'un champ de l'offre {@code offre} dans une réponse {@code List<OffreDemandeAchat>}. */
    private static Object champ(String json, UUID offre, String nomChamp) {
        List<Object> valeurs = JsonPath.read(json, "$[?(@.id == '" + offre + "')]." + nomChamp);
        assertThat(valeurs).as("offre %s dans %s", offre, json).hasSize(1);
        return valeurs.getFirst();
    }

    /** Ligne du bordereau de la DIA, sans groupe ({@code BuySelectionGroup} absent de yesRemsTest) : quantité 2, TVA 0,2. */
    private void ligneDia(UUID dia, int ordre, String code, String puHT) {
        b.ligne(dia, null, ordre, code, puHT, achat.categorie("CAT" + code + "-" + c.jeton()));
    }

    /** Offre (devis non sélectionné) du tiers {@code suffixe} portant une ligne (quantité 1, sans remise) par paire code / PU. */
    private UUID offreAvec(UUID dia, String suffixe, String... codesEtPrix) {
        UUID offre = b.offre(dia, tiers(suffixe), c.code("O" + suffixe), false);
        for (int i = 0; i < codesEtPrix.length; i += 2) {
            b.ligneOffre(offre, i / 2 + 1, codesEtPrix[i], codesEtPrix[i + 1], "0");
        }
        return offre;
    }

    /** Les 9 états liés par {@code StrReport} à {@code entite} (PKey et Sorting de prod si absents) ; rend les StrReport. */
    private List<UUID> lierEtats(UUID entite) {
        List<UUID> liens = new ArrayList<>();
        int ordre = 10;
        for (Etat e : ETATS) {
            maj("""
                    IF NOT EXISTS (SELECT 1 FROM AdmReportData WHERE Code = ?)
                        INSERT INTO AdmReportData (PKey, Code, Description, [Type], IsSystem, Sorting) VALUES (?, ?, ?, ?, 0, ?)""",
                    e.rapport(), e.pkey(), e.rapport(), e.rapport(), TYPE_RAPPORT, ordre);
            ordre += 10;
            String rapport = jdbc.queryForObject("SELECT TOP (1) CAST(PKey AS nvarchar(36)) FROM AdmReportData WHERE Code = ?",
                    String.class, e.rapport());
            UUID lien = UUID.randomUUID();
            maj("INSERT INTO StrReport (PKey, AdmReportId, Code, Description, StrConfigEntityId) VALUES (?, ?, ?, ?, ?)",
                    lien.toString(), rapport, e.rapport(), e.rapport(), entite.toString());
            liens.add(lien);
        }
        return liens;
    }

    /** DIA d'une seconde entité dont les 9 états sont liés à l'entité, sans aucun statut : aucun état proposé. */
    private UUID diaEntiteLieeSansStatut() {
        UUID entite = demandes.entite("BuyCallOfTenderL5c-" + c.jeton());
        UUID statut = demandes.statut(entite, "PREPL5c-" + c.jeton(), TYPE_NOUVEAU, 1, true);
        UUID procedure = demandes.procedure("PROCL5c-" + c.jeton(), entite);
        UUID dia = demandes.demande(c, c.code("DIA-L5c"), statut, procedure, LocalDate.of(2026, 3, 10));
        demandes.poser(DEMANDE, dia, "StrEntityId", entite);
        lierEtats(entite);
        return dia;
    }

    private static String[] neufCodes() {
        return ETATS.stream().map(Etat::api).toArray(String[]::new);
    }

    // ------------------------------------------------------------------ 1. liste

    // T1 : DIA « Direct » (entité sans StrReport) + toolPrint → 9 états dans l'ordre Sorting OMRAN.
    @Test
    void t1_diaDirect_neufEtatsDansLOrdreSorting() throws Exception {
        UUID direct = dia("LST");

        lister(direct, utilisateur).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(neufCodes())));
    }

    // T1 : les 9 états liés par StrStatusReport au statut courant → 9 états dans l'ordre Sorting.
    @Test
    void t1_neufEtatsLiesAuStatutCourant_neufEtatsDansLOrdre() throws Exception {
        UUID direct = dia("LSS");
        lierEtats(c.entite()).forEach(lien -> maj("INSERT INTO StrStatusReport (PKey, StrReportId, StrStatusId) VALUES (?, ?, ?)",
                UUID.randomUUID().toString(), lien.toString(), c.prep().toString()));

        lister(direct, utilisateur).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(neufCodes())));
    }

    // T1 : entité liée sans StrStatusReport → [] ; sans droit d'impression → [] ; témoin : 9 états pour la DIA Direct.
    @Test
    void t1_entiteLieeSansStatutOuSansDroit_listeVide() throws Exception {
        UUID direct = dia("LSV");
        UUID liee = diaEntiteLieeSansStatut();
        AdmUser sansDroit = compteDe("IDICSD" + c.jeton(), DROIT_LECTURE);

        lister(direct, utilisateur).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(neufCodes())));
        lister(liee, utilisateur).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        lister(direct, sansDroit).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    // ------------------------------------------------------------------ 2. PDF et refus

    /** DIA consultée auprès de A (offre HT 450 / TTC 540), une ligne de bordereau, estimation stockée HT 500 / TTC 600. */
    private UUID diaComplete(String suffixe) {
        UUID dia = dia(suffixe);
        UUID t = tiers("A");
        b.preselection(dia, t, DEPOT);
        UUID offre = b.offre(dia, t, c.code(suffixe + "OA"), true);
        b.ligneOffre(offre, 1, "L1", "450", "0");
        achat.montants(offre, "450", "540", "540");
        ligneDia(dia, 1, "L1", "200");
        demandes.poser(DEMANDE, dia, "PriceEstimatedHT", new BigDecimal("500"));
        demandes.poser(DEMANDE, dia, "PriceEstimatedTTC", new BigDecimal("600"));
        return dia;
    }

    // T2 : 200 application/pdf pour chacun des 5 nouveaux codes, code de la DIA imprimé.
    @ParameterizedTest
    @ValueSource(strings = {BORDEREAU, BORDEREAU_VIERGE, LETTRES, DIFFERENCES, PONDEREE})
    void t2_nouveauCode_200Pdf(String etat) throws Exception {
        UUID dia = diaComplete("PDF");

        MockHttpServletResponse r = pdf(dia, etat);

        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue());
    }

    // T2 : sans toolPrint → 403 sans PDF sur les 5 codes ; témoin 200 « fiche » pour le compte au droit.
    @Test
    void t2_sansDroitImpression_403SurLesCinqCodes() throws Exception {
        UUID dia = diaComplete("R43");
        RequestPostProcessor sansDroit = FixtureDemandesAchat.qui(compteDe("IDIC43" + c.jeton(), DROIT_LECTURE));

        MockHttpServletResponse temoin = imprimer(dia, FICHE, compte);
        assertThat(temoin.getStatus()).as(corps(temoin)).isEqualTo(200);
        for (String code : NOUVEAUX) {
            MockHttpServletResponse refuse = imprimer(dia, code, sansDroit);
            assertAll(code,
                    () -> assertThat(refuse.getStatus()).isEqualTo(403),
                    () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
        }
    }

    // T2 : DIA inconnue → 404 (pas une route absente) sur les 5 codes.
    @Test
    void t2_diaInconnue_404SurLesCinqCodes() throws Exception {
        UUID inconnue = UUID.randomUUID();

        for (String code : NOUVEAUX) {
            MockHttpServletResponse refuse = imprimer(inconnue, code, compte);
            assertAll(code,
                    () -> assertThat(refuse.getStatus()).isEqualTo(404),
                    () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE),
                    () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
        }
    }

    // T2 : état non proposé (entité liée sans statut) → 404 sur les 5 codes ; témoin 200 sur une DIA Direct.
    @Test
    void t2_codeNonPropose_404SurLesCinqCodes() throws Exception {
        UUID direct = diaComplete("RNP");
        UUID liee = diaEntiteLieeSansStatut();

        MockHttpServletResponse temoin = imprimer(direct, DIFFERENCES, compte);
        assertThat(temoin.getStatus()).as(corps(temoin)).isEqualTo(200);
        for (String code : NOUVEAUX) {
            MockHttpServletResponse refuse = imprimer(liee, code, compte);
            assertAll(code,
                    () -> assertThat(refuse.getStatus()).isEqualTo(404),
                    () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE),
                    () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
        }
    }

    // T2 : procédure confidentielle, compte sans IsConfidential → 403 sur les 5 codes ; témoin 200 avec le droit.
    @Test
    void t2_confidentielleSansDroit_403SurLesCinqCodes() throws Exception {
        UUID dia = diaComplete("RCF");
        demandes.confidentielle(c.procedure());
        RequestPostProcessor habilite = FixtureDemandesAchat.qui(
                compteDe("IDICCF" + c.jeton(), DROIT_LECTURE, DROIT_IMPRESSION, DROIT_CONFIDENTIEL));

        MockHttpServletResponse temoin = imprimer(dia, LETTRES, habilite);
        assertThat(temoin.getStatus()).as(corps(temoin)).isEqualTo(200);
        for (String code : NOUVEAUX) {
            MockHttpServletResponse refuse = imprimer(dia, code, compte);
            assertAll(code,
                    () -> assertThat(refuse.getStatus()).isEqualTo(403),
                    () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
        }
    }

    // ------------------------------------------------------------------ 5. moyenne pondérée

    /** Ligne MP de la DIA (PU 120 = ESTIMATION) offerte à 100, 110 et 130 par A, B et C. */
    private UUID troisOffresSurUneLigne(String suffixe) {
        UUID dia = dia(suffixe);
        ligneDia(dia, 1, "MP", "120");
        offreAvec(dia, "A", "MP", "100");
        offreAvec(dia, "B", "MP", "110");
        offreAvec(dia, "C", "MP", "130");
        return dia;
    }

    // T5 / PONDERE : M = (min + 4·moy + max)/6 sur 100, 110, 130 et ESTIMATION 120 → (100 + 460 + 130)/6 = 115.
    @Test
    void t5_ponderee_moyenneEstimationComprise_115() throws Exception {
        UUID dia = troisOffresSurUneLigne("MPP");

        String texte = texte(dia, PONDEREE);

        assertThat(texte).contains(ESTIMATION, "115,00").doesNotContain("113,89");
    }

    // T5 / DIFFERENCES : sans ESTIMATION, M = (100 + 4 × 113,333333 + 130)/6 = 113,888889 → « 113,89 ».
    @Test
    void t5_differences_moyenneSansEstimation_113_89() throws Exception {
        UUID dia = troisOffresSurUneLigne("MPD");

        String texte = texte(dia, DIFFERENCES);

        assertThat(texte).contains("113,89").doesNotContain("115,00", ESTIMATION);
    }

    // T5 : pied de page fixe des deux comparaisons pondérées (texte OMRAN mot pour mot).
    @ParameterizedTest
    @ValueSource(strings = {DIFFERENCES, PONDEREE})
    void t5_piedDePage_formuleMoyennePonderee(String etat) throws Exception {
        UUID dia = troisOffresSurUneLigne("MPF");

        String texte = texte(dia, etat);

        assertThat(texte).contains(
                compact("Moyenne pondéré = ((moins disant + 4 fois moyenne arithmétique + le plus disant) / 6)"));
    }

    // ------------------------------------------------------------------ 6. COMPARAISON DES DIFFERENCES

    /** Lignes DIV (A 200, B 310 : divergente) et IDEM (500 chez les deux : identique) ; pieds stockés = Σ de toutes les lignes. */
    private record Differences(UUID dia, UUID offreA, UUID offreB) {
    }

    private Differences differences(String suffixe) {
        UUID dia = dia(suffixe);
        ligneDia(dia, 1, "DIV", "250");
        ligneDia(dia, 2, "IDEM", "500");
        UUID oa = offreAvec(dia, "A", "DIV", "200", "IDEM", "500");
        UUID ob = offreAvec(dia, "B", "DIV", "310", "IDEM", "500");
        achat.montants(oa, "700", "840", "840");
        achat.montants(ob, "810", "972", "972");
        return new Differences(dia, oa, ob);
    }

    // T6 : la ligne au même Total HT chez tous les devis est absente ; la ligne divergente est imprimée.
    @Test
    void t6_ligneIdentique_absente_ligneDivergente_presente() throws Exception {
        Differences d = differences("DLI");

        String texte = texte(d.dia(), DIFFERENCES);

        assertThat(texte).contains(compact("Ligne DIV")).doesNotContain(compact("Ligne IDEM"));
    }

    // T6 : montant d'une offre = Σ de ses seules lignes divergentes (A : TTC 240 ; B : TTC 372), jamais le total stocké.
    @Test
    void t6_montantOffre_sommeDesSeulesLignesDivergentes() throws Exception {
        Differences d = differences("DMO");

        String texte = texte(d.dia(), DIFFERENCES);

        assertThat(texte).contains("240,00", "372,00").doesNotContain("700,00", "840,00", "810,00", "972,00");
    }

    // T6 : ligne offerte par un seul devis → un seul prix, MAX = MIN → masquée et hors du montant de l'offre.
    @Test
    void t6_ligneOfferteParUnSeulDevis_masquee() throws Exception {
        UUID dia = dia("DUN");
        ligneDia(dia, 1, "DIV", "250");
        ligneDia(dia, 2, "UNI", "77");
        offreAvec(dia, "A", "DIV", "200", "UNI", "77");
        offreAvec(dia, "B", "DIV", "310");

        String texte = texte(dia, DIFFERENCES);

        assertThat(texte).contains(compact("Ligne DIV"), "240,00").doesNotContain(compact("Ligne UNI"), "332,40");
    }

    // T6 : offre sans aucune ligne divergente → présente au tableau 1, montant vide (ni ses lignes ni son pied stocké).
    @Test
    void t6_offreSansLigneDivergente_montantVide() throws Exception {
        Differences d = differences("DSL");
        UUID oc = offreAvec(d.dia(), "C", "IDEM", "500");
        achat.montants(oc, "500", "600", "600");

        String texte = texte(d.dia(), DIFFERENCES);

        assertThat(texte).contains(compact(nom("C"))).doesNotContain("500,00", "600,00");
    }

    // ------------------------------------------------------------------ 7. COMPARAISON PONDERE

    /** Offres de A (cher) et B (moins-disant, remise 10 % sur L1) ; bordereau L1 2 × 111, L2 2 × 37 (Σ HT 296). */
    private Differences deuxOffres(String suffixe) {
        UUID dia = dia(suffixe);
        ligneDia(dia, 1, "L1", "111");
        ligneDia(dia, 2, "L2", "37");
        UUID oa = b.offre(dia, tiers("A"), c.code(suffixe + "OA"), false);
        b.ligneOffre(oa, 1, "L1", "173", "0");
        b.ligneOffre(oa, 2, "L2", "61", "0");
        UUID ob = b.offre(dia, tiers("B"), c.code(suffixe + "OB"), false);
        b.ligneOffre(ob, 1, "L1", "131", "0.1");
        b.ligneOffre(ob, 2, "L2", "47", "0");
        achat.montants(oa, "234", "280.8", "280.8");
        achat.montants(ob, "164.9", "197.88", "197.88");
        demandes.poser(DEMANDE, dia, "PriceEstimatedHT", new BigDecimal("777"));
        demandes.poser(DEMANDE, dia, "PriceEstimatedTTC", new BigDecimal("932.4"));
        return new Differences(dia, oa, ob);
    }

    // T7 : totaux HT et TTC de chaque fournisseur = ceux de l'écran GET /offres.
    @Test
    void t7_totauxParFournisseur_egauxEcranOffres() throws Exception {
        Differences d = deuxOffres("PTO");
        DemandesAchatAppels.Reponse ecran = appels.lire(compte, d.dia(), "/offres");
        assertThat(ecran.statut()).as(ecran.corps()).isEqualTo(200);

        String texte = texte(d.dia(), PONDEREE);

        assertThat(texte).contains(
                fr(champ(ecran.corps(), d.offreA(), "totalHT")), fr(champ(ecran.corps(), d.offreA(), "totalTTC")),
                fr(champ(ecran.corps(), d.offreB(), "totalHT")), fr(champ(ecran.corps(), d.offreB(), "totalTTC")));
    }

    // T7 : ESTIMATION = Σ des lignes de la DIA (ConfidentialPriceHT 296 ; TTC 355,20), pas PriceEstimatedHT/TTC.
    @Test
    void t7_estimation_confidentialPriceHt() throws Exception {
        Differences d = deuxOffres("PTE");

        String texte = texte(d.dia(), PONDEREE);

        assertThat(texte).contains(ESTIMATION, "296,00", "355,20").doesNotContain("777,00", "932,40");
    }

    // T7 : fournisseurs triés par montant HT croissant → B (164,90) avant A (234,00).
    @Test
    void t7_fournisseurs_triesParHtCroissant() throws Exception {
        Differences d = deuxOffres("PTT");

        String texte = texte(d.dia(), PONDEREE);
        int a = texte.indexOf(compact(nom("A")));
        int bIndex = texte.indexOf(compact(nom("B")));

        assertAll(
                () -> assertThat(bIndex).as("B présent").isNotNegative(),
                () -> assertThat(a).as("A après B").isGreaterThan(bIndex));
    }

    // T7 : PONDERE imprime toutes les lignes du bordereau, identiques comprises (pas de filtre des différences).
    @Test
    void t7_toutesLesLignes_identiquesComprises() throws Exception {
        Differences d = differences("PTL");

        String texte = texte(d.dia(), PONDEREE);

        assertThat(texte).contains(compact("Ligne DIV"), compact("Ligne IDEM"));
    }

    // ------------------------------------------------------------------ 8. dates nulles

    // T8 : DIA sans dates, fournisseur consulté sans date → jamais « 01/01/0001 » ni « null » ; pas d'erreur sans champs spécifiques.
    @ParameterizedTest
    @ValueSource(strings = {LETTRES, DIFFERENCES, PONDEREE})
    void t8_datesNulles_jamais0001NiNull(String etat) throws Exception {
        UUID dia = dia("SDT");
        UUID consulte = b.preselection(dia, tiers("A"), null);
        demandes.poser(SUPPLIER, consulte, "SelectionLetterSendDate", null);
        demandes.poser(SUPPLIER, consulte, "TenderAcquisitionDate", null);

        String texte = texte(dia, etat);

        assertThat(texte).isNotEmpty().doesNotContain("01/01/0001", "0001-01-01").doesNotContainIgnoringCase("null");
    }

    // ------------------------------------------------------------------ 9. LETTRES DE CONSULTATION

    // T9 : une page par fournisseur consulté (3 → 3 pages, écarté compris), nom en MAJUSCULES sur sa page.
    @Test
    void t9_unePageParFournisseurConsulte_rejeteCompris() throws Exception {
        UUID dia = dia("LTP");
        b.preselection(dia, tiers("A"), DEPOT);
        b.preselection(dia, tiers("B"), DEPOT);
        b.ecarter(b.preselection(dia, tiers("C"), DEPOT));

        List<String> pages = pagesPdf(pdf(dia, LETTRES).getContentAsByteArray()).stream().map(p -> compact(p)).toList();

        assertThat(pages).hasSize(3)
                .anyMatch(p -> p.contains(majuscules(nom("A"))))
                .anyMatch(p -> p.contains(majuscules(nom("B"))))
                .anyMatch(p -> p.contains(majuscules(nom("C"))));
    }

    /** DIA « lot gros oeuvre » consultée auprès de A, société au libellé connu. */
    private UUID diaLettre(String suffixe, String description, String societe) {
        UUID dia = dia(suffixe);
        demandes.poser(DEMANDE, dia, "Description", description);
        achat.poserSur("CfgCompany", c.societe(), "Description", societe);
        b.preselection(dia, tiers("A"), DEPOT);
        return dia;
    }

    // T9 / décision 2 : texte en dur mot pour mot, fautes comprises ; description de la DIA et société en MAJUSCULES.
    @Test
    void t9_texteEnDur_motPourMot() throws Exception {
        String description = "lot gros oeuvre " + c.jeton();
        String societe = "Societe lettres " + c.jeton();
        UUID dia = diaLettre("LTX", description, societe);

        String texte = texte(dia, LETTRES);

        assertThat(texte).contains(
                compact("OPEARATION :"),
                compact("DEMANDE INTERNE D'ACHAT ") + majuscules(description),
                compact("Honneur de vous informez"),
                compact("vous avez été présélectionnés pour participer à l'appel d'offre lot ") + majuscules(description)
                        + compact(" de l'opération citée en objet."),
                compact("Prière de bien vouloir retirer le dossier appel d'offre auprés du service technique ")
                        + majuscules(societe),
                compact("La remise des offres est prévue pour le"),
                compact("Les documents suivants sont à remettre avec l'appel d'offre : - Classification de l'entreprise par le "
                        + "ministère de l'habitat ou travaux public ou accusé de réception de dépôt du dossier. - Dossier de références."),
                compact("Veuillez agréer, Messieurs, nos sincères salutations"),
                compact("Directeur général"),
                compact("Directeur technique"),
                majuscules(nom("A")));
    }

    // T9 : retrait « dddd dd/MM/yyyy 'à partir de' HH:mm », remise « dddd dd/MM/yyyy 'avant' HH:mm » (jour en toutes lettres).
    @Test
    void t9_datesRetraitEtRemise_formatLongFrancais() throws Exception {
        UUID dia = diaLettre("LTD", "lot dates " + c.jeton(), "Societe dates " + c.jeton());
        demandes.poser(DEMANDE, dia, "WithdrawalTenderDocumentsDate", LocalDateTime.of(2026, 3, 20, 9, 30));
        demandes.poser(DEMANDE, dia, "TenderMaturityDate", LocalDateTime.of(2026, 3, 23, 12, 0));

        String texte = texte(dia, LETTRES).toLowerCase(Locale.FRENCH);

        assertThat(texte).contains(compact("vendredi 20/03/2026 à partir de 09:30"), compact("lundi 23/03/2026 avant 12:00"));
    }

    // T9 / décision 2 : champs spécifiques absents → rien (ni « — » ni « null ») et aucune date par défaut.
    @Test
    void t9_champsSpecifiquesEtDatesAbsents_rienImprime() throws Exception {
        UUID dia = diaLettre("LTV", "lot vide " + c.jeton(), "Societe vide " + c.jeton());
        demandes.poser(DEMANDE, dia, "WithdrawalTenderDocumentsDate", null);
        demandes.poser(DEMANDE, dia, "TenderMaturityDate", null);
        demandes.poser(DEMANDE, dia, "LaunchOfTenderDate", null);

        String texte = texte(dia, LETTRES);

        assertThat(texte).contains(compact("OPEARATION :"))
                .doesNotContain("—", "01/01/0001").doesNotContainIgnoringCase("null");
    }

    // T9 / décision 6 : aucun fournisseur consulté → 200, une page « Aucun fournisseur consulté. ».
    @Test
    void t9_aucunFournisseur_200UnePageMessage() throws Exception {
        UUID dia = dia("LT0");

        List<String> pages = pagesPdf(pdf(dia, LETTRES).getContentAsByteArray());

        assertThat(pages).hasSize(1).first().satisfies(p -> assertThat(compact(p)).contains(compact("Aucun fournisseur consulté.")));
    }
}
