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
import java.util.regex.Pattern;

import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 2ᵉ revue (règle 6) d'IMP-4b : réglé sans double comptage, NULL du BL sans BC, avoirs exclus, décision 3 (BL antérieur
 * hors périmètre cumulé) ; seconde clé MarketMonitoringList limitée au BL avec lot et toujours soumise au 404.
 * BL1 : 410 / 492 / net 487 ; BL2 : 505 / 606 / net 601 → net cumulé 1 088.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLivraisonRevue2Test {

    private static final String LISTE = "/api/achat/documents/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_LIVRAISON = "Yes.Buy.Front.Delivery.DeliveryList.toolPrint";
    private static final String DROIT_SUIVI_LOTS = "Yes.Prj.Front.Market.MarketMonitoringList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String FICHE = "fiche";
    private static final String UNITE = "M3";
    private static final BigDecimal PU = new BigDecimal("100");
    private static final BigDecimal TVA = new BigDecimal("0.2");
    private static final LocalDate DATE_PIECE = LocalDate.of(2026, 5, 4);
    private static final String TOTAL_REGLE = "Total reglé";
    private static final String TOTAL_RESTE = "Total reste";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("IR2");
        compte = compteDe("IR2", DROIT_LIVRAISON);
    }

    private AdmUser compteDe(String code, String... droits) {
        AdmUser qui = fixture.compteHabilite(c, code, ROLE, droits);
        fixture.droitOmran(qui, FixtureAchat.DROIT_BC_SANS_RESTRICTION);
        return qui;
    }

    private String code(String suffixe) {
        return "26/" + c.jeton() + suffixe;
    }

    private UUID piece(String suffixe, String nature, UUID societe, UUID projet, UUID lot) {
        return fixture.piece(Piece.facture(code(suffixe), DATE_PIECE, c.fournisseur(), c.fournisseurNom(), societe,
                projet, new BigDecimal("1200")).nature(nature).lot(lot));
    }

    private UUID piece(String suffixe, String nature) {
        return piece(suffixe, nature, c.societe(), c.projet(), null);
    }

    private UUID bonCommande() {
        UUID bc = piece("-BC", FixtureAchat.BON_COMMANDE);
        fixture.ligne(bc, 1, "Beton " + c.jeton(), UNITE, BigDecimal.TEN, PU, TVA);
        return bc;
    }

    private void livraison(UUID bl, UUID bc, String qte, String ht, String ttc, String net) {
        if (bc != null) {
            fixture.poser(bl, "BuyOrderId", bc);
        }
        fixture.montants(bl, ht, ttc, net);
        fixture.ligne(bl, 1, "Beton " + c.jeton(), UNITE, new BigDecimal(qte), PU, TVA);
    }

    private UUID bl1(UUID bc) {
        UUID bl = piece("-BL1", FixtureAchat.BON_LIVRAISON);
        livraison(bl, bc, "4", "410", "492", "487");
        return bl;
    }

    private UUID bl2(UUID bc) {
        UUID bl = piece("-BL2", FixtureAchat.BON_LIVRAISON);
        livraison(bl, bc, "3", "505", "606", "601");
        return bl;
    }

    private UUID pieceDuBc(UUID bc, String suffixe, String nature) {
        UUID p = piece(suffixe, nature);
        fixture.poser(p, "BuyOrderId", bc);
        return p;
    }

    private void regler(UUID piece, String suffixe, String montant) {
        UUID type = fixture.typeReglement("TR" + suffixe + "-" + c.jeton());
        fixture.reglement(piece, "RG" + suffixe + "-" + c.jeton(), new BigDecimal(montant), FixtureAchat.EN_COURS,
                LocalDate.of(2026, 6, 1), type);
    }

    private MockHttpServletResponse imprimer(UUID id, AdmUser qui) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, FICHE).with(connecte(qui, ROLE))).getResponse();
    }

    private String fiche(UUID bl) throws Exception {
        MockHttpServletResponse r = imprimer(bl, compte);
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    private static String libelle(String libelle, String montant) {
        return Pattern.quote(compact(libelle)) + montant;
    }

    private String lister(UUID id, AdmUser qui) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(LISTE, id).with(connecte(qui, ROLE))).getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ argent

    // Facture à la fois BuyInvoiceId du BL et liée au BC, réglée 300 → comptée une fois : réglé 300, reste 1 088 − 300 = 788.
    @Test
    void regle_factureBuyInvoiceIdEtDuBc_compteeUneSeuleFois() throws Exception {
        UUID bc = bonCommande();
        bl1(bc);
        UUID bl2 = bl2(bc);
        UUID facture = pieceDuBc(bc, "-F", FixtureAchat.FACTURE);
        fixture.poser(bl2, "BuyInvoiceId", facture);
        regler(facture, "F", "300");

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "300,00"))
                .containsPattern(libelle(TOTAL_RESTE, "788,00")).doesNotContain("600,00");
    }

    // BL sans BC : seule la facture BuyInvoiceId compte (300) ; une facture sans BC (BuyOrderId NULL = NULL) n'est pas prise.
    @Test
    void regle_blSansBc_factureSansBcNonPrise_seuleBuyInvoiceId() throws Exception {
        UUID bl = bl2(null);
        UUID facture = piece("-FI", FixtureAchat.FACTURE);
        fixture.poser(bl, "BuyInvoiceId", facture);
        regler(facture, "I", "300");
        regler(piece("-FN", FixtureAchat.FACTURE), "N", "500");

        assertThat(fiche(bl)).containsPattern(libelle(TOTAL_REGLE, "300,00"))
                .containsPattern(libelle(TOTAL_RESTE, "301,00"));
    }

    // Avoir (REFUND) du BC réglé 400 → hors INVOICE / DOCUMENT_TO_PAY : réglé 0, reste = net cumulé 1 088.
    @Test
    void regle_avoirDuBc_nonCompte() throws Exception {
        UUID bc = bonCommande();
        bl1(bc);
        UUID bl2 = bl2(bc);
        regler(pieceDuBc(bc, "-AV", FixtureAchat.AVOIR), "V", "400");

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "0,00"))
                .containsPattern(libelle(TOTAL_RESTE, "1088,00"));
    }

    // Décision 3 : BL antérieur hors périmètre du compte (autre société) cumulé ; le BL imprimé, lui, reste visible.
    @Test
    void decision3_blAnterieurHorsPerimetre_cumule_maisInvisibleEn404() throws Exception {
        UUID bc = bonCommande();
        UUID autreSociete = fixture.societe("SOCX-" + c.jeton());
        UUID bl1 = piece("-BL1", FixtureAchat.BON_LIVRAISON, autreSociete,
                fixture.projet("PX-" + c.jeton(), autreSociete), null);
        livraison(bl1, bc, "4", "410", "492", "487");
        UUID bl2 = bl2(bc);

        String texte = fiche(bl2);
        int refus = imprimer(bl1, compte).getStatus();

        assertAll(
                () -> assertThat(texte).containsPattern(libelle(TOTAL_RESTE, "1088,00")),
                () -> assertThat(refus).isEqualTo(404));
    }

    // ------------------------------------------------------------------ autorisation

    // Seconde clé : MarketMonitoringList seul n'ouvre ni BC ni facture avec lot (liste vide, PDF 403) ; témoin : BL avec lot 200.
    @Test
    void droitSuiviLots_bcEtFactureAvecLot_refuses_blAvecLot_accepte() throws Exception {
        UUID lot = fixture.lot("LOT-" + c.jeton(), c.projet());
        AdmUser suiviLots = compteDe("IR2ML", DROIT_SUIVI_LOTS);
        UUID blLot = piece("-BLL", FixtureAchat.BON_LIVRAISON, c.societe(), c.projet(), lot);
        UUID bcLot = piece("-BCL", FixtureAchat.BON_COMMANDE, c.societe(), c.projet(), lot);
        UUID factureLot = piece("-FL", FixtureAchat.FACTURE, c.societe(), c.projet(), lot);

        int temoin = imprimer(blLot, suiviLots).getStatus();
        int bc = imprimer(bcLot, suiviLots).getStatus();
        int facture = imprimer(factureLot, suiviLots).getStatus();
        String listeBc = lister(bcLot, suiviLots);
        String listeFacture = lister(factureLot, suiviLots);

        assertAll(
                () -> assertThat(temoin).isEqualTo(200),
                () -> assertThat(bc).isEqualTo(403),
                () -> assertThat(facture).isEqualTo(403),
                () -> assertThat(listeBc).isEqualTo("[]"),
                () -> assertThat(listeFacture).isEqualTo("[]"));
    }

    // Seconde clé et visibilité : BL avec lot hors périmètre → 404 même avec MarketMonitoringList (témoin : BL visible 200).
    @Test
    void droitSuiviLots_blAvecLotHorsPerimetre_404() throws Exception {
        AdmUser suiviLots = compteDe("IR2MV", DROIT_SUIVI_LOTS);
        UUID blLot = piece("-BLL", FixtureAchat.BON_LIVRAISON, c.societe(), c.projet(),
                fixture.lot("LOT-" + c.jeton(), c.projet()));
        UUID autreSociete = fixture.societe("SOCY-" + c.jeton());
        UUID autreProjet = fixture.projet("PY-" + c.jeton(), autreSociete);
        UUID invisible = piece("-BLX", FixtureAchat.BON_LIVRAISON, autreSociete, autreProjet,
                fixture.lot("LOTX-" + c.jeton(), autreProjet));

        int temoin = imprimer(blLot, suiviLots).getStatus();
        int refus = imprimer(invisible, suiviLots).getStatus();
        int liste = executer(mockMvc, get(LISTE, invisible).with(connecte(suiviLots, ROLE))).getResponse().getStatus();

        assertAll(
                () -> assertThat(temoin).isEqualTo(200),
                () -> assertThat(refus).isEqualTo(404),
                () -> assertThat(liste).isEqualTo(404));
    }
}
