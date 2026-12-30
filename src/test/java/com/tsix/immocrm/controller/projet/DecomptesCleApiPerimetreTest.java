package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureCleApi;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureDossierVente;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import com.tsix.immocrm.security.ApiKeyAuthenticationFilter;
import com.tsix.immocrm.utils.LecturePdf;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * FEATURE-mcp-decomptes.md B : clé aux deux portées, tous les droits OMRAN, habilitée sur le projet A seul. Le projet B
 * partage le fournisseur de A. {@code {d}}, {@code {l}} et {@code {p}} : décompte, lot et projet de la cible.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DecomptesCleApiPerimetreTest {

    private static final String ADMINISTRATEUR = "Administrateur";
    private static final String FICHE = "/decomptes/{d}";
    private static final String LOT = "/lots/{l}";
    private static final String MARQUE_AVANCE = "AVB-";
    private static final String MARQUE_AVOIR = "AOB-";
    private static final String MARQUE_AVENANT = "ANB-";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDossierVente vente;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureImpressionsDecompte impressions;
    @Autowired private FixtureCleApi cles;
    @Autowired private FixtureAchat achat;

    private record Cible(UUID projet, UUID lot, UUID decompte) {
        String chemin(String modele) {
            return "/api/projet" + modele.replace("{d}", decompte.toString()).replace("{l}", lot.toString())
                    .replace("{p}", projet.toString());
        }
    }

    private Chantier c;
    private Cible a;
    private Cible b;
    private AdmUser compte;
    private String cle;
    private UUID societe;

    @BeforeEach
    void setUp() {
        c = impressions.chantier();
        a = new Cible(c.projet(), c.lot(), c.decompte());
        UUID lotB = parent("PrjMarketId", "PrjWorkingOut", c.decompteHorsPerimetre());
        b = new Cible(parent("PrjProjectId", "PrjMarket", lotB), lotB, c.decompteHorsPerimetre());
        compte = vente.compte("prj.cle.a." + c.jeton(), ADMINISTRATEUR);
        decomptes.flush();
        jdbc.update("UPDATE AdmRole SET WithSequenceFreeRestriction = 0 WHERE PKey IN "
                + "(SELECT AdmRoleId FROM AdmUserRole WHERE AdmUserId = ?)", compte.getId().toString());
        lots.habiliter(compte, a.projet());
        cle = cles.cle(compte, "DECOMPTES_LIRE", "DECOMPTES_ECRIRE");
    }

    private UUID parent(String colonne, String table, UUID id) {
        return UUID.fromString(jdbc.queryForObject(
                "SELECT CAST(" + colonne + " AS varchar(36)) FROM " + table + " WHERE PKey = ?", String.class, id.toString()));
    }

    private MockHttpServletResponse appeler(String methode, String chemin, String corps) throws Exception {
        decomptes.flush();
        return mockMvc.perform(request(HttpMethod.valueOf(methode), URI.create(chemin))
                .header(ApiKeyAuthenticationFilter.EN_TETE, cle)
                .contentType(MediaType.APPLICATION_JSON).content(corps)).andReturn().getResponse();
    }

    private MockHttpServletResponse lire(Cible cible, String modele) throws Exception {
        return appeler("GET", cible.chemin(modele), "");
    }

    private static String texte(MockHttpServletResponse reponse) throws Exception {
        return reponse.getContentAsString(StandardCharsets.UTF_8);
    }

    private static void introuvable(MockHttpServletResponse reponse) throws Exception {
        assertThat(reponse.getStatus()).isEqualTo(404);
        assertThat(texte(reponse)).doesNotContain("No static resource");
    }

    /** Lot et décomptes de B, toutes colonnes. */
    private String etatDeB() {
        decomptes.flush();
        return jdbc.queryForObject("SELECT CONCAT((SELECT * FROM PrjMarket WHERE PKey = ? FOR JSON PATH), "
                        + "(SELECT * FROM PrjWorkingOut WHERE PrjMarketId = ? ORDER BY PKey FOR JSON PATH))", String.class,
                b.lot().toString(), b.lot().toString());
    }

    /**
     * B grossit chez le même fournisseur : montants, second décompte, bordereau, avance, avoir, avenant, et une facture
     * payée par le règlement qui paie déjà celle de A.
     */
    private void gonflerB(UUID reglementCommun) {
        BigDecimal enorme = new BigDecimal("8888888");
        decomptes.poser("PrjWorkingOut", b.decompte(), "AmountHT", enorme, FixtureProjetLots.TTC, enorme,
                FixtureProjetLots.A_PAYER, enorme, FixtureProjetLots.RG, enorme);
        lots.decompte(b.lot(), "26/IB2-" + c.jeton(), 2,
                Map.of(FixtureProjetLots.TTC, enorme, FixtureProjetLots.AVANCE, enorme));
        decomptes.ligneMarche(b.lot(), 1, "1000", "3333", FixtureImpressionsDecompte.TVA);
        piece(MARQUE_AVANCE, "DOCUMENT_TO_PAY", "MARKET_ADVANCE", enorme);
        piece(MARQUE_AVOIR, "REFUND", null, enorme);
        jdbc.update("INSERT INTO PrjClause (PKey, Code, DocDate, AmountTTC, PrjMarketId) VALUES (?, ?, '2026-03-01', ?, ?)",
                UUID.randomUUID().toString(), MARQUE_AVENANT + c.jeton(), enorme, b.lot().toString());
        UUID facture = lots.facture(b.decompte(), "FB-" + c.jeton(), enorme);
        jdbc.update("INSERT INTO StlSettlementLine (PKey, StlSettlementId, BuyDocumentId, Amount) VALUES (?, ?, ?, ?)",
                UUID.randomUUID().toString(), reglementCommun.toString(), facture.toString(), enorme);
    }

    private void piece(String marque, String type, String reference, BigDecimal montant) {
        UUID piece = lots.pieceSansReciproque(b.decompte(), marque + c.jeton(), montant);
        decomptes.poser("BuyDocument", piece, "DocType", type, "ReferenceType", reference, "PrjMarketId", b.lot().toString(),
                "CfgCompanyId", societe.toString(), "CanBePayed", true);
    }

    /** Société commune aux deux projets, habilitée : les pièces de B ne sont masquées que par le projet. */
    private UUID reglementDeA() {
        societe = achat.societe("SOC-" + c.jeton());
        achat.habiliterSociete(compte, societe);
        BigDecimal montant = new BigDecimal("100");
        return lots.reglement(lots.facture(a.decompte(), "FA-" + c.jeton(), montant), "RA-" + c.jeton(), montant, null);
    }

    private static String contenu(MockHttpServletResponse reponse) throws Exception {
        assertThat(reponse.getStatus()).isEqualTo(200);
        if (!MediaType.APPLICATION_PDF_VALUE.equals(reponse.getContentType())) {
            return texte(reponse);
        }
        byte[] pdf = reponse.getContentAsByteArray();
        StringBuilder pages = new StringBuilder();
        for (int page = 1; page <= LecturePdf.pages(pdf); page++) {
            pages.append(LecturePdf.textePage(pdf, page));
        }
        return pages.toString();
    }

    // ------------------------------------------------------------------ B invisible, A visible

    @ParameterizedTest
    @ValueSource(strings = {FICHE, "/decomptes/{d}/impressions", "/decomptes/{d}/impressions/fiche.pdf", LOT,
            "/lots/{l}/bordereau", "/lots/{l}/avances", "/lots/{l}/avenants", "/lots/{l}/avoirs", "/lots/{l}/decomptes"})
    void lecture_projetB_404_projetA_200(String route) throws Exception {
        introuvable(lire(b, route));

        assertThat(lire(a, route).getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"POST|/lots/{l}/decomptes|{\"dateDocument\":\"2026-04-01\"}|201",
            "PUT|/decomptes/{d}|{\"notes\":\"Saisi par cle\"}|200", "POST|/decomptes/{d}/recalcul|{}|200",
            "POST|/decomptes/{d}/cumuls|{}|200", "POST|/decomptes/{d}/dernier|{}|200"})
    void ecriture_projetB_404_rienEcrit_projetA_2xx(String methode, String route, String corps, int attendu)
            throws Exception {
        String avant = etatDeB();

        introuvable(appeler(methode, b.chemin(route), corps));

        assertThat(etatDeB()).isEqualTo(avant);
        assertThat(appeler(methode, a.chemin(route), corps).getStatus()).isEqualTo(attendu);
        assertThat(etatDeB()).isEqualTo(avant);
    }

    // ------------------------------------------------------------------ listes et totaux

    /** {@code {pa}} : projet A ; {@code {p}} et {@code {l}} : projet et lot B. */
    @ParameterizedTest
    @CsvSource({"/decomptes, totalElements, 1", "/decomptes?projetIds={p}, totalElements, 0",
            "/decomptes?lotId={l}, totalElements, 0", "/decomptes?projetIds={pa}&projetIds={p}, totalElements, 1",
            "/decomptes?projetIds={pa}&lotId={l}, totalElements, 0",
            "/decomptes/totaux, nombre, 1", "/decomptes/totaux?projetIds={p}, nombre, 0",
            "/decomptes/totaux?lotId={l}, nombre, 0", "/decomptes/totaux?projetIds={pa}&projetIds={p}, nombre, 1",
            "/decomptes/totaux?projetIds={pa}&lotId={l}, nombre, 0",
            "/lots, totalElements, 1", "/lots?projetIds={p}, totalElements, 0",
            "/lots?projetIds={pa}&projetIds={p}, totalElements, 1"})
    void listeEtTotaux_jamaisLeProjetB(String modele, String compteur, int attendu) throws Exception {
        String corps = contenu(lire(b, modele.replace("{pa}", a.projet().toString())));

        assertThat(JsonPath.<Integer>read(corps, "$." + compteur)).isEqualTo(attendu);
        assertThat(corps.toLowerCase(Locale.ROOT)).doesNotContain(b.projet().toString(), b.lot().toString(),
                b.decompte().toString());
    }

    /** FEATURE-mcp-filtre-societe-fournisseur.md A : ni B, ni sa société, ni son fournisseur propre ; tous trois si habilité. */
    @Test
    void referentiels_seulementLePerimetre() throws Exception {
        UUID societeA = achat.societe("SA-" + c.jeton());
        UUID societeB = achat.societe("SB-" + c.jeton());
        jdbc.update("UPDATE PrjProject SET CfgCompanyId = ? WHERE PKey = ?", societeA.toString(), a.projet().toString());
        jdbc.update("UPDATE PrjProject SET CfgCompanyId = ? WHERE PKey = ?", societeB.toString(), b.projet().toString());
        UUID fournisseurA = lots.fournisseur("FA-" + c.jeton());
        UUID fournisseurB = lots.fournisseur("FB-" + c.jeton());
        lots.lot(a.projet(), "LA-" + c.jeton(), fournisseurA);
        lots.lot(b.projet(), "LB-" + c.jeton(), fournisseurB);
        UUID tiersDuDecompteB = lots.fournisseur("TB-" + c.jeton());
        UUID sansTitulaire = lots.lot(b.projet(), "LS-" + c.jeton(), null);
        decomptes.poser("PrjWorkingOut", lots.decompte(sansTitulaire, "26/ITB-" + c.jeton(), 1, Map.of()),
                "CfgTierId", tiersDuDecompteB.toString());
        String[] deB = {b.projet().toString(), societeB.toString(), fournisseurB.toString(), tiersDuDecompteB.toString()};

        assertThat(contenu(lire(a, "/referentiels")).toLowerCase(Locale.ROOT))
                .contains(a.projet().toString(), societeA.toString(), fournisseurA.toString()).doesNotContain(deB);

        lots.habiliter(compte, b.projet());
        assertThat(contenu(lire(a, "/referentiels")).toLowerCase(Locale.ROOT)).contains(deB);
    }

    // ------------------------------------------------------------------ fuite de B dans une réponse sur A

    /** Aucun total par fournisseur ou transversal : la réponse sur A ne bouge pas quand B grossit. */
    @ParameterizedTest
    @ValueSource(strings = {"/decomptes", "/decomptes/totaux", FICHE, "/decomptes/{d}/impressions",
            "/decomptes/{d}/impressions/fiche.pdf", "/decomptes/{d}/impressions/cumul-groupes.pdf",
            "/decomptes/{d}/impressions/comparatif.pdf", "/lots", LOT, "/lots/{l}/bordereau", "/lots/{l}/avances",
            "/lots/{l}/avenants", "/lots/{l}/avoirs", "/lots/{l}/decomptes"})
    void reponseSurA_inchangeeQuandBGrossit(String route) throws Exception {
        UUID reglement = reglementDeA();
        String avant = contenu(lire(a, route));

        gonflerB(reglement);

        assertThat(contenu(lire(a, route))).isNotBlank().isEqualTo(avant);
    }

    /** Témoin : ce que {@link #gonflerB} ajoute sort bien des mêmes routes dès que B est habilité. */
    @ParameterizedTest
    @CsvSource({"/lots/{l}/avances, " + MARQUE_AVANCE, "/lots/{l}/avoirs, " + MARQUE_AVOIR,
            "/lots/{l}/avenants, " + MARQUE_AVENANT, "/lots/{l}/decomptes, 26/IB2-", FICHE + ", RA-"})
    void temoin_donneesDeB_luesSiHabilite(String route, String marque) throws Exception {
        gonflerB(reglementDeA());
        lots.habiliter(compte, b.projet());

        assertThat(contenu(lire(b, route))).contains(marque + c.jeton());
    }

    // ------------------------------------------------------------------ effet dès la requête suivante

    @ParameterizedTest
    @CsvSource({"UPDATE AppApiClient SET Actif = 0 WHERE AdmUserId = ?, 401",
            "UPDATE AdmUser SET Disabled = 1 WHERE PKey = ?, 401",
            "DELETE FROM AdmUserHabilitation WHERE AdmUserId = ?, 404"})
    void retraitDAcces_effetALaRequeteSuivante(String retrait, int attendu) throws Exception {
        assertThat(lire(a, FICHE).getStatus()).isEqualTo(200);

        assertThat(jdbc.update(retrait, compte.getId().toString())).isEqualTo(1);

        assertThat(lire(a, FICHE).getStatus()).isEqualTo(attendu);
        assertThat(appeler("PUT", a.chemin(FICHE), "{\"notes\":\"Apres retrait\"}").getStatus()).isEqualTo(attendu);
        assertThat(decomptes.lire(a.decompte(), "Notes")).containsEntry("Notes", null);
    }

    // ------------------------------------------------------------------ HEAD

    @ParameterizedTest
    @ValueSource(strings = {"/decomptes/{d}/recalcul", "/decomptes/{d}/cumuls", "/decomptes/{d}/dernier",
            "/decomptes/{d}/facture", "/decomptes/export", "/lots/export", "/lots/totaux"})
    void head_routeDEcritureOuExclue_403HorsPortee(String route) throws Exception {
        MockHttpServletResponse reponse = appeler("HEAD", a.chemin(route), "");

        assertThat(reponse.getStatus()).isEqualTo(403);
        assertThat(texte(reponse)).contains(ApiKeyAuthenticationFilter.CODE_HORS_PORTEE);
    }
}
