package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureAchat.Piece;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Texte des deux états d'un bon de livraison — FEATURE-imp4b-impression-livraisons.md « Tests d'acceptation » (texte PDF)
 * et décisions 6 (GROUPEE sans cumul) et « champs vides ». Texte comparé sans blancs ({@code compact}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLivraisonPdfTest {

    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_LIVRAISON = "Yes.Buy.Front.Delivery.DeliveryList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String FICHE = "fiche";
    private static final String GROUPEE = "fiche-lignes-groupees";
    private static final String EDITE_LE = "Edité le";
    private static final String UNITE = "M3";
    private static final BigDecimal PU = new BigDecimal("100");
    private static final BigDecimal TVA = new BigDecimal("0.2");

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;
    private UUID bc;
    private UUID bl1;
    private UUID bl2;

    /** BC (L1 × 10) ; BL1 (L1 × 4, net 487) puis BL2 (L1 × 3, net 601), tous deux du BC. */
    @BeforeEach
    void setUp() {
        c = fixture.cadre("ILP");
        compte = fixture.compteHabilite(c, "ILP", ROLE, DROIT_LIVRAISON, FixtureAchat.DROIT_BC_SANS_RESTRICTION);
        bc = piece("-BC", FixtureAchat.BON_COMMANDE);
        fixture.ligne(bc, 1, beton(), UNITE, BigDecimal.TEN, PU, TVA);
        bl1 = livraison("-BL1", "4", "410", "492", "487");
        bl2 = livraison("-BL2", "3", "505", "606", "601");
    }

    private String code(String suffixe) {
        return "26/" + c.jeton() + suffixe;
    }

    private String beton() {
        return "Beton " + c.jeton();
    }

    private UUID piece(String suffixe, String nature) {
        return fixture.piece(Piece.facture(code(suffixe), LocalDate.of(2026, 5, 4), c.fournisseur(), c.fournisseurNom(),
                c.societe(), c.projet(), new BigDecimal("1200")).nature(nature));
    }

    private UUID livraison(String suffixe, String quantiteL1, String ht, String ttc, String net) {
        UUID bl = piece(suffixe, FixtureAchat.BON_LIVRAISON);
        fixture.poser(bl, "BuyOrderId", bc);
        fixture.montants(bl, ht, ttc, net);
        fixture.ligne(bl, 1, beton(), UNITE, new BigDecimal(quantiteL1), PU, TVA);
        return bl;
    }

    private String texte(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(connecte(compte, ROLE))).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    // ------------------------------------------------------------------ FICHE

    // Texte FICHE : code, fournisseur, « Bon de commande » + Description du BC source, Qté. cumulée, Total reglé / reste, Edité le.
    @Test
    void fiche_codeFournisseurBonDeCommandeQteCumuleeRegleResteEditeLe() throws Exception {
        String texte = texte(bl2, FICHE);

        assertThat(texte).contains(compact(code("-BL2")), compact(c.fournisseurNom()), compact("Bon de commande"),
                compact("Description " + code("-BC")), compact("Qté. cumulée"), compact("Total reglé"),
                compact("Total reste"), compact(EDITE_LE));
    }

    // Texte FICHE : ni Livraison, ni Etat, ni Timbre, ni Régul, ni Signature, ni Retenue (même avec lot et garantie).
    @Test
    void fiche_sansLivraisonEtatTimbreRegulSignatureRetenue() throws Exception {
        fixture.poser(bl2, "PrjMarketId", fixture.lot("LOT-" + c.jeton(), c.projet()));
        fixture.poser(bl2, "WarrantyAmount", new BigDecimal("60"));

        String texte = texte(bl2, FICHE);

        assertThat(texte).contains(compact(code("-BL2")))
                .doesNotContain("Livraison", "Etat", "Timbre", "Régul", "Signature", "Retenue");
    }

    // ------------------------------------------------------------------ FICHE AVEC LIGNES GROUPEES

    // Texte GROUPEE : Forfait HT, Timbre fiscal, Notes 2, Edité le ; ni « Qté » ni « Bon de commande ».
    @Test
    void groupee_forfaitTimbreNotes2EditeLe_sansQteNiBonDeCommande() throws Exception {
        fixture.poser(bl2, "Notes2", "Seconde note " + c.jeton());

        String texte = texte(bl2, GROUPEE);

        assertThat(texte).contains(compact(code("-BL2")), compact("Forfait HT"), compact("Timbre fiscal"),
                        compact("Notes 2"), compact(EDITE_LE))
                .doesNotContain("Qté", compact("Bon de commande"));
    }

    // Décision 6 : GROUPEE sans cumul — Net à payer = AmountToPay du BL seul (601), jamais le cumul 487 + 601 = 1 088.
    @Test
    void decision6_groupee_netAPayerDuBlSeul_pasLeCumul() throws Exception {
        String texte = texte(bl2, GROUPEE);

        assertThat(texte).contains(compact("Net à payer"), "601,00").doesNotContain("1088,00");
    }

    // ------------------------------------------------------------------ champs vides

    // Décisions (champs vides) : personne à contacter, réf., dossier de groupement, notes absents → jamais « null ».
    @Test
    void champsVides_jamaisNull_surLesDeuxEtats() throws Exception {
        String fiche = texte(bl1, FICHE);
        String groupee = texte(bl1, GROUPEE);

        assertAll(
                () -> assertThat(fiche).contains(compact(code("-BL1"))).doesNotContainIgnoringCase("null"),
                () -> assertThat(groupee).contains(compact(code("-BL1"))).doesNotContainIgnoringCase("null"));
    }
}
